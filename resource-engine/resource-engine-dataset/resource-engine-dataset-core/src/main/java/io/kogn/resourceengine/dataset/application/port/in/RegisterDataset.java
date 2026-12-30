// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package io.kogn.resourceengine.dataset.application.port.in;

import java.util.List;

import io.kogn.resourceengine.dataset.domain.Anchor;
import io.kogn.resourceengine.dataset.domain.AnchorAlreadyRegisteredException;
import io.kogn.resourceengine.dataset.domain.Dataset;
import io.kogn.resourceengine.dataset.domain.DefaultLanguageNotMaintainedException;
import io.kogn.resourceengine.dataset.domain.DuplicateDatasetLabelException;
import io.kogn.resourceengine.dataset.domain.UnattributedRegistrationConflictException;

/**
 * Driving port: register a brand-new dataset with exactly one anchor.
 *
 * <p>Backs the tool {@code dataset_add}. A dataset cannot be registered without at least one
 * anchor - there is no "register now, attach an anchor later" path, because an anchorless
 * dataset would be unreachable the moment it exists (enforced by
 * {@link Dataset}'s own constructor). Adding further anchors to an already-registered dataset is
 * the job of {@link AttachAnchor}, not this port.</p>
 */
public interface RegisterDataset {

    /**
     * Registers a new dataset.
     *
     * @param label              the dataset's human-readable name, unique across all datasets
     * @param anchor             the dataset's first anchor
     * @param description        the dataset's optional free-text description (issue #110), or
     *                           {@code null} for none
     * @param descriptionLanguage the BCP-47 language tag {@code description} is written in (e.g.
     *                           {@code "de"}), or {@code null} for a plain, untagged literal.
     *                           Ignored if {@code description} is {@code null}
     * @param defaultLanguage    the dataset's optional default display/write language, as a
     *                           BCP-47 tag, or {@code null} for none - the fallback a later call
     *                           that names no language is written and read under
     * @param maintainedLanguages the BCP-47 tags of the languages this dataset undertakes to
     *                           maintain its model in (kogn-io/arknet#412), or {@code null}/empty
     *                           to declare no such set. A commitment, not a fallback - see
     *                           {@link Dataset#maintainedLanguages()}
     * @return the newly registered dataset, including its minted identity
     * @throws AnchorAlreadyRegisteredException if {@code anchor} already belongs to a dataset
     * @throws DuplicateDatasetLabelException   if {@code label} already labels a different
     *                                          dataset
     * @throws DefaultLanguageNotMaintainedException if {@code defaultLanguage} is not one of a
     *                                          non-empty {@code maintainedLanguages}
     * @throws UnattributedRegistrationConflictException if the write keeps losing a real store
     *                                          commit conflict that neither guard above explains,
     *                                          across every retry attempt (see that exception's
     *                                          javadoc - an expected-but-rare outcome, not a
     *                                          programming error)
     */
    Dataset register(String label, Anchor anchor, String description, String descriptionLanguage,
            String defaultLanguage, List<String> maintainedLanguages);
}
