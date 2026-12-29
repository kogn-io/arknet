// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package io.kogn.resourceengine.resource.application;

import java.util.Map;
import java.util.OptionalInt;
import java.util.TreeMap;
import java.util.UUID;
import java.util.function.IntFunction;

import io.kogn.rdf.terms.IRI;
import io.kogn.rdf.terms.Literal;
import io.kogn.rdf.terms.ReadableGraph;
import io.kogn.rdf.terms.SimpleRdf;

import io.kogn.resourceengine.resource.application.port.out.ChildNames;

/** Child names over an in-memory slice; a fresh name carries a random UUID, so none collides. */
record FakeChildNames(IRI parent, ReadableGraph current) implements ChildNames {

    @Override
    public Map<Integer, IRI> storedByPosition(final IRI edge, final IRI positionProperty) {
        final Map<Integer, IRI> stored = new TreeMap<>();
        current.stream(parent, edge, null)
                .map(triple -> triple.getObject())
                .filter(object -> object instanceof IRI child
                        && child.getIRIString().startsWith(parent.getIRIString() + "#"))
                .map(IRI.class::cast)
                .forEach(child -> current.stream(child, positionProperty, null)
                        .map(triple -> Integer.valueOf(((Literal) triple.getObject()).getLexicalForm()))
                        .forEach(position -> stored.put(position, child)));
        return stored;
    }

    @Override
    public Map<Integer, IRI> carried(final IRI edge, final IRI positionProperty,
            final IntFunction<OptionalInt> newPosition) {
        final Map<Integer, IRI> kept = new TreeMap<>();
        storedByPosition(edge, positionProperty).forEach((position, child) ->
                newPosition.apply(position).ifPresent(next -> kept.put(next, child)));
        return kept;
    }

    @Override
    public Map<Integer, IRI> name(final String kind, final int count, final Map<Integer, IRI> kept) {
        final Map<Integer, IRI> named = new TreeMap<>(kept);
        for (int position = 1; position <= count; position++) {
            named.computeIfAbsent(position, free -> new SimpleRdf()
                    .createIRI(parent.getIRIString() + "#" + kind + "-" + UUID.randomUUID()));
        }
        return named;
    }
}
