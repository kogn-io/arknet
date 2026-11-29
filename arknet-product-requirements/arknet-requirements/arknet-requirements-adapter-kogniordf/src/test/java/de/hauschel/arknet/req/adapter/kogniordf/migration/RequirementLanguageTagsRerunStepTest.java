// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package de.hauschel.arknet.req.adapter.kogniordf.migration;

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

import de.hauschel.arknet.persistence.SchemaMigrationStep;
import de.hauschel.arknet.persistence.SchemaMigrationSteps;

/**
 * The migration step {@code 0281-requirement-language-tags-rerun} on a dataset whose earlier language-tag step ran while the
 * migration could not see the project's default language and left the texts untagged. IRIs are spelled
 * out as v0.12.0 stored them, never read from the live vocabulary.
 */
class RequirementLanguageTagsRerunStepTest {

    private static final String CONSTRAINT_TYPE = "https://w3id.org/arknet/requirements#TechnicalConstraint";
    private static final String CONSTRAINT_PROPERTY = "http://purl.org/dc/terms/title";
    private static final String CONSTRAINT_TEXT = "Runs on the JVM";
    private static final String CONSTRAINT_STEP = "0210-constraint-language-tags";
    private static final String REQUIREMENT_TYPE = "https://w3id.org/arknet/requirements#FunctionalRequirement";
    private static final String REQUIREMENT_PROPERTY = "http://purl.org/dc/terms/title";
    private static final String REQUIREMENT_TEXT = "Track parcel";
    private static final String REQUIREMENT_STEP = "0240-requirement-language-tags";
    private static final String TAGGED_ONE = "tagged 1 literal(s) with @de";

    private final RDF rdf = new SimpleRdf();
    private final RequirementLanguageTagsRerunStep step = new RequirementLanguageTagsRerunStep();
    private final IRI constraint = rdf.createIRI("https://w3id.org/arknet/id/rerun-1");
    private final IRI requirement = rdf.createIRI("https://w3id.org/arknet/id/rerun-2");
    private final List<String> notes = new ArrayList<>();

    @Test
    void theStepHasItsReservedId() {
        assertEquals("0281-requirement-language-tags-rerun", step.id());
    }

    @Test
    void theStepIsRegisteredInTheMigrationIndexOfThisAdapter() {
        assertTrue(SchemaMigrationSteps.fromClasspath(getClass().getClassLoader()).ids().contains(step.id()),
                "0281-requirement-language-tags-rerun is missing from META-INF/arknet/migration.index");
    }

    @Test
    void onADatasetTheEarlierStepLeftUntaggedTheTextsGetTheDefaultLanguage() {
        // given
        Graph content = untagged();

        // when
        step.apply(work(content, Optional.of("de")), Set.of(CONSTRAINT_STEP, REQUIREMENT_STEP));

        // then
        assertEquals(Set.of(rdf.createLiteral(CONSTRAINT_TEXT, "de")), values(content, constraint, CONSTRAINT_PROPERTY));
        assertEquals(Set.of(rdf.createLiteral(REQUIREMENT_TEXT, "de")), values(content, requirement, REQUIREMENT_PROPERTY));
        assertEquals(List.of(TAGGED_ONE, TAGGED_ONE), notes);
    }

    @Test
    void onlyTheStepsTheDatasetRecordedRunAgain() {
        // given
        Graph content = untagged();

        // when
        step.apply(work(content, Optional.of("de")), Set.of(REQUIREMENT_STEP));

        // then
        assertEquals(Set.of(rdf.createLiteral(CONSTRAINT_TEXT)), values(content, constraint, CONSTRAINT_PROPERTY));
        assertEquals(Set.of(rdf.createLiteral(REQUIREMENT_TEXT, "de")), values(content, requirement, REQUIREMENT_PROPERTY));
        assertEquals(List.of(TAGGED_ONE), notes);
    }

    @Test
    void whenTheEarlierStepRunsInTheSameMigrationTheStepDoesNothing() {
        // given - the earlier step is not recorded yet: it runs in this migration and sees the language
        Graph content = untagged();
        Set<Triple> before = triples(content);

        // when
        step.apply(work(content, Optional.of("de")), Set.of());

        // then
        assertEquals(before, triples(content));
        assertEquals(List.of(), notes);
    }

    @Test
    void aSecondRunChangesNothing() {
        // given
        Graph content = untagged();
        step.apply(work(content, Optional.of("de")), Set.of(CONSTRAINT_STEP, REQUIREMENT_STEP));
        Set<Triple> afterFirstRun = triples(content);
        notes.clear();

        // when
        step.apply(work(content, Optional.of("de")), Set.of(CONSTRAINT_STEP, REQUIREMENT_STEP));

        // then
        assertEquals(afterFirstRun, triples(content));
        assertEquals(List.of(), notes);
    }

    private Graph untagged() {
        Graph content = rdf.createGraph();
        content.add(constraint, VocabRdf.TYPE, rdf.createIRI(CONSTRAINT_TYPE));
        content.add(constraint, rdf.createIRI(CONSTRAINT_PROPERTY), rdf.createLiteral(CONSTRAINT_TEXT));
        content.add(requirement, VocabRdf.TYPE, rdf.createIRI(REQUIREMENT_TYPE));
        content.add(requirement, rdf.createIRI(REQUIREMENT_PROPERTY), rdf.createLiteral(REQUIREMENT_TEXT));
        return content;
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
                throw new UnsupportedOperationException("the recorded steps are handed in");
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
