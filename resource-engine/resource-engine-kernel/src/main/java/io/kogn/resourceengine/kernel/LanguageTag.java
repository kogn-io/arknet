// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package io.kogn.resourceengine.kernel;

import java.util.IllformedLocaleException;
import java.util.Locale;

/**
 * Canonicalizes and validates a caller-supplied BCP-47 language tag - the one place every write
 * path that accepts a {@code language} argument (requirement/term/use-case/project) routes it
 * through, so a not-well-formed tag is rejected once, consistently, rather than silently
 * mistagged differently by each out-adapter.
 *
 * <p>Uses {@link Locale.Builder#setLanguageTag(String)} rather than the more commonly reached
 * for {@link Locale#forLanguageTag(String)}: the latter is deliberately lenient (its own javadoc
 * says so) and never throws, dropping an unparsable trailing part instead - a caller typo like
 * {@code "de_DE"} (Java {@link Locale}'s own {@code toString()} convention uses an underscore,
 * BCP-47 uses a hyphen) degrades all the way to {@code "und"} (undetermined) with no signal that
 * anything went wrong. {@link Locale.Builder} parses the same grammar strictly and throws
 * {@link IllformedLocaleException} on exactly this input, which this class turns into the
 * kernel's own {@link InvalidLanguageTagException} instead of leaking a {@code java.util} type
 * across the port boundary.</p>
 */
public final class LanguageTag {

    private LanguageTag() {
    }

    /**
     * Canonicalizes {@code tag} to its normalized BCP-47 form (e.g. {@code "DE"} -&gt;
     * {@code "de"}), or returns {@code null} unchanged for a {@code null} tag (the "untagged
     * literal" case every caller of this method already treats as legal).
     *
     * @param tag a BCP-47 language tag, or {@code null}
     * @return the canonicalized tag, or {@code null} if {@code tag} was {@code null}
     * @throws InvalidLanguageTagException if {@code tag} is not a well-formed BCP-47 tag
     */
    public static String canonicalize(String tag) {
        if (tag == null) {
            return null;
        }
        try {
            return new Locale.Builder().setLanguageTag(tag).build().toLanguageTag();
        } catch (IllformedLocaleException e) {
            throw new InvalidLanguageTagException(tag, e);
        }
    }

    /**
     * Canonicalizes a tag read back from the store, keeping it unchanged where it is not
     * well-formed - the reading counterpart of {@link #canonicalize(String)}, which rejects.
     *
     * <p>Needed because the store does not keep arknet's canonical case: kognio-rdf 0.4.0 stores
     * every tag lower-cased, so a literal written under {@code de-CH} is read back as
     * {@code de-ch}. A stored tag is data, not a caller's argument, so a malformed one is neither
     * rejected nor dropped (which would make it look untagged) - it is passed through as read.</p>
     *
     * <p>Canonicalizing is more than a case fix: {@code Locale.Builder} also replaces deprecated
     * and grandfathered tags ({@code iw} becomes {@code he}, {@code i-klingon} becomes
     * {@code tlh}).</p>
     *
     * @param tag a language tag as read from the store, or {@code null}
     * @return the canonicalized tag, {@code tag} itself if it is not well-formed, or {@code null}
     */
    public static String canonicalizeOrKeep(String tag) {
        if (tag == null) {
            return null;
        }
        try {
            return canonicalize(tag);
        } catch (InvalidLanguageTagException e) {
            return tag;
        }
    }

    /**
     * The tag a write actually landed under, decided the same way {@link #resolveWriteLanguage}
     * decides it but never rejecting: {@code explicit} if the caller named one, otherwise {@code
     * projectDefaultLanguage}, otherwise {@code null}.
     *
     * <p>The non-throwing sibling exists for a reader that only wants to <em>name</em> the language
     * a write uses - kogn-io/arknet#474's stale-translation signal, which asks before the write
     * and answers after it. Deciding the write's admissibility there would make a hint reject the
     * call a second time, ahead of the service that owns that decision; a {@code null} here simply
     * means "this write names no language", which is exactly what such a signal has nothing to say
     * about.</p>
     *
     * @param explicit               the caller-supplied {@code language} argument, or {@code null}
     * @param projectDefaultLanguage the resolved project's configured default language, or
     *                               {@code null}
     * @return the canonicalized tag the write used, or {@code null} if it used none
     * @throws InvalidLanguageTagException if the winning tag is not a well-formed BCP-47 tag
     */
    public static String writtenLanguage(String explicit, String projectDefaultLanguage) {
        return canonicalize(explicit != null ? explicit : projectDefaultLanguage);
    }

    /**
     * Resolves the tag a write call actually writes a language-tagged field under: {@code
     * explicit}, canonicalized, if the caller named one; otherwise {@code projectDefaultLanguage}
     * (the resolved project's {@code ResolvedProject#defaultLanguage()}), canonicalized, if the
     * project has one configured; otherwise rejects the call (issue #258).
     *
     * <p>Before this method existed, an omitted {@code language} argument always wrote a plain,
     * untagged literal, regardless of whether the project had a configured default - a design this
     * project deliberately reversed: an untagged write is no longer a caller's default outcome, it
     * is now unreachable unless the project genuinely has no default configured
     * <em>and</em> the caller did not name one either, in which case the call is rejected rather
     * than silently degrading to untagged. This closes the gap that let a single field end up
     * carrying both a language-tagged and an untagged variant at once (e.g. a requirement titled
     * both {@code "..."@de} and {@code "..."} with no tag) after an update that omitted {@code
     * language} was written against a store that already had a tagged literal for that field - the
     * two literals never collided because {@code sh:uniqueLang} only constrains same-tag
     * duplicates, and neither the write path nor any tool could remove or retag the untagged
     * one afterwards.</p>
     *
     * @param explicit               the caller-supplied {@code language} argument, or {@code null}
     *                               if the caller did not name one
     * @param projectDefaultLanguage the resolved project's configured default language, or {@code
     *                               null} if it has none
     * @return the canonicalized tag this write is to use
     * @throws InvalidLanguageTagException     if the winning tag ({@code explicit} or {@code
     *                                          projectDefaultLanguage}) is not a well-formed
     *                                          BCP-47 tag
     * @throws MissingDefaultLanguageException if {@code explicit} is {@code null} and {@code
     *                                          projectDefaultLanguage} is {@code null} too
     */
    public static String resolveWriteLanguage(String explicit, String projectDefaultLanguage) {
        if (explicit != null) {
            return canonicalize(explicit);
        }
        if (projectDefaultLanguage == null) {
            throw new MissingDefaultLanguageException();
        }
        return canonicalize(projectDefaultLanguage);
    }
}
