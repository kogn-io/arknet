// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package io.kogn.resourceengine.dataset.domain;

import io.kogn.resourceengine.kernel.DatasetKey;
import java.util.Objects;

/**
 * Thrown when an {@link Anchor} a caller tries to register or attach already belongs to a
 * dataset - possibly a different one than the caller intended.
 *
 * <p>This is the enforcement point for the anchor model's central invariant: an anchor belongs to
 * exactly one dataset. Two callers - or the same caller, twice, by mistake - registering the
 * same anchor for two different datasets would silently split a client's own history between
 * them; this exception makes that collision a loud, immediate rejection instead. The message
 * names both the offending anchor and the dataset that already owns it, so a caller can decide
 * whether to attach to the existing dataset instead of creating a new one.</p>
 */
public class AnchorAlreadyRegisteredException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    private final transient Anchor anchor;
    private final transient DatasetKey owner;

    /**
     * Creates the exception.
     *
     * @param anchor the anchor that already has an owner
     * @param owner  the dataset that already owns it
     */
    public AnchorAlreadyRegisteredException(Anchor anchor, DatasetKey owner) {
        super("anchor '" + Objects.requireNonNull(anchor, "anchor").value()
                + "' is already registered with dataset " + Objects.requireNonNull(owner, "owner").value());
        this.anchor = anchor;
        this.owner = owner;
    }

    /** @return the anchor that already has an owner */
    public Anchor anchor() {
        return anchor;
    }

    /** @return the dataset that already owns the anchor */
    public DatasetKey owner() {
        return owner;
    }
}
