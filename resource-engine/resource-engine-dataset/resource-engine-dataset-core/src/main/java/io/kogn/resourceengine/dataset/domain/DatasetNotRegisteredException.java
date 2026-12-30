// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package io.kogn.resourceengine.dataset.domain;

import io.kogn.resourceengine.kernel.DatasetKey;
import java.util.Objects;

/**
 * Thrown when an operation refers to a {@link Dataset} identity the registry does not know.
 *
 * <p>An expected domain outcome (not a programming error): a caller may hold a
 * {@link DatasetKey} that was valid once but the dataset was never actually registered under it,
 * or that came from a different registry entirely. Driving adapters - e.g. the MCP tools -
 * translate it into a user-facing "unknown dataset" message rather than a stack trace.</p>
 */
public class DatasetNotRegisteredException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    private final transient DatasetKey id;

    /**
     * Creates the exception.
     *
     * @param id the dataset identity that was not found
     */
    public DatasetNotRegisteredException(DatasetKey id) {
        super("no dataset registered with id " + Objects.requireNonNull(id, "id").value());
        this.id = id;
    }

    /** @return the dataset identity that was not found */
    public DatasetKey id() {
        return id;
    }
}
