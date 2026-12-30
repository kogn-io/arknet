// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package io.kogn.resourceengine.dataset.domain;

import java.util.Objects;

import io.kogn.resourceengine.kernel.DatasetKey;

/**
 * Thrown when adoption names a dataset the store does not hold.
 *
 * <p>Adoption exists to attach an anchor to data that is already there; naming a dataset that is
 * not would create a registry entry pointing at nothing, and the caller would then write into a
 * freshly created empty dataset believing it had recovered its model. Rejecting the name outright
 * keeps that from looking like success. The message names {@code dataset_add} because a caller who
 * has no existing dataset does not want adoption at all - it wants a new dataset.</p>
 */
public class UnknownDatasetException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    private final transient DatasetKey datasetKey;

    /**
     * Creates the exception.
     *
     * @param datasetKey the dataset identity that is not present in the store
     */
    public UnknownDatasetException(DatasetKey datasetKey) {
        super("No dataset '" + Objects.requireNonNull(datasetKey, "datasetKey").value()
                + "' exists in the store, so there is nothing to adopt. dataset_list shows which "
                + "datasets are available for adoption. To start a new, empty dataset instead, use "
                + "dataset_add.");
        this.datasetKey = datasetKey;
    }

    /** @return the dataset identity that is not present in the store */
    public DatasetKey datasetKey() {
        return datasetKey;
    }
}
