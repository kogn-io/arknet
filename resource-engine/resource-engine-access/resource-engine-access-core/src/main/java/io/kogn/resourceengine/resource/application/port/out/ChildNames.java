// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package io.kogn.resourceengine.resource.application.port.out;

import java.util.Map;
import java.util.OptionalInt;
import java.util.function.IntFunction;

import io.kogn.rdf.terms.IRI;

/**
 * Names the owned children of one resource for one write (ADR-64): each child is a fragment
 * {@code <parent>#<kind>-<id>} of the resource's IRI and keeps that name across every write that
 * keeps the child. Its place in the list is a separate datum, never read from the name.
 */
public interface ChildNames {

    /**
     * The stored children of one kind by their stored position, fragments of the resource only.
     *
     * @param edge             the resource's edge to the children of this kind
     * @param positionProperty the children's position property
     * @return the stored child IRIs by stored position
     */
    Map<Integer, IRI> storedByPosition(IRI edge, IRI positionProperty);

    /**
     * The children of one kind that keep their name: the stored child at former position {@code p}
     * keeps its IRI at {@code newPosition.apply(p)}; a child the function maps to nothing keeps
     * nothing.
     *
     * @param edge             the resource's edge to the children of this kind
     * @param positionProperty the children's position property
     * @param newPosition      the position a stored child holds after this write, or empty
     * @return the kept child IRIs by new position
     */
    Map<Integer, IRI> carried(IRI edge, IRI positionProperty, IntFunction<OptionalInt> newPosition);

    /**
     * Names the children of one kind at positions {@code 1..count}: a position in {@code kept} keeps
     * that IRI, every other position gets a fresh name no child of the resource holds.
     *
     * @param kind  the kind's local-name prefix, e.g. {@code AC}
     * @param count the number of children the next slice holds
     * @param kept  the kept child IRIs by new position, see {@link #carried}
     * @return the child IRI of each position, in position order
     */
    Map<Integer, IRI> name(String kind, int count, Map<Integer, IRI> kept);
}
