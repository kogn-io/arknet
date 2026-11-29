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
import io.kogn.rdf.terms.RDFTerm;
import io.kogn.rdf.terms.SimpleRdf;
import io.kogn.rdf.terms.Triple;
import io.kogn.rdf.terms.vocab.VocabRdf;
import io.kogn.rdf.terms.vocab.VocabXsd;

import de.hauschel.arknet.kernel.DisplayLocale;
import de.hauschel.arknet.persistence.SchemaMigrationStep;
import de.hauschel.arknet.persistence.SchemaMigrationSteps;
import de.hauschel.arknet.persistence.ShaclWriteGate;
import de.hauschel.arknet.uc.adapter.kogniordf.migration.UseCaseLiteralEdgesStep;
import de.hauschel.arknet.persistence.MappingTableStep;

/**
 * The migration step {@code 0420-use-case-literal-edges-dropped}: a literal as object of
 * {@code supportingRole} or {@code extensionStep} is dropped and reported. IRIs are spelled out as
 * v0.12.0 stored them.
 */
class UseCaseLiteralEdgesStepTest {

    /** Step 0900 with this context's part of the rename table, run after this step as the migration does. */
    private static final SchemaMigrationStep VOCABULARY_RENAMES = MappingTableStep.read("0900-vocabulary-renames",
            UseCaseLiteralEdgesStepTest.class.getClassLoader(), "META-INF/arknet/0900-vocabulary-renames-product-requirements.tsv");

    private static final String ARKREQ = "https://w3id.org/arknet/requirements#";
    private static final String SUPPORTING_ROLE = ARKREQ + "supportingRole";
    private static final String EXTENSION_STEP = ARKREQ + "extensionStep";

    private final RDF rdf = new SimpleRdf();
    private final SchemaMigrationStep step = new UseCaseLiteralEdgesStep();
    private final IRI useCase = rdf.createIRI("https://w3id.org/arknet/id/f21fa8b7-23f8-4395-9af5-40acf8dbba38");
    private final IRI extension = rdf.createIRI("https://w3id.org/arknet/id/952bdf8b-e8f0-48c7-a0de-63a99b52f55b");
    private final IRI mainStep = rdf.createIRI("https://w3id.org/arknet/id/11fa3957-6d1d-4c7c-b8ae-be2d5d2b17e6");
    private final IRI requirement = rdf.createIRI("https://w3id.org/arknet/id/09da3aaf-57f5-4335-a337-c9e17324ae4c");
    private final IRI role = rdf.createIRI("https://w3id.org/arknet/id/cc4c2420-a27b-437f-9109-a964067f92e8");
    private final IRI otherRole = rdf.createIRI("https://w3id.org/arknet/id/4b0e9e0f-7e0a-4f0c-8f43-0c5d7a1a9a11");
    private final List<String> notes = new ArrayList<>();

    private Graph legacyUseCase() {
        Graph content = rdf.createGraph();
        content.add(useCase, VocabRdf.TYPE, rdf.createIRI(ARKREQ + "UseCase"));
        content.add(useCase, rdf.createIRI("http://purl.org/dc/terms/identifier"), rdf.createLiteral("UC1"));
        content.add(useCase, rdf.createIRI("http://purl.org/dc/terms/title"), rdf.createLiteral("Track", "en"));
        content.add(useCase, rdf.createIRI(ARKREQ + "useCaseGoal"), rdf.createLiteral("Find it", "en"));
        content.add(useCase, rdf.createIRI(ARKREQ + "primaryRole"), role);
        content.add(useCase, rdf.createIRI("http://open-services.net/ns/rm#satisfies"), requirement);
        content.add(useCase, rdf.createIRI(SUPPORTING_ROLE), otherRole);
        content.add(useCase, rdf.createIRI(SUPPORTING_ROLE), rdf.createLiteral("Support clerk"));
        content.add(useCase, rdf.createIRI(EXTENSION_STEP), extension);
        content.add(useCase, rdf.createIRI(EXTENSION_STEP), rdf.createLiteral("2a. Unknown code", "en"));
        content.add(useCase, rdf.createIRI(ARKREQ + "mainStep"), mainStep);
        content.add(mainStep, VocabRdf.TYPE, rdf.createIRI(ARKREQ + "Step"));
        content.add(mainStep, rdf.createIRI(ARKREQ + "position"), rdf.createLiteral("1", VocabXsd.INTEGER));
        content.add(mainStep, rdf.createIRI(ARKREQ + "stepText"), rdf.createLiteral("Enter the code", "en"));
        content.add(mainStep, rdf.createIRI(ARKREQ + "stepRealises"), requirement);
        content.add(extension, VocabRdf.TYPE, rdf.createIRI(ARKREQ + "Step"));
        content.add(extension, rdf.createIRI(ARKREQ + "position"), rdf.createLiteral("1", VocabXsd.INTEGER));
        content.add(extension, rdf.createIRI(ARKREQ + "stepText"), rdf.createLiteral("Report it", "en"));
        return content;
    }

    private Set<RDFTerm> values(final Graph content, final String property) {
        return content.stream(useCase, rdf.createIRI(property), null).map(Triple::getObject)
                .collect(Collectors.toSet());
    }

    private static Set<Triple> triples(final Graph content) {
        return content.stream().map(Triple.class::cast).collect(Collectors.toSet());
    }

    @Test
    void theStepHasItsReservedId() {
        assertEquals("0420-use-case-literal-edges-dropped", step.id());
    }

    @Test
    void theStepIsRegisteredInTheMigrationIndexOfThisAdapter() {
        assertTrue(SchemaMigrationSteps.fromClasspath(getClass().getClassLoader()).ids().contains(step.id()),
                "META-INF/arknet/migration.index must list " + step.id());
    }

    @Test
    void literalsOnBothEdgesAreDroppedAndReportedWhileTheIriValuesStay() {
        // given
        Graph content = legacyUseCase();

        // when
        step.apply(new StepWork(content, notes));

        // then
        assertEquals(Set.of(otherRole), values(content, SUPPORTING_ROLE));
        assertEquals(Set.of(extension), values(content, EXTENSION_STEP));
        assertEquals(2, notes.size());
        assertTrue(notes.stream().allMatch(note -> note.startsWith("dropped, the object must be a resource")),
                notes::toString);
        assertTrue(notes.stream().anyMatch(note -> note.contains("Support clerk")), notes::toString);
        assertTrue(notes.stream().anyMatch(note -> note.contains("2a. Unknown code")), notes::toString);
    }

    @Test
    void theHealedUseCasePassesTheUseCaseGate() {
        // given
        Graph content = legacyUseCase();
        Graph references = rdf.createGraph();
        references.add(requirement, VocabRdf.TYPE, rdf.createIRI(ARKREQ + "FunctionalRequirement"));
        // the roles belong to the actor context, whose own part of the table renames them
        references.add(role, VocabRdf.TYPE, rdf.createIRI("https://w3id.org/arknet/actor#Role"));
        references.add(otherRole, VocabRdf.TYPE, rdf.createIRI("https://w3id.org/arknet/actor#Role"));
        List<ShaclWriteGate> gate = List.of(KognioRdfUseCaseRepositoryFactory.buildGate(DisplayLocale.DEFAULT));
        assertTrue(violationsOf(gate.getFirst(), content, references).stream()
                .anyMatch(violation -> violation.contains("supportingRole") || violation.contains("extensionStep")),
                "the legacy form must violate the gate before the step runs");

        // when
        step.apply(new StepWork(content, notes));
        VOCABULARY_RENAMES.apply(new StepWork(content, notes));

        // then
        assertEquals(List.of(), violationsOf(gate.getFirst(), content, references));
    }

    @Test
    void aSecondRunChangesNothing() {
        // given
        Graph content = legacyUseCase();
        step.apply(new StepWork(content, notes));
        Set<Triple> afterFirstRun = triples(content);
        notes.clear();

        // when
        step.apply(new StepWork(content, notes));

        // then
        assertEquals(afterFirstRun, triples(content));
        assertEquals(List.of(), notes);
    }

    private List<String> violationsOf(final ShaclWriteGate gate, final Graph content, final Graph references) {
        Set<RDFTerm> focus = Set.of(useCase, mainStep, extension);
        return gate.focusedViolations(content, references).stream()
                .filter(violation -> focus.contains(violation.focusNode()))
                .map(Object::toString)
                .toList();
    }
}
