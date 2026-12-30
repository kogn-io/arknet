// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package de.hauschel.arknet.report.application.port.out;

import io.kogn.resourceengine.kernel.DatasetKey;
import io.kogn.resourceengine.persistence.StoreSnapshot;

/**
 * Every statement of a dataset's model, read in one go. The digest and the raw view of the HTML
 * report are drawn from it, so a resource no model section claims is still shown.
 */
public interface StoreSnapshots {

    /**
     * @param datasetKey the dataset to read
     * @return the snapshot of the dataset's model
     */
    StoreSnapshot read(DatasetKey datasetKey);
}
