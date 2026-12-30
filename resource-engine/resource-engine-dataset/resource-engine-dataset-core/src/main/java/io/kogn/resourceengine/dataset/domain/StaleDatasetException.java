// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package io.kogn.resourceengine.dataset.domain;

import io.kogn.resourceengine.kernel.DatasetKey;
import java.util.Objects;

/**
 * Thrown when a read-modify-write round trip (e.g. {@code dataset_attach_anchor}, {@code
 * dataset_rename}) keeps losing the optimistic-concurrency race against other writers of the
 * same dataset (see
 * {@link io.kogn.resourceengine.dataset.application.port.out.DatasetRegistry#compareAndUpdate}) across
 * every retry attempt the application service allows.
 *
 * <p>An expected-but-rare domain outcome, not a programming error: sustained, high-frequency
 * concurrent writes to the very same dataset registration - the same lost-update race the other
 * three bounded contexts guard against on their own aggregates, applied here to the registry the
 * fourth, dataset, bounded context owns. Distinct from
 * {@link DatasetNotRegisteredException} - the dataset exists throughout, it is just never observed to
 * still match the caller's stale read for long enough to commit.</p>
 */
public class StaleDatasetException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    private final transient DatasetKey id;

    /**
     * Creates the exception.
     *
     * @param id the dataset identity whose update kept losing the race
     */
    public StaleDatasetException(DatasetKey id) {
        super("dataset " + Objects.requireNonNull(id, "id").value()
                + " could not be updated - it kept changing concurrently across every retry attempt");
        this.id = id;
    }

    /** @return the dataset identity whose update kept losing the race */
    public DatasetKey id() {
        return id;
    }
}
