// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package io.kogn.resourceengine.persistence;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import io.kogn.resourceengine.kernel.DisplayLocale;
import io.kogn.resourceengine.kernel.DatasetKey;
import io.kogn.rdf.dataset.hosting.DatasetHandle;
import io.kogn.rdf.dataset.hosting.DatasetId;
import io.kogn.rdf.dataset.hosting.DatasetLifecycle;
import io.kogn.rdf.dataset.hosting.DatasetStoreConfig;
import io.kogn.rdf.rdf4j.dataset.hosting.DatasetLifecycleRdf4j;
import io.kogn.rdf.shacl.ShaclMessage;
import io.kogn.rdf.shacl.ShaclReport;
import io.kogn.rdf.shacl.ShaclResult;
import io.kogn.rdf.shacl.ShaclValidation;
import io.kogn.rdf.shacl.Severity;
import io.kogn.rdf.shacl.ValidationOptions;
import io.kogn.rdf.terms.BlankNode;
import io.kogn.rdf.terms.Graph;
import io.kogn.rdf.terms.IRI;
import io.kogn.rdf.terms.RDF;
import io.kogn.rdf.terms.SimpleRdf;
import io.kogn.rdf.terms.Triple;
import io.kogn.rdf.terms.vocab.VocabDct;
import io.kogn.rdf.terms.vocab.VocabRdf;

/**
 * The schema migration against a real store, with the fixture steps of the test classpath
 * ({@code META-INF/resource-engine/migration.index}): a table that renames a class and a property of a
 * fixture namespace, and a Java step that sets a default status. The gate is a fake that rejects a
 * {@code fixture:Thing} without a {@code fixture:title}.
 */
class SchemaMigrationRealStoreTest {

    private static final String OLD = "https://example.org/fixture-old#";
    private static final String NS = FixtureDefaultStatusStep.NS;
    private static final String RENAME = "0001-fixture-rename";
    private static final String STATUS = FixtureDefaultStatusStep.ID;
    private static final String RETIRED = "0000-fixture-retired";
    private static final DatasetId DATASET = new DatasetId("project-a");
    private static final DatasetId OTHER = new DatasetId("project-b");
    private static final DatasetId REGISTRY_DATASET = new DatasetId(DatasetKey.RESERVED_REGISTRY_DATASET);
    private static final String A = "https://w3id.org/arknet/id/a";
    private static final String B = "https://w3id.org/arknet/id/b";
    private static final String C = "https://w3id.org/arknet/id/c";
    private static final String LANGUAGE = "0003-fixture-language";
    private static final String FOREIGN_GRAPH = "https://example.org/graph/foreign";
    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-11-29T10:00:00Z"), ZoneOffset.UTC);

    private final RDF rdf = new SimpleRdf();
    private final List<String> backups = new ArrayList<>();
    private boolean recordRetired = true;

    @TempDir
    Path storageRoot;

    private DatasetLifecycle lifecycle;
    private VersionedWriteFunnel funnel;
    private ShaclWriteGate gate;

    @BeforeEach
    void setUp() {
        lifecycle = new DatasetLifecycleRdf4j(DatasetStoreConfig.persistentDefault(), storageRoot);
        gate = new ShaclWriteGate(thingNeedsTitle(), rdf.createGraph(), rdf.createGraph(),
                ValidationOptions.defaults(), new DisplayLocale(Locale.ENGLISH, Locale.ENGLISH));
        funnel = new VersionedWriteFunnel(lifecycle, gate, ExampleIris.STORE,
                VersionedWriteFunnel.DEFAULT_WRITE_CONFLICT, CLOCK);
    }

    @AfterEach
    void tearDown() {
        lifecycle.shutDownAll();
    }

    @Test
    void theStepsRunOnceInOrderPublishOnlyChangedResourcesAndASecondRunDoesNothing() {
        // given - a resource in the old vocabulary and one the steps leave alone
        seed(DATASET, A, OLD + "Thing", OLD + "title", "FIX-1", "draft");
        seed(DATASET, B, NS + "Other", NS + "title", "FIX-2", null);

        // when
        SchemaMigrationReport report = migration(fromClasspath()).migrate(lifecycle, DATASET);

        // then - renamed, defaulted, published once more with the step ids, recorded
        assertEquals(SchemaMigrationReport.Outcome.MIGRATED, report.outcome(), report.failure());
        assertEquals(List.of(RENAME, STATUS), report.steps());
        assertEquals(List.of(A), report.changedResources());
        assertEquals(List.of(), report.violations());
        assertEquals(List.of(STATUS + ": set the default status on 0 things"), report.notes());
        Set<String> content = content(DATASET);
        assertTrue(content.contains(A + " " + VocabRdf.TYPE.getIRIString() + " " + NS + "Thing"), content::toString);
        assertTrue(content.contains(A + " " + NS + "title t-FIX-1"), content::toString);
        assertFalse(content.stream().anyMatch(line -> line.contains(OLD)), content::toString);
        List<VersionEntry> history = history(A);
        assertEquals(2, history.size());
        assertEquals("schema migration: " + RENAME + ", " + STATUS, history.get(1).comment());
        assertEquals(1, history(B).size(), "an unchanged resource gets no history entry");
        assertEquals(Set.of(RETIRED, RENAME, STATUS), applied(DATASET));
        assertEquals(List.of(DATASET.value() + " " + RENAME + "," + STATUS), backups);

        // when - a second start
        SchemaMigrationReport second = migration(fromClasspath()).migrate(lifecycle, DATASET);

        // then - nothing happens
        assertEquals(SchemaMigrationReport.Outcome.NOT_NEEDED, second.outcome());
        assertEquals(2, history(A).size());
        assertEquals(1, backups.size(), "a dataset with no step due is not backed up");
    }

    @Test
    void aJavaStepAddsWhatIsMissingAndAResourceViolatingTheGateIsCarriedOverAndListed() {
        seed(DATASET, A, OLD + "Thing", null, "FIX-1", null);
        seed(DATASET, C, NS + "Thing", null, "FIX-3", "final");

        SchemaMigrationReport report = migration(fromClasspath()).migrate(lifecycle, DATASET);

        assertEquals(SchemaMigrationReport.Outcome.MIGRATED, report.outcome(), report.failure());
        assertEquals(List.of(A), report.changedResources(), "C already has a status and a current type");
        assertEquals(1, report.violations().size(), report.violations()::toString);
        assertTrue(report.violations().get(0).startsWith("FIX-1 <" + A + ">: focusNode=" + A),
                report.violations()::toString);
        assertTrue(content(DATASET).contains(A + " " + NS + "status draft"));
        assertEquals(2, history(A).size(), "carried over past the gate, still published");
    }

    @Test
    void everyDatasetIsMigratedAndTheRegistryDatasetIsLeftAlone() {
        seed(DATASET, A, OLD + "Thing", OLD + "title", "FIX-1", "draft");
        seed(OTHER, B, OLD + "Thing", OLD + "title", "FIX-2", "draft");
        insert(REGISTRY_DATASET, ExampleIris.STORE.contentGraph(), "<urn:registry> <" + OLD + "title> \"x\"");

        List<SchemaMigrationReport> reports = migration(fromClasspath()).migrateAll(lifecycle);

        assertEquals(List.of(DATASET.value(), OTHER.value()).stream().sorted().toList(),
                reports.stream().map(SchemaMigrationReport::dataset).toList());
        assertTrue(reports.stream().allMatch(r -> r.outcome() == SchemaMigrationReport.Outcome.MIGRATED));
        assertEquals(Set.of(), applied(REGISTRY_DATASET), "the registry dataset gets no schema state");
        assertTrue(content(REGISTRY_DATASET).contains("urn:registry " + OLD + "title x"));
    }

    @Test
    void aFailingStepRollsTheWholeDatasetBack() {
        seed(DATASET, A, OLD + "Thing", OLD + "title", "FIX-1", "draft");
        Set<String> before = content(DATASET);
        SchemaMigrationStep failing = step("0003-fixture-failing", work -> {
            throw new IllegalStateException("broken step");
        });

        SchemaMigrationReport report = migration(SchemaMigrationSteps.of(
                List.of(new MappingTableStep(RENAME, java.util.Map.of(OLD + "title", NS + "title")), failing),
                List.of(RETIRED))).migrate(lifecycle, DATASET);

        assertEquals(SchemaMigrationReport.Outcome.FAILED, report.outcome());
        assertTrue(report.failure().contains("broken step"), report.failure());
        assertEquals(before, content(DATASET));
        assertEquals(Set.of(RETIRED), applied(DATASET));
        assertEquals(1, history(A).size());
    }

    @Test
    void aDatasetWideStepWritingThroughTheTransactionIsRolledBackWithALaterFailingStep() {
        // given - a resource and a graph outside the content graph that a dataset-wide step clears
        String earlierLayout = "https://example.org/fixture-earlier-layout";
        String elsewhere = "https://example.org/fixture-elsewhere";
        seed(DATASET, A, OLD + "Thing", OLD + "title", "FIX-1", "draft");
        insert(DATASET, earlierLayout, "<urn:fixture:old> <urn:fixture:p> \"kept\"");
        Set<String> before = content(DATASET);
        SchemaMigrationStep reshaping = step("0003-fixture-reshape", work -> {
            work.tx().clear(rdf.createIRI(earlierLayout));
            Graph moved = rdf.createGraph();
            moved.add(rdf.createIRI("urn:fixture:new"), rdf.createIRI("urn:fixture:p"), rdf.createLiteral("moved"));
            work.tx().add(rdf.createIRI(elsewhere), moved);
            work.content().add(rdf.createIRI(A), rdf.createIRI(NS + "title"), rdf.createLiteral("reshaped"));
        });
        SchemaMigrationStep failing = step("0004-fixture-failing", work -> {
            throw new IllegalStateException("broken step");
        });

        // when
        SchemaMigrationReport report = migration(SchemaMigrationSteps.of(List.of(reshaping, failing),
                List.of(RETIRED))).migrate(lifecycle, DATASET);

        // then - the writes through the transaction are gone with the rest, the state is unchanged
        assertEquals(SchemaMigrationReport.Outcome.FAILED, report.outcome());
        assertTrue(report.failure().contains("broken step"), report.failure());
        assertEquals(Set.of("urn:fixture:old urn:fixture:p kept"), triples(DATASET, earlierLayout));
        assertEquals(Set.of(), triples(DATASET, elsewhere));
        assertEquals(before, content(DATASET));
        assertEquals(Set.of(RETIRED), applied(DATASET));
        assertEquals(1, history(A).size());
    }

    @Test
    void aStepWritingTheContentGraphThroughTheTransactionIsRefusedAndOtherGraphsStillWork() {
        // given - a step that writes another graph, then tries the content graph through the transaction
        String elsewhere = "https://example.org/fixture-elsewhere";
        seed(DATASET, A, OLD + "Thing", OLD + "title", "FIX-1", "draft");
        Set<String> before = content(DATASET);
        Graph sneaked = rdf.createGraph();
        sneaked.add(rdf.createIRI(A), rdf.createIRI(NS + "title"), rdf.createLiteral("sneaked"));
        IRI contentGraph = rdf.createIRI(ExampleIris.STORE.contentGraph());
        List<String> refused = new java.util.ArrayList<>();
        SchemaMigrationStep writing = step("0003-fixture-content-write", work -> {
            Graph moved = rdf.createGraph();
            moved.add(rdf.createIRI("urn:fixture:new"), rdf.createIRI("urn:fixture:p"), rdf.createLiteral("moved"));
            work.tx().add(rdf.createIRI(elsewhere), moved);
            for (Runnable write : List.<Runnable>of(() -> work.tx().add(contentGraph, sneaked),
                    () -> work.tx().remove(contentGraph, sneaked), () -> work.tx().clear(contentGraph),
                    () -> work.tx().update("CLEAR GRAPH <" + ExampleIris.STORE.contentGraph() + ">"))) {
                try {
                    write.run();
                } catch (IllegalStateException e) {
                    refused.add(e.getMessage());
                }
            }
        });

        // when
        SchemaMigrationReport report = migration(SchemaMigrationSteps.of(List.of(writing), List.of(RETIRED)))
                .migrate(lifecycle, DATASET);

        // then - every content-graph write was refused, the write to the other graph landed
        assertEquals(SchemaMigrationReport.Outcome.MIGRATED, report.outcome(), String.valueOf(report.failure()));
        assertEquals(4, refused.size(), refused::toString);
        assertTrue(refused.get(0).contains(ExampleIris.STORE.contentGraph()), refused.get(0));
        assertEquals(before, content(DATASET));
        assertEquals(Set.of("urn:fixture:new urn:fixture:p moved"), triples(DATASET, elsewhere));
    }

    @Test
    void aViolationOnABlankNodeIsListedUnderTheResourceItBelongsToAndOnlyIfThatResourceChanged() {
        // given - A changes (old type), C does not; both hold an untitled blank-node Thing
        seedWithUntitledPart(DATASET, A, OLD + "Thing", "FIX-1");
        seedWithUntitledPart(DATASET, C, NS + "Thing", "FIX-3");

        // when
        SchemaMigrationReport report = migration(fromClasspath()).migrate(lifecycle, DATASET);

        // then - the one violation of A is listed under A, the one of the unchanged C is not listed
        assertEquals(SchemaMigrationReport.Outcome.MIGRATED, report.outcome(), report.failure());
        assertEquals(List.of(A), report.changedResources());
        assertEquals(1, report.violations().size(), report.violations()::toString);
        assertTrue(report.violations().get(0).startsWith("FIX-1 <" + A + ">: "), report.violations()::toString);
    }

    @Test
    void aStepThatRemovesAResourceFailsTheDataset() {
        seed(DATASET, A, NS + "Thing", NS + "title", "FIX-1", "draft");
        SchemaMigrationStep removing = step("0003-fixture-removing", work -> work.content().clear());

        SchemaMigrationReport report = migration(SchemaMigrationSteps.of(List.of(removing), List.of(RETIRED)))
                .migrate(lifecycle, DATASET);

        assertEquals(SchemaMigrationReport.Outcome.FAILED, report.outcome());
        assertTrue(report.failure().contains(A), report.failure());
        assertEquals(Set.of(RETIRED), applied(DATASET));
    }

    @Test
    void aFailedBackupLeavesTheDatasetUnmigrated() {
        seed(DATASET, A, OLD + "Thing", OLD + "title", "FIX-1", "draft");
        MigrationBackup failing = new MigrationBackup() {
            @Override
            public Copy backUp(DatasetLifecycle ignored, DatasetId id, List<String> dueSteps) {
                throw new MigrationBackupException("disk full", null);
            }

            @Override
            public void discardIncomplete() {
            }
        };

        SchemaMigrationReport report = new SchemaMigration(ExampleIris.STORE, fromClasspath(), funnel, gate, failing,
                (ignored, id) -> Optional.empty(), Set.of(), CLOCK).migrate(lifecycle, DATASET);

        assertEquals(SchemaMigrationReport.Outcome.FAILED, report.outcome());
        assertTrue(report.failure().contains("backup"), report.failure());
        assertEquals(Set.of(RETIRED), applied(DATASET));
        assertTrue(content(DATASET).contains(A + " " + OLD + "title t-FIX-1"));
    }

    @Test
    void aDatasetWithoutDataGetsEveryStepRecordedWithoutABackup() {
        insert(DATASET, FOREIGN_GRAPH, "<urn:dataset> <urn:name> \"Shop\"");

        SchemaMigrationReport report = migration(fromClasspath()).migrate(lifecycle, DATASET);

        assertEquals(SchemaMigrationReport.Outcome.STAMPED, report.outcome());
        assertEquals(Set.of(RETIRED, RENAME, STATUS), applied(DATASET));
        assertEquals(List.of(), backups);
    }

    /** The default is data: a graph nobody declared as infrastructure is migrated, never stamped over. */
    @Test
    void aGraphNotNamedAsInfrastructureCountsAsData() {
        insert(DATASET, "https://example.org/graph/forgotten", "<urn:dataset> <urn:name> \"Shop\"");

        SchemaMigrationReport report = migration(fromClasspath()).migrate(lifecycle, DATASET);

        assertEquals(SchemaMigrationReport.Outcome.NEEDS_EARLIER_VERSION, report.outcome());
        assertEquals(Set.of(), applied(DATASET));
    }

    @Test
    void aDatasetRecordingAStepThisDaemonDoesNotKnowIsLeftAlone() {
        seed(DATASET, A, OLD + "Thing", OLD + "title", "FIX-1", "draft");
        stamp(DATASET, "9999-from-a-later-version");

        SchemaMigrationReport report = migration(fromClasspath()).migrate(lifecycle, DATASET);

        assertEquals(SchemaMigrationReport.Outcome.UNKNOWN_STEPS, report.outcome());
        assertTrue(report.failure().contains("9999-from-a-later-version"), report.failure());
        assertEquals(Set.of(RETIRED, "9999-from-a-later-version"), applied(DATASET));
        assertEquals(List.of(), backups);
    }

    @Test
    void aRecordedRetiredStepIsNeitherRefusedNorRunAgain() {
        seed(DATASET, A, OLD + "Thing", OLD + "title", "FIX-1", "draft");

        SchemaMigrationReport report = migration(fromClasspath()).migrate(lifecycle, DATASET);

        assertEquals(SchemaMigrationReport.Outcome.MIGRATED, report.outcome(), report.failure());
        assertEquals(List.of(RENAME, STATUS), report.steps(), "the retired step does not run");
        assertEquals(Set.of(RETIRED, RENAME, STATUS), applied(DATASET));
    }

    @Test
    void aDatasetWithDataLackingARetiredStepNeedsAnEarlierVersion() {
        recordRetired = false;
        seed(DATASET, A, OLD + "Thing", OLD + "title", "FIX-1", "draft");
        Set<String> before = content(DATASET);

        SchemaMigrationReport report = migration(fromClasspath()).migrate(lifecycle, DATASET);

        assertEquals(SchemaMigrationReport.Outcome.NEEDS_EARLIER_VERSION, report.outcome());
        assertTrue(report.failure().contains(RETIRED), report.failure());
        assertTrue(report.failure().contains("earlier arknet version"), "names the way out: " + report.failure());
        assertEquals(before, content(DATASET));
        assertEquals(Set.of(), applied(DATASET), "never stamped half-migrated");
    }

    @Test
    void aStepSeesTheDefaultLanguageTheLookupTellsForItsDataset() {
        seed(DATASET, A, NS + "Thing", NS + "title", "FIX-1", "draft");

        List<String> seen = migrateReadingTheDefaultLanguage((ignored, id) -> Optional.of("de-" + id.value()));

        assertEquals(List.of("de-" + DATASET.value()), seen);
    }

    @Test
    void aMissingDefaultLanguageReachesTheStepAsNoneAndTheMigrationRuns() {
        seed(DATASET, A, NS + "Thing", NS + "title", "FIX-1", "draft");

        List<String> seen = migrateReadingTheDefaultLanguage((ignored, id) -> Optional.empty());

        assertEquals(List.of("none"), seen);
        assertEquals(Set.of(RETIRED, LANGUAGE), applied(DATASET));
    }

    @Test
    void aFailingDefaultLanguageLookupLeavesTheDatasetUnmigratedAndWithoutABackup() {
        seed(DATASET, A, NS + "Thing", NS + "title", "FIX-1", "draft");

        List<String> seen = migrateReadingTheDefaultLanguage((ignored, id) -> {
            throw new IllegalStateException("registry unreadable");
        });

        assertEquals(List.of(), seen);
        assertEquals(List.of(), backups);
        assertEquals(Set.of(RETIRED), applied(DATASET));
    }

    // --- helpers ---------------------------------------------------------------

    private SchemaMigration migration(SchemaMigrationSteps steps) {
        return new SchemaMigration(ExampleIris.STORE, steps, funnel, gate, recordingBackup(),
                (ignored, id) -> Optional.empty(),
                Set.of(FOREIGN_GRAPH), CLOCK);
    }

    private static SchemaMigrationSteps fromClasspath() {
        return SchemaMigrationSteps.fromClasspath(SchemaMigrationRealStoreTest.class.getClassLoader());
    }

    private MigrationBackup recordingBackup() {
        return new MigrationBackup() {
            @Override
            public Copy backUp(DatasetLifecycle ignored, DatasetId id, List<String> dueSteps) {
                backups.add(id.value() + " " + String.join(",", dueSteps));
                return new Copy(Path.of("backup"), 0);
            }

            @Override
            public void discardIncomplete() {
            }
        };
    }

    private static SchemaMigrationStep step(String id, java.util.function.Consumer<SchemaMigrationStep.Work> body) {
        return new SchemaMigrationStep() {
            @Override
            public String id() {
                return id;
            }

            @Override
            public void apply(Work work) {
                body.accept(work);
            }
        };
    }

    /**
     * Publishes one resource past the fake gate's judgement, as an earlier version left it - one that
     * ran the retired fixture step, unless {@link #recordRetired} was cleared.
     */
    private void seed(DatasetId dataset, String subject, String type, String titleProperty, String code,
            String status) {
        Graph slice = rdf.createGraph();
        IRI resource = rdf.createIRI(subject);
        slice.add(resource, VocabRdf.TYPE, rdf.createIRI(type));
        slice.add(resource, VocabDct.IDENTIFIER, rdf.createLiteral(code));
        if (titleProperty != null) {
            slice.add(resource, rdf.createIRI(titleProperty), rdf.createLiteral("t-" + code));
        }
        if (status != null) {
            slice.add(resource, rdf.createIRI(NS + "status"), rdf.createLiteral(status));
        }
        publish(dataset, subject, slice);
    }

    /**
     * Seeds a resource that holds, through {@code fixture:part}, a blank-node {@code fixture:Thing}
     * without a title - a violation whose focus node is a blank node of the resource's slice.
     */
    private void seedWithUntitledPart(DatasetId dataset, String subject, String type, String code) {
        Graph slice = rdf.createGraph();
        IRI resource = rdf.createIRI(subject);
        BlankNode part = rdf.createBlankNode();
        slice.add(resource, VocabRdf.TYPE, rdf.createIRI(type));
        slice.add(resource, VocabDct.IDENTIFIER, rdf.createLiteral(code));
        slice.add(resource, rdf.createIRI(NS + "title"), rdf.createLiteral("t-" + code));
        slice.add(resource, rdf.createIRI(NS + "status"), rdf.createLiteral("final"));
        slice.add(resource, rdf.createIRI(NS + "part"), part);
        slice.add(part, VocabRdf.TYPE, rdf.createIRI(NS + "Thing"));
        slice.add(part, rdf.createIRI(NS + "status"), rdf.createLiteral("final"));
        publish(dataset, subject, slice);
    }

    /** Publishes a slice past the fake gate, as an earlier version left it. */
    private void publish(DatasetId dataset, String subject, Graph slice) {
        try (DatasetHandle handle = lifecycle.acquire(dataset)) {
            handle.transactor().inTransaction(tx -> {
                funnel.migratePublished(tx, subject, slice, "seeded");
                return null;
            });
        }
        if (recordRetired) {
            stamp(dataset, RETIRED);
        }
    }

    private void stamp(DatasetId dataset, String id) {
        try (DatasetHandle handle = lifecycle.acquire(dataset)) {
            handle.transactor().inTransaction(tx -> {
                SchemaMigration.stamp(ExampleIris.STORE, tx, List.of(id), CLOCK.instant());
                return null;
            });
        }
    }

    private List<String> migrateReadingTheDefaultLanguage(DefaultLanguageLookup lookup) {
        List<String> seen = new ArrayList<>();
        SchemaMigrationStep reading = step(LANGUAGE,
                work -> seen.add(work.defaultLanguage().orElse("none")));
        new SchemaMigration(ExampleIris.STORE, SchemaMigrationSteps.of(List.of(reading), List.of(RETIRED)),
                funnel, gate,
                recordingBackup(), lookup, Set.of(), CLOCK).migrate(lifecycle, DATASET);
        return seen;
    }

    private void insert(DatasetId dataset, String graph, String triples) {
        try (DatasetHandle handle = lifecycle.acquire(dataset)) {
            handle.transactor().inTransaction(tx -> {
                tx.update("INSERT DATA { GRAPH <" + graph + "> { " + triples + " } }");
                return null;
            });
        }
    }

    private List<VersionEntry> history(String subject) {
        StoreReader reader = new StoreReader(lifecycle, ExampleIris.STORE);
        return reader.read(new DatasetKey(DATASET.value()), tx -> reader.history(tx, subject));
    }

    private Set<String> applied(DatasetId dataset) {
        try (DatasetHandle handle = lifecycle.acquire(dataset)) {
            return SchemaMigration.appliedSteps(ExampleIris.STORE, handle.sparqlQuery());
        }
    }

    /** The content graph as "subject predicate object" lines, literals by their lexical form. */
    private Set<String> content(DatasetId dataset) {
        return triples(dataset, ExampleIris.STORE.contentGraph());
    }

    /** One named graph as "subject predicate object" lines, literals by their lexical form. */
    private Set<String> triples(DatasetId dataset, String graph) {
        try (DatasetHandle handle = lifecycle.acquire(dataset)) {
            return handle.sparqlQuery().select("SELECT ?s ?p ?o WHERE { GRAPH <" + graph
                            + "> { ?s ?p ?o } }")
                    .map(row -> lexical(row.getValue("s").orElseThrow()) + " " + lexical(row.getValue("p").orElseThrow())
                            + " " + lexical(row.getValue("o").orElseThrow()))
                    .collect(Collectors.toSet());
        }
    }

    private static String lexical(io.kogn.rdf.terms.RDFTerm term) {
        if (term instanceof IRI iri) {
            return iri.getIRIString();
        }
        if (term instanceof io.kogn.rdf.terms.Literal literal) {
            return literal.getLexicalForm();
        }
        return term.ntriplesString();
    }

    /** A fake SHACL validation: every {@code fixture:Thing} needs a {@code fixture:title}. */
    private ShaclValidation thingNeedsTitle() {
        IRI thing = rdf.createIRI(NS + "Thing");
        IRI title = rdf.createIRI(NS + "title");
        return (data, shapes, options) -> {
            List<ShaclResult> results = data.stream(null, VocabRdf.TYPE, thing)
                    .map(Triple::getSubject)
                    .filter(subject -> data.stream(subject, title, null).findAny().isEmpty())
                    .map(subject -> new ShaclResult(subject, NS + "title", Severity.VIOLATION,
                            rdf.createIRI("http://www.w3.org/ns/shacl#Violation"),
                            List.of(ShaclMessage.untagged("a thing needs a title"))))
                    .toList();
            return new ShaclReport(results.isEmpty(), results);
        };
    }

}
