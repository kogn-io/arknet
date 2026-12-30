// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package de.hauschel.arknet.mcp.dataset;

import static de.hauschel.arknet.mcp.OnRdf4j.STORAGE;
import static de.hauschel.arknet.mcp.OnRdf4j.TURTLE;
import static de.hauschel.arknet.mcp.OnRdf4j.VALIDATION;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import io.kogn.rdf.dataset.hosting.DatasetHandle;
import io.kogn.rdf.dataset.hosting.DatasetId;
import io.kogn.rdf.dataset.hosting.DatasetLifecycle;

import de.hauschel.arknet.mcp.ArknetIris;
import de.hauschel.arknet.mcp.SubmitSeed;
import io.kogn.resourceengine.dataset.adapter.kogniordf.KognioRdfDatasetRepositoryFactory;
import io.kogn.resourceengine.dataset.domain.Anchor;
import io.kogn.resourceengine.dataset.domain.AnchorType;
import io.kogn.resourceengine.dataset.domain.Dataset;
import io.kogn.resourceengine.kernel.DatasetKey;
import io.kogn.resourceengine.kernel.DisplayLocale;
import io.kogn.resourceengine.persistence.MappingTableStep;
import io.kogn.resourceengine.persistence.SchemaMigration;
import io.kogn.resourceengine.persistence.SchemaMigrationSteps;
import io.kogn.resourceengine.persistence.SchemaStateException;
import io.kogn.resourceengine.persistence.SchemaStateRefusingDatasetLifecycle;
import io.kogn.resourceengine.storebackend.rdf4j.StorageFolderBackup;

/**
 * How {@link StoreStartup} puts the layers together: the migration runs with the backup handed in,
 * so the backup holds the dataset as it was before the migration, and the lifecycle it returns is
 * {@link SchemaStateRefusingDatasetLifecycle} itself, the outermost layer. That the backup comes
 * before the first step is {@code SchemaMigration}'s own order; what each layer does is tested in
 * its own module.
 */
class StoreStartupTest {

    private static final DatasetKey DATASET_KEY = new DatasetKey("store-startup-test");
    private static final DatasetId DATASET = new DatasetId(DATASET_KEY.value());
    private static final DatasetId FROM_A_LATER_VERSION = new DatasetId("store-startup-later-version");
    private static final String LATER_STEP = "9999-from-a-later-version";
    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-12-07T10:00:00Z"), ZoneOffset.UTC);

    @TempDir
    Path storageDir;

    /**
     * The retired ids of the classpath plus one fixture step: no step of a release runs any more, so
     * the test brings its own due step - a rename of a predicate no dataset holds, due all the same.
     */
    private final SchemaMigrationSteps steps = SchemaMigrationSteps.of(
            List.of(new MappingTableStep("9000-fixture-due-step",
                    Map.of("https://example.org/fixture-old#p", "https://example.org/fixture#p"))),
            SchemaMigrationSteps.fromClasspath(getClass().getClassLoader()).retired());
    private DatasetLifecycle opened;

    @AfterEach
    void tearDown() {
        if (opened != null) {
            opened.shutDownAll();
        }
    }

    @Test
    void theBackupHoldsTheDatasetAsItWasBeforeTheMigration() throws IOException {
        // given
        seedDatasetWithDueSteps();

        // when
        opened = StoreStartup.open(STORAGE, VALIDATION, TURTLE, storageDir, ArknetIris.STORE, ArknetIris.REGISTRY,
                DisplayLocale.DEFAULT, "test", CLOCK, steps);

        // then
        assertThat(appliedSteps(opened, DATASET)).containsAll(steps.ids());
        Path backup = onlyBackupOf(DATASET);
        DatasetLifecycle copy = STORAGE.open(backup);
        try {
            assertThat(appliedSteps(copy, DATASET)).isEqualTo(steps.retired()).doesNotContainAnyElementsOf(steps.ids());
        } finally {
            copy.shutDownAll();
        }
    }

    @Test
    void theSchemaStateGuardIsTheOutermostLayer() {
        // given
        DatasetLifecycle store = STORAGE.open(storageDir);
        try (DatasetHandle handle = store.acquire(FROM_A_LATER_VERSION)) {
            handle.transactor().inTransaction(tx -> {
                SchemaMigration.stamp(ArknetIris.STORE, tx, List.of(LATER_STEP), CLOCK.instant());
                return null;
            });
        } finally {
            store.shutDownAll();
        }

        // when
        opened = StoreStartup.open(STORAGE, VALIDATION, TURTLE, storageDir, ArknetIris.STORE, ArknetIris.REGISTRY,
                DisplayLocale.DEFAULT, "test", CLOCK);

        // then
        assertThat(opened).isInstanceOf(SchemaStateRefusingDatasetLifecycle.class);
        assertThatThrownBy(() -> opened.acquire(FROM_A_LATER_VERSION).close())
                .isInstanceOf(SchemaStateException.class)
                .hasMessageContaining(LATER_STEP);
    }

    /**
     * A dataset that was only registered holds its self-description and nothing else. Both the
     * migration and the guard have to know that graph as machinery: read as data, the dataset would
     * lack every retired step and be refused.
     */
    @Test
    void aDatasetHoldingOnlyItsSelfDescriptionIsStampedAndHandedOut() {
        // given
        DatasetLifecycle store = STORAGE.open(storageDir);
        try {
            describeDataset(store);
        } finally {
            store.shutDownAll();
        }

        // when
        opened = StoreStartup.open(STORAGE, VALIDATION, TURTLE, storageDir, ArknetIris.STORE, ArknetIris.REGISTRY,
                DisplayLocale.DEFAULT, "test", CLOCK, steps);

        // then
        assertThat(appliedSteps(opened, DATASET)).containsAll(steps.retired()).containsAll(steps.ids());
        assertThat(storageDir.resolve(StorageFolderBackup.BACKUP_DIRECTORY)).doesNotExist();
    }

    @Test
    void theBackupNoteNamesTheDataset() throws IOException {
        // given
        seedDatasetWithDueSteps();
        DatasetLifecycle store = STORAGE.open(storageDir);
        try {
            describeDataset(store);
        } finally {
            store.shutDownAll();
        }

        // when
        opened = StoreStartup.open(STORAGE, VALIDATION, TURTLE, storageDir, ArknetIris.STORE, ArknetIris.REGISTRY,
                DisplayLocale.DEFAULT, "test", CLOCK, steps);

        // then
        assertThat(onlyBackupOf(DATASET).resolve(StorageFolderBackup.NOTE_FILE)).content()
                .contains("dataset name: Startup dataset\n");
    }

    /** Writes the dataset's self-description the way registering a dataset does. */
    private static void describeDataset(final DatasetLifecycle store) {
        new KognioRdfDatasetRepositoryFactory(VALIDATION, TURTLE, ArknetIris.REGISTRY)
                .selfDescriptionOver(store, DisplayLocale.DEFAULT)
                .describe(new Dataset(DATASET_KEY, "Startup dataset",
                        List.of(new Anchor("/tmp/startup-project", AnchorType.PATH))));
    }

    /** A dataset with data that recorded every retired step and none of the steps that still run. */
    private void seedDatasetWithDueSteps() {
        assertThat(steps.ids()).as("a running step to be due").isNotEmpty();
        DatasetLifecycle store = STORAGE.open(storageDir);
        try {
            new SubmitSeed(store).submit(DATASET_KEY, """
                    [] a arkres:Create ; arkres:object _:adr .
                    _:adr a arkarch:ADR ; arknet:name "Use an embedded triple store"@en ;
                        arkarch:context "A single-user client must work without a server."@en ;
                        arkarch:decision "Use kognio-rdf behind an out-port."@en .
                    """);
            try (DatasetHandle handle = store.acquire(DATASET)) {
                handle.transactor().inTransaction(tx -> {
                    SchemaMigration.stamp(ArknetIris.STORE, tx, steps.retired(), CLOCK.instant());
                    return null;
                });
            }
        } finally {
            store.shutDownAll();
        }
    }

    private Path onlyBackupOf(final DatasetId id) throws IOException {
        Path datasetBackups = storageDir.resolve(StorageFolderBackup.BACKUP_DIRECTORY)
                .resolve(StorageFolderBackup.directoryName(id));
        try (Stream<Path> backups = Files.list(datasetBackups)) {
            List<Path> all = backups.toList();
            assertThat(all).hasSize(1);
            return all.getFirst();
        }
    }

    private static Set<String> appliedSteps(final DatasetLifecycle lifecycle, final DatasetId id) {
        try (DatasetHandle handle = lifecycle.acquire(id)) {
            return SchemaMigration.appliedSteps(ArknetIris.STORE, handle.sparqlQuery());
        }
    }
}
