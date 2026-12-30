// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package io.kogn.resourceengine.mcpsupport;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.SequencedMap;
import java.util.Set;

import io.kogn.resourceengine.kernel.DatasetKey;

/**
 * The signal a write leaves behind that corrects one language of a multilingual field
 * (kogn-io/arknet#474, kogn-io/arknet#863): correcting the German dataset description leaves the
 * English one standing - without an error and, before this, without a word. This renders that word,
 * once, for every tool that writes a multilingual field: {@code dataset_update}, which writes one
 * language of one record ({@link #forDatasetRegistration}), and {@code submit}, whose document
 * writes any number of fields and languages ({@link #forDocument}). Both ask the same rule.
 *
 * <p><strong>Never blocks, never guesses.</strong> The result is a block the tool appends to its
 * answer once the write has succeeded, nothing more. A hint is produced only where all four of
 * its inputs actually say something:</p>
 *
 * <ul>
 *   <li>the call wrote a language (a write that resolved to no tag at all - {@code
 *       dataset_update} without a {@code language} - has nothing to compare against), and where the
 *       caller knows the text did not change by it, as {@code submit} does, that is no correction;</li>
 *   <li>the dataset maintains a language other than the one written (an empty or single-entry
 *       set is no promise, and without a promise incompleteness is undefined - the whole point of
 *       kogn-io/arknet#412);</li>
 *   <li>the field being written already carried the written language <em>before</em> the call.
 *       A field that did not is being <em>translated</em>, not corrected: the other variant is
 *       the source the caller just rendered into a further language, and nothing about it is
 *       out of date. This is the second half of this repository's own two-call workflow;</li>
 *   <li>the field actually carries that other language. A field that does not is a
 *       <em>gap</em>, which {@code store_check}'s LANGUAGE check reports; calling it stale here
 *       would report the same thing twice and get it wrong once.</li>
 * </ul>
 *
 * <h2>Before the write, not after</h2>
 *
 * <p>The third rule is only decidable from the state <em>before</em> the write - afterwards the
 * field carries the written language whether the call corrected it or added it. So a tool asks
 * this class before it calls its service and appends the answer after the service returned:
 * one store read more when the write then fails, and a snapshot a concurrent writer may age by
 * the time it is shown, both of which a hint can afford - a concurrent writer can only ever make
 * the snapshot older, never make it describe a field this call itself emptied.</p>
 *
 * <p>What the snapshot rests on is that a write leaves every other language's variant of the
 * field it writes standing. That holds for a <em>direct literal field</em> such as the dataset
 * description; a field pooled over a child edge would not satisfy it, so a caller must not report
 * one.</p>
 *
 * <p>{@code submit} needs neither the lookup nor the assumption: its engine reports, from the
 * transaction that wrote, which languages each field carried before the document and still carries
 * after it, a child's fields for each child on its own. {@link #forDocument} renders that once the
 * write has succeeded.</p>
 *
 * <h2>What the store can and cannot say</h2>
 *
 * <p>The wording deliberately stops at "this call did not write it". The store versions
 * <em>per resource</em> - one history entry per write that changes it, never one per literal - so
 * there is no version entry to attribute an individual language variant to and no timestamp to
 * call it older by. What is certain is narrower and enough: the call names the languages it writes,
 * so any other tag the field carries afterwards was put there by an earlier write. The hint says that
 * and no more - inventing a per-language version would be a claim the store cannot back.</p>
 */
public final class StaleTranslationHint {

    private final FieldLanguageLookup fieldLanguages;

    /**
     * @param fieldLanguages the lookup answering which tags a field already carries; the
     *                       composition root's store-backed implementation in production, a stub
     *                       in a tool-level test
     */
    public StaleTranslationHint(final FieldLanguageLookup fieldLanguages) {
        this.fieldLanguages = Objects.requireNonNull(fieldLanguages, "fieldLanguages");
    }

    /**
     * The hint for a write to a model resource, to be asked <em>before</em> the write and
     * appended to that tool's answer after it succeeded (see the class comment for why).
     *
     * @param datasetKey          the dataset the write targets
     * @param code                the resource's business code (e.g. {@code FR-3})
     * @param writtenLanguage     the BCP-47 tag this call writes under, or {@code null} if it
     *                            writes none
     * @param maintainedLanguages the dataset's declared language set
     *                            ({@link ResolvedDataset#maintainedLanguages()})
     * @param fieldsWritten       the multilingual fields this call is about to write, as
     *                            {@link FieldLanguageLookup} keys, in the order they should be
     *                            reported - a child edge under which the same call also removes
     *                            a child belongs left out (see the class comment)
     * @return the block to append - empty when there is nothing to report, otherwise separated
     *         from the answer above it by a blank line
     */
    public String forResource(final DatasetKey datasetKey, final String code, final String writtenLanguage,
            final List<String> maintainedLanguages, final List<String> fieldsWritten) {
        if (nothingCanBeStale(writtenLanguage, maintainedLanguages, fieldsWritten)) {
            return "";
        }
        return section(fieldLanguages.ofResource(datasetKey, code), writtenLanguage, maintainedLanguages,
                fieldsWritten);
    }

    /**
     * The hint for a write to a dataset's own registry record ({@code dataset_update}) - same
     * rules and the same timing, different lookup, because that record lives in the reserved
     * registry dataset rather than in the dataset itself (see
     * {@link FieldLanguageLookup#ofDatasetRegistration}).
     *
     * @param datasetLabel        the dataset's label, as its registry record carries it
     * @param writtenLanguage     the BCP-47 tag this call writes under, or {@code null}
     * @param maintainedLanguages the dataset's declared language set as this call will
     *                            <em>leave</em> it - {@code dataset_update} can change the set in
     *                            the same breath as the description, and the promise that counts
     *                            is the one in force once it returns
     * @param fieldsWritten       the multilingual fields this call is about to write
     * @return the block to append, as in {@link #forResource}
     */
    public String forDatasetRegistration(final String datasetLabel, final String writtenLanguage,
            final List<String> maintainedLanguages, final List<String> fieldsWritten) {
        if (nothingCanBeStale(writtenLanguage, maintainedLanguages, fieldsWritten)) {
            return "";
        }
        return section(fieldLanguages.ofDatasetRegistration(datasetLabel), writtenLanguage, maintainedLanguages,
                fieldsWritten);
    }

    /**
     * Renders the hint from the three facts it needs, with no lookup involved - the whole rule
     * set of this class, and the seam the rules are tested through.
     *
     * @param writtenLanguage     the BCP-47 tag this call writes under, or {@code null}/blank if
     *                            it writes none
     * @param maintainedLanguages the dataset's declared language set, in the order the dataset
     *                            declared it (the order the hint lists them in)
     * @param languagesByField    the fields this call writes, in reporting order, each mapped to
     *                            the tags that field carries in the store <em>before</em> the
     *                            write - a field not yet carrying the written language is being
     *                            translated and never reported
     * @return the hint, or the empty string when nothing qualifies
     */
    public static String render(final String writtenLanguage, final List<String> maintainedLanguages,
            final SequencedMap<String, Set<String>> languagesByField) {
        Objects.requireNonNull(maintainedLanguages, "maintainedLanguages");
        Objects.requireNonNull(languagesByField, "languagesByField");
        final Set<String> written = writtenLanguages(writtenLanguage);
        final SequencedMap<String, List<String>> fieldsByLanguage = new LinkedHashMap<>();
        for (final String language : otherLanguages(written, maintainedLanguages)) {
            final List<String> fields = languagesByField.entrySet().stream()
                    .filter(field -> staleLanguages(written, written, field.getValue(), maintainedLanguages)
                            .contains(language))
                    .map(Map.Entry::getKey)
                    .toList();
            if (!fields.isEmpty()) {
                fieldsByLanguage.put(language, fields);
            }
        }
        if (fieldsByLanguage.isEmpty()) {
            return "";
        }
        final StringBuilder hint = new StringBuilder("Possibly stale translations - this call wrote '")
                .append(writtenLanguage)
                .append("'; these fields also carry a maintained language it did not write:");
        fieldsByLanguage.forEach((language, fields) ->
                hint.append("\n  ").append(language).append(": ").append(String.join(", ", fields)));
        return hint.append("\nRepeat the call under that language to bring them in line.").toString();
    }

    /**
     * One multilingual field a document wrote, with the languages involved.
     *
     * @param resource the resource as the hint names it: its business code, else its IRI
     * @param field    the field as the hint names it
     * @param written  the languages the document wrote
     * @param changed  the written languages whose text the document changed; a text written again as
     *                 it was corrects nothing, but confirms that language
     * @param carried  the languages the field carried before the document and still carries after it - a
     *                 language the document removed is not left behind
     */
    public record WrittenField(String resource, String field, Set<String> written, Set<String> changed,
            Set<String> carried) {
    }

    /**
     * The hint for an applied document ({@code submit}), one line per resource.
     *
     * @param fieldsWritten       the multilingual fields the document wrote in resources that existed
     *                            before it, in the order they should be reported
     * @param maintainedLanguages the dataset's declared language set
     * @return the block to append, as in {@link #forResource}
     */
    public static String forDocument(final List<WrittenField> fieldsWritten, final List<String> maintainedLanguages) {
        Objects.requireNonNull(fieldsWritten, "fieldsWritten");
        Objects.requireNonNull(maintainedLanguages, "maintainedLanguages");
        final SequencedMap<String, List<String>> fieldsByResource = new LinkedHashMap<>();
        for (final WrittenField field : fieldsWritten) {
            final List<String> stale = staleLanguages(field.written(), field.changed(), field.carried(),
                    maintainedLanguages);
            if (!stale.isEmpty()) {
                fieldsByResource.computeIfAbsent(field.resource(), key -> new ArrayList<>())
                        .add(field.field() + " (" + String.join(", ", stale) + ")");
            }
        }
        if (fieldsByResource.isEmpty()) {
            return "";
        }
        final StringBuilder hint = new StringBuilder("\n\nPossibly stale translations - this document changed the"
                + " text of these fields but did not write the maintained languages in brackets, which they also"
                + " carry:");
        fieldsByResource.forEach((resource, fields) ->
                hint.append("\n- ").append(resource).append(": ").append(String.join(", ", fields)));
        return hint.append("\nWhere the meaning changed, submit a document that sets these fields in those languages.")
                .toString();
    }

    /**
     * The rule itself: the maintained languages a field still carries that the call did not write,
     * provided the call changed the text of a language the field already carried.
     */
    private static List<String> staleLanguages(final Collection<String> written, final Collection<String> changed,
            final Collection<String> carried, final List<String> maintainedLanguages) {
        if (changed.stream().noneMatch(language -> containsIgnoringCase(carried, language))) {
            return List.of();
        }
        return otherLanguages(written, maintainedLanguages).stream()
                .filter(language -> containsIgnoringCase(carried, language))
                .toList();
    }

    /**
     * Whether the answer is already known to be "no hint" without asking the store - the guard
     * that keeps a single-language dataset, and a call that touched no multilingual field, from
     * paying for a read whose result cannot matter.
     */
    private static boolean nothingCanBeStale(final String writtenLanguage, final List<String> maintainedLanguages,
            final List<String> fieldsWritten) {
        return fieldsWritten.isEmpty()
                || otherLanguages(writtenLanguages(writtenLanguage), maintainedLanguages).isEmpty();
    }

    /** The maintained languages a call that wrote any did not write, in the order the dataset declared them. */
    private static List<String> otherLanguages(final Collection<String> written,
            final List<String> maintainedLanguages) {
        if (written.isEmpty()) {
            return List.of();
        }
        return maintainedLanguages.stream()
                .filter(language -> !containsIgnoringCase(written, language))
                .distinct()
                .toList();
    }

    /** The one language a single-language call writes, or none if it resolved to no tag. */
    private static Set<String> writtenLanguages(final String writtenLanguage) {
        return writtenLanguage == null || writtenLanguage.isBlank() ? Set.of() : Set.of(writtenLanguage);
    }

    /**
     * Restricts the lookup's answer to the fields this call is about to write, in the order the
     * caller named them, and renders the hint over that - a field the lookup knows nothing about
     * contributes an empty tag set and therefore never a line.
     */
    private static String section(final Map<String, Set<String>> inStore, final String writtenLanguage,
            final List<String> maintainedLanguages, final List<String> fieldsWritten) {
        final SequencedMap<String, Set<String>> languagesByField = new LinkedHashMap<>();
        for (final String field : fieldsWritten) {
            languagesByField.put(field, inStore.getOrDefault(field, Set.of()));
        }
        final String hint = render(writtenLanguage, maintainedLanguages, languagesByField);
        return hint.isEmpty() ? "" : "\n\n" + hint;
    }

    /** Tag comparison is case-insensitive, exactly as {@code store_check}'s LANGUAGE check is. */
    private static boolean containsIgnoringCase(final Collection<String> tags, final String language) {
        return tags.stream().anyMatch(tag -> tag.equalsIgnoreCase(language));
    }
}
