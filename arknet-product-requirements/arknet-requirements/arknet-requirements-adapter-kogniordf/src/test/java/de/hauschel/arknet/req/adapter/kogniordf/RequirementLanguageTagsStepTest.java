// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package de.hauschel.arknet.req.adapter.kogniordf;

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

import de.hauschel.arknet.kernel.DisplayLocale;
import de.hauschel.arknet.persistence.SchemaMigrationStep;
import de.hauschel.arknet.persistence.SchemaMigrationSteps;
import de.hauschel.arknet.req.adapter.kogniordf.migration.RequirementLanguageTagsStep;
import de.hauschel.arknet.persistence.MappingTableStep;

/**
 * The migration step {@code 0240-requirement-language-tags} on a requirement as older releases
 * stored it: title, description and rationale without a language tag, and a criterion resource
 * whose text step {@code 0000-legacy-layout} carried over from a literal criterion as it was,
 * untagged. IRIs are spelled out as v0.12.0 stored them, never read from the live vocabulary.
 */
class RequirementLanguageTagsStepTest {

    /** Step 0900 with this context's part of the rename table, run after this step as the migration does. */
    private static final SchemaMigrationStep VOCABULARY_RENAMES = MappingTableStep.read("0900-vocabulary-renames",
            RequirementLanguageTagsStepTest.class.getClassLoader(), "META-INF/arknet/0900-vocabulary-renames-product-requirements.tsv");

    private static final String ARKREQ = "https://w3id.org/arknet/requirements#";
    private static final String TITLE = "http://purl.org/dc/terms/title";
    private static final String DESCRIPTION = "http://purl.org/dc/terms/description";
    private static final String RATIONALE = ARKREQ + "rationale";
    private static final String CRITERION_TEXT = ARKREQ + "criterionText";
    private static final String TITLE_TEXT = "Track parcel";
    private static final String DESCRIPTION_TEXT = "The system shall show the current location of a parcel.";
    private static final String RATIONALE_TEXT = "Customers ask where their parcel is.";
    private static final String CRITERION_TEXT_VALUE = "The location is shown within a second.";

    private final RDF rdf = new SimpleRdf();
    private final SchemaMigrationStep step = new RequirementLanguageTagsStep();
    private final IRI requirement = rdf.createIRI("https://w3id.org/arknet/id/2b1c4e7a-3f0d-4a51-9c6e-8d2f1a0b7c34");
    private final IRI criterion = rdf.createIRI(requirement.getIRIString() + "#ac-1");
    private final List<String> notes = new ArrayList<>();

    private Graph legacyRequirement() {
        Graph content = rdf.createGraph();
        content.add(requirement, VocabRdf.TYPE, rdf.createIRI(ARKREQ + "FunctionalRequirement"));
        content.add(requirement, rdf.createIRI("http://purl.org/dc/terms/identifier"), rdf.createLiteral("FR-1"));
        content.add(requirement, rdf.createIRI(ARKREQ + "status"), rdf.createIRI(ARKREQ + "Proposed"));
        content.add(requirement, rdf.createIRI(TITLE), rdf.createLiteral(TITLE_TEXT));
        content.add(requirement, rdf.createIRI(DESCRIPTION), rdf.createLiteral(DESCRIPTION_TEXT));
        content.add(requirement, rdf.createIRI(RATIONALE), rdf.createLiteral(RATIONALE_TEXT));
        content.add(requirement, rdf.createIRI(ARKREQ + "acceptanceCriterion"), criterion);
        content.add(criterion, VocabRdf.TYPE, rdf.createIRI(ARKREQ + "AcceptanceCriterion"));
        content.add(criterion, rdf.createIRI(ARKREQ + "position"),
                rdf.createLiteral("1", rdf.createIRI("http://www.w3.org/2001/XMLSchema#integer")));
        content.add(criterion, rdf.createIRI(CRITERION_TEXT), rdf.createLiteral(CRITERION_TEXT_VALUE));
        return content;
    }

    @Test
    void theStepHasItsReservedId() {
        assertEquals("0240-requirement-language-tags", step.id());
    }

    @Test
    void theStepIsRegisteredInTheMigrationIndexOfThisAdapter() {
        assertTrue(SchemaMigrationSteps.fromClasspath(getClass().getClassLoader()).ids().contains(step.id()),
                "META-INF/arknet/migration.index must list " + step.id());
    }

    @Test
    void withADefaultLanguageEveryTextOfTheRequirementAndItsCriterionGetsItsTag() {
        // given
        Graph content = legacyRequirement();

        // when
        step.apply(work(content, Optional.of("de")));

        // then
        assertEquals(Set.of(rdf.createLiteral(TITLE_TEXT, "de")), values(content, requirement, TITLE));
        assertEquals(Set.of(rdf.createLiteral(DESCRIPTION_TEXT, "de")), values(content, requirement, DESCRIPTION));
        assertEquals(Set.of(rdf.createLiteral(RATIONALE_TEXT, "de")), values(content, requirement, RATIONALE));
        assertEquals(Set.of(rdf.createLiteral(CRITERION_TEXT_VALUE, "de")),
                values(content, criterion, CRITERION_TEXT));
        assertEquals(List.of("tagged 4 literal(s) with @de"), notes);
    }

    @Test
    void aNonFunctionalRequirementIsTaggedToo() {
        // given
        IRI nfr = rdf.createIRI("https://w3id.org/arknet/id/5e9d0c1b-7a2f-4b3e-8c6d-1f0a2b3c4d5e");
        Graph content = rdf.createGraph();
        content.add(nfr, VocabRdf.TYPE, rdf.createIRI(ARKREQ + "NonFunctionalRequirement"));
        content.add(nfr, rdf.createIRI(TITLE), rdf.createLiteral("Fast lookup"));

        // when
        step.apply(work(content, Optional.of("de")));

        // then
        assertEquals(Set.of(rdf.createLiteral("Fast lookup", "de")), values(content, nfr, TITLE));
    }

    @Test
    void withoutADefaultLanguageTheTextsStayUntaggedAndAreReported() {
        // given
        Graph content = legacyRequirement();
        Set<Triple> before = triples(content);

        // when
        step.apply(work(content, Optional.empty()));

        // then
        assertEquals(before, triples(content));
        assertEquals(4, notes.size());
        assertTrue(notes.stream().allMatch(note -> note.startsWith("left untagged")), notes::toString);
    }

    @Test
    void aTextAlreadyTaggedIsLeftAlone() {
        // given
        Graph content = rdf.createGraph();
        content.add(requirement, VocabRdf.TYPE, rdf.createIRI(ARKREQ + "FunctionalRequirement"));
        content.add(requirement, rdf.createIRI(TITLE), rdf.createLiteral(TITLE_TEXT, "en"));
        Set<Triple> before = triples(content);

        // when
        step.apply(work(content, Optional.of("de")));

        // then
        assertEquals(before, triples(content));
        assertEquals(List.of(), notes);
    }

    @Test
    void anUntaggedCriterionTextBesideOneUnderTheDefaultLanguageIsDroppedAndReported() {
        // given
        Graph content = legacyRequirement();
        content.add(criterion, rdf.createIRI(CRITERION_TEXT), rdf.createLiteral("Der Ort wird angezeigt.", "de"));

        // when
        step.apply(work(content, Optional.of("de")));

        // then
        assertEquals(Set.of(rdf.createLiteral("Der Ort wird angezeigt.", "de")),
                values(content, criterion, CRITERION_TEXT));
        assertTrue(notes.stream().anyMatch(note -> note.startsWith("dropped") && note.contains(CRITERION_TEXT_VALUE)),
                notes::toString);
    }

    @Test
    void theHealedRequirementPassesTheRequirementsGate() {
        // given
        Graph content = legacyRequirement();

        // when
        step.apply(work(content, Optional.of("de")));
        VOCABULARY_RENAMES.apply(work(content, Optional.of("de")));

        // then
        KognioRdfRequirementRepositoryFactory.buildGate(DisplayLocale.DEFAULT).enforce(content);
    }

    @Test
    void aSecondRunChangesNothing() {
        // given
        Graph content = legacyRequirement();
        step.apply(work(content, Optional.of("de")));
        Set<Triple> afterFirstRun = triples(content);
        notes.clear();

        // when
        step.apply(work(content, Optional.of("de")));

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
