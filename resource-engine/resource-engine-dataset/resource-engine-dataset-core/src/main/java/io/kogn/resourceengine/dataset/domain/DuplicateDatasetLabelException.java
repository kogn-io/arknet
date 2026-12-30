// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package io.kogn.resourceengine.dataset.domain;

import io.kogn.resourceengine.kernel.DatasetKey;
import java.util.Objects;

/**
 * Thrown when a {@link Dataset#label} a caller tries to register or rename to is already used
 * by a different dataset.
 *
 * <p>Distinct from {@link AnchorAlreadyRegisteredException}: that one flags a collision on the
 * routing key (the anchor), this one flags a collision on the human-readable label a person
 * reads in a report or types when addressing a dataset by name. The label is
 * required to stay unique across datasets precisely because it - not the opaque
 * {@link DatasetKey} - is what a human is expected to recognise and type.</p>
 */
public class DuplicateDatasetLabelException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    private final transient String label;

    /**
     * Creates the exception.
     *
     * @param label the label that already labels a different dataset
     */
    public DuplicateDatasetLabelException(String label) {
        super("dataset label '" + Objects.requireNonNull(label, "label") + "' is already in use");
        this.label = label;
    }

    /** @return the label that already labels a different dataset */
    public String label() {
        return label;
    }
}
