// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package io.kogn.resourceengine.project.application.port.in;

import java.util.List;

import io.kogn.resourceengine.project.domain.Anchor;
import io.kogn.resourceengine.project.domain.AnchorAlreadyRegisteredException;
import io.kogn.resourceengine.project.domain.DefaultLanguageNotMaintainedException;
import io.kogn.resourceengine.project.domain.DuplicateProjectLabelException;
import io.kogn.resourceengine.project.domain.Project;
import io.kogn.resourceengine.project.domain.UnattributedRegistrationConflictException;

/**
 * Driving port: register a brand-new project with exactly one anchor.
 *
 * <p>Backs the tool {@code project_add}. A project cannot be registered without at least one
 * anchor - there is no "register now, attach an anchor later" path, because an anchorless
 * project would be unreachable the moment it exists (enforced by
 * {@link Project}'s own constructor). Adding further anchors to an already-registered project is
 * the job of {@link AttachAnchor}, not this port.</p>
 */
public interface RegisterProject {

    /**
     * Registers a new project.
     *
     * @param label              the project's human-readable, cross-project-unique name
     * @param anchor             the project's first anchor
     * @param description        the project's optional free-text description (issue #110), or
     *                           {@code null} for none
     * @param descriptionLanguage the BCP-47 language tag {@code description} is written in (e.g.
     *                           {@code "de"}), or {@code null} for a plain, untagged literal.
     *                           Ignored if {@code description} is {@code null}
     * @param defaultLanguage    the project's optional default display/write language, as a
     *                           BCP-47 tag, or {@code null} for none - the fallback a later call
     *                           that names no language is written and read under
     * @param maintainedLanguages the BCP-47 tags of the languages this project undertakes to
     *                           maintain its model in (kogn-io/arknet#412), or {@code null}/empty
     *                           to declare no such set. A commitment, not a fallback - see
     *                           {@link Project#maintainedLanguages()}
     * @return the newly registered project, including its minted identity
     * @throws AnchorAlreadyRegisteredException if {@code anchor} already belongs to a project
     * @throws DuplicateProjectLabelException   if {@code label} already labels a different
     *                                          project
     * @throws DefaultLanguageNotMaintainedException if {@code defaultLanguage} is not one of a
     *                                          non-empty {@code maintainedLanguages}
     * @throws UnattributedRegistrationConflictException if the write keeps losing a real store
     *                                          commit conflict that neither guard above explains,
     *                                          across every retry attempt (see that exception's
     *                                          javadoc - an expected-but-rare outcome, not a
     *                                          programming error)
     */
    Project register(String label, Anchor anchor, String description, String descriptionLanguage,
            String defaultLanguage, List<String> maintainedLanguages);
}
