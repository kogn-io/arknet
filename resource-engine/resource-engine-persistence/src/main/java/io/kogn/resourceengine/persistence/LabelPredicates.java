// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package io.kogn.resourceengine.persistence;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * The predicates a resource's label is read from, in priority order: the first one that carries a
 * literal wins ({@link StoreResource#label}).
 *
 * <p>{@link #generic()} names only predicates of common vocabularies. A predicate of an
 * application's own vocabulary is registered by whoever composes the application, through
 * {@link #with(List)}, as {@link Prefixes} does it for namespace bindings.</p>
 *
 * @param iris the absolute predicate IRIs, highest priority first
 */
public record LabelPredicates(List<String> iris) {

    private static final LabelPredicates GENERIC = new LabelPredicates(List.of(
            "http://purl.org/dc/terms/title",
            "http://www.w3.org/2004/02/skos/core#prefLabel",
            "http://www.w3.org/2000/01/rdf-schema#label"));

    public LabelPredicates {
        iris = List.copyOf(Objects.requireNonNull(iris, "iris"));
    }

    /**
     * @return dcterms:title, skos:prefLabel and rdfs:label, in this order
     */
    public static LabelPredicates generic() {
        return GENERIC;
    }

    /**
     * Returns these predicates followed by the given ones; this instance is left unchanged.
     *
     * @param additional the absolute predicate IRIs to append, highest priority first
     * @return the extended predicates
     */
    public LabelPredicates with(List<String> additional) {
        List<String> extended = new ArrayList<>(iris);
        extended.addAll(Objects.requireNonNull(additional, "additional"));
        return new LabelPredicates(extended);
    }
}
