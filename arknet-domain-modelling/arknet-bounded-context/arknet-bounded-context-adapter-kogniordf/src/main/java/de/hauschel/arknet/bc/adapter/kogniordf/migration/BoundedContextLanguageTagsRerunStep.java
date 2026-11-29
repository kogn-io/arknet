// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package de.hauschel.arknet.bc.adapter.kogniordf.migration;

import java.util.List;
import java.util.Set;

import de.hauschel.arknet.persistence.SchemaMigration;
import de.hauschel.arknet.persistence.SchemaMigrationStep;

/**
 * Runs {@code 0250-bounded-context-language-tags} again on a dataset that recorded it in an earlier
 * migration. Before the migration read the project's default language from the project registry, it
 * looked for it in the project's own dataset, which never carries it: on every project with a
 * default language it left the texts untagged, reported "the project has no default language" and
 * was recorded as done. On a dataset where it runs in the same migration as this step, it has seen
 * the language already and this step does nothing; on a healed dataset it changes nothing either.
 */
public final class BoundedContextLanguageTagsRerunStep implements SchemaMigrationStep {

    static final String ID = "0284-bounded-context-language-tags-rerun";

    private final List<SchemaMigrationStep> earlier = List.of(new BoundedContextLanguageTagsStep());

    @Override
    public String id() {
        return ID;
    }

    @Override
    public void apply(final Work work) {
        apply(work, SchemaMigration.appliedSteps(work.tx()));
    }

    /**
     * @param work            the working copy of the dataset
     * @param recordedEarlier the step ids the dataset recorded before this migration
     */
    void apply(final Work work, final Set<String> recordedEarlier) {
        earlier.stream().filter(step -> recordedEarlier.contains(step.id())).forEach(step -> step.apply(work));
    }
}
