// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package de.hauschel.arknet.mcp.dataset;

import java.nio.file.Path;
import java.time.Clock;
import java.util.Set;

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
import de.hauschel.arknet.prj.adapter.kogniordf.KognioRdfProjectRepositoryFactory;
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
 * <p>Migration, backup and guard know no project registry: its store adapter tells the default
 * language, the project name and the graph of the self-description
 * ({@link KognioRdfProjectRepositoryFactory}).</p>
 *
 * <p>The caller has to hold the {@link DaemonStorageLock} over the same storage root before it calls
 * {@link #open}: the migration and the backup run over the lifecycle without any other guard.</p>
 *
 * <p><strong>Why this lives in the composition root.</strong> The logic - migration, backup, guard -
 * lives in arknet-persistence-support; this class only fixes how it is put together, which is wiring
 * in the sense of ADR-70. It cannot move to arknet-persistence-support: it builds the persistent
 * lifecycle and the gate through {@link KognioRdfResourceRepositoryFactory}, an adapter that itself
 * depends on arknet-persistence-support (a Maven cycle), and pulling the RDF4J calls there would break
 * that module's freedom from RDF4J (ArchUnit rule 1). Worth revisiting only once a second caller of
 * the startup sequence appears, such as a CLI.</p>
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
        return open(storageDir, displayLocale, serverVersion, clock,
                SchemaMigrationSteps.fromClasspath(StoreStartup.class.getClassLoader()));
    }

    /**
     * The same sequence over explicit steps, so a test can make a step due while every step a
     * release carried is retired.
     *
     * @param steps the steps that run and the retired ids the guard knows
     */
    static DatasetLifecycle open(final Path storageDir, final DisplayLocale displayLocale,
            final String serverVersion, final Clock clock, final SchemaMigrationSteps steps) {
        final LockConflictReportingDatasetLifecycle store = new LockConflictReportingDatasetLifecycle(
                KognioRdfResourceRepositoryFactory.persistentLifecycle(storageDir), storageDir,
                KognioRdfResourceRepositoryFactory.DEFAULT_LOCK_CONFLICT);
        final Set<String> registryGraphs = KognioRdfProjectRepositoryFactory.infrastructureGraphs();
        final MigrationBackup backup = new StorageFolderBackup(store.storageDir(), serverVersion,
                KognioRdfProjectRepositoryFactory.names());
        final ShaclWriteGate currentRules = KognioRdfResourceRepositoryFactory.gate(displayLocale);
        final VersionedWriteFunnel migrationFunnel = new VersionedWriteFunnel(store, currentRules,
                ContentGraph.GRAPH_IRI, VersionedWriteFunnel.DEFAULT_WRITE_CONFLICT);
        new SchemaMigration(steps, migrationFunnel, currentRules, backup,
                KognioRdfProjectRepositoryFactory.defaultLanguages(), registryGraphs, clock).migrateAll(store);
        return new SchemaStateRefusingDatasetLifecycle(store, steps, serverVersion, registryGraphs, clock);
    }
}
