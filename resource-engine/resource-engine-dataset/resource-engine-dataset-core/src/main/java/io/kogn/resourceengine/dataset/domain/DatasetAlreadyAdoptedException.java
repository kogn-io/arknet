// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package io.kogn.resourceengine.dataset.domain;

import java.util.Objects;

import io.kogn.resourceengine.kernel.DatasetKey;

/**
 * Thrown when adoption names a dataset that is already registered.
 *
 * <p>Adoption is a one-time claim, not a way to take over. Letting a second caller adopt the same
 * dataset would silently give it a second label and a second set of anchors - two datasets, one
 * body of data, which is the very state adoption exists to make impossible. A caller that legitimately
 * works on this dataset from another place wants {@code dataset_attach_anchor} instead, which adds
 * an anchor to the existing registration rather than creating a rival one.</p>
 */
public class DatasetAlreadyAdoptedException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    private final transient DatasetKey datasetKey;

    /**
     * Creates the exception.
     *
     * @param datasetKey the dataset that is already registered to a dataset
     * @param label     the label of the dataset already holding it
     */
    public DatasetAlreadyAdoptedException(DatasetKey datasetKey, String label) {
        super("Dataset '" + Objects.requireNonNull(datasetKey, "datasetKey").value()
                + "' is already registered as dataset '" + Objects.requireNonNull(label, "label")
                + "', so it cannot be adopted again. If you work on that dataset from this location "
                + "too, attach your anchor to it with dataset_attach_anchor instead.");
        this.datasetKey = datasetKey;
    }

    /** @return the dataset that is already registered to a dataset */
    public DatasetKey datasetKey() {
        return datasetKey;
    }
}
