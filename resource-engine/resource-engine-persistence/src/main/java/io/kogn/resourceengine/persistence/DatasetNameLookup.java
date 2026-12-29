// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package io.kogn.resourceengine.persistence;

import java.util.Optional;

import io.kogn.rdf.dataset.hosting.DatasetId;
import io.kogn.rdf.dataset.hosting.DatasetLifecycle;

/**
 * Tells the human-readable name of the project a dataset belongs to. Where that name is recorded is
 * not known here; a {@link MigrationBackup} is labelled with it.
 */
@FunctionalInterface
public interface DatasetNameLookup {

    /**
     * @param lifecycle the lifecycle the dataset is open in; the caller holds no lease on it
     * @param id        the project dataset
     * @return the name, or empty if none is recorded
     */
    Optional<String> name(DatasetLifecycle lifecycle, DatasetId id);
}
