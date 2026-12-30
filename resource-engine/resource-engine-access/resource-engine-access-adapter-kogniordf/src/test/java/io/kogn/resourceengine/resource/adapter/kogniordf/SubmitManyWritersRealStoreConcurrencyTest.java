// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package io.kogn.resourceengine.resource.adapter.kogniordf;

import static io.kogn.resourceengine.resource.adapter.kogniordf.Document.document;
import static io.kogn.resourceengine.resource.adapter.kogniordf.Document.text;
import static io.kogn.resourceengine.resource.adapter.kogniordf.OnRdf4j.RESOURCES;
import static io.kogn.resourceengine.resource.adapter.kogniordf.OnRdf4j.TURTLE;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;
import java.time.Clock;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import java.util.stream.Stream;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import io.kogn.rdf.dataset.DatasetTx;
import io.kogn.rdf.dataset.hosting.DatasetLifecycle;
import io.kogn.rdf.dataset.hosting.DatasetStoreConfig;
import io.kogn.rdf.rdf4j.dataset.hosting.DatasetLifecycleRdf4j;
import io.kogn.rdf.terms.IRI;
import io.kogn.rdf.terms.Literal;
import io.kogn.rdf.terms.RDFTerm;
import io.kogn.rdf.terms.ReadableGraph;
import io.kogn.rdf.terms.SimpleRdf;
import io.kogn.rdf.terms.vocab.VocabDct;
import io.kogn.rdf.terms.vocab.VocabRdf;
import io.kogn.rdf.versioning.PublishState;

import io.kogn.resourceengine.kernel.DisplayLocale;
import io.kogn.resourceengine.kernel.ResourceId;
import io.kogn.resourceengine.kernel.ResourceIdFactory;
import io.kogn.resourceengine.kernel.UuidResourceIdFactory;
import io.kogn.resourceengine.persistence.StoreReader;
import io.kogn.resourceengine.persistence.testsupport.LibraryVocabulary;
import io.kogn.resourceengine.resource.adapter.kogniordf.Document.Node;
import io.kogn.resourceengine.resource.application.SubmitService;
import io.kogn.resourceengine.resource.application.port.in.SubmittedChange;
import io.kogn.resourceengine.resource.application.port.out.ResourceRepository;
import io.kogn.resourceengine.resource.domain.PrefixBindings;
import io.kogn.resourceengine.resource.domain.ResourceIriBase;
import io.kogn.resourceengine.resource.domain.ResourceSchema;
import io.kogn.resourceengine.resource.domain.SubmitConflictException;
import io.kogn.resourceengine.resource.domain.SubmitRejectedException;

/**
 * Eight writers of one dataset through {@code submit} on the real on-disk store, released together
 * round after round and not steered any further. Where {@link SubmitRace} forces the one
 * interleaving it is about, this test takes whatever interleavings the machine produces, and
 * compares what the writers were told with what the store holds, also after the store is closed and
 * opened again.
 *
 * <p>A document that loses its commit in every run it gets is rejected. That is no failure, but it
 * must leave nothing behind; the test counts it apart. A round in which no document is accepted is a
 * failure: a run loses its commit only because another writer's landed.</p>
 *
 * <p>The write path runs with empty shapes. The gate looks only at the graphs the engine hands it,
 * never at the store, so it takes no part in a conflict; with the shapes in place it would take most
 * of the time and leave room for few rounds.</p>
 *
 * <p>The system property {@value #ROUNDS_PROPERTY} raises the number of rounds for a long
 * measurement, which also needs {@code -Djunit.jupiter.execution.timeout.mode=disabled}.</p>
 */
class SubmitManyWritersRealStoreConcurrencyTest {

    private static final String ROUNDS_PROPERTY = "resourceengine.manywriters.rounds";
    private static final int ROUNDS = Integer.getInteger(ROUNDS_PROPERTY, 5);
    private static final int WRITERS = 8;
    /** How often {@code submit} runs a document before it rejects it for its conflicts. */
    private static final int RUNS_BEFORE_REJECTION = 5;
    private static final String LABEL_START = "Round ";
    private static final ResourceSchema SCHEMA = RESOURCES.schema();
    private static final PrefixBindings PREFIXES = RESOURCES.prefixes();
    private static final String CODE_PREFIX = "MEMBER-";
    private static final SimpleRdf RDF_FACTORY = new SimpleRdf();
    private static final String EN = "en";
    private static final int REPORTED_PROBLEMS = 40;

    /** One field and language per writer: every update changes the same resource, no two the same value. */
    private static final List<Slot> SLOTS = List.of(
            new Slot(LibraryVocabulary.NAME, "en"), new Slot(LibraryVocabulary.DESCRIPTION, "en"),
            new Slot(LibraryVocabulary.NAME, "de"), new Slot(LibraryVocabulary.DESCRIPTION, "de"),
            new Slot(LibraryVocabulary.NAME, "fr"), new Slot(LibraryVocabulary.DESCRIPTION, "fr"),
            new Slot(LibraryVocabulary.NAME, "es"), new Slot(LibraryVocabulary.DESCRIPTION, "es"));

    @TempDir
    Path storageRoot;

    private final long start = System.nanoTime();
    private final Set<String> mintedIris = new TreeSet<>();
    private DatasetLifecycle lifecycle;
    private ResourceRepository repository;
    private StoreReader reader;

    @BeforeEach
    void open() {
        lifecycle = new DatasetLifecycleRdf4j(DatasetStoreConfig.persistentDefault(), storageRoot);
        repository = RESOURCES.over(lifecycle, DisplayLocale.DEFAULT, RDF_FACTORY.createGraph(),
                RDF_FACTORY.createGraph());
        reader = new StoreReader(lifecycle, ExampleIris.STORE);
    }

    @AfterEach
    void close() {
        lifecycle.shutDownAll();
    }

    @Test
    void createsOfOnePrefixGetDistinctCodesWithoutAGapAndLoseNoResource() throws Exception {
        // given two types that share the prefix, and with it one counter
        List<String> types = List.of(LibraryVocabulary.READER_TYPE, LibraryVocabulary.INSTITUTION_TYPE);

        // when
        Race race = race((round, writer) -> {
            String label = label(round, writer);
            return document().create(Node.typed(types.get(writer % types.size()))
                    .with(LibraryVocabulary.NAME, text(label, EN))
                    .with(LibraryVocabulary.DESCRIPTION, text("Describes " + label, EN)));
        }, (round, ofRound) -> List.of());
        List<Submission> submissions = race.submissions();

        // then
        report("creates", submissions);
        List<String> problems = race.problems();
        problems.addAll(unexpectedFailures(submissions));
        problems.addAll(codeProblems(submissions));
        problems.addAll(createProblems(submissions, types));
        assertNone(problems, submissions);

        // and after the store is closed and opened again
        close();
        open();
        assertNone(createProblems(submissions, types), submissions);
    }

    @Test
    void updatesOfDifferentFieldsOfOneResourceLoseNoChange() throws Exception {
        // given
        Submission created = submit(0, 0, document().create(Node.typed(LibraryVocabulary.READER_TYPE)
                .with(LibraryVocabulary.NAME, text("Reading circle", EN))
                .with(LibraryVocabulary.DESCRIPTION, text("Reads aloud.", EN))));
        Map<Slot, String> expected = new HashMap<>(
                Map.of(SLOTS.get(0), "Reading circle", SLOTS.get(1), "Reads aloud."));

        // when every writer sets its own field and language, and every round is checked: a later round
        // writes the same fields again and would hide a change lost in an earlier one
        Race race = race((round, writer) -> {
            Slot slot = SLOTS.get(writer);
            return document().update(created.iri(),
                    Node.fields().with(slot.field(), text(label(round, writer), slot.language())));
        }, (round, ofRound) -> {
            ofRound.stream().filter(Submission::accepted)
                    .forEach(done -> expected.put(SLOTS.get(done.writer()), label(round, done.writer())));
            Map<Slot, String> stored = slots(created.iri());
            if (stored.equals(expected)) {
                return List.of();
            }
            String problem = "after round " + round + " the resource holds " + stored + " instead of " + expected
                    + "\n    " + lines(ofRound);
            expected.clear();
            expected.putAll(stored);
            return List.of(problem);
        });
        List<Submission> submissions = race.submissions();

        // then
        report("updates", submissions);
        List<String> problems = race.problems();
        problems.addAll(unexpectedFailures(submissions));
        problems.addAll(updateProblems(created, submissions, expected));
        assertNone(problems, submissions);

        // and after the store is closed and opened again
        close();
        open();
        assertNone(updateProblems(created, submissions, expected), submissions);
    }

    /** Every reported code names one resource, and the codes run from one without a gap: nothing is deleted here. */
    private static List<String> codeProblems(final List<Submission> submissions) {
        Map<String, List<Submission>> byCode = submissions.stream().filter(Submission::accepted)
                .collect(Collectors.groupingBy(Submission::code, TreeMap::new, Collectors.toList()));
        List<String> problems = new ArrayList<>();
        byCode.values().stream().filter(sharing -> sharing.size() > 1)
                .forEach(sharing -> problems.add("one code reported for several resources\n    " + lines(sharing)));
        Set<String> gapless = IntStream.rangeClosed(1, byCode.size()).mapToObj(number -> CODE_PREFIX + number)
                .collect(Collectors.toCollection(TreeSet::new));
        if (!gapless.equals(byCode.keySet())) {
            Set<String> missing = new TreeSet<>(gapless);
            missing.removeAll(byCode.keySet());
            problems.add("the reported codes have gaps, missing " + missing);
        }
        return problems;
    }

    private List<String> createProblems(final List<Submission> submissions, final List<String> types) {
        List<Submission> accepted = submissions.stream().filter(Submission::accepted).toList();
        List<String> problems = new ArrayList<>();
        reader.read(SubmitRealStoreTest.DATASET, tx -> {
            problems.clear();
            Map<String, Set<String>> irisByCode = irisByCode(tx);
            irisByCode.forEach((code, iris) -> {
                if (iris.size() > 1) {
                    problems.add("the store holds " + code + " on several resources " + iris + "\n    "
                            + lines(accepted.stream().filter(done -> iris.contains(done.iri())).toList()));
                }
            });
            Map<String, Set<String>> reported = accepted.stream().collect(Collectors.groupingBy(Submission::code,
                    TreeMap::new, Collectors.mapping(Submission::iri, Collectors.toCollection(TreeSet::new))));
            if (!reported.equals(irisByCode)) {
                Set<String> differing = new TreeSet<>(reported.keySet());
                differing.addAll(irisByCode.keySet());
                differing.removeIf(code -> irisByCode.getOrDefault(code, Set.of())
                        .equals(reported.getOrDefault(code, Set.of())));
                differing.forEach(code -> problems.add(code + " was reported for " + reported.get(code)
                        + ", the store holds it on " + irisByCode.get(code)));
            }
            for (Submission done : accepted) {
                String label = label(done.round(), done.writer());
                Set<String> expected = Set.of(
                        VocabRdf.TYPE.getIRIString() + " " + types.get(done.writer() % types.size()),
                        VocabDct.IDENTIFIER.getIRIString() + " " + done.code(),
                        LibraryVocabulary.NAME + " " + label + "@" + EN,
                        LibraryVocabulary.DESCRIPTION + " Describes " + label + "@" + EN);
                Set<String> stored = statements(reader.draft(tx, done.iri()));
                if (!stored.equals(expected)) {
                    problems.add("a created resource holds " + stored + "\n    " + done);
                }
                historyProblem(tx, done, 1).ifPresent(problems::add);
            }
            problems.addAll(leftovers(tx, accepted.stream().map(Submission::iri).collect(Collectors.toSet()),
                    accepted.stream().map(done -> label(done.round(), done.writer()))
                            .flatMap(label -> Stream.of(label, "Describes " + label)).collect(Collectors.toSet())));
            return null;
        });
        return problems;
    }

    private List<String> updateProblems(final Submission created, final List<Submission> submissions,
            final Map<Slot, String> expected) {
        List<String> problems = new ArrayList<>();
        Map<Slot, String> stored = slots(created.iri());
        if (!stored.equals(expected)) {
            problems.add("the resource holds " + stored + " instead of " + expected);
        }
        Set<String> accepted = submissions.stream().filter(Submission::accepted)
                .map(done -> label(done.round(), done.writer())).collect(Collectors.toSet());
        reader.read(SubmitRealStoreTest.DATASET, tx -> historyProblem(tx, created, 1 + accepted.size()))
                .ifPresent(problems::add);
        problems.addAll(reader.read(SubmitRealStoreTest.DATASET,
                tx -> leftovers(tx, Set.of(created.iri()), accepted)));
        return problems;
    }

    private Optional<String> historyProblem(final DatasetTx tx, final Submission created, final int writes) {
        int entries;
        PublishState state;
        try {
            entries = reader.history(tx, created.iri()).size();
            state = reader.publishState(tx, created.iri());
        } catch (IllegalStateException e) {
            return Optional.of("the history is damaged: " + e.getMessage() + "\n    " + created);
        }
        if (entries == writes && state == PublishState.PUBLISHED_UNCHANGED) {
            return Optional.empty();
        }
        return Optional.of("the history has " + entries + " entries in state " + state + " after " + writes
                + " accepted writes\n    " + created);
    }

    /**
     * What the store holds, in any graph, of runs that lost their commit and of rejected documents.
     *
     * @param tx    the transaction to read in
     * @param iris  the resources the accepted documents created
     * @param texts every text with a label that the accepted documents wrote
     */
    private List<String> leftovers(final DatasetTx tx, final Set<String> iris, final Set<String> texts) {
        Set<String> abandoned = new TreeSet<>(mintedIris);
        abandoned.removeAll(iris);
        List<String> problems = new ArrayList<>();
        tx.select("SELECT DISTINCT ?node WHERE { GRAPH ?g { { ?node ?p ?o } UNION { ?s ?p ?node } "
                + "FILTER(isIRI(?node)) } }").forEach(row -> {
                    String node = ((IRI) row.getValue("node").orElseThrow()).getIRIString();
                    if (abandoned.contains(node)) {
                        problems.add("a run that lost its commit left its resource " + node);
                    }
                });
        tx.select("SELECT DISTINCT ?text WHERE { GRAPH ?g { ?s ?p ?text "
                + "FILTER(isLiteral(?text) && CONTAINS(STR(?text), \"" + LABEL_START + "\")) } }").forEach(row -> {
                    String text = ((Literal) row.getValue("text").orElseThrow()).getLexicalForm();
                    if (!texts.contains(text)) {
                        problems.add("a rejected document left its text " + text);
                    }
                });
        return problems;
    }

    private Map<String, Set<String>> irisByCode(final DatasetTx tx) {
        Map<String, Set<String>> irisByCode = new TreeMap<>();
        tx.select("SELECT ?s ?code WHERE { GRAPH <" + ExampleIris.STORE.contentGraph() + "> { ?s <"
                + VocabDct.IDENTIFIER.getIRIString() + "> ?code } }")
                .forEach(row -> irisByCode
                        .computeIfAbsent(((Literal) row.getValue("code").orElseThrow()).getLexicalForm(),
                                code -> new TreeSet<>())
                        .add(((IRI) row.getValue("s").orElseThrow()).getIRIString()));
        return irisByCode;
    }

    private Map<Slot, String> slots(final String resource) {
        return reader.read(SubmitRealStoreTest.DATASET, tx -> reader.draft(tx, resource)).stream()
                .filter(triple -> triple.getObject() instanceof Literal literal && literal.getLanguageTag().isPresent())
                .collect(Collectors.toMap(triple -> new Slot(triple.getPredicate().getIRIString(),
                        ((Literal) triple.getObject()).getLanguageTag().orElseThrow()),
                        triple -> ((Literal) triple.getObject()).getLexicalForm(),
                        (one, other) -> one + " and " + other));
    }

    private static Set<String> statements(final ReadableGraph slice) {
        return slice.stream().map(triple -> triple.getPredicate().getIRIString() + " " + rendered(triple.getObject()))
                .collect(Collectors.toCollection(TreeSet::new));
    }

    private static String rendered(final RDFTerm term) {
        if (term instanceof Literal literal) {
            return literal.getLexicalForm() + literal.getLanguageTag().map(tag -> "@" + tag).orElse("");
        }
        return term instanceof IRI iri ? iri.getIRIString() : term.toString();
    }

    private static String label(final int round, final int writer) {
        return LABEL_START + round + " writer " + writer;
    }

    /**
     * Runs all rounds: every writer submits one document per round, released by one barrier, and the
     * round is checked while no writer runs.
     */
    private Race race(final Documents documents, final RoundCheck afterRound) throws Exception {
        Race race = new Race(new ArrayList<>(), new ArrayList<>());
        ConcurrentLinkedQueue<Submission> finished = new ConcurrentLinkedQueue<>();
        int[] round = {0};
        CyclicBarrier released = new CyclicBarrier(WRITERS);
        CyclicBarrier done = new CyclicBarrier(WRITERS, () -> {
            List<Submission> ofRound = List.copyOf(finished);
            finished.clear();
            race.submissions().addAll(ofRound);
            race.problems().addAll(roundProblems(round[0]++, ofRound, afterRound));
        });
        ExecutorService executor = Executors.newFixedThreadPool(WRITERS);
        try {
            List<Future<Void>> writers = new ArrayList<>();
            for (int number = 0; number < WRITERS; number++) {
                int writer = number;
                writers.add(executor.submit(() -> {
                    for (int current = 0; current < ROUNDS; current++) {
                        Document document = documents.of(current, writer);
                        released.await();
                        finished.add(submit(current, writer, document));
                        done.await();
                    }
                    return null;
                }));
            }
            for (Future<Void> writer : writers) {
                writer.get();
            }
        } finally {
            executor.shutdownNow();
        }
        return race;
    }

    /** It never throws: an exception in the barrier's action would reach the writers as a broken barrier only. */
    private static List<String> roundProblems(final int round, final List<Submission> ofRound,
            final RoundCheck afterRound) {
        List<String> problems = new ArrayList<>();
        if (ofRound.stream().noneMatch(Submission::accepted)) {
            problems.add("round " + round + " accepted no submission\n    " + lines(ofRound));
        }
        try {
            problems.addAll(afterRound.check(round, ofRound));
        } catch (RuntimeException | Error e) {
            problems.add("the check after round " + round + " failed: " + chain(e) + "\n    " + lines(ofRound));
        }
        return problems;
    }

    /** Submits one document and records what the writer was told; it never throws, so no other writer waits for it. */
    private Submission submit(final int round, final int writer, final Document document) {
        List<String> conflicts = new ArrayList<>();
        int[] runs = {0};
        ResourceRepository counting = (dataset, authorship, writes) -> {
            runs[0]++;
            try {
                repository.writeAll(dataset, authorship, writes);
            } catch (SubmitConflictException e) {
                conflicts.add(chain(e));
                throw e;
            }
        };
        long started = System.nanoTime();
        SubmittedChange change = null;
        Throwable failure = null;
        try {
            change = service(counting).submit(SubmitRealStoreTest.DATASET, document.turtle()).changes().get(0);
        } catch (Throwable e) {
            failure = e;
        }
        return new Submission(round, writer, Thread.currentThread().getName(), change == null ? null : change.code(),
                change == null ? null : change.iri(), runs[0], conflicts, failure, started - start,
                System.nanoTime() - start);
    }

    private SubmitService service(final ResourceRepository store) {
        ResourceIdFactory ids = new UuidResourceIdFactory(ExampleIris.STORE.resourceBase());
        ResourceIdFactory recording = () -> {
            ResourceId id = ids.newId();
            synchronized (mintedIris) {
                mintedIris.add(id.value());
            }
            return id;
        };
        return new SubmitService(SCHEMA, store, TURTLE, recording,
                new ResourceIriBase(ExampleIris.STORE.resourceBase()), PREFIXES,
                KognioRdfResourceRepositoryFactory.handles(lifecycle, ExampleIris.STORE), Clock.systemDefaultZone());
    }

    private static List<String> unexpectedFailures(final List<Submission> submissions) {
        return submissions.stream().filter(done -> !done.accepted() && !done.outrun())
                .map(done -> "a submission failed for another reason than its conflicts\n    " + done)
                .collect(Collectors.toCollection(ArrayList::new));
    }

    /** Fails on any problem, and on a race without a single conflict, which would have shown nothing. */
    private static void assertNone(final List<String> problems, final List<Submission> submissions) {
        assertEquals(0, problems.size(), () -> summary(submissions) + "\n  "
                + problems.stream().limit(REPORTED_PROBLEMS).collect(Collectors.joining("\n  ")));
        assertTrue(submissions.stream().anyMatch(done -> !done.conflicts().isEmpty()),
                () -> "no two writers overlapped: " + summary(submissions));
    }

    private static void report(final String race, final List<Submission> submissions) {
        System.out.println("many writers, " + race + ": " + summary(submissions));
    }

    private static String summary(final List<Submission> submissions) {
        return submissions.size() + " submissions by " + WRITERS + " writers in " + ROUNDS + " rounds, "
                + submissions.stream().filter(Submission::accepted).count() + " accepted, "
                + submissions.stream().filter(Submission::outrun).count() + " rejected after losing every run, "
                + submissions.stream().mapToInt(done -> done.conflicts().size()).sum() + " lost runs";
    }

    private static String lines(final List<Submission> submissions) {
        return submissions.stream().map(Submission::toString).collect(Collectors.joining("\n    "));
    }

    private static String chain(final Throwable thrown) {
        StringBuilder text = new StringBuilder(String.valueOf(thrown));
        for (Throwable cause = thrown.getCause(); cause != null; cause = cause.getCause()) {
            text.append(" <- ").append(cause);
        }
        return text.toString();
    }

    /** The document a writer submits in a round. */
    @FunctionalInterface
    private interface Documents {

        Document of(int round, int writer);
    }

    /** What is checked after a round, while no writer runs; it returns the problems it found. */
    @FunctionalInterface
    private interface RoundCheck {

        List<String> check(int round, List<Submission> ofRound);
    }

    /** All submissions of a race and the problems its rounds showed. */
    private record Race(List<Submission> submissions, List<String> problems) {
    }

    /** A field and the language one writer keeps in it. */
    private record Slot(String field, String language) {
    }

    /**
     * One submission and what its writer was told.
     *
     * @param code      the reported code, {@code null} if the submission failed
     * @param iri       the reported resource, {@code null} if the submission failed
     * @param runs      how often the document ran
     * @param conflicts the exception of every run that lost its commit
     * @param failure   what the submission threw, or {@code null}
     * @param started   when it started, in nanoseconds of the test
     * @param ended     when it returned, in nanoseconds of the test
     */
    private record Submission(int round, int writer, String thread, String code, String iri, int runs,
            List<String> conflicts, Throwable failure, long started, long ended) {

        boolean accepted() {
            return failure == null;
        }

        /** Rejected because every run lost against another writer. */
        boolean outrun() {
            return failure instanceof SubmitRejectedException && runs == RUNS_BEFORE_REJECTION
                    && conflicts.size() == runs;
        }

        @Override
        public String toString() {
            return "round " + round + " writer " + writer + " on " + thread + ": code " + code + ", resource " + iri
                    + ", " + runs + " runs, " + started + "-" + ended + " ns, lost runs " + conflicts + ", failure "
                    + (failure == null ? "none" : chain(failure));
        }
    }
}
