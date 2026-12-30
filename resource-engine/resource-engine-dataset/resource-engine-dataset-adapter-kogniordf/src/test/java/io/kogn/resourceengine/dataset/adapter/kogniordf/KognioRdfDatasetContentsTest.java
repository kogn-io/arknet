// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package io.kogn.resourceengine.dataset.adapter.kogniordf;

import static io.kogn.resourceengine.dataset.adapter.kogniordf.OnRdf4j.DATASETS;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import io.kogn.rdf.dataset.hosting.DatasetHandle;
import io.kogn.rdf.dataset.hosting.DatasetId;
import io.kogn.rdf.dataset.hosting.DatasetLifecycle;
import io.kogn.rdf.dataset.hosting.DatasetShutdownOutcome;
import io.kogn.rdf.dataset.hosting.DatasetStoreConfig;
import io.kogn.rdf.rdf4j.dataset.hosting.DatasetLifecycleRdf4j;
import io.kogn.rdf.terms.Graph;
import io.kogn.rdf.terms.SimpleRdf;
import io.kogn.rdf.terms.vocab.VocabRdf;
import io.kogn.rdf.versioning.EntryDetails;

import io.kogn.resourceengine.kernel.DatasetKey;
import io.kogn.resourceengine.dataset.domain.DatasetInUseException;
import io.kogn.resourceengine.persistence.VersionedWriteFunnel;
import io.kogn.resourceengine.kernel.DisplayLocale;

/**
 * Integration test for {@link KognioRdfDatasetContents} against a persistent RDF4J-backed store -
 * persistent, because what deletion has to remove is the on-disk dataset, and because the store's
 * dataset listing is a directory listing an in-memory store has nothing to say about.
 */
class KognioRdfDatasetContentsTest {

    private static final DatasetKey DATASET = new DatasetKey("arknet-plugin");
    private static final String REQUIREMENTS_GRAPH = "https://example.org/graph/content";
    private static final String TERMS_GRAPH = "https://example.org/graph/content";
    private static final String ARKREQ = "https://w3id.org/arknet/requirements#";
    private static final String SKOS_CONCEPT = "http://www.w3.org/2004/02/skos/core#Concept";

    @TempDir
    Path storageDir;

    private DatasetLifecycleRdf4j lifecycle;
    private KognioRdfDatasetContents datasets;

    @BeforeEach
    void setUp() throws IOException {
        Files.createDirectories(storageDir);
        final DatasetLifecycle datasetLifecycle =
                new DatasetLifecycleRdf4j(DatasetStoreConfig.persistentDefault(), storageDir);
        lifecycle = (DatasetLifecycleRdf4j) datasetLifecycle;
        datasets = new KognioRdfDatasetContents(datasetLifecycle, ExampleIris.STORE,
                ExportFixtures.metadata(), TestPrefixes.domain(), 2, Duration.ofMillis(1));
    }

    @AfterEach
    void tearDown() {
        lifecycle.shutDownAll();
    }

    @Test
    void countsTheModelResourcesOfEachTypeByTheirPrefixedTypeName() {
        insert(REQUIREMENTS_GRAPH, "<urn:req:1> a <" + ARKREQ + "FunctionalRequirement> . "
                + "<urn:req:2> a <" + ARKREQ + "FunctionalRequirement> . "
                + "<urn:req:3> a <" + ARKREQ + "NonFunctionalRequirement> .");
        insert(TERMS_GRAPH, "<urn:term:1> a <" + SKOS_CONCEPT + "> .");

        assertEquals(Map.of("arkreq:FunctionalRequirement", 2L, "arkreq:NonFunctionalRequirement", 1L,
                "skos:Concept", 1L), datasets.modelResourceCounts(DATASET));
    }

    /**
     * Every registered dataset carries its self-description - no model content, so a dataset
     * holding nothing else counts as empty and needs no confirmation to be deleted.
     */
    @Test
    void theSelfDescriptionIsNoModelResource() {
        insert(ExampleIris.REGISTRY.identityGraph(), "<urn:dataset> a <" + ArkprjVocabulary.PROJECT_TYPE + "> .");

        assertEquals(Map.of(), datasets.modelResourceCounts(DATASET));
    }

    /**
     * A publish and a tombstone are one history entry each; a deleted resource is no model
     * resource any more, yet its history still counts.
     */
    @Test
    void countsTheEntriesOfTheLibraryHistory() {
        DatasetId dataset = new DatasetId(DATASET.value());
        VersionedWriteFunnel funnel = new VersionedWriteFunnel(lifecycle,
                DATASETS.buildGate(DisplayLocale.DEFAULT), ExampleIris.STORE,
                VersionedWriteFunnel.DEFAULT_WRITE_CONFLICT);
        SimpleRdf rdf = new SimpleRdf();
        funnel.writeAll(dataset, EntryDetails.NONE, conflict -> null, batch -> batch.create("urn:req:1", "FR-1", null,
                new VersionedWriteFunnel.CreateSignals(IllegalStateException::new, IllegalStateException::new),
                (tx, current) -> {
                    Graph slice = rdf.createGraph();
                    slice.add(rdf.createIRI("urn:req:1"), VocabRdf.TYPE, rdf.createIRI(ARKREQ + "FunctionalRequirement"));
                    return slice;
                }));
        funnel.writeAll(dataset, EntryDetails.NONE, conflict -> null,
                batch -> batch.delete("urn:req:1", "FR-1", IllegalStateException::new, tx -> { }));

        assertEquals(2L, datasets.historyEntryCount(DATASET));
        assertEquals(Map.of(), datasets.modelResourceCounts(DATASET));
    }

    @Test
    void aDatasetWithoutHistoryHoldsNoHistoryEntries() {
        insert(REQUIREMENTS_GRAPH, "<urn:req:1> a <" + ARKREQ + "FunctionalRequirement> .");

        assertEquals(0L, datasets.historyEntryCount(DATASET));
    }

    @Test
    void countingTheHistoryEntriesOfAMissingDatasetReportsNoneAndDoesNotCreateIt() {
        assertEquals(0L, datasets.historyEntryCount(DATASET));

        assertFalse(lifecycle.list().contains(new DatasetId(DATASET.value())));
    }

    /** The count reads the content graph alone, so no graph of the infrastructure list contributes. */
    @Test
    void noInfrastructureGraphContributesToTheModelCount() {
        final List<String> graphs = new ArrayList<>(ExampleIris.STORE.infrastructureGraphs());
        graphs.addAll(ExampleIris.REGISTRY.infrastructureGraphs());
        for (final String graph : graphs) {
            insert(graph, "<urn:infra:" + graph.hashCode() + "> a <" + ARKREQ + "FunctionalRequirement> .");
        }

        assertEquals(Map.of(), datasets.modelResourceCounts(DATASET));
    }

    @Test
    void countingAMissingDatasetReportsNothingAndDoesNotCreateIt() {
        assertEquals(Map.of(), datasets.modelResourceCounts(DATASET));

        assertFalse(lifecycle.list().contains(new DatasetId(DATASET.value())));
    }

    @Test
    void deleteRemovesTheDatasetFromTheStore() {
        insert(REQUIREMENTS_GRAPH, "<urn:req:1> a <" + ARKREQ + "FunctionalRequirement> .");

        datasets.delete(DATASET);

        assertFalse(lifecycle.list().contains(new DatasetId(DATASET.value())));
    }

    @Test
    void deleteLeavesOtherDatasetsAlone() {
        final DatasetKey other = new DatasetKey("arknet");
        insert(REQUIREMENTS_GRAPH, "<urn:req:1> a <" + ARKREQ + "FunctionalRequirement> .");
        insertInto(other, REQUIREMENTS_GRAPH, "<urn:req:1> a <" + ARKREQ + "FunctionalRequirement> .");

        datasets.delete(DATASET);

        assertTrue(lifecycle.list().contains(new DatasetId(other.value())));
        assertEquals(Map.of("arkreq:FunctionalRequirement", 1L), datasets.modelResourceCounts(other));
    }

    @Test
    void deletingAMissingDatasetIsNoErrorAndDoesNotCreateIt() {
        datasets.delete(DATASET);

        assertFalse(lifecycle.list().contains(new DatasetId(DATASET.value())));
    }

    /**
     * A concurrent call holding the dataset open must not have it torn down underneath it; once
     * the bounded wait is used up the removal is reported as refused and the dataset survives.
     */
    @Test
    void aDatasetHeldOpenByAConcurrentCallIsKeptAndReportedAsInUse() {
        insert(REQUIREMENTS_GRAPH, "<urn:req:1> a <" + ARKREQ + "FunctionalRequirement> .");

        try (DatasetHandle lease = lifecycle.acquire(new DatasetId(DATASET.value()))) {
            final DatasetInUseException ex = assertThrows(DatasetInUseException.class,
                    () -> datasets.delete(DATASET));
            assertEquals(DATASET, ex.datasetKey());
        }

        assertEquals(Map.of("arkreq:FunctionalRequirement", 1L), datasets.modelResourceCounts(DATASET));
    }

    /**
     * An interrupt ends the wait: the removal is not retried any further and is reported as in
     * use, with the interrupt flag left set for the caller (review of kogn-io/arknet#712).
     */
    @Test
    void anInterruptStopsRetryingAndKeepsTheInterruptFlag() {
        insert(REQUIREMENTS_GRAPH, "<urn:req:1> a <" + ARKREQ + "FunctionalRequirement> .");
        final AtomicInteger deleteCalls = new AtomicInteger();
        final DatasetLifecycle counting = new DatasetLifecycle() {
            @Override
            public DatasetHandle acquire(final DatasetId id) {
                return lifecycle.acquire(id);
            }

            @Override
            public DatasetShutdownOutcome shutDown(final DatasetId id) {
                return lifecycle.shutDown(id);
            }

            @Override
            public void shutDownAll() {
                lifecycle.shutDownAll();
            }

            @Override
            public void delete(final DatasetId id) {
                deleteCalls.incrementAndGet();
                lifecycle.delete(id);
            }

            @Override
            public Set<DatasetId> list() {
                return lifecycle.list();
            }
        };
        final KognioRdfDatasetContents patient = new KognioRdfDatasetContents(counting, ExampleIris.STORE,
                ExportFixtures.metadata(), TestPrefixes.domain(), 50, Duration.ofSeconds(1));

        try (DatasetHandle lease = lifecycle.acquire(new DatasetId(DATASET.value()))) {
            Thread.currentThread().interrupt();
            try {
                assertThrows(DatasetInUseException.class, () -> patient.delete(DATASET));
                assertTrue(Thread.currentThread().isInterrupted(), "the interrupt must not be swallowed");
            } finally {
                Thread.interrupted();
            }
        }

        assertEquals(1, deleteCalls.get(), "no further attempt after the interrupt");
    }

    private void insert(final String graph, final String triples) {
        insertInto(DATASET, graph, triples);
    }

    private void insertInto(final DatasetKey dataset, final String graph, final String triples) {
        try (DatasetHandle handle = lifecycle.acquire(new DatasetId(dataset.value()))) {
            handle.sparqlUpdate().update("INSERT DATA { GRAPH <" + graph + "> { " + triples + " } }");
        }
    }
}
