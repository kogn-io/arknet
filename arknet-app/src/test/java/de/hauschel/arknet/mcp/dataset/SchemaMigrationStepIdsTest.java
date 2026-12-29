// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package de.hauschel.arknet.mcp.dataset;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Set;

import org.junit.jupiter.api.Test;

import io.kogn.resourceengine.persistence.SchemaMigrationSteps;

/**
 * Pins the ids of the schema migration steps the daemon finds on its classpath. An id that reached a
 * release is frozen: a step whose index line or module goes missing would not run and nothing else
 * would turn red, and a new dataset would be stamped without it. A step added later extends this
 * list; an id of a released step never leaves it.
 *
 * <p>Every step up to v0.15.0 is retired: the steps up to v0.13.0 keep their code only at that tag,
 * {@code 0910-adr-legacy-supersedes-removed} at v0.15.0. A retired id that went missing from the
 * index would turn every dataset that recorded it into one carrying an unknown step, which the
 * daemon refuses - so the retired ids are pinned just as tightly as the running ones.</p>
 *
 * <p>No step runs today; a step added later runs, in the order of its id.</p>
 */
class SchemaMigrationStepIdsTest {

    private static final List<String> RETIRED_IDS = List.of(
            "0000-legacy-layout",
            "0110-adr-supersedes-direction",
            "0120-adr-proposed-date",
            "0130-adr-flat-consequences",
            "0210-constraint-language-tags",
            "0220-actor-role-language-tags",
            "0230-use-case-language-tags",
            "0240-requirement-language-tags",
            "0250-bounded-context-language-tags",
            "0260-term-language-tags",
            "0270-adr-language-tags",
            "0281-requirement-language-tags-rerun",
            "0282-actor-role-language-tags-rerun",
            "0283-use-case-language-tags-rerun",
            "0284-bounded-context-language-tags-rerun",
            "0285-term-language-tags-rerun",
            "0286-adr-language-tags-rerun",
            "0310-term-related-one-direction",
            "0320-term-scheme-edge-removed",
            "0330-term-actor-type-without-edge",
            "0340-context-relationship-duplicates-report",
            "0410-use-case-primary-role-report",
            "0420-use-case-literal-edges-dropped",
            "0510-subdomain-flat",
            "0900-vocabulary-renames",
            "0910-adr-legacy-supersedes-removed");

    private static final List<String> RUNNING_IDS = List.of();

    @Test
    void theDaemonRunsNoStepOfAReleaseUpToV0150() {
        // when
        List<String> found = SchemaMigrationSteps.fromClasspath(SchemaMigrationStepIdsTest.class.getClassLoader())
                .ids();

        // then
        assertThat(found).containsExactlyElementsOf(RUNNING_IDS);
    }

    @Test
    void theDaemonKnowsExactlyTheRetiredStepsOfItsReleases() {
        // when
        Set<String> found = SchemaMigrationSteps.fromClasspath(SchemaMigrationStepIdsTest.class.getClassLoader())
                .retired();

        // then
        assertThat(found).containsExactlyInAnyOrderElementsOf(RETIRED_IDS);
    }
}
