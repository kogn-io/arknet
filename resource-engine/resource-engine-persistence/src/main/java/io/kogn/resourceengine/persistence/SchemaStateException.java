// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package io.kogn.resourceengine.persistence;

/**
 * A project dataset is not on the schema state of this daemon - a migration step is missing on it,
 * or it records one this daemon does not know - so it is neither read nor written. The message names
 * the dataset, the steps, the daemon version and where the reason is logged.
 */
public class SchemaStateException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    /**
     * @param message what is wrong and what to do
     */
    public SchemaStateException(String message) {
        super(message);
    }
}
