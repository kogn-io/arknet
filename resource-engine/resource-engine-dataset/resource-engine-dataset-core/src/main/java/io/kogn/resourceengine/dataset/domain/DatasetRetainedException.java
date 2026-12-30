// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package io.kogn.resourceengine.dataset.domain;

import java.util.Objects;

import io.kogn.resourceengine.kernel.DatasetKey;

/**
 * Thrown when a dataset, registered or not, could not be removed - because
 * a concurrent call still held the dataset open, or because removing it failed for another reason.
 *
 * <p>Deleting a registered dataset runs registry first, dataset second, and the two live in
 * different datasets with no transaction spanning both. This is the one state that order can leave
 * behind: the dataset is no longer registered, and its model sits in the store as an unregistered
 * dataset. Deleting an unregistered dataset directly can fail the same way, with nothing else
 * changed. Either way the message says what is left and how to finish the job: call
 * {@code dataset_delete} with the dataset id.</p>
 *
 * <p>The store's own refusal is attached as a suppressed exception, not as the cause: the MCP
 * layer renders the deepest exception of a cause chain, and that one names the dataset only, not
 * the registry entry that is already gone.</p>
 */
public class DatasetRetainedException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    private final transient DatasetKey datasetKey;

    /**
     * Creates the exception for a dataset whose registry entry is already gone.
     *
     * @param dataset the dataset whose registry entry is gone but which itself remains
     * @param failure the store's refusal or failure to remove the dataset
     */
    public DatasetRetainedException(Dataset dataset, RuntimeException failure) {
        this(Objects.requireNonNull(dataset, "dataset").id(), dataset.label(), failure);
    }

    /**
     * Creates the exception for a dataset that was removed directly, without a registry entry.
     *
     * @param datasetKey the dataset that remains
     * @param failure   the store's refusal or failure to remove the dataset
     */
    public DatasetRetainedException(DatasetKey datasetKey, RuntimeException failure) {
        this(datasetKey, null, failure);
    }

    private DatasetRetainedException(DatasetKey datasetKey, String label, RuntimeException failure) {
        super(message(Objects.requireNonNull(datasetKey, "datasetKey"), label,
                Objects.requireNonNull(failure, "failure")));
        this.datasetKey = datasetKey;
        addSuppressed(failure);
    }

    private static String message(DatasetKey datasetKey, String label, RuntimeException failure) {
        String subject = label == null
                ? "The unregistered dataset '" + datasetKey.value() + "'"
                : "Dataset '" + label + "' is no longer registered, but its data (id: " + datasetKey.value() + ")";
        String shown = label == null ? "" : " dataset_list now shows it as an unregistered dataset.";
        return subject + " " + reason(failure) + " and was kept." + shown + " To remove it, call dataset_delete "
                + "with the dataset id '" + datasetKey.value() + "' again (add confirm=true if it still holds content).";
    }

    private static String reason(RuntimeException failure) {
        return failure instanceof DatasetInUseException
                ? "is still in use by a concurrent call"
                : "could not be removed (" + failure.getMessage() + ")";
    }

    /** @return the dataset that remains, as {@code dataset_delete} takes it */
    public DatasetKey datasetKey() {
        return datasetKey;
    }
}
