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
import de.hauschel.arknet.req.adapter.kogniordf.migration.ConstraintLanguageTagsStep;
import de.hauschel.arknet.persistence.MappingTableStep;

/**
 * The migration step {@code 0210-constraint-language-tags} on a constraint as older releases
 * stored it: title and statement without a language tag. IRIs are spelled out as v0.12.0 stored
 * them, never read from the live vocabulary.
 */
class ConstraintLanguageTagsStepTest {

    /** Step 0900 with this context's part of the rename table, run after this step as the migration does. */
    private static final SchemaMigrationStep VOCABULARY_RENAMES = MappingTableStep.read("0900-vocabulary-renames",
            ConstraintLanguageTagsStepTest.class.getClassLoader(), "META-INF/arknet/0900-vocabulary-renames-product-requirements.tsv");

    private static final String ARKREQ = "https://w3id.org/arknet/requirements#";
    private static final String TITLE = "http://purl.org/dc/terms/title";
    private static final String STATEMENT = ARKREQ + "constraintStatement";
    private static final String TITLE_TEXT = "EU hosting";
    private static final String STATEMENT_TEXT = "Parcel data must stay in the EU (regulator).";

    private final RDF rdf = new SimpleRdf();
    private final SchemaMigrationStep step = new ConstraintLanguageTagsStep();
    private final IRI constraint = rdf.createIRI("https://w3id.org/arknet/id/7cfb887e-9798-4e60-92a6-4bc400a5ead5");
    private final List<String> notes = new ArrayList<>();

    private Graph legacyConstraint() {
        Graph content = rdf.createGraph();
        content.add(constraint, VocabRdf.TYPE, rdf.createIRI(ARKREQ + "RegulatoryConstraint"));
        content.add(constraint, rdf.createIRI("http://purl.org/dc/terms/identifier"), rdf.createLiteral("RCON-1"));
        content.add(constraint, rdf.createIRI(TITLE), rdf.createLiteral(TITLE_TEXT));
        content.add(constraint, rdf.createIRI(STATEMENT), rdf.createLiteral(STATEMENT_TEXT));
        return content;
    }

    @Test
    void theStepHasItsReservedId() {
        assertEquals("0210-constraint-language-tags", step.id());
    }

    @Test
    void theStepIsRegisteredInTheMigrationIndexOfThisAdapter() {
        assertTrue(SchemaMigrationSteps.fromClasspath(getClass().getClassLoader()).ids().contains(step.id()),
                "META-INF/arknet/migration.index must list " + step.id());
    }

    @Test
    void withADefaultLanguageTitleAndStatementGetItsTag() {
        // given
        Graph content = legacyConstraint();

        // when
        step.apply(work(content, Optional.of("en")));

        // then
        assertEquals(Set.of(rdf.createLiteral(TITLE_TEXT, "en")), values(content, TITLE));
        assertEquals(Set.of(rdf.createLiteral(STATEMENT_TEXT, "en")), values(content, STATEMENT));
        assertEquals(List.of("tagged 2 literal(s) with @en"), notes);
    }

    @Test
    void withoutADefaultLanguageTheTextsStayUntaggedAndAreReported() {
        // given
        Graph content = legacyConstraint();
        Set<Triple> before = triples(content);

        // when
        step.apply(work(content, Optional.empty()));

        // then
        assertEquals(before, triples(content));
        assertEquals(2, notes.size());
        assertTrue(notes.stream().allMatch(note -> note.startsWith("left untagged")), notes::toString);
    }

    @Test
    void aTextAlreadyTaggedIsLeftAlone() {
        // given
        Graph content = rdf.createGraph();
        content.add(constraint, VocabRdf.TYPE, rdf.createIRI(ARKREQ + "TechnicalConstraint"));
        content.add(constraint, rdf.createIRI(TITLE), rdf.createLiteral(TITLE_TEXT, "de"));
        Set<Triple> before = triples(content);

        // when
        step.apply(work(content, Optional.of("en")));

        // then
        assertEquals(before, triples(content));
        assertEquals(List.of(), notes);
    }

    @Test
    void anUntaggedTextBesideOneUnderTheDefaultLanguageIsDroppedAndReported() {
        // given
        Graph content = legacyConstraint();
        content.add(constraint, rdf.createIRI(TITLE), rdf.createLiteral("EU hosting only", "en"));

        // when
        step.apply(work(content, Optional.of("en")));

        // then
        assertEquals(Set.of(rdf.createLiteral("EU hosting only", "en")), values(content, TITLE));
        assertTrue(notes.stream().anyMatch(note -> note.startsWith("dropped") && note.contains(TITLE_TEXT)),
                notes::toString);
    }

    @Test
    void theHealedConstraintPassesTheRequirementsGate() {
        // given
        Graph content = legacyConstraint();

        // when
        step.apply(work(content, Optional.of("en")));
        VOCABULARY_RENAMES.apply(work(content, Optional.of("en")));

        // then
        KognioRdfRequirementRepositoryFactory.buildGate(DisplayLocale.DEFAULT).enforce(content);
    }

    @Test
    void aSecondRunChangesNothing() {
        // given
        Graph content = legacyConstraint();
        step.apply(work(content, Optional.of("en")));
        Set<Triple> afterFirstRun = triples(content);
        notes.clear();

        // when
        step.apply(work(content, Optional.of("en")));

        // then
        assertEquals(afterFirstRun, triples(content));
        assertEquals(List.of(), notes);
    }

    private Set<RDFTerm> values(final Graph content, final String property) {
        return content.stream(constraint, rdf.createIRI(property), null).map(Triple::getObject)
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
