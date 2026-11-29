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

/**
 * {@link AdrSupersedesDirectionStep}: a legacy {@code A arkarch:supersedes B} becomes
 * {@code B arkarch:supersededBy A} with B Superseded where B is Accepted, is dropped and reported
 * where B is not, and stays and is reported where it cannot be decided.
 */
class AdrSupersedesDirectionStepTest {

    private final AdrSupersedesDirectionStep step = new AdrSupersedesDirectionStep();

    @Test
    void theStepCarriesItsReservedId() {
        assertEquals("0110-adr-supersedes-direction", step.id());
    }

    @Test
    void anAcceptedTargetIsSupersededByTheLegacySuccessor() {
        // given
        Graph content = graph(record("ADR-1", "Accepted") + record("ADR-2", "Accepted")
                + "adr:ADR-2 arkarch:supersedes adr:ADR-1 .\n");

        // when
        List<String> notes = run(step, content);

        // then
        assertEquals(triples(graph(record("ADR-1", "Superseded") + record("ADR-2", "Accepted")
                + "adr:ADR-1 arkarch:supersededBy adr:ADR-2 .\n")), triples(content));
        assertEquals(List.of("ADR-2 supersedes ADR-1: reversed to ADR-1 supersededBy ADR-2, ADR-1 is now Superseded"),
                notes);
        assertEquals(List.of(), violations(content));
    }

    @Test
    void theDecisionDateOfTheSupersededTargetStays() {
        // given
        Graph content = graph(record("ADR-1", "Accepted") + record("ADR-2", "Accepted")
                + "adr:ADR-1 arkarch:decisionDate \"2026-01-05\"^^xsd:date .\n"
                + "adr:ADR-2 arkarch:supersedes adr:ADR-1 .\n");

        // when
        run(step, content);

        // then
        assertEquals(triples(graph(record("ADR-1", "Superseded") + record("ADR-2", "Accepted")
                + "adr:ADR-1 arkarch:decisionDate \"2026-01-05\"^^xsd:date .\n"
                + "adr:ADR-1 arkarch:supersededBy adr:ADR-2 .\n")), triples(content));
    }

    @ParameterizedTest
    @ValueSource(strings = {"Proposed", "Rejected", "Deprecated"})
    void aTargetThatIsNotAcceptedLosesTheEdgeAndIsReported(String status) {
        // given
        Graph content = graph(record("ADR-1", status) + record("ADR-2", "Accepted")
                + "adr:ADR-2 arkarch:supersedes adr:ADR-1 .\n");

        // when
        List<String> notes = run(step, content);

        // then
        assertEquals(triples(graph(record("ADR-1", status) + record("ADR-2", "Accepted"))), triples(content));
        assertEquals(List.of("ADR-2 supersedes ADR-1: dropped, ADR-1 is " + status
                + " and only an Accepted decision can be superseded"), notes);
        assertEquals(List.of(), violations(content));
    }

    @Test
    void aMissingTargetLeavesTheEdgeUnchangedAndIsReported() {
        // given
        String turtle = record("ADR-2", "Accepted") + "adr:ADR-2 arkarch:supersedes adr:ADR-1 .\n";
        Graph content = graph(turtle);

        // when
        List<String> notes = run(step, content);

        // then
        assertEquals(triples(graph(turtle)), triples(content));
        assertEquals(List.of("ADR-2 supersedes <https://example.org/project/adr/ADR-1>: left unchanged,"
                + " the superseded decision does not exist"), notes);
    }

    @Test
    void aChainHealsEveryLinkFromTheStatusesBeforeTheStep() {
        // given
        Graph content = graph(record("ADR-1", "Accepted") + record("ADR-2", "Accepted") + record("ADR-3", "Accepted")
                + "adr:ADR-3 arkarch:supersedes adr:ADR-2 .\n"
                + "adr:ADR-2 arkarch:supersedes adr:ADR-1 .\n");

        // when
        List<String> notes = run(step, content);

        // then
        assertEquals(triples(graph(record("ADR-1", "Superseded") + record("ADR-2", "Superseded")
                + record("ADR-3", "Accepted")
                + "adr:ADR-1 arkarch:supersededBy adr:ADR-2 .\n"
                + "adr:ADR-2 arkarch:supersededBy adr:ADR-3 .\n")), triples(content));
        assertEquals(2, notes.size());
        assertEquals(List.of(), violations(content));
    }

    @Test
    void anEdgeAlreadyPresentInTheNewDirectionIsNotWrittenTwice() {
        // given
        Graph content = graph(record("ADR-1", "Superseded") + record("ADR-2", "Accepted")
                + "adr:ADR-1 arkarch:supersededBy adr:ADR-2 .\n"
                + "adr:ADR-2 arkarch:supersedes adr:ADR-1 .\n");

        // when
        List<String> notes = run(step, content);

        // then
        assertEquals(triples(graph(record("ADR-1", "Superseded") + record("ADR-2", "Accepted")
                + "adr:ADR-1 arkarch:supersededBy adr:ADR-2 .\n")), triples(content));
        assertEquals(List.of("ADR-2 supersedes ADR-1: dropped, ADR-1 already records ADR-2 as its successor"), notes);
    }

    @Test
    void aSupersededTargetWithoutASuccessorGetsTheLegacySuccessor() {
        // given
        Graph content = graph(record("ADR-1", "Superseded") + record("ADR-2", "Accepted")
                + "adr:ADR-2 arkarch:supersedes adr:ADR-1 .\n");

        // when
        List<String> notes = run(step, content);

        // then
        assertEquals(triples(graph(record("ADR-1", "Superseded") + record("ADR-2", "Accepted")
                + "adr:ADR-1 arkarch:supersededBy adr:ADR-2 .\n")), triples(content));
        assertEquals(List.of("ADR-2 supersedes ADR-1: reversed to ADR-1 supersededBy ADR-2"), notes);
    }

    @Test
    void aTargetSupersededByAnotherDecisionLosesTheEdgeAndIsReported() {
        // given
        Graph content = graph(record("ADR-1", "Superseded") + record("ADR-2", "Accepted") + record("ADR-3", "Accepted")
                + "adr:ADR-1 arkarch:supersededBy adr:ADR-3 .\n"
                + "adr:ADR-2 arkarch:supersedes adr:ADR-1 .\n");

        // when
        List<String> notes = run(step, content);

        // then
        assertEquals(triples(graph(record("ADR-1", "Superseded") + record("ADR-2", "Accepted")
                + record("ADR-3", "Accepted") + "adr:ADR-1 arkarch:supersededBy adr:ADR-3 .\n")), triples(content));
        assertEquals(List.of("ADR-2 supersedes ADR-1: dropped, ADR-1 is already superseded by ADR-3"), notes);
    }

    @Test
    void twoLegacySuccessorsOfOneTargetStayUnchangedAndAreReported() {
        // given
        String turtle = record("ADR-1", "Accepted") + record("ADR-2", "Accepted") + record("ADR-3", "Accepted")
                + "adr:ADR-2 arkarch:supersedes adr:ADR-1 .\n"
                + "adr:ADR-3 arkarch:supersedes adr:ADR-1 .\n";
        Graph content = graph(turtle);

        // when
        List<String> notes = run(step, content);

        // then
        assertEquals(triples(graph(turtle)), triples(content));
        assertEquals(Set.of("ADR-2 supersedes ADR-1: left unchanged, ADR-1 has 2 legacy successors and keeps at most one",
                "ADR-3 supersedes ADR-1: left unchanged, ADR-1 has 2 legacy successors and keeps at most one"),
                Set.copyOf(notes));
    }

    @Test
    void aDecisionSupersedingItselfLosesTheEdgeAndIsReported() {
        // given
        Graph content = graph(record("ADR-1", "Accepted") + "adr:ADR-1 arkarch:supersedes adr:ADR-1 .\n");

        // when
        List<String> notes = run(step, content);

        // then
        assertEquals(triples(graph(record("ADR-1", "Accepted"))), triples(content));
        assertEquals(List.of("ADR-1 supersedes ADR-1: dropped, a decision cannot supersede itself"), notes);
    }

    @Test
    void aSecondRunChangesNothing() {
        // given
        Graph content = graph(record("ADR-1", "Accepted") + record("ADR-2", "Accepted") + record("ADR-3", "Proposed")
                + "adr:ADR-2 arkarch:supersedes adr:ADR-1 .\n"
                + "adr:ADR-2 arkarch:supersedes adr:ADR-3 .\n");
        run(step, content);
        Set<String> afterFirstRun = triples(content);

        // when
        List<String> notes = run(step, content);

        // then
        assertEquals(afterFirstRun, triples(content));
        assertEquals(List.of(), notes);
    }

    @Test
    void dataWithoutLegacyEdgesStaysUntouched() {
        // given
        String turtle = record("ADR-1", "Superseded") + record("ADR-2", "Accepted")
                + "adr:ADR-1 arkarch:supersededBy adr:ADR-2 .\n";
        Graph content = graph(turtle);

        // when
        List<String> notes = run(step, content);

        // then
        assertEquals(triples(graph(turtle)), triples(content));
        assertTrue(notes.isEmpty());
    }
}
