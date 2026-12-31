// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package io.kogn.resourceengine.resource.domain;

/**
 * A read got no consistent state, because writes changed what it read on every attempt. Nothing was
 * changed; the same call is expected to succeed once the writes have passed.
 */
public class ResourceReadConflictException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    /**
     * Creates the exception.
     *
     * @param message what happened and what to do
     * @param cause   the conflict the store reported
     */
    public ResourceReadConflictException(final String message, final Throwable cause) {
        super(message, cause);
    }
}
