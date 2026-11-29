// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package de.hauschel.arknet.adr.adapter.kogniordf.migration;

import java.util.List;
import java.util.Set;

import de.hauschel.arknet.persistence.LanguageTagging;
import de.hauschel.arknet.persistence.SchemaMigrationStep;

/**
 * Gives the untagged name, context and decision of a decision record, the untagged statement of
 * its consequences and the untagged name and rationale of its considered options the project's
 * default language; without one they stay and are reported (see {@link LanguageTagging}). Releases
 * before these fields became multilingual wrote them without a tag. The step runs on a record of
 * any status: only the tag changes, the text stays as stored.
 */
public final class AdrLanguageTagsStep implements SchemaMigrationStep {

    static final String ID = "0270-adr-language-tags";

    private final LanguageTagging tagging = new LanguageTagging(
            Set.of(V0_12_0Iris.ADR_TYPE, V0_12_0Iris.CONSEQUENCE_TYPE, V0_12_0Iris.CONSIDERED_OPTION_TYPE),
            List.of(V0_12_0Iris.NAME, V0_12_0Iris.ADR_CONTEXT, V0_12_0Iris.ADR_DECISION,
                    V0_12_0Iris.CONSEQUENCE_STATEMENT, V0_12_0Iris.OPTION_RATIONALE));

    @Override
    public String id() {
        return ID;
    }

    @Override
    public void apply(final Work work) {
        tagging.apply(work.content(), work.defaultLanguage()).forEach(work::note);
    }
}
