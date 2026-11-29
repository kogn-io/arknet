// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package de.hauschel.arknet.bc.adapter.kogniordf.migration;

import java.util.List;
import java.util.Set;

import de.hauschel.arknet.persistence.LanguageTagging;
import de.hauschel.arknet.persistence.SchemaMigrationStep;

/**
 * Gives the untagged name and domain vision of a bounded context the project's default language;
 * without one they stay and are reported (see {@link LanguageTagging}). Releases before both fields
 * became multilingual wrote them without a tag.
 */
public final class BoundedContextLanguageTagsStep implements SchemaMigrationStep {

    static final String ID = "0250-bounded-context-language-tags";

    private final LanguageTagging tagging = new LanguageTagging(Set.of(V0_12_0Iris.BOUNDED_CONTEXT),
            List.of(V0_12_0Iris.NAME, V0_12_0Iris.DOMAIN_VISION));

    @Override
    public String id() {
        return ID;
    }

    @Override
    public void apply(final Work work) {
        tagging.apply(work.content(), work.defaultLanguage()).forEach(work::note);
    }
}
