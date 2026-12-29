// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package de.hauschel.arknet.mcp.dataset;

import java.nio.file.Path;
import java.time.Clock;
import java.util.Set;

import io.kogn.rdf.dataset.GraphImport;
import io.kogn.rdf.dataset.hosting.DatasetLifecycle;
import io.kogn.rdf.shacl.ShaclValidation;

import io.kogn.resourceengine.kernel.DisplayLocale;
import io.kogn.resourceengine.persistence.MigrationBackup;
import io.kogn.resourceengine.persistence.SchemaMigration;
import io.kogn.resourceengine.persistence.SchemaMigrationSteps;
import io.kogn.resourceengine.persistence.SchemaStateRefusingDatasetLifecycle;
import io.kogn.resourceengine.persistence.ShaclWriteGate;
import io.kogn.resourceengine.persistence.StorageBackend;
import io.kogn.resourceengine.persistence.StoreIris;
import io.kogn.resourceengine.persistence.VersionedWriteFunnel;
import io.kogn.resourceengine.project.adapter.kogniordf.KognioRdfProjectRepositoryFactory;
import io.kogn.resourceengine.project.adapter.kogniordf.RegistryIris;
import io.kogn.resourceengine.resource.adapter.kogniordf.KognioRdfResourceRepositoryFactory;

/**
 * The startup sequence of the one shared store: opens the persistent lifecycle over the storage
 * root, brings every project dataset to the current schema and returns the lifecycle every tool
 * acquires its datasets from.
 *
 * <p>In order:</p>
 * <ol>
 * <li>The persistent lifecycle the {@link StorageBackend} opens, wrapped in
 * {@link LockConflictReportingDatasetLifecycle} with
 * {@link KognioRdfResourceRepositoryFactory#DEFAULT_LOCK_CONFLICT}.</li>
 * <li>{@link SchemaMigration#migrateAll} over that lifecycle: the steps every module on the classpath
 * lists ({@link SchemaMigrationSteps#fromClasspath}) run on each dataset that has not recorded them
 * yet, each dataset is backed up once through the same backend's {@link MigrationBackup} (its note
 * records the server version) and its end state is checked against the gate over every current shape.</li>
 * <li>Outermost, {@link SchemaStateRefusingDatasetLifecycle}: refuses a dataset whose recorded steps
 * are not this daemon's, in either direction - among them a dataset still in the earlier layout
 * because its migration failed.</li>
 * </ol>
 *
 * <p>Migration, backup and guard know no project registry: its store adapter tells the default
 * language, the project name and the graph of the self-description
 * ({@link KognioRdfProjectRepositoryFactory}).</p>
 *
 * <p>The ports of the storage backend come in as parameters: this class names no storage technology,
 * and which one the daemon runs on is decided by the dependencies of arknet-app (ADR-75).</p>
 *
 * <p>The caller has to hold the {@link DaemonStorageLock} over the same storage root before it calls
 * {@link #open}: the migration and the backup run over the lifecycle without any other guard.</p>
 *
 * <p><strong>Why this lives in the composition root.</strong> The logic - migration and guard in
 * resource-engine-persistence, backup in the storage backend - lives elsewhere; this class only fixes
 * how it is put together, which is wiring in the sense of ADR-70. It cannot move to
 * resource-engine-persistence: it takes the gate from {@link KognioRdfResourceRepositoryFactory} and
 * the project's facts from {@link KognioRdfProjectRepositoryFactory}, adapters that themselves depend
 * on resource-engine-persistence (a Maven cycle). Worth revisiting only once a second caller of
 * the startup sequence appears, such as a CLI.</p>
 */
public final class StoreStartup {

    private StoreStartup() {
    }

    /**
     * @param storageBackend  opens the store and backs each dataset up before its migration
     * @param shaclValidation validates the end state of a migration
     * @param graphImport     reads the current shapes and ontologies the end state is checked against
     * @param storageDir      the storage root the {@link DaemonStorageLock} guards
     * @param storeIris       names the graphs of every project dataset
     * @param registryIris    names the graphs and records of the project registry
     * @param displayLocale   the display language the gate over the current shapes is built with
     * @param serverVersion   the version recorded in each backup's note
     * @param clock           the clock that stamps the migration and the schema-state check
     * @return the migrated, schema-checked lifecycle; closing it closes every dataset it opened
     */
    public static DatasetLifecycle open(final StorageBackend storageBackend, final ShaclValidation shaclValidation,
            final GraphImport graphImport, final Path storageDir, final StoreIris storeIris,
            final RegistryIris registryIris, final DisplayLocale displayLocale, final String serverVersion,
            final Clock clock) {
        return open(storageBackend, shaclValidation, graphImport, storageDir, storeIris, registryIris, displayLocale,
                serverVersion, clock, SchemaMigrationSteps.fromClasspath(StoreStartup.class.getClassLoader()));
    }

    /**
     * The same sequence over explicit steps, so a test can make a step due while every step a
     * release carried is retired.
     *
     * @param steps the steps that run and the retired ids the guard knows
     */
    static DatasetLifecycle open(final StorageBackend storageBackend, final ShaclValidation shaclValidation,
            final GraphImport graphImport, final Path storageDir, final StoreIris storeIris,
            final RegistryIris registryIris, final DisplayLocale displayLocale, final String serverVersion,
            final Clock clock, final SchemaMigrationSteps steps) {
        final LockConflictReportingDatasetLifecycle store = new LockConflictReportingDatasetLifecycle(
                storageBackend.open(storageDir), storageDir,
                KognioRdfResourceRepositoryFactory.DEFAULT_LOCK_CONFLICT);
        final Set<String> registryGraphs = registryIris.infrastructureGraphs();
        final MigrationBackup backup = storageBackend.migrationBackup(store.storageDir(), serverVersion,
                KognioRdfProjectRepositoryFactory.names(registryIris));
        final ShaclWriteGate currentRules = KognioRdfResourceRepositoryFactory.gate(
                shaclValidation, graphImport, displayLocale);
        final VersionedWriteFunnel migrationFunnel = new VersionedWriteFunnel(store, currentRules,
                storeIris, VersionedWriteFunnel.DEFAULT_WRITE_CONFLICT);
        new SchemaMigration(storeIris, steps, migrationFunnel, currentRules, backup,
                KognioRdfProjectRepositoryFactory.defaultLanguages(registryIris), registryGraphs, clock)
                .migrateAll(store);
        return new SchemaStateRefusingDatasetLifecycle(store, storeIris, steps, serverVersion, registryGraphs, clock);
    }
}
