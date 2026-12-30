// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package io.kogn.resourceengine.dataset.application.port.in;

import io.kogn.resourceengine.dataset.domain.Anchor;
import io.kogn.resourceengine.dataset.domain.Dataset;
import io.kogn.resourceengine.dataset.domain.UnknownAnchorException;

/**
 * Driving port: resolve a client-supplied anchor to the dataset it belongs to.
 *
 * <p>Unknown or missing is a caller-visible error, never a silent default -
 * there is deliberately no "resolve or return empty" variant of this method, because a call site
 * that received an {@link java.util.Optional} would be tempted to invent exactly the kind of
 * fallback registered anchors remove.</p>
 *
 * <p>This is the port later store-addressing work will route every request through once the
 * anchor stops being a dataset-management-only concept and starts gating the store
 * itself - it is already the right shape here because the MCP adapter of this component needs it
 * today: {@link AttachAnchor} and {@link RenameDataset} both take a {@link
 * io.kogn.resourceengine.kernel.DatasetKey}, and an agent driving those tools addresses its own
 * dataset by the anchor from its call context, not by an id it has never been told.</p>
 */
public interface ResolveDataset {

    /**
     * Resolves {@code anchor} to the dataset it is registered with.
     *
     * @param anchor the anchor to resolve
     * @return the owning dataset
     * @throws UnknownAnchorException if {@code anchor} is not registered with any dataset
     */
    Dataset resolve(Anchor anchor);
}
