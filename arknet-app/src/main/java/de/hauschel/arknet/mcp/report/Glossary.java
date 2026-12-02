// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package de.hauschel.arknet.mcp.report;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

import de.hauschel.arknet.analysis.domain.LabelMentions;
import de.hauschel.arknet.kernel.ResourceId;
import de.hauschel.arknet.report.domain.Ref;
import de.hauschel.arknet.report.domain.RichText;
import de.hauschel.arknet.report.domain.Span;
import de.hauschel.arknet.ul.domain.Term;

/**
 * The project's glossary, read once per report and used for two jobs: turning an opaque term
 * identity into the word a human agreed on, and finding those words inside other contexts'
 * prose.
 *
 * <p><strong>Why the whole glossary, not the referenced terms.</strong> The card builders used
 * to batch-resolve only the identities they held an edge to ({@code ResolveTerms}). That is
 * enough to label a chip, but it cannot answer the more interesting question - is a term
 * mentioned in a text that nothing links to it? Answering that needs every term, so the report
 * reads the glossary once (it renders it as a section anyway) and hands it to every builder.
 * One store round trip fewer than before, not one more.</p>
 *
 * <p>A mention is a term's {@code skos:prefLabel} found in prose; the matching rules themselves
 * (case-insensitive except for capitalised single-word labels in German prose, word-boundary with a hyphen
 * counting as part of the word, left-to-right greedy over each match's start position - the
 * longer of two same-start matches wins) are not repeated here - they live once, for every
 * caller, at {@link LabelMentions}. A {@link Term} holds exactly one label and no synonyms, so
 * there is nothing else to match against.</p>
 */
public final class Glossary {

    private final Map<ResourceId, Entry> byId;
    private final List<Entry> all;
    private final LabelMentions<Entry> mentions;
    private final String textLanguage;

    private Glossary(final List<Entry> terms, final String textLanguage) {
        this.textLanguage = textLanguage;
        final Map<ResourceId, Entry> ids = new LinkedHashMap<>();
        for (final Entry term : terms) {
            ids.putIfAbsent(term.id(), term);
        }
        this.byId = Map.copyOf(ids);
        this.all = List.copyOf(ids.values());
        // Sorted by code so that two same-length labels break their matching tie
        // deterministically - LabelMentions.of only guarantees a stable sort of what it is given.
        final List<Entry> forMatching = new ArrayList<>(ids.values());
        forMatching.sort(Comparator.comparing(Entry::code));
        this.mentions = LabelMentions.of(forMatching, Entry::prefLabel);
    }

    /**
     * @param terms every term of the project, in any order
     * @return the glossary; a duplicate identity keeps its first occurrence, so a malformed
     *         store degrades the report rather than failing it
     */
    public static Glossary of(final List<Term> terms) {
        return of(terms, null);
    }

    /**
     * @param terms        every term of the project, in any order
     * @param textLanguage the language the report's prose is shown in (BCP-47 tag), or {@code null}
     *                     if unknown; the card builders hand over resolved strings without the tag
     *                     of the literal they came from, so this is the report's display language.
     *                     It decides the capitalisation rule of {@link LabelMentions} (kogn-io/
     *                     arknet#696): in German prose {@code kunde} is not a mention of the term
     *                     {@code Kunde}
     * @return the glossary
     */
    public static Glossary of(final List<Term> terms, final String textLanguage) {
        Objects.requireNonNull(terms, "terms");
        return new Glossary(terms.stream()
                .map(term -> new Entry(term.id().value(), term.code().value(), term.prefLabel(), term.definition()))
                .toList(), textLanguage);
    }

    /**
     * The glossary of terms given by what the report shows of them, with no domain type behind
     * them - the entry point of a source that reads the terms generically.
     *
     * @param entries      every term of the project, in any order; a duplicate identity keeps its
     *                     first occurrence
     * @param textLanguage as in {@link #of(List, String)}
     * @return the glossary
     */
    public static Glossary ofEntries(final List<Entry> entries, final String textLanguage) {
        Objects.requireNonNull(entries, "entries");
        return new Glossary(entries, textLanguage);
    }

    /**
     * One glossary term as the report shows it.
     *
     * @param id         the identity edges point at
     * @param code       the business code
     * @param prefLabel  the label prose is matched against
     * @param definition the definition shown on the term's card
     */
    public record Entry(ResourceId id, String code, String prefLabel, String definition) {

        public Entry {
            Objects.requireNonNull(id, "id");
            Objects.requireNonNull(code, "code");
            Objects.requireNonNull(prefLabel, "prefLabel");
            Objects.requireNonNull(definition, "definition");
        }
    }

    /**
     * The glossary of a project whose terms could not be read. Chips then fall back to their
     * identity and no text is marked up - the report says less, but nothing false.
     *
     * @return an empty glossary
     */
    public static Glossary empty() {
        return new Glossary(List.of(), null);
    }

    /**
     * @return every term of the project, in the order the glossary was read; the glossary
     *         section renders from this rather than reading the store a second time
     */
    public List<Entry> terms() {
        return all;
    }

    /**
     * Null-tolerant on {@code id} itself, unlike {@link #ref(ResourceId)}: a caller that merely
     * checks whether a term is known (before deciding whether to look up a {@link Ref} at all)
     * should not have to null-check first.
     *
     * @param id the opaque term identity, e.g. from an {@code arkreq:usesTerm} edge, or
     *           {@code null}
     * @return the term it names, or {@code null} if {@code id} is {@code null} or this project
     *         has no such term - a dangling edge, which the caller renders as a dead reference
     *         rather than dropping
     */
    public Entry term(final ResourceId id) {
        return id == null ? null : byId.get(id);
    }

    /**
     * The chip a reader should see for a term identity.
     *
     * <p>Unlike {@link #term(ResourceId)}, {@code id} must not be {@code null} here: a
     * {@link Ref} always needs an IRI to point at, so there is no honest fallback for "no
     * identity at all" the way there is for "an identity this project does not know". A caller
     * that may have no identity to resolve should not call this method with one.</p>
     *
     * @param id the opaque term identity an edge points at; never {@code null}
     * @return the term's label with its code as the tooltip; for an identity this project
     *         does not know, the bare IRI as its own label - a dangling edge stays visible
     *         instead of being styled away
     * @throws NullPointerException if {@code id} is {@code null}
     */
    public Ref ref(final ResourceId id) {
        Objects.requireNonNull(id, "id");
        final Entry term = term(id);
        return term == null
                ? Ref.of(id.value(), id.value())
                : new Ref(term.prefLabel(), term.code(), id.value());
    }

    /**
     * Splits {@code text} into plain runs and glossary mentions.
     *
     * @param text   the prose to mark up
     * @param linked the term identities the owning model element actually links to; a mention
     *               of one of these becomes a {@link Span.TermLink}, any other mention a
     *               {@link Span.TermGap}
     * @return the marked-up text; concatenating the spans reproduces {@code text}
     */
    public RichText markUp(final String text, final Set<ResourceId> linked) {
        Objects.requireNonNull(text, "text");
        final Set<ResourceId> edges = linked == null ? Set.of() : linked;
        final List<LabelMentions.Mention<Entry>> found = mentions.in(text, textLanguage);
        if (found.isEmpty()) {
            return RichText.plain(text);
        }
        final List<Span> spans = new ArrayList<>();
        int cursor = 0;
        for (final LabelMentions.Mention<Entry> mention : found) {
            if (mention.start() > cursor) {
                spans.add(new Span.Plain(text.substring(cursor, mention.start())));
            }
            final String matched = text.substring(mention.start(), mention.end());
            final String iri = mention.item().id().value();
            final String code = mention.item().code();
            spans.add(edges.contains(mention.item().id())
                    ? new Span.TermLink(matched, iri, code)
                    : new Span.TermGap(matched, iri, code));
            cursor = mention.end();
        }
        if (cursor < text.length()) {
            spans.add(new Span.Plain(text.substring(cursor)));
        }
        return new RichText(spans);
    }

    /**
     * Which terms are mentioned anywhere in {@code texts}. Lets a card builder reduce its
     * "uses terms" chip list to the edges the prose does <em>not</em> already show.
     *
     * @param texts the texts to scan; {@code null} entries are skipped
     * @return the mentioned identities, in first-appearance order
     */
    public Set<ResourceId> mentionedIn(final Collection<String> texts) {
        return mentions.mentionedIn(texts, textLanguage).stream()
                .map(Entry::id)
                .collect(Collectors.toCollection(LinkedHashSet::new));
    }
}
