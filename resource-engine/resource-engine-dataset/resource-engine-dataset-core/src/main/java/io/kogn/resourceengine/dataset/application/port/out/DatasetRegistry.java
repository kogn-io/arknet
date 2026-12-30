// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package io.kogn.resourceengine.dataset.application.port.out;

import java.util.List;
import java.util.Optional;

import io.kogn.resourceengine.dataset.domain.Anchor;
import io.kogn.resourceengine.dataset.domain.AnchorAlreadyRegisteredException;
import io.kogn.resourceengine.dataset.domain.DuplicateDatasetLabelException;
import io.kogn.resourceengine.dataset.domain.Dataset;
import io.kogn.resourceengine.kernel.DatasetKey;
import io.kogn.resourceengine.dataset.domain.DatasetNotRegisteredException;
import io.kogn.resourceengine.dataset.domain.ResourceAlreadyExistsException;
import io.kogn.resourceengine.dataset.domain.StaleDatasetException;
import io.kogn.resourceengine.dataset.domain.UnattributedRegistrationConflictException;

/**
 * Driven port: persistence capability for the anchor-to-dataset registry itself.
 *
 * <p>Named after the capability ("register and look up datasets"), not after any technology.
 * Implementations live in adapter modules (e.g. an RDF-backed adapter writing into the reserved
 * registry dataset {@link DatasetKey#RESERVED_REGISTRY_DATASET}) and must not leak their mechanism
 * into this contract.</p>
 *
 * <p><strong>There is exactly one registry, so there is no routing parameter.</strong> Every
 * other dataset-scoped out-port takes a {@code DatasetKey} first parameter,
 * because those ports address one of many possible datasets. This port cannot: the
 * registry is what a caller consults <em>before</em> it knows which dataset it is
 * even talking to, and it lives permanently in the one reserved registry dataset,
 * not in a caller-selectable one. Passing a routing parameter here would be
 * meaningless - there is nothing left to route by.</p>
 *
 * <p><strong>Create vs. compare-and-update.</strong> Identity is opaque and minted once (see
 * {@link DatasetKey}), so "insert or replace by identity" is no longer a coherent single
 * operation: an identity either
 * already exists (an update) or it does not (a create). {@link #register} and
 * {@link #compareAndUpdate} therefore make that distinction explicit, and
 * there is no unconditional update: every correction to an
 * already-registered dataset goes through the compare-and-set guard, so a guarded write path can
 * never be bypassed by accident.</p>
 */
public interface DatasetRegistry {

    /**
     * Registers a brand-new dataset whose identity does not yet exist in the registry.
     *
     * @param dataset             the dataset to register (its own {@code description()}/
     *                            {@code defaultLanguage()} fields are ignored - see the
     *                            {@code description}/{@code descriptionLanguage}/
     *                            {@code defaultLanguage} parameters below)
     * @param description         the dataset's optional free-text description (issue #110), or
     *                            {@code null} for none
     * @param descriptionLanguage the BCP-47 language tag {@code description} is written in, or
     *                            {@code null} for a plain, untagged literal. Ignored if
     *                            {@code description} is {@code null}
     * @param defaultLanguage     the dataset's optional default display/write language, or
     *                            {@code null} for none
     * @param maintainedLanguages the BCP-47 tags of the languages this dataset undertakes to
     *                            maintain (kogn-io/arknet#412), or {@code null}/empty for none
     * @throws ResourceAlreadyExistsException  if a dataset with this identity already exists
     * @throws DuplicateDatasetLabelException  if another dataset already carries this dataset's
     *                                         label
     * @throws AnchorAlreadyRegisteredException if one of this dataset's anchors already belongs
     *                                         to a different dataset
     * @throws UnattributedRegistrationConflictException if the write lost a real store commit
     *                                         conflict that neither guard above explains - safe
     *                                         to retry against the same, unmodified {@code dataset}
     *                                         (see that exception's javadoc)
     * @throws RuntimeException if {@code dataset} violates a SHACL write constraint. The
     *                          concrete signal type is deliberately not fixed by this port: a
     *                          real implementation's {@code WriteConstraintViolationException}
     *                          lives in {@code resource-engine-persistence}, a module
     *                          {@code resource-engine-dataset-core} must not depend on.
     */
    void register(Dataset dataset, String description, String descriptionLanguage, String defaultLanguage,
            List<String> maintainedLanguages);

    /**
     * Finds the dataset a given anchor currently resolves to.
     *
     * <p>This is the lookup the whole component exists for: every request that needs to know
     * "which dataset am I in" ultimately goes through this method, directly or via
     * {@link io.kogn.resourceengine.dataset.application.port.in.ResolveDataset}.</p>
     *
     * @param anchor the anchor to resolve
     * @return the owning dataset if the anchor is registered, otherwise {@link Optional#empty()}
     */
    Optional<Dataset> findByAnchor(Anchor anchor);

    /**
     * Finds a dataset by its opaque identity.
     *
     * @param id the dataset identity to look up
     * @return the dataset if present, otherwise {@link Optional#empty()}
     */
    Optional<Dataset> findById(DatasetKey id);

    /**
     * Returns every dataset currently registered.
     *
     * @return all datasets, never {@code null}
     */
    List<Dataset> findAll();

    /**
     * Reads a dataset's current state together with its concurrency token:
     * state and token must come from one read,
     * or the token would already be stale by the time the caller observes it. Backs the read side
     * of the read-modify-write round trip {@link #compareAndUpdate} guards the write side of -
     * used by {@code dataset_attach_anchor} and {@code dataset_rename}.
     *
     * @param id the dataset identity to look up
     * @return the dataset and its current head, or {@link Optional#empty()} if no dataset with
     *         this identity is registered
     */
    Optional<CurrentDataset> findCurrentById(DatasetKey id);

    /**
     * A dataset's state paired with its current concurrency token, as read together by
     * {@link #findCurrentById}.
     *
     * @param dataset the dataset's current state
     * @param head    the concurrency token last observed for this dataset, or {@code null} if
     *                the dataset was never written through the shared write funnel
     */
    record CurrentDataset(Dataset dataset, RevisionToken head) {
    }

    /**
     * Replaces an existing dataset by identity, but only if its current concurrency token still
     * equals {@code expectedHead} - the compare-and-set guard against the lost-update race.
     *
     * @param expectedHead the {@link RevisionToken} the caller last observed for this dataset
     *                     (from {@link #findCurrentById}), or {@code null} if the caller expects
     *                     no token to exist yet
     * @param dataset      the dataset to store in place of the current one, if its token still
     *                     matches {@code expectedHead}
     * @throws DatasetNotRegisteredException       if no dataset with this identity is registered at
     *                                        all
     * @throws StaleDatasetException          if {@code expectedHead} no longer matches the
     *                                        registered dataset's current token - a concurrent
     *                                        write raced ahead
     * @throws DuplicateDatasetLabelException if the write would rename the dataset to a label
     *                                        already used by a different dataset
     * @throws AnchorAlreadyRegisteredException if the write would attach an anchor already
     *                                        belonging to a different dataset
     * @throws RuntimeException if {@code dataset} violates a SHACL write constraint. The
     *                          concrete signal type is deliberately not fixed by this port: a
     *                          real implementation's {@code WriteConstraintViolationException}
     *                          lives in {@code resource-engine-persistence}, a module
     *                          {@code resource-engine-dataset-core} must not depend on.
     */
    void compareAndUpdate(RevisionToken expectedHead, Dataset dataset);

    /**
     * Corrects a dataset's optional {@code dcterms:description}, {@code arkprj:defaultLanguage}
     * and/or {@code arkprj:maintainedLanguage}, but only if its current concurrency token still equals {@code
     * expectedHead} - the same compare-and-set guard {@link #compareAndUpdate} runs, sharing its
     * token: {@code RevisionToken} is per-<em>resource</em>, not per-predicate, so one head covers
     * {@code description} and {@code defaultLanguage} alike.
     *
     * <p><strong>A targeted patch, not a replace-by-identity.</strong> Unlike {@link
     * #compareAndUpdate}, this method never touches {@code dcterms:identifier}/{@code
     * arkprj:anchor} at all, and deletes only the existing {@code dcterms:description} literal
     * carrying the same language tag as {@code description} - every other language variant of the
     * description, and the dataset's label and anchors, survive completely untouched.
     * {@code maintainedLanguages} is the one field replaced wholesale rather than scoped: it is a
     * set, and a set is corrected by stating it, not by amending one member of it. See {@link
     * io.kogn.resourceengine.dataset.application.port.in.UpdateDataset}'s javadoc for why this could not
     * simply be a third field folded into {@link #compareAndUpdate}'s {@link Dataset} argument.</p>
     *
     * @param datasetKey          the dataset to correct
     * @param expectedHead        the {@link RevisionToken} the caller last observed for this
     *                            dataset, or {@code null} if the caller expects no token to exist
     *                            yet
     * @param description         the new description, or {@code null} to leave every existing
     *                            {@code dcterms:description} triple untouched
     * @param descriptionLanguage the BCP-47 language tag the new {@code description} is written
     *                            in, or {@code null} for a plain, untagged literal. Ignored if
     *                            {@code description} is {@code null}
     * @param defaultLanguage     the new default language, or {@code null} to leave the existing
     *                            {@code arkprj:defaultLanguage} untouched
     * @param maintainedLanguages the maintained language set to store in place of the current one,
     *                            or {@code null} to leave every existing {@code
     *                            arkprj:maintainedLanguage} triple untouched. An empty list is not
     *                            "unchanged" but "remove them all" - unlike {@code description},
     *                            a set has an explicit empty state a caller must be able to reach.
     *                            The pair invariant against {@code arkprj:defaultLanguage} is
     *                            policy and is enforced above this port, not here
     * @return the dataset's up-to-date state after the correction
     * @throws DatasetNotRegisteredException if no dataset with {@code datasetKey} is registered at all
     * @throws StaleDatasetException    if {@code expectedHead} no longer matches the registered
     *                                  dataset's current token - a concurrent write raced ahead
     */
    Dataset updateAttributes(DatasetKey datasetKey, RevisionToken expectedHead, String description,
            String descriptionLanguage, String defaultLanguage, List<String> maintainedLanguages);

    /**
     * Removes a dataset's registry entry completely: the dataset itself with every predicate it
     * carries - label, anchors, description in every language, default language and maintained
     * language set - and every anchor node it held. Afterwards none of its anchors resolves any
     * more, and its label is free for another dataset.
     *
     * <p>Unlike {@link #compareAndUpdate}, this is not guarded by a concurrency token: there is no
     * state the caller could have read stale that a delete would overwrite, only an entry that is
     * either still there or already gone.</p>
     *
     * @param datasetKey the dataset to remove
     * @throws DatasetNotRegisteredException if no dataset with {@code datasetKey} is registered
     */
    void delete(DatasetKey datasetKey);
}
