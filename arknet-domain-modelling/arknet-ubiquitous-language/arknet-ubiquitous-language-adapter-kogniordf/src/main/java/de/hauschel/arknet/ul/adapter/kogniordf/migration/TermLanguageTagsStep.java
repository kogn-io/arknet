// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package de.hauschel.arknet.ul.adapter.kogniordf.migration;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import de.hauschel.arknet.persistence.LanguageTagging;
import de.hauschel.arknet.persistence.SchemaMigrationStep;
import io.kogn.rdf.terms.BlankNodeOrIRI;
import io.kogn.rdf.terms.Graph;
import io.kogn.rdf.terms.IRI;
import io.kogn.rdf.terms.Literal;
import io.kogn.rdf.terms.RDF;
import io.kogn.rdf.terms.SimpleRdf;
import io.kogn.rdf.terms.Triple;

/**
 * Gives the untagged label and definition of a glossary term the project's default language; without
 * one they stay and are reported. Releases before both fields became multilingual wrote them without
 * a tag.
 *
 * <p>The definition is translated per language and goes through {@link LanguageTagging}. The label
 * is one word under every tag, so the step never brings a second word into a term and never loses
 * one. For an untagged label it checks, in this order:</p>
 * <ol>
 *   <li>the project has no default language: the label stays and is reported;</li>
 *   <li>the term carries a label under the default tag: the same word drops the untagged one, a
 *       different word leaves it in place; both are reported;</li>
 *   <li>the term carries a label under another tag only, and one of them is a different word: the
 *       untagged label stays and is reported, the choice of word is the user's
 *       ({@code term_update});</li>
 *   <li>otherwise the label gets the default tag.</li>
 * </ol>
 */
public final class TermLanguageTagsStep implements SchemaMigrationStep {

    static final String ID = "0260-term-language-tags";

    private static final Comparator<Literal> BY_LEXICAL_FORM = Comparator.comparing(Literal::getLexicalForm);

    private final RDF rdf = new SimpleRdf();
    private final IRI type = rdf.createIRI(V0_12_0Iris.RDF_TYPE);
    private final IRI concept = rdf.createIRI(V0_12_0Iris.CONCEPT);
    private final IRI prefLabel = rdf.createIRI(V0_12_0Iris.PREF_LABEL);
    private final IRI xsdString = rdf.createIRI(V0_12_0Iris.XSD_STRING);
    private final LanguageTagging definitions = new LanguageTagging(Set.of(V0_12_0Iris.CONCEPT),
            List.of(V0_12_0Iris.DEFINITION));

    @Override
    public String id() {
        return ID;
    }

    @Override
    public void apply(final Work work) {
        Graph content = work.content();
        labels(content, work.defaultLanguage()).forEach(work::note);
        definitions.apply(content, work.defaultLanguage()).forEach(work::note);
    }

    private List<String> labels(final Graph content, final Optional<String> defaultLanguage) {
        List<String> lines = new ArrayList<>();
        int tagged = 0;
        for (BlankNodeOrIRI term : terms(content)) {
            for (Literal untagged : untaggedLabels(content, term)) {
                String described = describe(term, untagged);
                if (defaultLanguage.isEmpty()) {
                    lines.add("left untagged, the project has no default language: " + described);
                    continue;
                }
                String language = defaultLanguage.get();
                List<Literal> underDefault = taggedLabels(content, term).stream()
                        .filter(label -> isUnder(label, language))
                        .toList();
                if (!underDefault.isEmpty()) {
                    if (sameWord(underDefault, untagged)) {
                        content.remove(rdf.createTriple(term, prefLabel, untagged));
                        lines.add("dropped, the same label already exists under @" + language + ": " + described);
                        continue;
                    }
                    lines.add("left untagged, a different label exists under @" + language
                            + " (one word under every tag; resolve with term_update): " + described);
                    continue;
                }
                if (!sameWord(taggedLabels(content, term), untagged)) {
                    lines.add("left untagged, a label under another language is a different word"
                            + " (one word under every tag; resolve with term_update): " + described);
                    continue;
                }
                content.remove(rdf.createTriple(term, prefLabel, untagged));
                content.add(term, prefLabel, rdf.createLiteral(untagged.getLexicalForm(), language));
                tagged++;
            }
        }
        if (tagged > 0) {
            lines.addFirst("tagged " + tagged + " label(s) with @" + defaultLanguage.orElseThrow());
        }
        return lines;
    }

    private List<BlankNodeOrIRI> terms(final Graph content) {
        return content.stream(null, type, concept)
                .map(Triple::getSubject)
                .distinct()
                .sorted(Comparator.comparing(BlankNodeOrIRI::ntriplesString))
                .toList();
    }

    private List<Literal> untaggedLabels(final Graph content, final BlankNodeOrIRI term) {
        return labels(content, term).stream()
                .filter(label -> label.getLanguageTag().isEmpty() && xsdString.equals(label.getDatatype()))
                .sorted(BY_LEXICAL_FORM)
                .toList();
    }

    private List<Literal> taggedLabels(final Graph content, final BlankNodeOrIRI term) {
        return labels(content, term).stream().filter(label -> label.getLanguageTag().isPresent()).toList();
    }

    private List<Literal> labels(final Graph content, final BlankNodeOrIRI term) {
        return content.stream(term, prefLabel, null)
                .map(Triple::getObject)
                .filter(Literal.class::isInstance)
                .map(Literal.class::cast)
                .toList();
    }

    private static boolean isUnder(final Literal label, final String language) {
        return label.getLanguageTag().filter(language::equalsIgnoreCase).isPresent();
    }

    private static boolean sameWord(final List<Literal> labels, final Literal untagged) {
        return labels.stream().allMatch(label -> label.getLexicalForm().equals(untagged.getLexicalForm()));
    }

    private String describe(final BlankNodeOrIRI term, final Literal label) {
        return term.ntriplesString() + " " + prefLabel.ntriplesString() + " " + label.ntriplesString();
    }
}
