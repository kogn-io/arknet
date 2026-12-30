// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package io.kogn.resourceengine.dataset.domain;

import java.util.Objects;

/**
 * Thrown when a caller asks to delete the very dataset its own anchor resolves to.
 *
 * <p>A dataset is deleted by naming it, never implicitly through the anchor a call arrives with -
 * and the one dataset a caller must not be able to name is the one it is working in. A session
 * deleting its own dataset would cut the ground from under every following call it makes, which
 * then fails as "not registered" with nothing left to explain why. Deleting it from a session
 * anchored elsewhere is still possible; that is a deliberate act, not an accident of where the
 * agent happened to run.</p>
 */
public class OwnDatasetDeletionException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    private final transient Dataset dataset;

    /**
     * Creates the exception.
     *
     * @param dataset the dataset the caller's own anchor resolves to, and which it asked to delete
     */
    public OwnDatasetDeletionException(Dataset dataset) {
        super("Dataset '" + Objects.requireNonNull(dataset, "dataset").label() + "' (id: " + dataset.id().value()
                + ") is the dataset this call comes from, so it cannot be deleted from here. Delete it "
                + "from a session that is not anchored in it.");
        this.dataset = dataset;
    }

    /** @return the dataset the caller's own anchor resolves to */
    public Dataset dataset() {
        return dataset;
    }
}
