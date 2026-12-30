// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package io.kogn.resourceengine.dataset.application.port.in;

import io.kogn.resourceengine.dataset.domain.Anchor;
import io.kogn.resourceengine.dataset.domain.AnchorAlreadyRegisteredException;
import io.kogn.resourceengine.dataset.domain.Dataset;
import io.kogn.resourceengine.kernel.DatasetKey;
import io.kogn.resourceengine.dataset.domain.DatasetNotRegisteredException;
import io.kogn.resourceengine.dataset.domain.StaleDatasetException;

/**
 * Driving port: attach a further anchor to an already-registered dataset.
 *
 * <p>Backs the tool {@code dataset_attach_anchor}. This is how a second git worktree, a further
 * IDE directory of the same checkout, or a copy at another location joins a dataset that already
 * exists, instead of being guessed or falling back to a default. Takes a
 * {@link DatasetKey}, not an anchor the caller wants to attach <em>to</em>: the caller resolved
 * that dataset via {@link ResolveDataset} against its own current anchor first, so this port
 * never has to disambiguate "which dataset does the caller mean".</p>
 *
 * <p>Attaching an anchor the dataset already has is idempotent and performs no write.</p>
 */
public interface AttachAnchor {

    /**
     * Attaches {@code anchor} to the dataset identified by {@code datasetKey}.
     *
     * @param datasetKey the dataset to extend
     * @param anchor    the anchor to attach
     * @return the dataset including the newly attached anchor (or unchanged, if already present)
     * @throws DatasetNotRegisteredException         if no dataset is registered under {@code
     *                                          datasetKey}
     * @throws AnchorAlreadyRegisteredException if {@code anchor} already belongs to a
     *                                          <em>different</em> dataset
     * @throws StaleDatasetException            if the underlying read-modify-write keeps losing
     *                                          the compare-and-set race against a concurrent
     *                                          writer across every retry attempt
     */
    Dataset attach(DatasetKey datasetKey, Anchor anchor);
}
