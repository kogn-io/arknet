// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package de.hauschel.arknet.adr.adapter.kogniordf.migration;

import static de.hauschel.arknet.adr.adapter.kogniordf.migration.StepFixture.graph;
import static de.hauschel.arknet.adr.adapter.kogniordf.migration.StepFixture.record;
import static de.hauschel.arknet.adr.adapter.kogniordf.migration.StepFixture.run;
import static de.hauschel.arknet.adr.adapter.kogniordf.migration.StepFixture.triples;
import static de.hauschel.arknet.adr.adapter.kogniordf.migration.StepFixture.violations;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Set;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import io.kogn.rdf.terms.Graph;

import de.hauschel.arknet.persistence.SchemaMigrationSteps;

/**
 * {@link AdrFlatConsequencesStep}: the flat consequences and alternatives text a release before the
 * structured children wrote leaves every decision record, whatever its status, and each removed text
 * reaches the report in full; nothing else of the record changes.
 */
class AdrFlatConsequencesStepTest {

    private static final String CONSEQUENCES = "Faster reads.\n\nMore disk space.";
    private static final String ALTERNATIVES = "Keep the old layout.";

    private final AdrFlatConsequencesStep step = new AdrFlatConsequencesStep();

    @Test
    void theStepCarriesItsReservedId() {
        assertEquals("0130-adr-flat-consequences", step.id());
    }

    @Test
    void theStepIsRegisteredInTheAdaptersMigrationIndex() {
        assertTrue(SchemaMigrationSteps.fromClasspath(getClass().getClassLoader()).ids().contains(step.id()),
                "META-INF/arknet/migration.index must name " + step.id());
    }

    @Test
    void anAcceptedRecordLosesBothFlatFieldsAndTheReportKeepsTheirText() {
        // given
        Graph content = graph(record("ADR-1", "Accepted") + flat("ADR-1", "", ""));

        // when
        List<String> notes = run(step, content);

        // then
        assertEquals(triples(graph(record("ADR-1", "Accepted"))), triples(content));
        assertEquals(List.of(
                "ADR-1: removed the flat adrConsequences text: " + CONSEQUENCES,
                "ADR-1: removed the flat adrAlternatives text: " + ALTERNATIVES), notes);
        assertEquals(List.of(), violations(content));
    }

    @ParameterizedTest
    @ValueSource(strings = {"Proposed", "Superseded", "Rejected", "Deprecated"})
    void aRecordOfAnyOtherStatusLosesThemAsWell(String status) {
        // given
        Graph content = graph(record("ADR-1", status) + flat("ADR-1", "", ""));

        // when
        List<String> notes = run(step, content);

        // then
        assertEquals(triples(graph(record("ADR-1", status))), triples(content));
        assertEquals(2, notes.size());
    }

    @Test
    void everyLanguageVariantIsReportedOnItsOwnLineWithItsTag() {
        // given
        Graph content = graph(record("ADR-1", "Accepted") + flat("ADR-1", "@en", "@en")
                + "adr:ADR-1 arkarch:adrConsequences \"Schnellere Lesezugriffe.\"@de .\n");

        // when
        List<String> notes = run(step, content);

        // then
        assertEquals(triples(graph(record("ADR-1", "Accepted"))), triples(content));
        assertEquals(List.of(
                "ADR-1: removed the flat adrConsequences text @en: " + CONSEQUENCES,
                "ADR-1: removed the flat adrConsequences text @de: Schnellere Lesezugriffe.",
                "ADR-1: removed the flat adrAlternatives text @en: " + ALTERNATIVES), notes);
    }

    @Test
    void recordsAreReportedInTheOrderOfTheirNodes() {
        // given
        Graph content = graph(record("ADR-1", "Accepted") + flat("ADR-1", "", "")
                + record("ADR-2", "Accepted") + flat("ADR-2", "", "")
                + record("ADR-3", "Accepted") + flat("ADR-3", "", ""));

        // when
        List<String> notes = run(step, content);

        // then
        assertEquals(triples(graph(record("ADR-1", "Accepted") + record("ADR-2", "Accepted")
                + record("ADR-3", "Accepted"))), triples(content));
        assertEquals(List.of(
                "ADR-1: removed the flat adrConsequences text: " + CONSEQUENCES,
                "ADR-2: removed the flat adrConsequences text: " + CONSEQUENCES,
                "ADR-3: removed the flat adrConsequences text: " + CONSEQUENCES,
                "ADR-1: removed the flat adrAlternatives text: " + ALTERNATIVES,
                "ADR-2: removed the flat adrAlternatives text: " + ALTERNATIVES,
                "ADR-3: removed the flat adrAlternatives text: " + ALTERNATIVES), notes);
        assertEquals(List.of(), violations(content));
    }

    @Test
    void aNodeThatIsNoDecisionRecordKeepsTheFieldAndIsReported() {
        // given
        String turtle = "adr:note-1 arkarch:adrConsequences \"" + ALTERNATIVES + "\" .\n";
        Graph content = graph(turtle);

        // when
        List<String> notes = run(step, content);

        // then
        assertEquals(triples(graph(turtle)), triples(content));
        assertEquals(List.of("<https://example.org/project/adr/note-1>: kept the flat adrConsequences"
                + " of a node that is no decision record"), notes);
    }

    @Test
    void aSecondRunChangesNothing() {
        // given
        Graph content = graph(record("ADR-1", "Accepted") + flat("ADR-1", "", "") + record("ADR-2", "Proposed"));
        run(step, content);
        Set<String> afterFirstRun = triples(content);

        // when
        List<String> notes = run(step, content);

        // then
        assertEquals(afterFirstRun, triples(content));
        assertEquals(List.of(), notes);
    }

    /** Both flat fields of {@code code}, each with the given language suffix ({@code ""} for none). */
    private static String flat(String code, String consequencesLanguage, String alternativesLanguage) {
        return "adr:" + code + " arkarch:adrConsequences \"\"\"" + CONSEQUENCES + "\"\"\"" + consequencesLanguage
                + " ; arkarch:adrAlternatives \"" + ALTERNATIVES + "\"" + alternativesLanguage + " .\n";
    }
}
