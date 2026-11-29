// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package de.hauschel.arknet.ul.adapter.kogniordf.migration;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

import org.junit.jupiter.api.Test;

import de.hauschel.arknet.persistence.SchemaMigrationSteps;

/**
 * The migration step {@code 0260-term-language-tags} on glossary terms as releases before the
 * label and definition became multilingual stored them: without a language tag. The definition is
 * tagged like every other multilingual field; the label keeps one word under every tag, so an
 * untagged label that would bring in a second word stays and is reported. IRIs are spelled out as
 * v0.12.0 stored them, never read from the live vocabulary.
 */
class TermLanguageTagsStepTest {

    private static final Optional<String> GERMAN = Optional.of("de");
    private static final String TERM_1 = "<https://example.org/term/1>";
    private static final String PREF_LABEL = " <http://www.w3.org/2004/02/skos/core#prefLabel> ";
    private static final String DEFINITION = " <http://www.w3.org/2004/02/skos/core#definition> ";
    private static final String DEFINITION_TEXT = "Ein versiegeltes Paket zur Zustellung.";

    private final TermLanguageTagsStep step = new TermLanguageTagsStep();

    /** Term 1 with an untagged label {@code Paket}, an untagged definition and {@code more} statements. */
    private static String legacyTerm(final String more) {
        return "t:1 a skos:Concept ; dct:identifier \"TERM-1\" ; skos:prefLabel \"Paket\" ; skos:definition \""
                + DEFINITION_TEXT + "\"" + more + " .\n";
    }

    private static Set<String> labels(final StepRun run) {
        return run.lines().stream().filter(line -> line.startsWith(TERM_1 + PREF_LABEL))
                .map(line -> line.substring((TERM_1 + PREF_LABEL).length())).collect(Collectors.toSet());
    }

    @Test
    void theStepHasItsReservedId() {
        assertEquals("0260-term-language-tags", step.id());
    }

    @Test
    void theStepIsRegisteredInTheMigrationIndexOfThisAdapter() {
        assertTrue(SchemaMigrationSteps.fromClasspath(getClass().getClassLoader()).ids().contains(step.id()),
                "META-INF/arknet/migration.index must list " + step.id());
    }

    @Test
    void withADefaultLanguageLabelAndDefinitionGetItsTag() {
        // given
        StepRun run = StepRun.on(legacyTerm(""));

        // when
        run.apply(step, GERMAN);

        // then
        assertEquals(Set.of("\"Paket\"@de"), labels(run));
        assertTrue(run.lines().contains(TERM_1 + DEFINITION + "\"" + DEFINITION_TEXT + "\"@de"), run.lines()::toString);
        assertEquals(List.of("tagged 1 label(s) with @de", "tagged 1 literal(s) with @de"), run.notes());
    }

    @Test
    void withoutADefaultLanguageLabelAndDefinitionStayUntaggedAndAreReported() {
        // given
        StepRun run = StepRun.on(legacyTerm(""));
        Set<String> before = run.lines();

        // when
        run.apply(step, Optional.empty());

        // then
        assertEquals(before, run.lines());
        assertEquals(2, run.notes().size());
        assertTrue(run.notes().stream().allMatch(note -> note.startsWith("left untagged, the project has no default")),
                run.notes()::toString);
    }

    @Test
    void anUntaggedLabelWithTheSameWordUnderTheDefaultTagIsDroppedAndReported() {
        // given
        StepRun run = StepRun.on(legacyTerm(" ; skos:prefLabel \"Paket\"@de"));

        // when
        run.apply(step, GERMAN);

        // then
        assertEquals(Set.of("\"Paket\"@de"), labels(run));
        assertTrue(run.notes().stream().anyMatch(note -> note.startsWith("dropped, the same label already exists")),
                run.notes()::toString);
    }

    @Test
    void anUntaggedLabelWithADifferentWordUnderTheDefaultTagIsLeftUnchangedAndReported() {
        // given
        StepRun run = StepRun.on(legacyTerm(" ; skos:prefLabel \"Sendung\"@de"));

        // when
        run.apply(step, GERMAN);

        // then
        assertEquals(Set.of("\"Paket\"", "\"Sendung\"@de"), withoutDatatype(labels(run)));
        assertTrue(run.notes().stream().anyMatch(note -> note.startsWith("left untagged, a different label exists "
                + "under @de") && note.contains("resolve with submit") && note.contains("Paket")), run.notes()::toString);
    }

    @Test
    void anUntaggedLabelWithADifferentWordUnderAnotherTagIsLeftUnchangedAndReported() {
        // given
        StepRun run = StepRun.on(legacyTerm(" ; skos:prefLabel \"Parcel\"@en"));

        // when
        run.apply(step, GERMAN);

        // then
        assertEquals(Set.of("\"Paket\"", "\"Parcel\"@en"), withoutDatatype(labels(run)));
        assertTrue(run.notes().stream().anyMatch(note -> note.startsWith("left untagged, a label under another "
                + "language is a different word") && note.contains("resolve with submit")), run.notes()::toString);
    }

    @Test
    void anUntaggedLabelWithTheSameWordUnderAnotherTagGetsTheDefaultTag() {
        // given
        StepRun run = StepRun.on(legacyTerm(" ; skos:prefLabel \"Paket\"@en"));

        // when
        run.apply(step, GERMAN);

        // then
        assertEquals(Set.of("\"Paket\"@de", "\"Paket\"@en"), labels(run));
        assertEquals("tagged 1 label(s) with @de", run.notes().getFirst());
    }

    @Test
    void anUntaggedDefinitionBesideOneUnderTheDefaultTagIsDroppedAndReported() {
        // given
        StepRun run = StepRun.on(legacyTerm(" ; skos:definition \"Eine Sendung.\"@de"));

        // when
        run.apply(step, GERMAN);

        // then
        Set<String> definitions = run.lines().stream().filter(line -> line.startsWith(TERM_1 + DEFINITION))
                .collect(Collectors.toSet());
        assertEquals(Set.of(TERM_1 + DEFINITION + "\"Eine Sendung.\"@de"), definitions);
        assertTrue(run.notes().stream().anyMatch(note -> note.startsWith("dropped") && note.contains(DEFINITION_TEXT)),
                run.notes()::toString);
    }

    @Test
    void theHealedFormMeetsTheShapes() {
        // given
        StepRun run = StepRun.on(legacyTerm(""));

        // when
        run.apply(step, GERMAN);

        // then
        assertEquals(List.of(), run.violations());
    }

    @Test
    void aSecondRunChangesNothing() {
        // given
        StepRun run = StepRun.on(legacyTerm("")).apply(step, GERMAN);
        Set<String> healed = run.lines();
        int notes = run.notes().size();

        // when
        run.apply(step, GERMAN);

        // then
        assertEquals(healed, run.lines());
        assertEquals(notes, run.notes().size());
    }

    /** The labels as written, an untagged one compared without its datatype suffix. */
    private static Set<String> withoutDatatype(final Set<String> labels) {
        return labels.stream().map(label -> label.replace("^^<http://www.w3.org/2001/XMLSchema#string>", ""))
                .collect(Collectors.toSet());
    }
}
