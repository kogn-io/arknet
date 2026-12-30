// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package io.kogn.resourceengine.dataset.domain;

import java.util.Objects;

import io.kogn.resourceengine.kernel.DatasetKey;

/**
 * Thrown by a {@link io.kogn.resourceengine.dataset.application.port.out.DatasetContents} implementation
 * when a dataset cannot be removed because a concurrent call still holds it open.
 *
 * <p>A store that tore down a dataset under an in-flight read or write would corrupt that call
 * rather than refuse it, so the store refuses the removal instead. The signal is technology
 * neutral on purpose: the core must not know which store raised it, only that the dataset is
 * still there.</p>
 */
public class DatasetInUseException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    private final transient DatasetKey datasetKey;

    /**
     * Creates the exception.
     *
     * @param datasetKey the dataset that is still held open
     * @param cause     the store's own refusal
     */
    public DatasetInUseException(DatasetKey datasetKey, Throwable cause) {
        super("Dataset '" + Objects.requireNonNull(datasetKey, "datasetKey").value()
                + "' is still in use by a concurrent call and was not removed.", cause);
        this.datasetKey = datasetKey;
    }

    /** @return the dataset that is still held open */
    public DatasetKey datasetKey() {
        return datasetKey;
    }
}
