// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package de.hauschel.arknet.ul.adapter.kogniordf.migration;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Set;

import org.junit.jupiter.api.Test;

class TermRelatedOneDirectionStepTest {

    private static final String RELATED = "<http://www.w3.org/2004/02/skos/core#related>";

    private static String term(final int number, final String label) {
        return "t:" + number + " a skos:Concept ; dct:identifier \"TERM-" + number + "\" ; skos:prefLabel \""
                + label + "\"@en ; skos:definition \"A " + label + ".\"@en .\n";
    }

    private static String edge(final int from, final int to) {
        return "<https://example.org/term/" + from + "> " + RELATED + " <https://example.org/term/" + to + ">";
    }

    @Test
    void aPairRelatedBothWaysKeepsTheEdgeOfTheLowerNumber() {
        // given
        StepRun run = StepRun.on(term(1, "Order") + term(2, "Invoice") + "t:1 skos:related t:2 . t:2 skos:related t:1 .");

        // when
        run.apply(new TermRelatedOneDirectionStep());

        // then
        assertTrue(run.lines().contains(edge(1, 2)));
        assertFalse(run.lines().contains(edge(2, 1)));
        assertEquals(List.of("kept TERM-1 skos:related TERM-2, removed the reverse edge TERM-2 skos:related TERM-1"),
                run.notes());
    }

    @Test
    void theRunningNumberDecidesNotTheTextOfTheCode() {
        // given: TERM-10 sorts before TERM-9 as text
        StepRun run = StepRun.on(term(9, "Order") + term(10, "Invoice")
                + "t:9 skos:related t:10 . t:10 skos:related t:9 .");

        // when
        run.apply(new TermRelatedOneDirectionStep());

        // then
        assertTrue(run.lines().contains(edge(9, 10)));
        assertFalse(run.lines().contains(edge(10, 9)));
    }

    @Test
    void aChainOfThreeHealsEachPairOnItsOwn() {
        // given
        StepRun run = StepRun.on(term(1, "Order") + term(2, "Invoice") + term(3, "Payment")
                + "t:1 skos:related t:2 . t:2 skos:related t:1 . t:2 skos:related t:3 . t:3 skos:related t:2 .");

        // when
        run.apply(new TermRelatedOneDirectionStep());

        // then
        Set<String> lines = run.lines();
        assertTrue(lines.contains(edge(1, 2)) && lines.contains(edge(2, 3)));
        assertFalse(lines.contains(edge(2, 1)) || lines.contains(edge(3, 2)));
        assertEquals(2, run.notes().size());
    }

    @Test
    void aOneSidedEdgeAndASelfEdgeAreLeftAlone() {
        // given
        StepRun run = StepRun.on(term(1, "Order") + term(2, "Invoice")
                + "t:2 skos:related t:1 . t:1 skos:related t:1 .");
        Set<String> before = run.lines();

        // when
        run.apply(new TermRelatedOneDirectionStep());

        // then
        assertEquals(before, run.lines());
        assertEquals(List.of(), run.notes());
    }

    @Test
    void theOldFormBreaksTheShapeAndTheHealedFormMeetsIt() {
        // given
        StepRun run = StepRun.on(term(1, "Order") + term(2, "Invoice") + "t:1 skos:related t:2 . t:2 skos:related t:1 .");
        List<String> before = run.violations();

        // when
        run.apply(new TermRelatedOneDirectionStep());

        // then
        assertTrue(before.stream().anyMatch(violation -> violation.contains("in one direction only")),
                "the shape must reject the pair, got: " + before);
        assertEquals(List.of(), run.violations());
    }

    @Test
    void aSecondRunChangesNothing() {
        // given
        StepRun run = StepRun.on(term(1, "Order") + term(2, "Invoice") + "t:1 skos:related t:2 . t:2 skos:related t:1 .")
                .apply(new TermRelatedOneDirectionStep());
        Set<String> healed = run.lines();
        int notes = run.notes().size();

        // when
        run.apply(new TermRelatedOneDirectionStep());

        // then
        assertEquals(healed, run.lines());
        assertEquals(notes, run.notes().size());
    }
}
