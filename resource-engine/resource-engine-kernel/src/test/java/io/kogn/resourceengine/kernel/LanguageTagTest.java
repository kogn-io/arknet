// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package io.kogn.resourceengine.kernel;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

import org.junit.jupiter.api.Test;

/**
 * Domain invariant tests for {@link LanguageTag}.
 *
 * <p>The one behavior this class exists for: reject a not-well-formed tag instead of silently
 * degrading it the way {@link java.util.Locale#forLanguageTag(String)} would (see that class's
 * javadoc) - {@code "de_DE"}, the underscore-instead-of-hyphen typo a Java-{@link
 * java.util.Locale}-habituated caller is likely to make, is the case that must throw.</p>
 */
class LanguageTagTest {

    @Test
    void returnsNullUnchangedForANullTag() {
        assertNull(LanguageTag.canonicalize(null));
    }

    @Test
    void canonicalizesAnAlreadyLowercaseTagUnchanged() {
        assertEquals("de", LanguageTag.canonicalize("de"));
    }

    @Test
    void canonicalizesAnUppercaseTagToLowercase() {
        assertEquals("de", LanguageTag.canonicalize("DE"));
    }

    @Test
    void canonicalizesARegionSubtagToUppercase() {
        assertEquals("de-DE", LanguageTag.canonicalize("de-de"));
    }

    @Test
    void acceptsAnAlreadyWellFormedLanguageRegionTag() {
        assertEquals("en-US", LanguageTag.canonicalize("en-US"));
    }

    @Test
    void rejectsAJavaLocaleStyleUnderscoreTag() {
        InvalidLanguageTagException e =
                assertThrows(InvalidLanguageTagException.class, () -> LanguageTag.canonicalize("de_DE"));

        assertEquals("de_DE", e.tag());
    }

    @Test
    void rejectsFreeText() {
        assertThrows(InvalidLanguageTagException.class, () -> LanguageTag.canonicalize("not a tag"));
    }

    @Test
    void rejectsAnEmptyTag() {
        assertThrows(InvalidLanguageTagException.class, () -> LanguageTag.canonicalize(""));
    }

    // --- writtenLanguage: the non-throwing sibling (kogn-io/arknet#474) -------

    @Test
    void writtenLanguagePrefersTheExplicitTagAndCanonicalizesIt() {
        assertEquals("de", LanguageTag.writtenLanguage("DE", "en"));
    }

    @Test
    void writtenLanguageFallsBackToTheDatasetDefault() {
        assertEquals("en", LanguageTag.writtenLanguage(null, "en"));
    }

    /**
     * Where {@link LanguageTag#resolveWriteLanguage} rejects, this one answers "none" - it is read
     * after a write has already been made or refused, so it must never turn a hint into a second
     * rejection.
     */
    @Test
    void writtenLanguageAnswersNullWhereResolveWriteLanguageRejects() {
        assertThrows(MissingDefaultLanguageException.class, () -> LanguageTag.resolveWriteLanguage(null, null));
        assertNull(LanguageTag.writtenLanguage(null, null));
    }

    // --- canonicalizeOrKeep: reading a tag back from the store (kogn-io/arknet#711) -------

    /** kognio-rdf 0.4.0 stores every tag lower-cased; read back, it must be arknet's canonical form again. */
    @Test
    void canonicalizeOrKeepRestoresTheCanonicalCaseOfAStoredLowerCaseRegionTag() {
        assertEquals("de-CH", LanguageTag.canonicalizeOrKeep("de-ch"));
        assertEquals("zh-Hant", LanguageTag.canonicalizeOrKeep("zh-hant"));
    }

    /** A malformed stored tag is data, not a caller error: it is kept as read, never dropped or rejected. */
    @Test
    void canonicalizeOrKeepKeepsAMalformedTagAsIs() {
        assertEquals("de_DE", LanguageTag.canonicalizeOrKeep("de_DE"));
    }

    @Test
    void canonicalizeOrKeepPassesNullThrough() {
        assertNull(LanguageTag.canonicalizeOrKeep(null));
    }

}
