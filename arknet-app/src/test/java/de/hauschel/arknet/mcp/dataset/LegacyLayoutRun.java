// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package de.hauschel.arknet.mcp.dataset;

import java.nio.file.Path;
import java.time.Clock;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Collectors;

import de.hauschel.arknet.kernel.DisplayLocale;
import de.hauschel.arknet.persistence.ContentGraph;
import de.hauschel.arknet.persistence.SchemaMigration;
import de.hauschel.arknet.persistence.SchemaMigrationReport;
import de.hauschel.arknet.persistence.SchemaMigrationStep;
import de.hauschel.arknet.persistence.SchemaMigrationSteps;
import de.hauschel.arknet.persistence.ShaclWriteGate;
import de.hauschel.arknet.persistence.StorageFolderBackup;
import de.hauschel.arknet.persistence.VersionedWriteFunnel;
import de.hauschel.arknet.resource.adapter.kogniordf.KognioRdfResourceRepositoryFactory;
import io.kogn.rdf.dataset.hosting.DatasetHandle;
import io.kogn.rdf.dataset.hosting.DatasetId;
import io.kogn.rdf.dataset.hosting.DatasetLifecycle;

/**
 * One run of the schema migration over a dataset, with step 0 and any later steps, wired as the
 * daemon wires it - the gate over every current shape, a {@link StorageFolderBackup} - and what step 0
 * reported for the dataset beside the schema migration's own report.
 *
 * @param schema the schema migration's report
 * @param moved  what step 0 moved, reshaped and dropped; empty if it did not run
 */
record LegacyLayoutRun(SchemaMigrationReport schema, LegacyLayoutMigrationReport moved) {

    SchemaMigrationReport.Outcome outcome() {
        return schema.outcome();
    }

    /**
     * Runs the schema migration over one dataset.
     *
     * @param raw        the unguarded lifecycle
     * @param dataset    the dataset
     * @param storageDir the storage root the backup goes under
     * @param later      steps after step 0
     * @return the run
     */
    static LegacyLayoutRun migrate(DatasetLifecycle raw, DatasetId dataset, Path storageDir,
            SchemaMigrationStep... later) {
        AtomicReference<LegacyLayoutMigrationReport> moved =
                new AtomicReference<>(LegacyLayoutMigrationReport.nothingToMove());
        LegacyLayoutMigration step = new LegacyLayoutMigration();
        SchemaMigrationStep recording = new SchemaMigrationStep() {
            @Override
            public String id() {
                return step.id();
            }

            @Override
            public void apply(Work work) {
                LegacyLayoutMigrationReport report = step.move(work.content(), work.tx());
                moved.set(report);
                report.lines().forEach(work::note);
            }
        };
        List<SchemaMigrationStep> steps = new ArrayList<>(List.of(recording));
        steps.addAll(List.of(later));
        SchemaMigrationReport report = schemaMigration(raw, storageDir, steps).migrate(raw, dataset);
        return new LegacyLayoutRun(report, moved.get());
    }

    /**
     * The schema migration over {@code steps}, as the daemon builds it.
     *
     * @param raw        the unguarded lifecycle
     * @param storageDir the storage root the backup goes under
     * @param steps      the steps
     * @return the migration
     */
    static SchemaMigration schemaMigration(DatasetLifecycle raw, Path storageDir, List<SchemaMigrationStep> steps) {
        ShaclWriteGate gate = KognioRdfResourceRepositoryFactory.gate(new DisplayLocale(Locale.ENGLISH, Locale.ENGLISH));
        return new SchemaMigration(SchemaMigrationSteps.of(steps, List.of()),
                new VersionedWriteFunnel(raw, gate, ContentGraph.GRAPH_IRI, VersionedWriteFunnel.DEFAULT_WRITE_CONFLICT),
                gate, new StorageFolderBackup(storageDir, "test"), Clock.systemUTC());
    }

    /**
     * @param handle the dataset
     * @return whether it still holds a triple in one of the graphs of the earlier layout
     */
    static boolean holdsLegacyLayout(DatasetHandle handle) {
        return handle.sparqlQuery().ask("ASK { VALUES ?g { " + LegacyLayoutVocabulary.GRAPHS.stream()
                .map(graph -> "<" + graph + ">").collect(Collectors.joining(" ")) + " } GRAPH ?g { ?s ?p ?o } }");
    }
}
