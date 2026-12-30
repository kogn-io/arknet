// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package io.kogn.resourceengine.dataset.domain;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import io.kogn.resourceengine.kernel.DatasetKey;

/**
 * Thrown when a dataset, registered or not, that still holds model resources or version
 * history is to be deleted without an explicit confirmation.
 *
 * <p>The other {@code *_delete} tools refuse while something still references the resource; a
 * dataset has no such outside reference - it is the outermost container - so the guard here is a
 * different one: the caller has to say, in a parameter of its own, that losing the model is
 * intended. The message states what would be lost, resource type by resource type plus the number
 * of version history entries, before anything is removed, so that confirmation is given knowing the size of it.
 * History counts: a dataset without a single model resource still needs the confirmation.</p>
 */
public class UnconfirmedDatasetDeletionException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    private final transient DatasetKey datasetKey;
    private final transient Map<String, Long> resourceCounts;
    private final long historyEntries;

    /**
     * Creates the exception for a registered dataset.
     *
     * @param dataset        the dataset that was asked to be deleted
     * @param resourceCounts how many model resources of which type the dataset holds,
     *                       possibly empty if only history is held
     * @param historyEntries how many entries the dataset's version history holds (publishes and
     *                       tombstones)
     */
    public UnconfirmedDatasetDeletionException(Dataset dataset, Map<String, Long> resourceCounts,
            long historyEntries) {
        this(Objects.requireNonNull(dataset, "dataset").id(), dataset.label(), resourceCounts, historyEntries);
    }

    /**
     * Creates the exception for an unregistered dataset.
     *
     * @param datasetKey     the dataset that was asked to be deleted
     * @param resourceCounts how many model resources of which type the dataset holds, possibly
     *                       empty if only history is held
     * @param historyEntries how many entries the dataset's version history holds (publishes and
     *                       tombstones)
     */
    public UnconfirmedDatasetDeletionException(DatasetKey datasetKey, Map<String, Long> resourceCounts,
            long historyEntries) {
        this(datasetKey, null, resourceCounts, historyEntries);
    }

    private UnconfirmedDatasetDeletionException(DatasetKey datasetKey, String label,
            Map<String, Long> resourceCounts, long historyEntries) {
        super(message(Objects.requireNonNull(datasetKey, "datasetKey"), label,
                Objects.requireNonNull(resourceCounts, "resourceCounts"), historyEntries));
        this.datasetKey = datasetKey;
        this.historyEntries = historyEntries;
        this.resourceCounts = Collections.unmodifiableMap(new LinkedHashMap<>(resourceCounts));
    }

    private static String message(DatasetKey datasetKey, String label, Map<String, Long> resourceCounts,
            long historyEntries) {
        String counts = Stream.concat(
                resourceCounts.entrySet().stream().map(entry -> entry.getValue() + " " + entry.getKey()),
                historyEntries > 0
                        ? Stream.of(historyEntries == 1 ? "1 history entry" : historyEntries + " history entries")
                        : Stream.empty())
                .collect(Collectors.joining(", "));
        String subject = label == null
                ? "The unregistered dataset '" + datasetKey.value() + "'"
                : "Dataset '" + label + "' (id: " + datasetKey.value() + ")";
        return subject + " still holds content that would be lost with it: " + counts
                + ". Nothing was deleted. Call dataset_delete again with confirm=true to delete it together "
                + "with them.";
    }

    /** @return the dataset that was asked to be deleted */
    public DatasetKey datasetKey() {
        return datasetKey;
    }

    /** @return how many entries the dataset's version history holds */
    public long historyEntries() {
        return historyEntries;
    }

    /** @return how many model resources of which type the dataset holds, in the order given */
    public Map<String, Long> resourceCounts() {
        return resourceCounts;
    }
}
