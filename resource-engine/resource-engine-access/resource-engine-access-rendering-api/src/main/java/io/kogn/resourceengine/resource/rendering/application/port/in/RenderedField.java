// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package io.kogn.resourceengine.resource.rendering.application.port.in;

import java.util.List;
import java.util.Objects;

/**
 * The values one property gives a rendered resource or child, or, for an edge pointing at a
 * resource, the resources it comes from.
 *
 * <p>An inverse field shows, on the resource an edge points at, the resources the edge comes from,
 * under the inverse label the ontology gives the property ({@code arkres:inverseLabel}). It carries the
 * IRI of the property it reads backwards, so a resource can hold the forward field and the inverse
 * field of the same property side by side; {@code inverse} tells them apart.</p>
 *
 * @param iri     the property
 * @param name    the property as prefixed name; for an inverse field the inverse path in SPARQL
 *                notation, {@code ^} and the prefixed name
 * @param label   its label in the display language, its local name if the ontology gives none; for an
 *                inverse field the inverse label
 * @param values  its values
 * @param inverse whether the field reads the property backwards
 */
public record RenderedField(String iri, String name, String label, List<RenderedValue> values, boolean inverse) {

    /** Checks the components. */
    public RenderedField {
        Objects.requireNonNull(iri, "iri");
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(label, "label");
        values = List.copyOf(values);
    }

    /**
     * A field that reads its property forwards.
     *
     * @param iri    the property
     * @param name   the property as prefixed name
     * @param label  its label in the display language, its local name if the ontology gives none
     * @param values its values
     */
    public RenderedField(final String iri, final String name, final String label, final List<RenderedValue> values) {
        this(iri, name, label, values, false);
    }
}
