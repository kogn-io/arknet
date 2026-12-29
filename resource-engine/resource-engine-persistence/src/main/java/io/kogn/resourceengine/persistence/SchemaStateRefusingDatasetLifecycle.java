// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package io.kogn.resourceengine.persistence;

import java.time.Clock;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

import io.kogn.rdf.dataset.hosting.DatasetHandle;
import io.kogn.rdf.dataset.hosting.DatasetId;
import io.kogn.rdf.dataset.hosting.DatasetLifecycle;
import io.kogn.rdf.dataset.hosting.DatasetShutdownOutcome;
import io.kogn.resourceengine.kernel.ProjectId;

/**
 * Refuses a project dataset whose schema state is not the one of this daemon, in both directions:
 * a dataset that lacks a step this daemon runs - its migration failed and rolled back, or it came
 * into the storage root after the start - would be read with the current vocabulary over data in an
 * earlier form, shown as empty and written into beside its old model; a dataset that records a step
 * this daemon neither runs nor knows as retired was written by a later version; a dataset that holds
 * data and lacks a step this daemon knows only as retired needs an earlier version to migrate it.
 *
 * <p>The first acquisition of a project dataset reads its recorded steps. A dataset that lacks none
 * and names none unknown is remembered and not asked again. A dataset that holds no data and lacks
 * steps - one created since the start - gets them recorded on the spot, so data written into it later
 * is known to be in the current form. Any other dataset is released again and
 * {@link SchemaStateException} names it, the steps and the daemon version - nothing is read, nothing
 * is written. The reserved system dataset of the project registry is exempt.</p>
 */
public final class SchemaStateRefusingDatasetLifecycle implements DatasetLifecycle, AutoCloseable {

    private static final DatasetId SYSTEM_DATASET = new DatasetId(ProjectId.RESERVED_SYSTEM_DATASET);

    private final DatasetLifecycle delegate;
    private final StoreIris iris;
    private final SchemaMigrationSteps steps;
    private final String daemonVersion;
    private final Set<String> foreignInfrastructureGraphs;
    private final Clock clock;
    private final Set<DatasetId> verified = ConcurrentHashMap.newKeySet();

    /**
     * @param delegate      the lifecycle every call is forwarded to
     * @param iris          names the internal graphs of a dataset - the same as {@link SchemaMigration} gets
     * @param steps         the steps this daemon knows
     * @param daemonVersion the daemon version a refusal names
     * @param foreignInfrastructureGraphs the absolute IRIs of the graphs other components keep in a
     *                      project dataset that are no model - the same as {@link SchemaMigration} gets
     * @param clock         the clock a recorded step is stamped from
     */
    public SchemaStateRefusingDatasetLifecycle(DatasetLifecycle delegate, StoreIris iris,
            SchemaMigrationSteps steps, String daemonVersion, Set<String> foreignInfrastructureGraphs, Clock clock) {
        this.delegate = Objects.requireNonNull(delegate, "delegate");
        this.iris = Objects.requireNonNull(iris, "iris");
        this.steps = Objects.requireNonNull(steps, "steps");
        this.daemonVersion = Objects.requireNonNull(daemonVersion, "daemonVersion");
        this.foreignInfrastructureGraphs = Set.copyOf(
                Objects.requireNonNull(foreignInfrastructureGraphs, "foreignInfrastructureGraphs"));
        this.clock = Objects.requireNonNull(clock, "clock");
    }

    @Override
    public DatasetHandle acquire(DatasetId id) {
        Objects.requireNonNull(id, "id");
        DatasetHandle handle = delegate.acquire(id);
        if (SYSTEM_DATASET.equals(id) || verified.contains(id)) {
            return handle;
        }
        String refusal;
        try {
            refusal = verify(handle);
        } catch (RuntimeException e) {
            handle.close();
            throw e;
        }
        if (refusal != null) {
            handle.close();
            throw new SchemaStateException(message(id, refusal));
        }
        verified.add(id);
        return handle;
    }

    private synchronized String verify(DatasetHandle handle) {
        Set<String> applied = SchemaMigration.appliedSteps(iris, handle.sparqlQuery());
        Set<String> unknown = steps.unknown(applied);
        if (!unknown.isEmpty()) {
            return "it records migration steps this daemon does not know: " + String.join(", ", unknown)
                    + ". A later arknet version wrote it; run that version or a later one for this project.";
        }
        boolean holdsData = SchemaMigration.holdsData(iris, handle.sparqlQuery(), foreignInfrastructureGraphs);
        Set<String> retiredMissing = steps.missingRetired(applied);
        if (holdsData && !retiredMissing.isEmpty()) {
            return "it lacks the migration steps " + String.join(", ", retiredMissing) + ", which this daemon no"
                    + " longer carries: its data is in a form this version cannot bring forward. "
                    + SchemaMigration.EARLIER_VERSION_WAY_OUT;
        }
        List<String> missing = steps.missingAll(applied);
        if (missing.isEmpty()) {
            return null;
        }
        if (!holdsData) {
            handle.transactor().inTransaction(tx -> {
                SchemaMigration.stamp(iris, tx, missing, clock.instant());
                return null;
            });
            return null;
        }
        return "it lacks the migration steps " + String.join(", ", missing) + ". The daemon runs"
                + " them at startup, but they did not run on this dataset - its migration failed and was rolled back,"
                + " or the dataset came into the storage directory after the start. The daemon log names the reason"
                + " under 'schema migration'. Restart the daemon to migrate it; if the migration fails again, keep a"
                + " copy of the storage directory and report the log line as an arknet issue.";
    }

    private String message(DatasetId id, String refusal) {
        return "The project dataset '" + id.value() + "' is not on the schema state of this arknet daemon (version "
                + daemonVersion + "): " + refusal + " The dataset is neither read nor written, so the project is"
                + " neither shown in an earlier form nor overwritten.";
    }

    @Override
    public DatasetShutdownOutcome shutDown(DatasetId id) {
        return delegate.shutDown(id);
    }

    @Override
    public void shutDownAll() {
        delegate.shutDownAll();
    }

    @Override
    public void delete(DatasetId id) {
        verified.remove(id);
        delegate.delete(id);
    }

    @Override
    public Set<DatasetId> list() {
        return delegate.list();
    }

    @Override
    public void close() throws Exception {
        if (delegate instanceof AutoCloseable closeable) {
            closeable.close();
        }
    }
}
