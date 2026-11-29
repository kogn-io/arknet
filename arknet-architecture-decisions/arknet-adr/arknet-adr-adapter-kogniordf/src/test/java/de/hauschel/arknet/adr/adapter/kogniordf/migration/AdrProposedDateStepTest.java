// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package de.hauschel.arknet.adr.adapter.kogniordf.migration;

import static de.hauschel.arknet.adr.adapter.kogniordf.migration.StepFixture.graph;
import static de.hauschel.arknet.adr.adapter.kogniordf.migration.StepFixture.record;
import static de.hauschel.arknet.adr.adapter.kogniordf.migration.StepFixture.run;
import static de.hauschel.arknet.adr.adapter.kogniordf.migration.StepFixture.triples;
import static de.hauschel.arknet.adr.adapter.kogniordf.migration.StepFixture.violations;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

import java.util.List;
import java.util.Set;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import io.kogn.rdf.terms.Graph;

/**
 * {@link AdrProposedDateStep}: a Proposed record that carries a decision date - written before the
 * date rule - loses the date; a decided record keeps its own.
 */
class AdrProposedDateStepTest {

    private static final String DATE = "adr:ADR-1 arkarch:decisionDate \"2026-01-05\"^^xsd:date .\n";

    private final AdrProposedDateStep step = new AdrProposedDateStep();

    @Test
    void theStepCarriesItsReservedId() {
        assertEquals("0120-adr-proposed-date", step.id());
    }

    @Test
    void aProposedRecordLosesItsDecisionDate() {
        // given
        Graph content = graph(record("ADR-1", "Proposed") + DATE);
        assertFalse(violations(content).isEmpty(), "the fixture must break ashapes:ADR-proposedUndated");

        // when
        List<String> notes = run(step, content);

        // then
        assertEquals(triples(graph(record("ADR-1", "Proposed"))), triples(content));
        assertEquals(List.of("ADR-1: removed the decision date 2026-01-05 of a Proposed decision"), notes);
        assertEquals(List.of(), violations(content));
    }

    @ParameterizedTest
    @ValueSource(strings = {"Accepted", "Rejected", "Deprecated"})
    void aDecidedRecordKeepsItsDecisionDate(String status) {
        // given
        String turtle = record("ADR-1", status) + DATE;
        Graph content = graph(turtle);

        // when
        List<String> notes = run(step, content);

        // then
        assertEquals(triples(graph(turtle)), triples(content));
        assertEquals(List.of(), notes);
    }

    @Test
    void aSecondRunChangesNothing() {
        // given
        Graph content = graph(record("ADR-1", "Proposed") + DATE + record("ADR-2", "Proposed"));
        run(step, content);
        Set<String> afterFirstRun = triples(content);

        // when
        List<String> notes = run(step, content);

        // then
        assertEquals(afterFirstRun, triples(content));
        assertEquals(List.of(), notes);
    }
}
