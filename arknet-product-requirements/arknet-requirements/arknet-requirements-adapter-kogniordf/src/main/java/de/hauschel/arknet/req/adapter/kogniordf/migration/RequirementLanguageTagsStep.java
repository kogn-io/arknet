// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package de.hauschel.arknet.req.adapter.kogniordf.migration;

import java.util.List;
import java.util.Set;

import de.hauschel.arknet.persistence.LanguageTagging;
import de.hauschel.arknet.persistence.SchemaMigrationStep;

/**
 * Gives the untagged title, description and rationale of a requirement and the untagged text of
 * its acceptance criteria the project's default language; without one they stay and are reported
 * (see {@link LanguageTagging}). Older releases wrote these texts without a tag, and step
 * {@code 0000-legacy-layout} carries a literal criterion over into a criterion resource with its
 * text as it was, so the criteria it reshaped are healed here in the same run.
 */
public final class RequirementLanguageTagsStep implements SchemaMigrationStep {

    static final String ID = "0240-requirement-language-tags";

    private final LanguageTagging tagging = new LanguageTagging(
            Set.of(V0_12_0Iris.REQUIREMENT, V0_12_0Iris.FUNCTIONAL_REQUIREMENT,
                    V0_12_0Iris.NON_FUNCTIONAL_REQUIREMENT, V0_12_0Iris.ACCEPTANCE_CRITERION),
            List.of(V0_12_0Iris.TITLE, V0_12_0Iris.DESCRIPTION, V0_12_0Iris.RATIONALE, V0_12_0Iris.CRITERION_TEXT));

    @Override
    public String id() {
        return ID;
    }

    @Override
    public void apply(final Work work) {
        tagging.apply(work.content(), work.defaultLanguage()).forEach(work::note);
    }
}
