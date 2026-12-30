// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package io.kogn.resourceengine.dataset.domain;

import io.kogn.resourceengine.kernel.DatasetKey;
import java.util.Objects;

/**
 * Thrown when {@link io.kogn.resourceengine.dataset.application.port.out.DatasetRegistry#register} is
 * called with an identity that already exists in the registry.
 *
 * <p>On the {@code dataset_add} path this is a programming-error signal, not an expected domain
 * outcome: there, a {@link DatasetKey} is minted once, freshly, by the application service (a
 * UUID, never reused - see {@link DatasetKey}'s Javadoc for why it is not a
 * {@link io.kogn.resourceengine.kernel.ResourceIdFactory}-minted {@code ResourceId}), so it should
 * only fire there if something outside that normal path collides with an already-registered
 * identity. On the {@code dataset_adopt} path, {@code datasetKey} is caller-chosen, not minted, but
 * {@code DatasetService#adopt} checks it under the per-dataset lock: two {@code dataset_adopt}
 * calls naming the same dataset run one after the other, and the second is turned away with
 * {@code DatasetAlreadyAdoptedException}. This exception is therefore only reachable there when a
 * registry entry for the dataset is written by something that does not take that lock - another
 * {@code DatasetService} instance or a direct {@code DatasetRegistry} caller - between the guards
 * and the write. See {@code DatasetService#adopt}'s javadoc for how the retry that precedes this
 * exception turns a raw commit conflict into this well-attributed signal (issue #174).</p>
 */
public class ResourceAlreadyExistsException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    private final transient DatasetKey id;

    /**
     * Creates the exception.
     *
     * @param id the dataset identity that already exists
     */
    public ResourceAlreadyExistsException(DatasetKey id) {
        super("dataset " + Objects.requireNonNull(id, "id").value() + " already exists in the registry");
        this.id = id;
    }

    /** @return the dataset identity that already exists */
    public DatasetKey id() {
        return id;
    }
}
