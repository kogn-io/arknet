// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package de.hauschel.arknet.persistence;

import java.util.List;
import java.util.Objects;

/**
 * What the {@link SchemaMigration} did with one project dataset.
 *
 * @param dataset          the dataset id
 * @param outcome          what happened
 * @param steps            the step ids recorded on the dataset by this run, in order; empty unless
 *                         {@link Outcome#MIGRATED} or {@link Outcome#STAMPED}
 * @param changedResources the IRIs of the resources the steps changed and the migration published
 *                         again, sorted
 * @param violations       every violation of the current SHACL gate on a changed resource, one line
 *                         each, naming the resource; the resource was carried over all the same
 * @param notes            the lines the steps added
 * @param failure          why the dataset was not migrated, or {@code null}
 */
public record SchemaMigrationReport(String dataset, Outcome outcome, List<String> steps,
        List<String> changedResources, List<String> violations, List<String> notes, String failure) {

    /** What the migration did with a dataset. */
    public enum Outcome {
        /** Every step this daemon runs is recorded on the dataset already; nothing changed. */
        NOT_NEEDED,
        /** The dataset holds no data, so the due steps were recorded without running. */
        STAMPED,
        /** The due steps ran and were recorded, together in one transaction. */
        MIGRATED,
        /** The dataset is not yet in a form the steps apply to; left alone. */
        SKIPPED,
        /** The dataset records a step this daemon does not know; left alone, and refused on use. */
        UNKNOWN_STEPS,
        /**
         * The dataset holds data and lacks a step this daemon knows only as retired: only an earlier
         * version can migrate it. Left alone, and refused on use.
         */
        NEEDS_EARLIER_VERSION,
        /** The migration failed and rolled back; the dataset is unchanged and refused on use. */
        FAILED
    }

    /** Copies the lists. */
    public SchemaMigrationReport {
        Objects.requireNonNull(dataset, "dataset");
        Objects.requireNonNull(outcome, "outcome");
        steps = List.copyOf(steps);
        changedResources = List.copyOf(changedResources);
        violations = List.copyOf(violations);
        notes = List.copyOf(notes);
    }

    static SchemaMigrationReport of(String dataset, Outcome outcome, String failure) {
        return new SchemaMigrationReport(dataset, outcome, List.of(), List.of(), List.of(), List.of(), failure);
    }
}
