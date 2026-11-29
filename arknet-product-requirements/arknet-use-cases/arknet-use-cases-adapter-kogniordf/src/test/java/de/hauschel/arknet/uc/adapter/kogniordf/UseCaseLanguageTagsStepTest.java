// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package de.hauschel.arknet.uc.adapter.kogniordf;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

import org.junit.jupiter.api.Test;

import io.kogn.rdf.dataset.DatasetTx;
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
import de.hauschel.arknet.uc.adapter.kogniordf.migration.UseCaseLanguageTagsStep;
import de.hauschel.arknet.persistence.MappingTableStep;

/**
 * The migration step {@code 0230-use-case-language-tags} on a use case as older datasets hold it:
 * its texts and the texts of its steps without a language tag. IRIs are spelled out as v0.12.0
 * stored them, never read from the live vocabulary.
 */
class UseCaseLanguageTagsStepTest {

    /** Step 0900 with this context's part of the rename table, run after this step as the migration does. */
    private static final SchemaMigrationStep VOCABULARY_RENAMES = MappingTableStep.read("0900-vocabulary-renames",
            UseCaseLanguageTagsStepTest.class.getClassLoader(), "META-INF/arknet/0900-vocabulary-renames-product-requirements.tsv");

    private static final String ARKREQ = "https://w3id.org/arknet/requirements#";
    private static final String TITLE = "http://purl.org/dc/terms/title";
    private static final String GOAL = ARKREQ + "useCaseGoal";
    private static final String STEP_TEXT = ARKREQ + "stepText";
    private static final List<String> TEXT_FIELDS = List.of(TITLE, GOAL, ARKREQ + "designScope", ARKREQ + "trigger",
            ARKREQ + "useCasePrecondition", ARKREQ + "useCasePostcondition");

    private final RDF rdf = new SimpleRdf();
    private final SchemaMigrationStep step = new UseCaseLanguageTagsStep();
    private final IRI useCase = rdf.createIRI("https://w3id.org/arknet/id/f21fa8b7-23f8-4395-9af5-40acf8dbba38");
    private final IRI mainStep = rdf.createIRI("https://w3id.org/arknet/id/11fa3957-6d1d-4c7c-b8ae-be2d5d2b17e6");
    private final IRI extensionStep = rdf.createIRI("https://w3id.org/arknet/id/952bdf8b-e8f0-48c7-a0de-63a99b52f55b");
    private final IRI requirement = rdf.createIRI("https://w3id.org/arknet/id/09da3aaf-57f5-4335-a337-c9e17324ae4c");
    private final IRI role = rdf.createIRI("https://w3id.org/arknet/id/cc4c2420-a27b-437f-9109-a964067f92e8");
    private final List<String> notes = new ArrayList<>();

    private Graph legacyUseCase() {
        Graph content = rdf.createGraph();
        content.add(useCase, VocabRdf.TYPE, rdf.createIRI(ARKREQ + "UseCase"));
        content.add(useCase, rdf.createIRI("http://purl.org/dc/terms/identifier"), rdf.createLiteral("UC1"));
        for (String field : TEXT_FIELDS) {
            content.add(useCase, rdf.createIRI(field), rdf.createLiteral("Text of " + field));
        }
        content.add(useCase, rdf.createIRI(GOAL), rdf.createLiteral("Der Empfaenger erfaehrt, wo das Paket ist.", "de"));
        content.add(useCase, rdf.createIRI(ARKREQ + "primaryRole"), role);
        content.add(useCase, rdf.createIRI("http://open-services.net/ns/rm#satisfies"), requirement);
        content.add(useCase, rdf.createIRI(ARKREQ + "mainStep"), mainStep);
        content.add(useCase, rdf.createIRI(ARKREQ + "extensionStep"), extensionStep);
        step(content, mainStep, "The recipient enters the tracking code.");
        content.add(mainStep, rdf.createIRI(ARKREQ + "stepRealises"), requirement);
        step(content, extensionStep, "2a. Unknown code -> the system reports it and the use case ends.");
        return content;
    }

    private void step(final Graph content, final IRI subject, final String text) {
        content.add(subject, VocabRdf.TYPE, rdf.createIRI(ARKREQ + "Step"));
        content.add(subject, rdf.createIRI(ARKREQ + "position"), rdf.createLiteral("1", VocabXsd.INTEGER));
        content.add(subject, rdf.createIRI(STEP_TEXT), rdf.createLiteral(text));
    }

    @Test
    void theStepHasItsReservedId() {
        assertEquals("0230-use-case-language-tags", step.id());
    }

    @Test
    void theStepIsRegisteredInTheMigrationIndexOfThisAdapter() {
        assertTrue(SchemaMigrationSteps.fromClasspath(getClass().getClassLoader()).ids().contains(step.id()),
                "META-INF/arknet/migration.index must list " + step.id());
    }

    @Test
    void withADefaultLanguageTheUseCaseTextsAndStepTextsGetItsTag() {
        // given
        Graph content = legacyUseCase();

        // when
        step.apply(work(content, Optional.of("en")));

        // then
        for (String field : TEXT_FIELDS) {
            assertTrue(values(content, useCase, field).contains(rdf.createLiteral("Text of " + field, "en")), field);
        }
        assertEquals(Set.of(rdf.createLiteral("Text of " + GOAL, "en"),
                rdf.createLiteral("Der Empfaenger erfaehrt, wo das Paket ist.", "de")), values(content, useCase, GOAL));
        assertEquals(Set.of(rdf.createLiteral("The recipient enters the tracking code.", "en")),
                values(content, mainStep, STEP_TEXT));
        assertEquals(Set.of(rdf.createLiteral("2a. Unknown code -> the system reports it and the use case ends.", "en")),
                values(content, extensionStep, STEP_TEXT));
        assertEquals(List.of("tagged 6 literal(s) with @en", "tagged 2 literal(s) with @en"), notes);
    }

    @Test
    void withoutADefaultLanguageTheTextsStayUntaggedAndAreReported() {
        // given
        Graph content = legacyUseCase();
        Set<Triple> before = triples(content);

        // when
        step.apply(work(content, Optional.empty()));

        // then
        assertEquals(before, triples(content));
        assertEquals(8, notes.size());
        assertTrue(notes.stream().allMatch(note -> note.startsWith("left untagged")), notes::toString);
    }

    @Test
    void anUntaggedGoalBesideOneUnderTheDefaultLanguageIsDroppedAndReported() {
        // given
        Graph content = legacyUseCase();

        // when
        step.apply(work(content, Optional.of("de")));

        // then
        assertEquals(Set.of(rdf.createLiteral("Der Empfaenger erfaehrt, wo das Paket ist.", "de")),
                values(content, useCase, GOAL));
        assertTrue(notes.stream().anyMatch(note -> note.startsWith("dropped") && note.contains("Text of " + GOAL)),
                notes::toString);
    }

    @Test
    void theHealedUseCasePassesTheUseCaseGate() {
        // given
        Graph content = legacyUseCase();
        Graph references = rdf.createGraph();
        references.add(requirement, VocabRdf.TYPE, rdf.createIRI(ARKREQ + "FunctionalRequirement"));
        // the role belongs to the actor context, whose own part of the table renames it
        references.add(role, VocabRdf.TYPE, rdf.createIRI("https://w3id.org/arknet/actor#Role"));

        // when
        step.apply(work(content, Optional.of("en")));
        VOCABULARY_RENAMES.apply(work(content, Optional.of("en")));

        // then
        Set<RDFTerm> healed = Set.of(useCase, mainStep, extensionStep);
        List<ShaclWriteGate.Violation> violations = KognioRdfUseCaseRepositoryFactory.buildGate(DisplayLocale.DEFAULT)
                .focusedViolations(content, references).stream()
                .filter(violation -> healed.contains(violation.focusNode()))
                .toList();
        assertEquals(List.of(), violations);
    }

    @Test
    void aSecondRunChangesNothing() {
        // given
        Graph content = legacyUseCase();
        step.apply(work(content, Optional.of("en")));
        Set<Triple> afterFirstRun = triples(content);
        notes.clear();

        // when
        step.apply(work(content, Optional.of("en")));

        // then
        assertEquals(afterFirstRun, triples(content));
        assertEquals(List.of(), notes);
    }

    private Set<RDFTerm> values(final Graph content, final IRI subject, final String property) {
        return content.stream(subject, rdf.createIRI(property), null).map(Triple::getObject)
                .collect(Collectors.toSet());
    }

    private static Set<Triple> triples(final Graph content) {
        return content.stream().map(Triple.class::cast).collect(Collectors.toSet());
    }

    private SchemaMigrationStep.Work work(final Graph content, final Optional<String> defaultLanguage) {
        return new SchemaMigrationStep.Work() {
            @Override
            public Graph content() {
                return content;
            }

            @Override
            public DatasetTx tx() {
                throw new UnsupportedOperationException("the step reads no graph outside the content graph");
            }

            @Override
            public Optional<String> defaultLanguage() {
                return defaultLanguage;
            }

            @Override
            public void note(final String line) {
                notes.add(line);
            }
        };
    }
}
