// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package de.hauschel.arknet.report.application.port.out;

import java.util.Objects;
import java.util.Optional;

import io.kogn.resourceengine.kernel.DatasetKey;

/**
 * The registered label and description of a dataset, which the digest and the page headers name
 * instead of the raw dataset id.
 */
public interface DatasetLabels {

    /**
     * @param datasetKey the dataset
     * @return its label, or empty if the dataset is not registered; the headers then fall back to
     *         the raw id
     */
    Optional<DatasetLabel> find(DatasetKey datasetKey);

    /**
     * What the headers show of a dataset.
     *
     * @param label       the registered label
     * @param description the dataset's description, or {@code null} if it has none
     */
    record DatasetLabel(String label, String description) {

        /** Rejects a missing label. */
        public DatasetLabel {
            Objects.requireNonNull(label, "label");
        }
    }
}
