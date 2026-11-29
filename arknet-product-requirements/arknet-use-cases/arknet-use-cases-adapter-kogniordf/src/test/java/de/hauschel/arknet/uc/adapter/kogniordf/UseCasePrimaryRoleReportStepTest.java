// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package de.hauschel.arknet.uc.adapter.kogniordf;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

import org.junit.jupiter.api.Test;

import io.kogn.rdf.terms.Graph;
import io.kogn.rdf.terms.IRI;
import io.kogn.rdf.terms.RDF;
import io.kogn.rdf.terms.SimpleRdf;
import io.kogn.rdf.terms.Triple;
import io.kogn.rdf.terms.vocab.VocabRdf;

import de.hauschel.arknet.persistence.SchemaMigrationStep;
import de.hauschel.arknet.persistence.SchemaMigrationSteps;
import de.hauschel.arknet.uc.adapter.kogniordf.migration.UseCasePrimaryRoleReportStep;

/**
 * The migration step {@code 0410-use-case-primary-role-report}: a use case without a primary role is
 * left as it is and reported. IRIs are spelled out as v0.12.0 stored them.
 */
class UseCasePrimaryRoleReportStepTest {

    private static final String ARKREQ = "https://w3id.org/arknet/requirements#";
    private static final String IDENTIFIER = "http://purl.org/dc/terms/identifier";

    private final RDF rdf = new SimpleRdf();
    private final SchemaMigrationStep step = new UseCasePrimaryRoleReportStep();
    private final IRI withoutRole = rdf.createIRI("https://w3id.org/arknet/id/f21fa8b7-23f8-4395-9af5-40acf8dbba38");
    private final IRI withRole = rdf.createIRI("https://w3id.org/arknet/id/11fa3957-6d1d-4c7c-b8ae-be2d5d2b17e6");
    private final IRI role = rdf.createIRI("https://w3id.org/arknet/id/cc4c2420-a27b-437f-9109-a964067f92e8");
    private final List<String> notes = new ArrayList<>();

    private Graph content() {
        Graph content = rdf.createGraph();
        content.add(withoutRole, VocabRdf.TYPE, rdf.createIRI(ARKREQ + "UseCase"));
        content.add(withoutRole, rdf.createIRI(IDENTIFIER), rdf.createLiteral("UC7"));
        content.add(withRole, VocabRdf.TYPE, rdf.createIRI(ARKREQ + "UseCase"));
        content.add(withRole, rdf.createIRI(IDENTIFIER), rdf.createLiteral("UC8"));
        content.add(withRole, rdf.createIRI(ARKREQ + "primaryRole"), role);
        return content;
    }

    private static Set<Triple> triples(final Graph content) {
        return content.stream().map(Triple.class::cast).collect(Collectors.toSet());
    }

    @Test
    void theStepHasItsReservedId() {
        assertEquals("0410-use-case-primary-role-report", step.id());
    }

    @Test
    void theStepIsRegisteredInTheMigrationIndexOfThisAdapter() {
        assertTrue(SchemaMigrationSteps.fromClasspath(getClass().getClassLoader()).ids().contains(step.id()),
                "META-INF/arknet/migration.index must list " + step.id());
    }

    @Test
    void aUseCaseWithoutAPrimaryRoleIsLeftUnchangedAndReportedByItsCode() {
        // given
        Graph content = content();
        Set<Triple> before = triples(content);

        // when
        step.apply(new StepWork(content, notes));

        // then
        assertEquals(before, triples(content));
        assertEquals(List.of("left unchanged, the use case has no primary role: UC7"), notes);
    }

    @Test
    void aUseCaseWithoutACodeIsReportedByItsIri() {
        // given
        Graph content = rdf.createGraph();
        content.add(withoutRole, VocabRdf.TYPE, rdf.createIRI(ARKREQ + "UseCase"));

        // when
        step.apply(new StepWork(content, notes));

        // then
        assertEquals(List.of("left unchanged, the use case has no primary role: " + withoutRole.ntriplesString()),
                notes);
    }

    @Test
    void aUseCaseWithAPrimaryRoleProducesNoLine() {
        // given
        Graph content = rdf.createGraph();
        content.add(withRole, VocabRdf.TYPE, rdf.createIRI(ARKREQ + "UseCase"));
        content.add(withRole, rdf.createIRI(ARKREQ + "primaryRole"), role);

        // when
        step.apply(new StepWork(content, notes));

        // then
        assertEquals(List.of(), notes);
    }

    @Test
    void aSecondRunReportsTheSameAndChangesNothing() {
        // given
        Graph content = content();
        step.apply(new StepWork(content, notes));
        Set<Triple> afterFirstRun = triples(content);
        List<String> firstNotes = List.copyOf(notes);
        notes.clear();

        // when
        step.apply(new StepWork(content, notes));

        // then
        assertEquals(afterFirstRun, triples(content));
        assertEquals(firstNotes, notes);
    }
}
