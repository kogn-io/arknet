// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package io.kogn.resourceengine.dataset.application.port.in;

import io.kogn.resourceengine.dataset.domain.DuplicateDatasetLabelException;
import io.kogn.resourceengine.dataset.domain.Dataset;
import io.kogn.resourceengine.kernel.DatasetKey;
import io.kogn.resourceengine.dataset.domain.DatasetNotRegisteredException;
import io.kogn.resourceengine.dataset.domain.StaleDatasetException;

/**
 * Driving port: change a dataset's human-readable label.
 *
 * <p>Backs the tool {@code dataset_rename}. Renaming never touches the dataset's identity or its
 * anchors (identity and label are deliberately separate) - it only replaces
 * the label a human reads and types. Renaming to the label the dataset already has is idempotent
 * and performs no write.</p>
 */
public interface RenameDataset {

    /**
     * Renames the dataset identified by {@code datasetKey}.
     *
     * @param datasetKey the dataset to rename
     * @param newLabel  the new label
     * @return the dataset with the new label (or unchanged, if {@code newLabel} equals the
     *         current one)
     * @throws DatasetNotRegisteredException       if no dataset is registered under {@code datasetKey}
     * @throws DuplicateDatasetLabelException if {@code newLabel} already labels a different
     *                                        dataset
     * @throws StaleDatasetException          if the underlying read-modify-write keeps losing
     *                                        the compare-and-set race against a concurrent writer
     *                                        across every retry attempt
     */
    Dataset rename(DatasetKey datasetKey, String newLabel);
}
