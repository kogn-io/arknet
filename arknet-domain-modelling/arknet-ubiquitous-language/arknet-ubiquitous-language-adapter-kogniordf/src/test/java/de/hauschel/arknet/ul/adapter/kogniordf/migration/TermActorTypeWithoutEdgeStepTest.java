// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package de.hauschel.arknet.ul.adapter.kogniordf.migration;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Set;

import org.junit.jupiter.api.Test;

class TermActorTypeWithoutEdgeStepTest {

    private static final String PLAIN_TERM = "t:1 a skos:Concept ; dct:identifier \"TERM-1\" ; "
            + "skos:prefLabel \"Customer\"@en ; skos:definition \"Who orders.\"@en .\n";
    private static final String ACTOR_FACET = "t:1 a proc:HumanActor , proc:Actor ; proc:actorRole \"buyer\" .\n";

    @Test
    void aTermNothingReferencesLosesItsActorTypesAndRole() {
        // given
        StepRun run = StepRun.on(PLAIN_TERM + ACTOR_FACET);

        // when
        run.apply(new TermActorTypeWithoutEdgeStep());

        // then
        assertEquals(StepRun.on(PLAIN_TERM).lines(), run.lines());
        assertEquals(List.of("removed the actor facet of TERM-1: "
                + "https://w3id.org/arknet/process#Actor, https://w3id.org/arknet/process#HumanActor, "
                + "https://w3id.org/arknet/process#actorRole \"buyer\""), run.notes());
    }

    @Test
    void glossaryEdgesOntoTheTermDoNotCountAsActorEdges() {
        // given
        String referrers = "t:2 a skos:Concept ; dct:identifier \"TERM-2\" ; skos:prefLabel \"Buyer\"@en ; "
                + "skos:definition \"A customer.\"@en ; skos:broader t:1 ; skos:related t:1 .\n"
                + "<https://example.org/bc/1> ddd:ubiquitousLanguageTerm t:1 ; ddd:delimitsTerm t:1 .\n"
                + "<https://example.org/req/1> req:usesTerm t:1 .\n"
                + "<https://example.org/adr/1> <https://w3id.org/arknet/architecture#usesTerm> t:1 .\n";
        StepRun run = StepRun.on(PLAIN_TERM + ACTOR_FACET + referrers);

        // when
        run.apply(new TermActorTypeWithoutEdgeStep());

        // then
        assertEquals(StepRun.on(PLAIN_TERM + referrers).lines(), run.lines());
        assertEquals(1, run.notes().size());
    }

    @Test
    void aTermARoleIsFilledByIsLeftUnchangedAndReported() {
        // given
        StepRun run = StepRun.on(PLAIN_TERM + ACTOR_FACET + "<https://example.org/role/1> a proc:Role ; "
                + "proc:filledBy t:1 .\n");
        Set<String> before = run.lines();

        // when
        run.apply(new TermActorTypeWithoutEdgeStep());

        // then
        assertEquals(before, run.lines());
        assertEquals(List.of("left TERM-1 unchanged: it carries an actor type and is referenced via "
                + "https://w3id.org/arknet/process#filledBy"), run.notes());
    }

    @Test
    void aTermWithoutAnActorTypeIsLeftAlone() {
        // given
        StepRun run = StepRun.on(PLAIN_TERM + "t:1 proc:actorRole \"buyer\" .\n");
        Set<String> before = run.lines();

        // when
        run.apply(new TermActorTypeWithoutEdgeStep());

        // then
        assertEquals(before, run.lines());
        assertTrue(run.notes().isEmpty());
    }

    @Test
    void aSecondRunChangesNothing() {
        // given
        StepRun run = StepRun.on(PLAIN_TERM + ACTOR_FACET).apply(new TermActorTypeWithoutEdgeStep());
        Set<String> healed = run.lines();

        // when
        run.apply(new TermActorTypeWithoutEdgeStep());

        // then
        assertEquals(healed, run.lines());
        assertEquals(1, run.notes().size());
    }

    @Test
    void theHealedFormMeetsTheGlossaryShapes() {
        // given
        StepRun run = StepRun.on(PLAIN_TERM + ACTOR_FACET);

        // when
        run.apply(new TermActorTypeWithoutEdgeStep());

        // then
        assertEquals(List.of(), run.violations());
    }
}
