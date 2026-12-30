// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package io.kogn.resourceengine.dataset.application.port.in;

import java.util.Optional;

import io.kogn.resourceengine.kernel.DatasetKey;
import io.kogn.resourceengine.dataset.domain.Dataset;

/**
 * Driving port: look up a dataset's current state by its opaque identity.
 *
 * <p>Distinct from {@link ResolveDataset}, which resolves a client-supplied anchor: a caller here
 * already holds a {@link DatasetKey} (typically from an anchor resolved earlier in the same call)
 * and wants the dataset's other attributes - today, its label. The gateway role the Borrowed
 * In-Port pattern grants an in-adapter of a neighbour bounded context is exactly this: the
 * store report
 * borrows this port to show a dataset's registered label instead of its raw id.</p>
 */
public interface FindDataset {

    /**
     * Finds a dataset by its opaque identity.
     *
     * @param id the dataset identity to look up
     * @return the dataset if registered, otherwise {@link Optional#empty()}
     */
    Optional<Dataset> findById(DatasetKey id);
}
