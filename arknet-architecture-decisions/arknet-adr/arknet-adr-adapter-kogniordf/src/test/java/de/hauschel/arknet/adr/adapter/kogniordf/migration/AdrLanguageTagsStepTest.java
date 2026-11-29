// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package de.hauschel.arknet.adr.adapter.kogniordf.migration;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

import org.junit.jupiter.api.Test;

import io.kogn.rdf.terms.Graph;
import io.kogn.rdf.terms.Literal;
import io.kogn.rdf.terms.Triple;

import de.hauschel.arknet.persistence.SchemaMigrationSteps;

/**
 * The migration step {@code 0270-adr-language-tags} on a decision record as releases before its
 * texts became multilingual stored it: name, context and decision, the consequence statement and
 * the option's name and rationale without a language tag. IRIs are spelled out as v0.12.0 stored
 * them, never read from the live vocabulary.
 */
class AdrLanguageTagsStepTest {

    private static final Optional<String> GERMAN = Optional.of("de");
    private static final String NAME = "Use a triple store";
    private static final String CONTEXT = "We need a graph.";
    private static final String DECISION = "We store the model as RDF.";
    private static final String STATEMENT = "Queries are flexible.";
    private static final String OPTION_NAME = "Relational";
    private static final String OPTION_RATIONALE = "Joins get heavy.";
    private static final List<String> TEXTS = List.of(NAME, CONTEXT, DECISION, STATEMENT, OPTION_NAME,
            OPTION_RATIONALE);

    private final AdrLanguageTagsStep step = new AdrLanguageTagsStep();

    /** ADR-1 in status {@code status}, all its texts untagged, with one consequence and one option. */
    private static String legacyRecord(String status) {
        return "adr:ADR-1 a arkarch:ArchitectureDecisionRecord ; dcterms:identifier \"ADR-1\" ;"
                + " arknet:name \"" + NAME + "\" ; arkarch:adrContext \"" + CONTEXT + "\" ;"
                + " arkarch:adrDecision \"" + DECISION + "\" ; arkarch:adrStatus arkarch:" + status + " ;"
                + " arkarch:consequence <https://example.org/project/adr/ADR-1#consequence-1> ;"
                + " arkarch:consideredOption <https://example.org/project/adr/ADR-1#option-1> .\n"
                + "<https://example.org/project/adr/ADR-1#consequence-1> a arkarch:Consequence ;"
                + " arknet:position \"1\"^^xsd:integer ; arkarch:consequenceStatement \"" + STATEMENT + "\" ;"
                + " arkarch:consequenceType arkarch:Positive .\n"
                + "<https://example.org/project/adr/ADR-1#option-1> a arkarch:ConsideredOption ;"
                + " arknet:position \"1\"^^xsd:integer ; arknet:name \"" + OPTION_NAME + "\" ;"
                + " arkarch:optionRationale \"" + OPTION_RATIONALE + "\" ;"
                + " arkarch:optionOutcome arkarch:OptionRejected .\n";
    }

    @Test
    void theStepCarriesItsReservedId() {
        assertEquals("0270-adr-language-tags", step.id());
    }

    @Test
    void theStepIsRegisteredInTheMigrationIndexOfThisAdapter() {
        assertTrue(SchemaMigrationSteps.fromClasspath(getClass().getClassLoader()).ids().contains(step.id()),
                "META-INF/arknet/migration.index must list " + step.id());
    }

    @Test
    void withADefaultLanguageEveryTextOfRecordConsequenceAndOptionGetsItsTag() {
        // given
        Graph content = StepFixture.graph(legacyRecord("Proposed"));

        // when
        List<String> notes = StepFixture.run(step, content, GERMAN);

        // then
        Set<String> literals = literals(content);
        for (String text : TEXTS) {
            assertTrue(literals.contains("\"" + text + "\"@de"), text + " in " + literals);
        }
        assertEquals(List.of("tagged 6 literal(s) with @de"), notes);
    }

    @Test
    void anAcceptedRecordKeepsEveryTextAsStoredAndOnlyGainsTheTag() {
        // given
        Graph content = StepFixture.graph(legacyRecord("Accepted") + "adr:ADR-1 arkarch:decisionDate"
                + " \"2026-01-15\"^^xsd:date .\n");
        Set<String> before = withoutTags(content);

        // when
        StepFixture.run(step, content, GERMAN);

        // then
        assertEquals(before, withoutTags(content));
        assertEquals(Set.of(Optional.of("de")), content.stream().map(Triple::getObject)
                .filter(Literal.class::isInstance).map(Literal.class::cast)
                .filter(literal -> TEXTS.contains(literal.getLexicalForm()))
                .map(Literal::getLanguageTag).collect(Collectors.toSet()));
    }

    @Test
    void withoutADefaultLanguageTheTextsStayUntaggedAndAreReported() {
        // given
        Graph content = StepFixture.graph(legacyRecord("Proposed"));
        Set<String> before = StepFixture.triples(content);

        // when
        List<String> notes = StepFixture.run(step, content, Optional.empty());

        // then
        assertEquals(before, StepFixture.triples(content));
        assertEquals(6, notes.size());
        assertTrue(notes.stream().allMatch(note -> note.startsWith("left untagged")), notes::toString);
    }

    @Test
    void aTextAlreadyTaggedIsLeftAlone() {
        // given
        Graph content = StepFixture.graph(StepFixture.record("ADR-2", "Proposed"));
        Set<String> before = StepFixture.triples(content);

        // when
        List<String> notes = StepFixture.run(step, content, GERMAN);

        // then
        assertEquals(before, StepFixture.triples(content));
        assertEquals(List.of(), notes);
    }

    @Test
    void anUntaggedDecisionBesideOneUnderTheDefaultLanguageIsDroppedAndReported() {
        // given
        Graph content = StepFixture.graph(legacyRecord("Proposed")
                + "adr:ADR-1 arkarch:adrDecision \"Wir speichern das Modell als RDF.\"@de .\n");

        // when
        List<String> notes = StepFixture.run(step, content, GERMAN);

        // then
        assertTrue(literals(content).contains("\"Wir speichern das Modell als RDF.\"@de"));
        assertTrue(literals(content).stream().noneMatch(literal -> literal.startsWith("\"" + DECISION + "\"")));
        assertTrue(notes.stream().anyMatch(note -> note.startsWith("dropped") && note.contains(DECISION)),
                notes::toString);
    }

    @Test
    void theHealedFormMeetsTheShapes() {
        // given
        Graph content = StepFixture.graph(legacyRecord("Proposed"));

        // when
        StepFixture.run(step, content, GERMAN);

        // then
        assertEquals(List.of(), StepFixture.violations(content));
    }

    @Test
    void aSecondRunChangesNothing() {
        // given
        Graph content = StepFixture.graph(legacyRecord("Proposed"));
        StepFixture.run(step, content, GERMAN);
        Set<String> healed = StepFixture.triples(content);

        // when
        List<String> notes = StepFixture.run(step, content, GERMAN);

        // then
        assertEquals(healed, StepFixture.triples(content));
        assertEquals(List.of(), notes);
    }

    private static Set<String> literals(Graph content) {
        return content.stream().map(triple -> triple.getObject().ntriplesString())
                .filter(object -> object.startsWith("\"")).collect(Collectors.toSet());
    }

    /** Every triple with a literal object reduced to its lexical form, so only a changed text shows. */
    private static Set<String> withoutTags(Graph content) {
        return content.stream().map(triple -> triple.getSubject().ntriplesString() + " "
                + triple.getPredicate().ntriplesString() + " " + (triple.getObject() instanceof Literal literal
                        ? literal.getLexicalForm() : triple.getObject().ntriplesString()))
                .collect(Collectors.toSet());
    }
}
