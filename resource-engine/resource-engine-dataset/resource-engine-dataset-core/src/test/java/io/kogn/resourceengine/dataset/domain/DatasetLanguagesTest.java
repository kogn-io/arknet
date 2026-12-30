// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package io.kogn.resourceengine.dataset.domain;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Arrays;
import java.util.List;

import org.junit.jupiter.api.Test;

import io.kogn.resourceengine.kernel.DatasetKey;
import io.kogn.resourceengine.kernel.InvalidLanguageTagException;

/**
 * Pins the two rules a dataset's language pair carries (kogn-io/arknet#412): what a maintained
 * language set is normalized to, and when it may not contradict the default language.
 *
 * <p>Both live in the domain rather than in an adapter because both are statements about the
 * model, not about its serialisation - and because the write path that could break the second one
 * reaches the store through two different out-port methods, so nothing further down sees both
 * halves of the resulting state at once.</p>
 */
class DatasetLanguagesTest {

    private static final DatasetKey ID = new DatasetKey("p-1");
    private static final List<Anchor> ANCHORS = List.of(new Anchor("/home/f/DEV/arknet", AnchorType.PATH));

    // --- canonicalLanguages -------------------------------------------------------------

    @Test
    void canonicalizesEveryTagSoTheSetAndTheDefaultLanguageCannotDisagreeOnCasingAlone() {
        assertEquals(List.of("de", "en"), Dataset.canonicalLanguages(List.of("DE", "EN")),
                "a set given in upper case must be stored in the same normalized form the single "
                        + "defaultLanguage literal already uses - otherwise the pair invariant would "
                        + "reject a matching pair purely because of how it was typed");
    }

    @Test
    void removesDuplicatesButKeepsTheOrderTheCallerStatedThemIn() {
        assertEquals(List.of("de", "en"), Dataset.canonicalLanguages(List.of("de", "EN", "de")),
                "the same language twice is one commitment, not two, and the caller's order is the "
                        + "only order there is - RDF gives none back");
    }

    @Test
    void treatsANullSetAsNoCommitmentRatherThanAsAnError() {
        assertEquals(List.of(), Dataset.canonicalLanguages(null));
    }

    @Test
    void rejectsAMalformedTagInsteadOfDegradingItSilently() {
        assertThrows(InvalidLanguageTagException.class,
                () -> Dataset.canonicalLanguages(List.of("de_DE")),
                "an underscore is Java Locale's own convention, not BCP-47 - accepting it would "
                        + "store a language nothing ever matches");
    }

    @Test
    void rejectsABlankTagAndSaysHowToClearTheSetInstead() {
        IllegalArgumentException blank = assertThrows(IllegalArgumentException.class,
                () -> Dataset.canonicalLanguages(Arrays.asList("de", " ")));

        assertTrue(blank.getMessage().contains("empty list"),
                "a blank entry is a mistyped tag, and the message has to name the deliberate way to "
                        + "maintain nothing: " + blank.getMessage());
    }

    // --- requireDefaultLanguageMaintained -----------------------------------------------

    @Test
    void acceptsADefaultLanguageThatIsAMemberOfTheMaintainedSet() {
        assertDoesNotThrow(() -> Dataset.requireDefaultLanguageMaintained("de", List.of("de", "en")));
    }

    @Test
    void comparesTheDefaultLanguageAgainstTheSetInCanonicalFormOnBothSides() {
        assertDoesNotThrow(() -> Dataset.requireDefaultLanguageMaintained("DE", List.of("de", "en")),
                "casing is representation, not meaning - a pair that differs only in it is the same pair");
    }

    @Test
    void rejectsADefaultLanguageOutsideANonEmptyMaintainedSetAndNamesBothWaysOut() {
        DefaultLanguageNotMaintainedException rejected =
                assertThrows(DefaultLanguageNotMaintainedException.class,
                        () -> Dataset.requireDefaultLanguageMaintained("fr", List.of("de", "en")));

        assertEquals("fr", rejected.defaultLanguage());
        assertEquals(List.of("de", "en"), rejected.maintainedLanguages());
        assertTrue(rejected.getMessage().contains("add 'fr'")
                        && rejected.getMessage().contains("one of: de, en"),
                "the caller may have meant either half; the message has to offer both remedies: "
                        + rejected.getMessage());
    }

    @Test
    void acceptsAnyDefaultLanguageWhileTheMaintainedSetIsEmpty() {
        assertDoesNotThrow(() -> Dataset.requireDefaultLanguageMaintained("fr", List.of()),
                "an empty set is the absence of a commitment - there is nothing for a fallback to "
                        + "contradict, and this is exactly the behaviour of every dataset registered "
                        + "before the set existed");
    }

    @Test
    void acceptsAMaintainedSetOnADatasetThatConfiguredNoDefaultLanguageAtAll() {
        assertDoesNotThrow(() -> Dataset.requireDefaultLanguageMaintained(null, List.of("de", "en")),
                "no default language means no fallback that could point outside the set - declaring "
                        + "what a dataset maintains must not be gated on also configuring one");
    }

    // --- the set a call leaves in force ---------------------------------------------------

    @Test
    void keepsTheCurrentMaintainedSetWhereACallSuppliesNone() {
        assertEquals(List.of("de", "en"), Dataset.maintainedLanguagesAfter(List.of("de", "en"), null),
                "an omitted argument leaves the set alone - the promise in force afterwards is the "
                        + "one that was in force before");
    }

    @Test
    void takesAnEmptyRequestedSetAsRemovingTheCommitmentRatherThanAsAnOmission() {
        assertEquals(List.of(), Dataset.maintainedLanguagesAfter(List.of("de", "en"), List.of()),
                "an empty list is the one value of this argument that says something: the dataset "
                        + "stops promising a language set");
    }

    @Test
    void canonicalizesWhicheverSideItReturnsSoOneRuleCannotBeSpeltTwoWays() {
        assertEquals(List.of("de"), Dataset.maintainedLanguagesAfter(List.of(), List.of("DE", "de")));
        assertEquals(List.of("de"), Dataset.maintainedLanguagesAfter(List.of("DE"), null));
    }

    // --- the record itself ---------------------------------------------------------------

    @Test
    void defaultsTheMaintainedSetToEmptyRatherThanNullSoNoReaderHasToNullCheckIt() {
        assertEquals(List.of(), new Dataset(ID, "arknet", ANCHORS, null, "de", null).maintainedLanguages());
        assertEquals(List.of(), new Dataset(ID, "arknet", ANCHORS).maintainedLanguages());
        assertEquals(List.of(), new Dataset(ID, "arknet", ANCHORS, "desc", "de").maintainedLanguages());
    }

    @Test
    void staysConstructibleFromAStoreFirstEntryWhoseDefaultLanguageLeftItsOwnMaintainedSet() {
        Dataset inconsistent = new Dataset(ID, "arknet", ANCHORS, null, "fr", List.of("de", "en"));

        assertEquals("fr", inconsistent.defaultLanguage(),
                "the pair invariant guards writes, not reads: a registry entry that violates it has "
                        + "to stay readable, or no tool could correct it");
    }

    @Test
    void deduplicatesTheMaintainedSetSoTwoReadsOfOneDatasetCompareEqual() {
        assertEquals(List.of("de"),
                new Dataset(ID, "arknet", ANCHORS, null, "de", List.of("de", "de")).maintainedLanguages());
    }
}
