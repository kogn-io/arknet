// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package io.kogn.resourceengine.persistence;

import java.util.List;
import java.util.Objects;
import java.util.Optional;

import io.kogn.resourceengine.kernel.DisplayLocale;
import io.kogn.resourceengine.kernel.LocalizedLiteral;

/**
 * A single subject (an IRI, or a blank-node reference - see {@link Triple#subject()}) together
 * with its outgoing statements, plus a few generic display helpers (rdf:type, label, identifier,
 * the local name of an object IRI). {@link #label(DisplayLocale)} reads the
 * {@link LabelPredicates} the resource was built with. No helper names a predicate of a model context: a reader
 * that wants one, such as a requirement's status, passes its predicate to
 * {@link #objectLocalName(String)}.
 *
 * @param iri      the subject IRI, or a blank-node reference
 * @param outgoing all statements whose subject is {@link #iri}
 * @param labelPredicates the predicates {@link #label(DisplayLocale)} reads
 */
public record StoreResource(String iri, List<Triple> outgoing, LabelPredicates labelPredicates) {

    static final String RDF_TYPE = "http://www.w3.org/1999/02/22-rdf-syntax-ns#type";

    private static final String IDENTIFIER_PREDICATE = "http://purl.org/dc/terms/identifier";

    public StoreResource {
        Objects.requireNonNull(iri, "iri");
        outgoing = List.copyOf(outgoing);
        Objects.requireNonNull(labelPredicates, "labelPredicates");
    }

    /**
     * A resource labelled by the {@linkplain LabelPredicates#generic() generic} predicates only.
     *
     * @param iri      the subject IRI, or a blank-node reference
     * @param outgoing all statements whose subject is {@code iri}
     */
    public StoreResource(String iri, List<Triple> outgoing) {
        this(iri, outgoing, LabelPredicates.generic());
    }

    /**
     * @return the object IRIs of all {@code rdf:type} statements, sorted alphabetically. Sorted,
     *         not encounter order (issue #150): the statements come from a {@code SELECT
     *         DISTINCT} with no {@code ORDER BY}, so encounter order is not guaranteed stable
     *         across calls - a report diffed against an earlier run would otherwise show a type
     *         list reshuffled for no real change.
     */
    public List<String> types() {
        return outgoing.stream()
                .filter(t -> RDF_TYPE.equals(t.predicate()))
                .map(Triple::object)
                .filter(RdfNode.Resource.class::isInstance)
                .map(o -> ((RdfNode.Resource) o).iri())
                .sorted()
                .toList();
    }

    /**
     * The label among {@link #labelPredicates()}, in their priority order - the first predicate
     * that carries any literal at all wins,
     * and {@code locale} then picks which one of that predicate's (possibly language-tagged)
     * literals to show, via its documented fallback chain. Never disagrees with itself between
     * calls for the same {@code locale}: {@link DisplayLocale#select} is deterministic.
     *
     * @param locale the display language to select among same-predicate candidates
     */
    public Optional<String> label(DisplayLocale locale) {
        Objects.requireNonNull(locale, "locale");
        for (String predicate : labelPredicates.iris()) {
            List<LocalizedLiteral> candidates = literalsOf(predicate);
            if (!candidates.isEmpty()) {
                return locale.select(candidates).map(LocalizedLiteral::value);
            }
        }
        return Optional.empty();
    }

    /**
     * @param predicate the absolute IRI of the predicate to read
     * @return the local name of the first object IRI this resource carries for {@code predicate},
     *         if any; a literal object is skipped
     */
    public Optional<String> objectLocalName(String predicate) {
        return firstObjectIri(predicate).map(StoreResource::localName);
    }

    /**
     * @return the {@code dcterms:identifier} literal of this resource, if present. Used as the
     *         human-readable handle fallback when the subject IRI cannot be shortened to a
     *         CURIE (e.g. an opaque, kernel-minted {@link io.kogn.resourceengine.kernel.ResourceId}).
     */
    public Optional<String> identifier() {
        return firstLiteral(IDENTIFIER_PREDICATE);
    }

    private Optional<String> firstLiteral(String predicate) {
        return outgoing.stream()
                .filter(t -> predicate.equals(t.predicate()))
                .map(Triple::object)
                .filter(RdfNode.Literal.class::isInstance)
                .map(o -> ((RdfNode.Literal) o).lexicalForm())
                .findFirst();
    }

    /** @return every literal for {@code predicate}, as {@link DisplayLocale}-selectable candidates. */
    private List<LocalizedLiteral> literalsOf(String predicate) {
        return outgoing.stream()
                .filter(t -> predicate.equals(t.predicate()))
                .map(Triple::object)
                .filter(RdfNode.Literal.class::isInstance)
                .map(o -> (RdfNode.Literal) o)
                .map(literal -> literal.languageTag() == null
                        ? LocalizedLiteral.untagged(literal.lexicalForm())
                        : LocalizedLiteral.tagged(literal.lexicalForm(), literal.languageTag()))
                .toList();
    }

    private Optional<String> firstObjectIri(String predicate) {
        return outgoing.stream()
                .filter(t -> predicate.equals(t.predicate()))
                .map(Triple::object)
                .filter(RdfNode.Resource.class::isInstance)
                .map(o -> ((RdfNode.Resource) o).iri())
                .findFirst();
    }

    /** @return the local name (after the last {@code #} or {@code /}) of an IRI. */
    public static String localName(String iri) {
        int hash = iri.lastIndexOf('#');
        int slash = iri.lastIndexOf('/');
        int cut = Math.max(hash, slash);
        return cut >= 0 && cut + 1 < iri.length() ? iri.substring(cut + 1) : iri;
    }
}
