// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package io.kogn.resourceengine.dataset.domain;

import java.util.Objects;

/**
 * Thrown when a caller names a dataset - by its opaque identity or by its label - that no
 * registered dataset carries.
 *
 * <p>Distinct from {@link DatasetNotRegisteredException}, which is about a {@link
 * io.kogn.resourceengine.kernel.DatasetKey} an operation already holds: here the caller typed a
 * reference that may be either an id or a label, and the message has to say so rather than claim
 * an id was looked up. It names {@code dataset_list} as the place to read the exact value from,
 * since a guessed reference is exactly what the dataset registry never acts on.</p>
 */
public class UnknownDatasetReferenceException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    private final String reference;

    /**
     * Creates the exception.
     *
     * @param reference the id or label that matched no registered dataset
     */
    public UnknownDatasetReferenceException(String reference) {
        super("No registered dataset has the id or label '" + Objects.requireNonNull(reference, "reference")
                + "'. dataset_list shows every registered dataset with its label and id, and the ids of "
                + "unregistered datasets, which dataset_delete accepts as well.");
        this.reference = reference;
    }

    /** @return the id or label that matched no registered dataset */
    public String reference() {
        return reference;
    }
}
