// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package io.kogn.resourceengine.dataset.application.port.out;

import io.kogn.resourceengine.dataset.domain.Dataset;

/**
 * Driven port: writes a dataset's own anchors and label into that dataset <em>itself</em>,
 * so the registry stays an index rebuildable from the datasets it indexes
 * rather than a single point of failure - a dataset restored from a backup carries its identity
 * with it, without the registry having to be restored in lockstep.
 *
 * <p><strong>Deliberately a second port, not a second method on {@link DatasetRegistry}.</strong>
 * A call through this port targets a different dataset than a call through
 * {@link DatasetRegistry} - the described one, not the reserved registry dataset. There is
 * therefore no shared transaction and no two-phase commit spanning both writes; folding them
 * into one method would suggest an atomicity this component cannot actually offer.</p>
 *
 * <p><strong>Ordering is binding, not incidental.</strong> The application service always calls
 * {@link DatasetRegistry} first, then this port: the registry is where a duplicate anchor is
 * detected, so it must be the one to reject a bad write before anything is written anywhere.
 * If {@link #describe} then fails, the registry entry is left standing without a matching
 * self-description - at that moment the registry is the authority on what is true, and the
 * inconsistency is transient: because {@link #describe} is called idempotently on every
 * successful registry write (registration, attaching an anchor, renaming), the very next
 * successful write to the same dataset re-describes it and the drift heals itself without any
 * dedicated repair step.</p>
 */
public interface DatasetSelfDescription {

    /**
     * Writes {@code dataset}'s current anchors and label into {@code dataset} itself,
     * replacing whatever self-description was written there before.
     *
     * @param dataset the dataset to describe, in the dataset itself
     */
    void describe(Dataset dataset);
}
