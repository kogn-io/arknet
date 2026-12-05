// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package de.hauschel.arknet.persistence;

import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import de.hauschel.arknet.kernel.ProjectId;
import io.kogn.rdf.dataset.DatasetTx;
import io.kogn.rdf.dataset.SparqlQuery;
import io.kogn.rdf.dataset.hosting.DatasetHandle;
import io.kogn.rdf.dataset.hosting.DatasetId;
import io.kogn.rdf.dataset.hosting.DatasetLifecycle;
import io.kogn.rdf.terms.BlankNode;
import io.kogn.rdf.terms.Graph;
import io.kogn.rdf.terms.IRI;
import io.kogn.rdf.terms.Literal;
import io.kogn.rdf.terms.RDF;
import io.kogn.rdf.terms.RDFTerm;
import io.kogn.rdf.terms.ReadableGraph;
import io.kogn.rdf.terms.SimpleRdf;
import io.kogn.rdf.terms.Triple;
import io.kogn.rdf.terms.vocab.VocabDct;
import io.kogn.rdf.terms.vocab.VocabXsd;

/**
 * Brings the stored data of every project dataset to the current ontology, at daemon start: the
 * migration steps a dataset has not recorded yet run on it, once, in order.
 *
 * <p><strong>Schema state.</strong> Each project dataset records the ids of the steps that ran on it
 * in {@link #SCHEMA_GRAPH}, one resource per step with its id ({@code dcterms:identifier}) and the
 * time it was recorded ({@code dcterms:created}). A step recorded there never runs on the dataset
 * again, so a second start does nothing. A dataset that holds no data at all - none outside the
 * infrastructure graphs - gets the due steps recorded without running them: whatever is written into it later is written in the current form. A dataset that
 * records a step this daemon neither runs nor knows as retired was written by a later version, and
 * a dataset that holds data but lacks a step this daemon knows only as retired needs an earlier
 * version to migrate it; both are left alone, and {@link SchemaStateRefusingDatasetLifecycle}
 * refuses them.</p>
 *
 * <p><strong>One dataset, one transaction.</strong> Before the first step changes anything, the
 * dataset is backed up through the {@link MigrationBackup}; a backup that fails leaves the dataset
 * unmigrated. Then the due steps run on a working copy of the content graph, inside one write
 * transaction of the dataset. After the last step, every resource whose slice differs from the
 * stored one is checked against the current SHACL gate - once, on the end state, since the
 * intermediate states match no shipped shapes - and published again through
 * {@link VersionedWriteFunnel#migratePublished}, with one history entry whose comment names the steps
 * of the run. A resource that violates the gate is carried over all the same and every violation is
 * listed in the report, under the resource whose slice holds the violation's focus node, a blank node
 * included: a migration does not drop data, and the next regular write of the resource
 * faces the gate. Last, the step ids are recorded. A technical failure rolls all of it back; the
 * dataset keeps its earlier state and the guard refuses it.</p>
 *
 * <p>A step that reshapes a whole dataset is a step like any other: it takes the same one backup,
 * runs in the same transaction, and its end state faces the same one check.</p>
 *
 * <p>The reserved system dataset of the project registry is outside the versioning and is never
 * migrated. Earlier versions of a resource keep the form they were published in.</p>
 */
public final class SchemaMigration {

    /** The named graph of each project dataset that records the steps that ran on it. */
    public static final String SCHEMA_GRAPH = "https://w3id.org/arknet/model/schema";

    /** The prefix of the IRI each recorded step is named by, followed by the step id. */
    public static final String STEP_IRI_PREFIX = SCHEMA_GRAPH + "/step/";

    /** The start of the comment of the history entry a migrated resource gets. */
    public static final String MIGRATION_COMMENT_PREFIX = "schema migration: ";

    /**
     * The way out for a dataset that holds data but lacks steps this daemon no longer carries, named
     * both in the migration report and in the refusal of {@link SchemaStateRefusingDatasetLifecycle}.
     */
    static final String EARLIER_VERSION_WAY_OUT = "Upgrade through an earlier arknet version that still"
            + " carries them - the release notes name the last one: start a daemon of that version once on"
            + " this storage directory, which migrates the project, then this version.";

    private static final Logger LOG = LoggerFactory.getLogger(SchemaMigration.class);
    private static final DatasetId SYSTEM_DATASET = new DatasetId(ProjectId.RESERVED_SYSTEM_DATASET);
    private static final RDF RDF_FACTORY = new SimpleRdf();

    private final SchemaMigrationSteps steps;
    private final VersionedWriteFunnel funnel;
    private final ShaclWriteGate gate;
    private final MigrationBackup backup;
    private final Clock clock;

    /**
     * @param steps    the steps this daemon knows
     * @param funnel   the funnel a changed resource is published through; any funnel over the
     *                 content graph, its own gate is not used
     * @param gate     the gate over every current shape a changed resource is checked against
     * @param backup the backup taken of a dataset before its first step runs, the only one
     * @param clock  the clock the recorded steps are stamped from
     */
    public SchemaMigration(SchemaMigrationSteps steps, VersionedWriteFunnel funnel, ShaclWriteGate gate,
            MigrationBackup backup, Clock clock) {
        this.steps = Objects.requireNonNull(steps, "steps");
        this.funnel = Objects.requireNonNull(funnel, "funnel");
        this.gate = Objects.requireNonNull(gate, "gate");
        this.backup = Objects.requireNonNull(backup, "backup");
        this.clock = Objects.requireNonNull(clock, "clock");
    }

    /**
     * Migrates every dataset {@code lifecycle} knows except the system dataset, logging one summary
     * per dataset that changed or failed and one line per violation and note.
     *
     * @param lifecycle the unguarded lifecycle of the storage root
     * @return one report per dataset, in dataset-id order
     */
    public List<SchemaMigrationReport> migrateAll(DatasetLifecycle lifecycle) {
        Objects.requireNonNull(lifecycle, "lifecycle");
        try {
            backup.discardIncomplete();
        } catch (RuntimeException e) {
            LOG.warn("schema migration: cannot remove an interrupted backup: {}", describe(e));
        }
        return lifecycle.list().stream()
                .filter(id -> !SYSTEM_DATASET.equals(id))
                .sorted(Comparator.comparing(DatasetId::value))
                .map(id -> migrate(lifecycle, id))
                .toList();
    }

    /**
     * Migrates one dataset; never throws for a failed migration, the report says so.
     *
     * @param lifecycle the unguarded lifecycle of the storage root
     * @param id        the project dataset
     * @return the report
     */
    public SchemaMigrationReport migrate(DatasetLifecycle lifecycle, DatasetId id) {
        Objects.requireNonNull(lifecycle, "lifecycle");
        Objects.requireNonNull(id, "id");
        if (SYSTEM_DATASET.equals(id)) {
            return SchemaMigrationReport.of(id.value(), SchemaMigrationReport.Outcome.NOT_NEEDED, null);
        }
        SchemaMigrationReport report = backedUpMigration(lifecycle, id);
        log(report);
        return report;
    }

    private SchemaMigrationReport backedUpMigration(DatasetLifecycle lifecycle, DatasetId id) {
        return switch (plan(lifecycle, id)) {
            case Plan.Done done -> done.report();
            case Plan.Stamp stamp -> stamp(lifecycle, id, stamp.ids());
            case Plan.Run run -> run(lifecycle, id, run.due());
        };
    }

    /** What a dataset needs, decided from its recorded steps and whether it holds data; changes nothing. */
    private Plan plan(DatasetLifecycle lifecycle, DatasetId id) {
        try (DatasetHandle handle = lifecycle.acquire(id)) {
            SparqlQuery query = handle.sparqlQuery();
            Set<String> applied = appliedSteps(query);
            Set<String> unknown = steps.unknown(applied);
            if (!unknown.isEmpty()) {
                return new Plan.Done(SchemaMigrationReport.of(id.value(), SchemaMigrationReport.Outcome.UNKNOWN_STEPS,
                        "the dataset records steps this daemon does not know: " + String.join(", ", unknown)));
            }
            List<String> missing = steps.missingAll(applied);
            if (missing.isEmpty()) {
                return new Plan.Done(SchemaMigrationReport.of(id.value(), SchemaMigrationReport.Outcome.NOT_NEEDED,
                        null));
            }
            boolean holdsData = holdsData(query);
            Set<String> retiredMissing = steps.missingRetired(applied);
            if (holdsData && !retiredMissing.isEmpty()) {
                return new Plan.Done(SchemaMigrationReport.of(id.value(),
                        SchemaMigrationReport.Outcome.NEEDS_EARLIER_VERSION,
                        "the dataset lacks steps this daemon no longer carries: " + String.join(", ", retiredMissing)
                                + ". " + EARLIER_VERSION_WAY_OUT));
            }
            return holdsData ? new Plan.Run(steps.due(applied)) : new Plan.Stamp(missing);
        } catch (RuntimeException e) {
            return new Plan.Done(SchemaMigrationReport.of(id.value(), SchemaMigrationReport.Outcome.FAILED,
                    describe(e)));
        }
    }

    /** Records the steps on a dataset without data, without running them and without a backup. */
    private SchemaMigrationReport stamp(DatasetLifecycle lifecycle, DatasetId id, List<String> ids) {
        try (DatasetHandle handle = lifecycle.acquire(id)) {
            handle.transactor().inTransaction(tx -> {
                stamp(tx, ids, clock.instant());
                return null;
            });
        } catch (RuntimeException e) {
            return SchemaMigrationReport.of(id.value(), SchemaMigrationReport.Outcome.FAILED, describe(e));
        }
        return new SchemaMigrationReport(id.value(), SchemaMigrationReport.Outcome.STAMPED, ids, List.of(),
                List.of(), List.of(), null);
    }

    /** Backs a dataset with data up, then runs its due steps in one transaction. */
    private SchemaMigrationReport run(DatasetLifecycle lifecycle, DatasetId id, List<SchemaMigrationStep> due) {
        Optional<String> defaultLanguage;
        try {
            defaultLanguage = defaultLanguage(lifecycle, id);
        } catch (RuntimeException e) {
            return SchemaMigrationReport.of(id.value(), SchemaMigrationReport.Outcome.FAILED,
                    "not migrated, the project's default language could not be read: " + describe(e));
        }
        try {
            MigrationBackup.Copy copy = backup.backUp(lifecycle, id, ids(due));
            LOG.info("schema migration: dataset '{}': backed up to {} ({} bytes)", id.value(), copy.directory(),
                    copy.bytes());
        } catch (RuntimeException e) {
            return SchemaMigrationReport.of(id.value(), SchemaMigrationReport.Outcome.FAILED,
                    "not migrated, the backup before the migration failed: " + describe(e));
        }
        try (DatasetHandle handle = lifecycle.acquire(id)) {
            return handle.transactor().inTransaction(tx -> migrate(tx, id.value(), due, defaultLanguage));
        } catch (RuntimeException e) {
            return SchemaMigrationReport.of(id.value(), SchemaMigrationReport.Outcome.FAILED, describe(e));
        }
    }

    private SchemaMigrationReport migrate(DatasetTx tx, String dataset, List<SchemaMigrationStep> due,
            Optional<String> defaultLanguage) {
        IRI contentGraph = RDF_FACTORY.createIRI(ContentGraph.GRAPH_IRI);
        Graph stored = Slices.copyOf(tx.snapshot(contentGraph));
        Graph working = Slices.copyOf(stored);
        List<String> notes = new ArrayList<>();
        for (SchemaMigrationStep step : due) {
            step.apply(new StepWork(working, new ContentGraphWriteGuardTx(tx), defaultLanguage,
                    line -> notes.add(step.id() + ": " + line)));
        }

        Map<String, Set<String>> before = keysByResource(stored);
        Map<String, Set<String>> after = keysByResource(working);
        Set<String> removed = new TreeSet<>(before.keySet());
        removed.removeAll(after.keySet());
        if (!removed.isEmpty()) {
            throw new IllegalStateException("a migration step removed the resources " + String.join(", ", removed)
                    + "; a step may change a resource but not remove it");
        }
        List<String> changed = after.keySet().stream()
                .filter(resource -> !after.get(resource).equals(before.get(resource)))
                .sorted()
                .toList();

        List<String> ids = ids(due);
        List<String> violations = changed.isEmpty() ? List.of() : violations(working, new HashSet<>(changed));
        String comment = MIGRATION_COMMENT_PREFIX + String.join(", ", ids);
        for (String resource : changed) {
            funnel.migratePublished(tx, resource, sliceOf(working, resource), comment);
        }
        stamp(tx, ids, clock.instant());
        return new SchemaMigrationReport(dataset, SchemaMigrationReport.Outcome.MIGRATED, ids, changed, violations,
                notes, null);
    }

    /**
     * The violations of the end state that belong to a changed resource. A violation is attributed
     * to the resource whose slice holds its focus node: an IRI by its own resource, a blank node by
     * the resource whose slice reaches it - the same closure the slice is published with. A focus
     * node no resource reaches belongs to no slice, is not published and is not listed.
     */
    private List<String> violations(ReadableGraph working, Set<String> changed) {
        return gate.focusedViolations(working, RDF_FACTORY.createGraph()).stream()
                .flatMap(violation -> owner(working, violation.focusNode())
                        .filter(changed::contains)
                        .map(resource -> describe(working, resource) + ": " + violation.description())
                        .stream())
                .sorted()
                .toList();
    }

    /** The resource whose slice holds {@code focus}, if any. */
    private static Optional<String> owner(ReadableGraph working, RDFTerm focus) {
        Set<RDFTerm> seen = new HashSet<>();
        RDFTerm node = focus;
        while (node instanceof BlankNode blank && seen.add(blank)) {
            node = working.stream(null, null, blank)
                    .map(Triple::getSubject)
                    .sorted(Comparator.comparing(RDFTerm::ntriplesString))
                    .findFirst()
                    .orElse(null);
        }
        return node instanceof IRI iri ? Optional.of(resourceOf(iri.getIRIString())) : Optional.empty();
    }

    private static String describe(ReadableGraph working, String resource) {
        return working.stream(RDF_FACTORY.createIRI(resource), VocabDct.IDENTIFIER, null)
                .map(Triple::getObject)
                .filter(Literal.class::isInstance)
                .map(code -> ((Literal) code).getLexicalForm() + " <" + resource + ">")
                .findFirst()
                .orElse("<" + resource + ">");
    }

    /**
     * The ids recorded in a dataset's {@link #SCHEMA_GRAPH}.
     *
     * @param query the dataset's query port
     * @return the recorded ids
     */
    public static Set<String> appliedSteps(SparqlQuery query) {
        return query.select("SELECT ?id WHERE { GRAPH <" + SCHEMA_GRAPH + "> { ?step <"
                        + VocabDct.IDENTIFIER.getIRIString() + "> ?id } }")
                .map(row -> ((Literal) row.getValue("id").orElseThrow()).getLexicalForm())
                .collect(Collectors.toCollection(TreeSet::new));
    }

    /**
     * Whether a dataset holds data: a triple in any graph that is neither one of the
     * {@link InfrastructureGraphs} nor the schema state.
     *
     * @param query the dataset's query port
     * @return {@code false} for a dataset only ever set up, never written
     */
    public static boolean holdsData(SparqlQuery query) {
        String excluded = InfrastructureGraphs.IRIS.stream().map(graph -> "<" + graph + ">")
                .collect(Collectors.joining(", "));
        return query.ask("ASK { GRAPH ?g { ?s ?p ?o } FILTER(?g NOT IN (" + excluded + ")) }");
    }

    /**
     * Records steps as run on a dataset, inside the caller's transaction.
     *
     * @param tx  the dataset's open write transaction
     * @param ids the step ids
     * @param at  the time recorded with them
     */
    public static void stamp(DatasetTx tx, Collection<String> ids, Instant at) {
        Graph state = RDF_FACTORY.createGraph();
        Literal time = RDF_FACTORY.createLiteral(at.truncatedTo(ChronoUnit.SECONDS).toString(), VocabXsd.DATETIME);
        for (String id : ids) {
            IRI step = RDF_FACTORY.createIRI(STEP_IRI_PREFIX + id);
            state.add(step, VocabDct.IDENTIFIER, RDF_FACTORY.createLiteral(id));
            state.add(step, VocabDct.CREATED, time);
        }
        tx.add(RDF_FACTORY.createIRI(SCHEMA_GRAPH), state);
    }

    private static Map<String, Set<String>> keysByResource(ReadableGraph graph) {
        Map<String, Set<String>> keys = new TreeMap<>();
        graph.stream().filter(triple -> triple.getSubject() instanceof IRI).forEach(triple -> {
            String resource = resourceOf(((IRI) triple.getSubject()).getIRIString());
            Set<String> slice = keys.computeIfAbsent(resource, key -> new HashSet<>());
            slice.add(key(triple));
            closure(graph, triple.getObject()).forEach(reached -> slice.add(key(reached)));
        });
        return keys;
    }

    private static Graph sliceOf(ReadableGraph graph, String resource) {
        Graph slice = RDF_FACTORY.createGraph();
        graph.stream()
                .filter(triple -> triple.getSubject() instanceof IRI subject
                        && resourceOf(subject.getIRIString()).equals(resource))
                .forEach(triple -> {
                    slice.add(triple);
                    Slices.addBlankNodeClosure(slice, graph, triple.getObject());
                });
        return slice;
    }

    private static Stream<Triple> closure(ReadableGraph graph, RDFTerm node) {
        if (!(node instanceof BlankNode)) {
            return Stream.empty();
        }
        Graph reached = RDF_FACTORY.createGraph();
        Slices.addBlankNodeClosure(reached, graph, node);
        return reached.stream();
    }

    private static String resourceOf(String iri) {
        int hash = iri.indexOf('#');
        return hash < 0 ? iri : iri.substring(0, hash);
    }

    private static String key(Triple triple) {
        return triple.getSubject().ntriplesString() + " " + triple.getPredicate().ntriplesString() + " "
                + triple.getObject().ntriplesString();
    }

    private static List<String> ids(List<SchemaMigrationStep> due) {
        return due.stream().map(SchemaMigrationStep::id).toList();
    }

    private static String describe(RuntimeException e) {
        return e.getClass().getSimpleName() + ": " + e.getMessage();
    }

    private static void log(SchemaMigrationReport report) {
        switch (report.outcome()) {
            case NOT_NEEDED -> {
                return;
            }
            case STAMPED -> LOG.info("schema migration: dataset '{}': holds no data, recorded steps {}",
                    report.dataset(), report.steps());
            case MIGRATED -> LOG.info("schema migration: dataset '{}': ran steps {}, {} resources changed, {} gate"
                    + " violations carried over", report.dataset(), report.steps(), report.changedResources().size(),
                    report.violations().size());
            case UNKNOWN_STEPS, NEEDS_EARLIER_VERSION, FAILED -> LOG.error("schema migration: dataset '{}': {}: {}", report.dataset(),
                    report.outcome(), report.failure());
            default -> throw new IllegalStateException("unhandled outcome " + report.outcome());
        }
        report.violations().forEach(line -> LOG.warn("schema migration: dataset '{}': carried over past the gate: {}",
                report.dataset(), line));
        report.notes().forEach(line -> LOG.info("schema migration: dataset '{}': {}", report.dataset(), line));
    }

    /**
     * The project's default language as the project registry records it. The registry in the system
     * dataset is the only place it is kept: the self-description in the project's own dataset names the
     * project but never carries its languages. The project is found by the subject of that
     * self-description; a dataset without one, or a storage root without a system dataset, has none.
     */
    private static Optional<String> defaultLanguage(DatasetLifecycle lifecycle, DatasetId id) {
        List<String> projects;
        try (DatasetHandle handle = lifecycle.acquire(id)) {
            projects = handle.sparqlQuery()
                    .select("SELECT ?project WHERE { GRAPH <" + ArkprjVocabulary.IDENTITY_GRAPH + "> { ?project a <"
                            + ArkprjVocabulary.PROJECT_TYPE + "> } }")
                    .map(row -> row.getValue("project").orElseThrow())
                    .filter(IRI.class::isInstance)
                    .map(project -> ((IRI) project).getIRIString())
                    .toList();
        }
        if (projects.isEmpty() || !lifecycle.list().contains(SYSTEM_DATASET)) {
            return Optional.empty();
        }
        String values = projects.stream().map(SparqlTerms::iriRef).collect(Collectors.joining(" "));
        try (DatasetHandle registry = lifecycle.acquire(SYSTEM_DATASET)) {
            return registry.sparqlQuery()
                    .select("SELECT ?language WHERE { VALUES ?project { " + values + " } GRAPH <"
                            + ArkprjVocabulary.REGISTRY_GRAPH + "> { ?project <" + ArkprjVocabulary.DEFAULT_LANGUAGE
                            + "> ?language } }")
                    .map(row -> row.getValue("language").orElseThrow())
                    .filter(Literal.class::isInstance)
                    .map(language -> ((Literal) language).getLexicalForm())
                    .sorted()
                    .findFirst();
        }
    }

    /** What {@link #plan} decided for one dataset. */
    private sealed interface Plan {

        /** Nothing to run: the report says why. */
        record Done(SchemaMigrationReport report) implements Plan {
        }

        /** A dataset without data: record the steps without running them. */
        record Stamp(List<String> ids) implements Plan {
        }

        /** A dataset with data: back it up and run the due steps. */
        record Run(List<SchemaMigrationStep> due) implements Plan {
        }
    }

    /** The work of a step; its transaction refuses writes to the content graph. */
    private record StepWork(Graph content, DatasetTx tx, Optional<String> defaultLanguage,
            java.util.function.Consumer<String> notes) implements SchemaMigrationStep.Work {

        @Override
        public void note(String line) {
            notes.accept(Objects.requireNonNull(line, "line"));
        }
    }

}
