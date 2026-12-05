// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package de.hauschel.arknet.mcp.dataset;

import java.nio.file.Path;
import java.time.Clock;

import io.kogn.rdf.dataset.hosting.DatasetLifecycle;

import de.hauschel.arknet.kernel.DisplayLocale;
import de.hauschel.arknet.persistence.ContentGraph;
import de.hauschel.arknet.persistence.MigrationBackup;
import de.hauschel.arknet.persistence.SchemaMigration;
import de.hauschel.arknet.persistence.SchemaMigrationSteps;
import de.hauschel.arknet.persistence.SchemaStateRefusingDatasetLifecycle;
import de.hauschel.arknet.persistence.ShaclWriteGate;
import de.hauschel.arknet.persistence.StorageFolderBackup;
import de.hauschel.arknet.persistence.VersionedWriteFunnel;
import de.hauschel.arknet.resource.adapter.kogniordf.KognioRdfResourceRepositoryFactory;

/**
 * The startup sequence of the one shared store: opens the persistent lifecycle over the storage
 * root, brings every project dataset to the current schema and returns the lifecycle every tool
 * acquires its datasets from.
 *
 * <p>In order:</p>
 * <ol>
 * <li>The persistent lifecycle from {@link KognioRdfResourceRepositoryFactory#persistentLifecycle},
 * wrapped in {@link LockConflictReportingDatasetLifecycle} with
 * {@link KognioRdfResourceRepositoryFactory#DEFAULT_LOCK_CONFLICT}.</li>
 * <li>{@link SchemaMigration#migrateAll} over that lifecycle: the steps every module on the classpath
 * lists ({@link SchemaMigrationSteps#fromClasspath}) run on each dataset that has not recorded them
 * yet, each dataset is backed up once through {@link StorageFolderBackup} (its note records the
 * server version) and its end state is checked against the gate over every current shape.</li>
 * <li>Outermost, {@link SchemaStateRefusingDatasetLifecycle}: refuses a dataset whose recorded steps
 * are not this daemon's, in either direction - among them a dataset still in the earlier layout
 * because its migration failed.</li>
 * </ol>
 *
 * <p>The caller has to hold the {@link DaemonStorageLock} over the same storage root before it calls
 * {@link #open}: the migration and the backup run over the lifecycle without any other guard.</p>
 */
public final class StoreStartup {

    private StoreStartup() {
    }

    /**
     * @param storageDir    the storage root the {@link DaemonStorageLock} guards
     * @param displayLocale the display language the gate over the current shapes is built with
     * @param serverVersion the version recorded in each backup's note
     * @param clock         the clock that stamps the migration and the schema-state check
     * @return the migrated, schema-checked lifecycle; closing it closes every dataset it opened
     */
    public static DatasetLifecycle open(final Path storageDir, final DisplayLocale displayLocale,
            final String serverVersion, final Clock clock) {
        final LockConflictReportingDatasetLifecycle store = new LockConflictReportingDatasetLifecycle(
                KognioRdfResourceRepositoryFactory.persistentLifecycle(storageDir), storageDir,
                KognioRdfResourceRepositoryFactory.DEFAULT_LOCK_CONFLICT);
        final MigrationBackup backup = new StorageFolderBackup(store.storageDir(), serverVersion);
        final SchemaMigrationSteps steps = SchemaMigrationSteps.fromClasspath(StoreStartup.class.getClassLoader());
        final ShaclWriteGate currentRules = KognioRdfResourceRepositoryFactory.gate(displayLocale);
        final VersionedWriteFunnel migrationFunnel = new VersionedWriteFunnel(store, currentRules,
                ContentGraph.GRAPH_IRI, VersionedWriteFunnel.DEFAULT_WRITE_CONFLICT);
        new SchemaMigration(steps, migrationFunnel, currentRules, backup, clock).migrateAll(store);
        return new SchemaStateRefusingDatasetLifecycle(store, steps, serverVersion, clock);
    }
}
