// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package de.hauschel.arknet.ul.adapter.kogniordf.migration;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Set;

import org.junit.jupiter.api.Test;

class TermSchemeEdgeRemovedStepTest {

    private static final String IN_SCHEME = "<http://www.w3.org/2004/02/skos/core#inScheme>";
    private static final String GLOSSARY = "<https://w3id.org/arknet/model/glossary>";

    private static String term(final int number, final boolean inScheme) {
        return "t:" + number + " a skos:Concept ; dct:identifier \"TERM-" + number + "\" ; skos:prefLabel \"Term"
                + number + "\"@en ; skos:definition \"A term.\"@en"
                + (inScheme ? " ; skos:inScheme " + GLOSSARY : "") + " .\n";
    }

    @Test
    void theEdgeIsRemovedFromEveryTermThatCarriesIt() {
        // given
        StepRun run = StepRun.on(term(1, true) + term(2, true) + term(3, true));

        // when
        run.apply(new TermSchemeEdgeRemovedStep());

        // then
        assertTrue(run.lines().stream().noneMatch(line -> line.contains(IN_SCHEME)));
        assertEquals(List.of("removed skos:inScheme from 3 terms"), run.notes());
    }

    @Test
    void theEdgeIsRemovedFromTheOneTermThatCarriesItAndTheOthersStayAsTheyAre() {
        // given
        StepRun run = StepRun.on(term(1, false) + term(2, true));
        StepRun untouched = StepRun.on(term(1, false) + term(2, false));

        // when
        run.apply(new TermSchemeEdgeRemovedStep());

        // then
        assertEquals(untouched.lines(), run.lines());
        assertEquals(List.of("removed skos:inScheme from 1 terms"), run.notes());
    }

    @Test
    void aSchemeNodeIsLeftInPlaceBecauseAStepRemovesNoResource() {
        // given
        StepRun run = StepRun.on(term(1, true) + GLOSSARY + " a skos:ConceptScheme .");

        // when
        run.apply(new TermSchemeEdgeRemovedStep());

        // then
        assertTrue(run.lines().stream().anyMatch(line -> line.startsWith(GLOSSARY + " ")));
    }

    @Test
    void theHealedFormMeetsTheShapes() {
        // given
        StepRun run = StepRun.on(term(1, true) + term(2, true));

        // when
        run.apply(new TermSchemeEdgeRemovedStep());

        // then
        assertEquals(List.of(), run.violations());
    }

    @Test
    void aSecondRunChangesNothing() {
        // given
        StepRun run = StepRun.on(term(1, true)).apply(new TermSchemeEdgeRemovedStep());
        Set<String> healed = run.lines();

        // when
        run.apply(new TermSchemeEdgeRemovedStep());

        // then
        assertEquals(healed, run.lines());
        assertEquals(1, run.notes().size());
    }
}
