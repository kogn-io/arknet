// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package de.hauschel.arknet.req.adapter.kogniordf.migration;

import java.util.List;
import java.util.Set;

import de.hauschel.arknet.persistence.LanguageTagging;
import de.hauschel.arknet.persistence.SchemaMigrationStep;

/**
 * Gives the untagged title and statement of a constraint the project's default language; without
 * one they stay and are reported (see {@link LanguageTagging}). Older releases wrote constraint
 * texts without a tag.
 */
public final class ConstraintLanguageTagsStep implements SchemaMigrationStep {

    static final String ID = "0210-constraint-language-tags";

    private final LanguageTagging tagging = new LanguageTagging(
            Set.of(V0_12_0Iris.CONSTRAINT, V0_12_0Iris.TECHNICAL_CONSTRAINT, V0_12_0Iris.BUSINESS_CONSTRAINT,
                    V0_12_0Iris.REGULATORY_CONSTRAINT),
            List.of(V0_12_0Iris.TITLE, V0_12_0Iris.CONSTRAINT_STATEMENT));

    @Override
    public String id() {
        return ID;
    }

    @Override
    public void apply(final Work work) {
        tagging.apply(work.content(), work.defaultLanguage()).forEach(work::note);
    }
}
