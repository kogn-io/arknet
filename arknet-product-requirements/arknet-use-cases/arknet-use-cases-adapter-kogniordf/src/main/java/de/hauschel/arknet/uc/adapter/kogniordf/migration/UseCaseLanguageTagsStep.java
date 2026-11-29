// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package de.hauschel.arknet.uc.adapter.kogniordf.migration;

import java.util.List;
import java.util.Set;

import de.hauschel.arknet.persistence.LanguageTagging;
import de.hauschel.arknet.persistence.SchemaMigrationStep;

/**
 * Gives the untagged texts of a use case and of its main and extension steps the project's default
 * language; without one they stay and are reported (see {@link LanguageTagging}). Older datasets
 * hold use case texts without a tag.
 */
public final class UseCaseLanguageTagsStep implements SchemaMigrationStep {

    static final String ID = "0230-use-case-language-tags";

    private final LanguageTagging useCases = new LanguageTagging(Set.of(V0_12_0Iris.USE_CASE),
            List.of(V0_12_0Iris.TITLE, V0_12_0Iris.USE_CASE_GOAL, V0_12_0Iris.DESIGN_SCOPE, V0_12_0Iris.TRIGGER,
                    V0_12_0Iris.USE_CASE_PRECONDITION, V0_12_0Iris.USE_CASE_POSTCONDITION));
    private final LanguageTagging steps = new LanguageTagging(Set.of(V0_12_0Iris.STEP),
            List.of(V0_12_0Iris.STEP_TEXT));

    @Override
    public String id() {
        return ID;
    }

    @Override
    public void apply(final Work work) {
        useCases.apply(work.content(), work.defaultLanguage()).forEach(work::note);
        steps.apply(work.content(), work.defaultLanguage()).forEach(work::note);
    }
}
