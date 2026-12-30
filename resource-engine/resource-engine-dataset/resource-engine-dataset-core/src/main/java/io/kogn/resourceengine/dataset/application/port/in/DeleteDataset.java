// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package io.kogn.resourceengine.dataset.application.port.in;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

import io.kogn.resourceengine.dataset.domain.Anchor;
import io.kogn.resourceengine.dataset.domain.Dataset;
import io.kogn.resourceengine.dataset.domain.DatasetRetainedException;
import io.kogn.resourceengine.dataset.domain.OwnDatasetDeletionException;
import io.kogn.resourceengine.dataset.domain.UnconfirmedDatasetDeletionException;
import io.kogn.resourceengine.dataset.domain.UnknownDatasetReferenceException;
import io.kogn.resourceengine.kernel.DatasetKey;

/**
 * Driving port: remove a registered dataset completely - its anchors, its registry entry and the
 * whole model in it - or a dataset that no registry entry points to.
 *
 * <p>Backs the tool {@code dataset_delete}. Without it a dataset registered by mistake, or under a
 * wrong assumption, would stay registered forever.</p>
 *
 * <p><strong>Addressed by name, never by the caller's anchor.</strong> Every other writing dataset
 * tool acts on the dataset the call comes from. Deletion deliberately does not: the dataset is
 * named explicitly, by its id or its label, and the datasets that cannot be named are the
 * caller's own ({@link OwnDatasetDeletionException}) - every dataset any anchor of the call
 * resolves to. A call cannot delete the dataset it is working in by accident, because it cannot
 * delete it at all. A value that names no registered dataset but equals the id of an unregistered
 * dataset - exactly the ids {@code dataset_list} shows as adoptable - removes that dataset
 * directly; no registry entry exists for it, and none of the call's anchors can resolve to
 * it.</p>
 *
 * <p><strong>Registry first, dataset second.</strong> The two live in different datasets, and no
 * transaction spans both. Removing the registry entry first means the worst a failure in between
 * can leave behind is a dataset nobody points to - shown by {@code dataset_list} as an
 * unregistered dataset and removable by calling this port with its id - never a registered dataset
 * whose model is gone.</p>
 *
 * <p>The model's version history goes with the dataset. The registry entry is removed from the
 * registry dataset, which keeps no version history; no record that the dataset once existed is
 * written.</p>
 */
public interface DeleteDataset {

    /**
     * Deletes the registered dataset, or the unregistered dataset, named by {@code dataset}.
     *
     * <p>A registered dataset is looked up by id or label first; only if none matches is the value
     * compared with the ids of unregistered datasets. A dataset that holds model resources or
     * version history entries - history alone counts - is only removed when {@code confirmed}. Resources written
     * by another context between the count and the removal are not noticed: those contexts do not
     * take this port's per-dataset lock, so they are removed without the confirmation they would
     * have needed, and the answer reports what was found at the time of counting.</p>
     *
     * @param dataset       the dataset's opaque id or its label, or the id of an unregistered
     *                      dataset, exactly as {@code dataset_list} shows them
     * @param callerAnchors every anchor the call itself carries - a call can carry more than one,
     *                      e.g. a transport header and an explicit override - empty if it carries
     *                      none; only used to refuse deleting a dataset any of them resolves to,
     *                      never to pick the dataset to delete
     * @param confirmed     whether the caller explicitly accepts losing the model resources and
     *                      history entries the dataset still holds; irrelevant for one that holds none
     * @return what was deleted and what went with it
     * @throws UnknownDatasetReferenceException             if neither a registered dataset has this id or
     *                                             label nor an unregistered dataset this id,
     *                                             including when a concurrent call deleted the
     *                                             dataset first
     * @throws IllegalArgumentException            if {@code dataset} is blank, or is the id of one
     *                                             registered dataset and the label of another, or
     *                                             an unregistered dataset was registered by a
     *                                             concurrent call while it was being deleted
     * @throws OwnDatasetDeletionException         if any of {@code callerAnchors} belongs to the
     *                                             very dataset to be deleted
     * @throws UnconfirmedDatasetDeletionException if the dataset still holds model resources or
     *                                             history entries and {@code confirmed} is {@code false};
     *                                             nothing is removed
     * @throws DatasetRetainedException     if the dataset was not removed - held open by a
     *                                             concurrent call or failing to be removed for any
     *                                             other reason - after the registry entry of a
     *                                             registered dataset was already removed
     */
    Deletion delete(String dataset, List<Anchor> callerAnchors, boolean confirmed);

    /**
     * What a {@link #delete} removed.
     *
     * @param datasetKey            the removed dataset
     * @param registration          the dataset as it was registered just before its deletion, or
     *                              {@code null} if an unregistered dataset was removed - no registry
     *                              entry existed then
     * @param removedResources      how many model resources of which type the dataset held when
     *                              they were counted, empty if none
     * @param removedHistoryEntries how many entries the dataset's version history held when they
     *                              were counted
     */
    record Deletion(DatasetKey datasetKey, Dataset registration, Map<String, Long> removedResources,
            long removedHistoryEntries) {

        /** Validates and defensively copies, keeping the order of {@code removedResources}. */
        public Deletion {
            Objects.requireNonNull(datasetKey, "datasetKey");
            if (registration != null && !registration.id().equals(datasetKey)) {
                throw new IllegalArgumentException("The registration " + registration.id().value()
                        + " does not belong to the dataset " + datasetKey.value());
            }
            removedResources = Collections.unmodifiableMap(
                    new LinkedHashMap<>(Objects.requireNonNull(removedResources, "removedResources")));
        }

        /** @return the deletion of a registered dataset, with its registry entry */
        public static Deletion ofRegisteredDataset(Dataset dataset, Map<String, Long> removedResources,
                long removedHistoryEntries) {
            Objects.requireNonNull(dataset, "dataset");
            return new Deletion(dataset.id(), dataset, removedResources, removedHistoryEntries);
        }

        /** @return the deletion of a dataset that no registry entry pointed to */
        public static Deletion ofUnregisteredDataset(DatasetKey datasetKey, Map<String, Long> removedResources,
                long removedHistoryEntries) {
            return new Deletion(datasetKey, null, removedResources, removedHistoryEntries);
        }

        /** @return whether a registered dataset was deleted, not an unregistered dataset */
        public boolean registered() {
            return registration != null;
        }
    }
}
