// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package io.kogn.resourceengine.persistence;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import io.kogn.rdf.dataset.hosting.DatasetHandle;
import io.kogn.rdf.dataset.hosting.DatasetId;
import io.kogn.rdf.dataset.hosting.DatasetLifecycle;
import io.kogn.rdf.dataset.hosting.DatasetStoreConfig;
import io.kogn.rdf.rdf4j.dataset.hosting.DatasetLifecycleRdf4j;

/** The guard refuses a dataset whose schema state is not the daemon's, in both directions. */
class SchemaStateRefusingDatasetLifecycleTest {

    private static final String FOREIGN_GRAPH = "https://example.org/graph/foreign";
    private static final DatasetId PROJECT = new DatasetId("project-a");
    private static final String RETIRED = "0001-removed-heal";
    private static final String RENAME = "0002-rename";
    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-11-29T10:00:00Z"), ZoneOffset.UTC);
    private static final SchemaMigrationSteps STEPS = SchemaMigrationSteps.of(
            List.of(new MappingTableStep(RENAME, Map.of("https://example.org/old#p", "https://example.org/new#p"))),
            List.of(RETIRED));

    @TempDir
    Path storageRoot;

    private DatasetLifecycle store;
    private SchemaStateRefusingDatasetLifecycle guard;

    @BeforeEach
    void setUp() {
        store = new DatasetLifecycleRdf4j(DatasetStoreConfig.persistentDefault(), storageRoot);
        guard = new SchemaStateRefusingDatasetLifecycle(store, ExampleIris.STORE, STEPS, "9.9.9",
                Set.of(FOREIGN_GRAPH), CLOCK);
    }

    @AfterEach
    void tearDown() {
        store.shutDownAll();
    }

    @Test
    void aDatasetOnTheDaemonsStateIsHandedOut() {
        withData();
        stamp(RETIRED, RENAME);

        assertDoesNotThrow(() -> guard.acquire(PROJECT).close());
    }

    @Test
    void aDatasetLackingAStepThisDaemonRunsIsRefused() {
        withData();
        stamp(RETIRED);

        SchemaStateException refused = assertThrows(SchemaStateException.class, () -> guard.acquire(PROJECT));

        assertTrue(refused.getMessage().contains(RENAME), refused.getMessage());
        assertTrue(refused.getMessage().contains("9.9.9"), refused.getMessage());
        assertTrue(refused.getMessage().contains("schema migration"), refused.getMessage());
    }

    @Test
    void aDatasetRecordingAStepThisDaemonDoesNotKnowIsRefused() {
        withData();
        stamp(RETIRED, RENAME, "0099-later");

        SchemaStateException refused = assertThrows(SchemaStateException.class, () -> guard.acquire(PROJECT));

        assertTrue(refused.getMessage().contains("0099-later"), refused.getMessage());
    }

    @Test
    void aRecordedRetiredStepIsNoReasonToRefuse() {
        withData();
        stamp(RETIRED, RENAME);

        assertDoesNotThrow(() -> guard.acquire(PROJECT).close());
        assertEquals(Set.of(RETIRED, RENAME), applied());
    }

    @Test
    void aDatasetWithDataLackingARetiredStepIsRefusedWithTheWayOut() {
        withData();

        SchemaStateException refused = assertThrows(SchemaStateException.class, () -> guard.acquire(PROJECT));

        assertTrue(refused.getMessage().contains(RETIRED), refused.getMessage());
        assertTrue(refused.getMessage().contains("earlier arknet version"), refused.getMessage());
        assertEquals(Set.of(), applied(), "never stamped half-migrated");
    }

    @Test
    void aDatasetWithoutDataGetsTheFullStateOnFirstUse() {
        assertDoesNotThrow(() -> guard.acquire(PROJECT).close());

        assertEquals(Set.of(RETIRED, RENAME), applied());
    }

    @Test
    void aDatasetHoldingOnlyAForeignInfrastructureGraphHoldsNoData() {
        insert(FOREIGN_GRAPH);

        assertDoesNotThrow(() -> guard.acquire(PROJECT).close());

        assertEquals(Set.of(RETIRED, RENAME), applied());
    }

    @Test
    void aGraphNotNamedAsInfrastructureCountsAsData() {
        insert("https://example.org/graph/forgotten");

        assertThrows(SchemaStateException.class, () -> guard.acquire(PROJECT));
        assertEquals(Set.of(), applied());
    }

    private void withData() {
        insert(ExampleIris.STORE.contentGraph());
    }

    private void insert(String graph) {
        try (DatasetHandle handle = store.acquire(PROJECT)) {
            handle.transactor().inTransaction(tx -> {
                tx.update("INSERT DATA { GRAPH <" + graph + "> { <urn:s> <urn:p> \"o\" } }");
                return null;
            });
        }
    }

    private void stamp(String... ids) {
        try (DatasetHandle handle = store.acquire(PROJECT)) {
            handle.transactor().inTransaction(tx -> {
                SchemaMigration.stamp(ExampleIris.STORE, tx, List.of(ids), CLOCK.instant());
                return null;
            });
        }
    }

    private Set<String> applied() {
        try (DatasetHandle handle = store.acquire(PROJECT)) {
            return SchemaMigration.appliedSteps(ExampleIris.STORE, handle.sparqlQuery());
        }
    }
}
