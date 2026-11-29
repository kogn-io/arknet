// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package de.hauschel.arknet.actor.adapter.kogniordf.migration;

import java.util.List;
import java.util.Set;

import de.hauschel.arknet.persistence.LanguageTagging;
import de.hauschel.arknet.persistence.SchemaMigrationStep;

/**
 * Gives the untagged name and description of an actor or a role the project's default language;
 * without one they stay and are reported (see {@link LanguageTagging}). Older releases wrote both
 * without a tag.
 */
public final class ActorRoleLanguageTagsStep implements SchemaMigrationStep {

    static final String ID = "0220-actor-role-language-tags";

    private final LanguageTagging tagging = new LanguageTagging(
            Set.of(V0_12_0Iris.ACTOR, V0_12_0Iris.HUMAN_ACTOR, V0_12_0Iris.SYSTEM_ACTOR, V0_12_0Iris.LEGAL_ACTOR,
                    V0_12_0Iris.GROUP_ACTOR, V0_12_0Iris.ROLE),
            List.of(V0_12_0Iris.NAME, V0_12_0Iris.DESCRIPTION));

    @Override
    public String id() {
        return ID;
    }

    @Override
    public void apply(final Work work) {
        tagging.apply(work.content(), work.defaultLanguage()).forEach(work::note);
    }
}
