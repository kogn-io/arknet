// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package de.hauschel.arknet.persistence;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

import io.kogn.rdf.terms.BlankNodeOrIRI;
import io.kogn.rdf.terms.Graph;
import io.kogn.rdf.terms.IRI;
import io.kogn.rdf.terms.Literal;
import io.kogn.rdf.terms.RDF;
import io.kogn.rdf.terms.SimpleRdf;
import io.kogn.rdf.terms.Triple;
import io.kogn.rdf.terms.vocab.VocabRdf;
import io.kogn.rdf.terms.vocab.VocabXsd;

/**
 * The transformation behind the schema migration steps that give a stored literal without a
 * language tag the project's default language. It names no vocabulary itself: a step passes the
 * resource types and the multilingual properties it heals, frozen at the release it heals.
 *
 * <p>An untagged literal is a plain {@code xsd:string} on one of the given properties of a
 * resource typed with one of the given types. With a default language it gets that tag. If the
 * resource already holds a value of the same property under that tag, the untagged one is dropped
 * instead - a multilingual field holds one value per language - and reported. Without a default
 * language there is no tag to give: the literal stays as it is and is reported. A literal that
 * carries a tag, or a datatype other than {@code xsd:string}, is left alone, so a second run
 * changes nothing.</p>
 */
public final class LanguageTagging {

    private static final Comparator<Literal> BY_LEXICAL_FORM = Comparator.comparing(Literal::getLexicalForm);

    private final RDF rdf = new SimpleRdf();
    private final Set<IRI> types;
    private final List<IRI> properties;

    /**
     * @param types      the IRIs of the resource types whose literals are tagged
     * @param properties the IRIs of the multilingual properties whose literals are tagged
     */
    public LanguageTagging(final Set<String> types, final List<String> properties) {
        this.types = types.stream().map(rdf::createIRI).collect(Collectors.toCollection(LinkedHashSet::new));
        this.properties = properties.stream().map(rdf::createIRI).toList();
    }

    /**
     * Tags the untagged literals of the content graph in place.
     *
     * @param content         the content graph, changed in place
     * @param defaultLanguage the project's default language, if it has one
     * @return the report lines: what was tagged, dropped or left untagged; empty if there was
     *         nothing to heal
     */
    public List<String> apply(final Graph content, final Optional<String> defaultLanguage) {
        List<String> lines = new ArrayList<>();
        int tagged = 0;
        for (BlankNodeOrIRI subject : subjects(content)) {
            for (IRI property : properties) {
                for (Literal untagged : untagged(content, subject, property)) {
                    if (defaultLanguage.isEmpty()) {
                        lines.add("left untagged, the project has no default language: " + describe(subject, property,
                                untagged));
                        continue;
                    }
                    String language = defaultLanguage.get();
                    content.remove(rdf.createTriple(subject, property, untagged));
                    if (holdsValueUnder(content, subject, property, language)) {
                        lines.add("dropped, a value under @" + language + " already exists: " + describe(subject,
                                property, untagged));
                        continue;
                    }
                    content.add(subject, property, rdf.createLiteral(untagged.getLexicalForm(), language));
                    tagged++;
                }
            }
        }
        if (tagged > 0) {
            lines.addFirst("tagged " + tagged + " literal(s) with @" + defaultLanguage.orElseThrow());
        }
        return lines;
    }

    private List<BlankNodeOrIRI> subjects(final Graph content) {
        return types.stream()
                .flatMap(type -> content.stream(null, VocabRdf.TYPE, type))
                .map(Triple::getSubject)
                .distinct()
                .sorted(Comparator.comparing(BlankNodeOrIRI::ntriplesString))
                .toList();
    }

    private static List<Literal> untagged(final Graph content, final BlankNodeOrIRI subject, final IRI property) {
        return content.stream(subject, property, null)
                .map(Triple::getObject)
                .filter(Literal.class::isInstance)
                .map(Literal.class::cast)
                .filter(literal -> literal.getLanguageTag().isEmpty() && VocabXsd.STRING.equals(literal.getDatatype()))
                .sorted(BY_LEXICAL_FORM)
                .toList();
    }

    private static boolean holdsValueUnder(final Graph content, final BlankNodeOrIRI subject, final IRI property,
            final String language) {
        return content.stream(subject, property, null)
                .map(Triple::getObject)
                .filter(Literal.class::isInstance)
                .map(Literal.class::cast)
                .anyMatch(literal -> literal.getLanguageTag().filter(language::equalsIgnoreCase).isPresent());
    }

    private static String describe(final BlankNodeOrIRI subject, final IRI property, final Literal literal) {
        return subject.ntriplesString() + " " + property.ntriplesString() + " " + literal.ntriplesString();
    }
}
