// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package io.kogn.resourceengine.dataset.application.port.in;

import io.kogn.resourceengine.dataset.domain.Anchor;
import io.kogn.resourceengine.dataset.domain.AnchorAlreadyRegisteredException;
import io.kogn.resourceengine.dataset.domain.Dataset;
import io.kogn.resourceengine.dataset.domain.DatasetAlreadyAdoptedException;
import io.kogn.resourceengine.dataset.domain.DuplicateDatasetLabelException;
import io.kogn.resourceengine.dataset.domain.ResourceAlreadyExistsException;
import io.kogn.resourceengine.dataset.domain.UnattributedRegistrationConflictException;
import io.kogn.resourceengine.dataset.domain.UnknownDatasetException;
import io.kogn.resourceengine.kernel.DatasetKey;

/**
 * Driving port: register a dataset that <em>already exists</em> in the store, under an anchor the caller
 * presents.
 *
 * <p><strong>Why this is not {@link RegisterDataset} with an extra parameter.</strong> Registering
 * mints a fresh identity for a dataset that has no data yet; adopting takes an identity that
 * already exists - because a dataset is already sitting under it - and gives it the anchor and
 * label it never had. The two differ in exactly the thing that must not be got wrong: whether the
 * caller may choose the identity. Here it must, and that is only safe because the identity has to
 * name a dataset that is already in the store and not yet claimed.</p>
 *
 * <p><strong>What it is for.</strong> Before the registered-anchor model, a dataset id
 * was derived from its directory name ({@code slug(basename(git-common-dir))}), so datasets exist
 * under ids like {@code arknet} that no anchor points to. The server cannot repair this on its
 * own: the slug is not invertible, so it cannot know which directory {@code arknet} once meant,
 * and inventing an answer is exactly what registered anchors remove. Only the person at the
 * keyboard knows, and this port is how they say it - the anchor comes from the calling client as
 * usual, the dataset is named explicitly, keeping pre-existing ids as opaque values that gain the
 * anchors they were always reached by, without being renamed or migrated.</p>
 *
 * <p>It stays useful after that migration: a dataset restored from a backup onto a machine whose
 * registry does not know it is the same situation.</p>
 */
public interface AdoptDataset {

    /**
     * Registers the existing dataset {@code datasetKey}, reachable by {@code anchor}.
     *
     * @param datasetKey the identity of a dataset already present in the store, which becomes the
     *                  adopted dataset's identity unchanged
     * @param label     the dataset's human-readable name, unique across all datasets
     * @param anchor    the first anchor the adopted dataset becomes reachable by
     * @return the newly registered dataset, holding {@code datasetKey} as its identity
     * @throws UnknownDatasetException          if no such dataset exists in the store
     * @throws DatasetAlreadyAdoptedException   if a dataset is already registered for it
     * @throws AnchorAlreadyRegisteredException if {@code anchor} already belongs to a dataset
     * @throws DuplicateDatasetLabelException   if {@code label} is already taken
     * @throws ResourceAlreadyExistsException   if a registry entry for {@code datasetKey} appeared
     *                                        between the guards and the write by a path that
     *                                        bypasses them; a concurrent {@link #adopt} of the same
     *                                        dataset is turned away with
     *                                        {@link DatasetAlreadyAdoptedException} instead
     * @throws UnattributedRegistrationConflictException if the write keeps losing a real store
     *                                        commit conflict that none of the guards above can
     *                                        explain, across every retry attempt
     */
    Dataset adopt(DatasetKey datasetKey, String label, Anchor anchor);
}
