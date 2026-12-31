// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package io.kogn.resourceengine.resource.application.port.out;

import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;

import io.kogn.rdf.terms.BlankNode;
import io.kogn.rdf.terms.IRI;
import io.kogn.rdf.terms.ReadableGraph;

import io.kogn.resourceengine.kernel.DatasetKey;
import io.kogn.resourceengine.resource.domain.Deletion;
import io.kogn.resourceengine.resource.domain.HistoryEntry;
import io.kogn.resourceengine.resource.domain.PublishState;
import io.kogn.resourceengine.resource.domain.ResourceReadConflictException;

/**
 * The read side of the store for generic access: every read of one call runs in one read
 * transaction, so a resource, its neighbours and its history come from the same state.
 *
 * <p>The port carries every read the generic read tools need - a resource by handle, a listing of a
 * type and the full-text search - so that tools added on top of it leave it unchanged.</p>
 */
public interface ResourceReader {

    /**
     * Runs {@code reading} against one consistent state of a dataset.
     *
     * @param datasetKey the dataset to read
     * @param reading   the reads; they must not write and may run more than once
     * @param <T>       the result type
     * @return what {@code reading} returned
     * @throws ResourceReadConflictException if writes got in the way on every attempt
     */
    <T> T read(DatasetKey datasetKey, Function<Snapshot, T> reading);

    /** The reads available inside one {@link #read} call. */
    interface Snapshot {

        /**
         * Whether the store takes a string for an IRI. The basic RDF types take any; the store has rules of
         * its own, and every other read of a snapshot fails for an IRI it refuses.
         *
         * @param iri the string as an IRI
         * @return whether the other reads take it
         */
        boolean accepts(IRI iri);

        /**
         * The current slice of a resource: its triples, those of its fragment children and of the
         * blank nodes reachable from them.
         *
         * @param resource the resource's IRI, without a {@code #}
         * @return the slice, empty if the store holds no such resource
         */
        ReadableGraph slice(IRI resource);

        /**
         * The stored triples, of any resource of the dataset or of its children, whose object is
         * {@code resource}.
         *
         * @param resource the resource's IRI
         * @return the triples, empty if nothing points at it
         */
        ReadableGraph pointingAt(IRI resource);

        /**
         * The IRI a stored blank node hangs under: the subject reached by following the edges that
         * point at the node, through further blank nodes, up to the first IRI - the resource or the
         * fragment child whose slice holds the node.
         *
         * @param node a blank node of a triple this snapshot returned
         * @return that IRI, empty if no IRI reaches the node
         */
        Optional<IRI> holding(BlankNode node);

        /**
         * The living resources carrying a business code.
         *
         * @param code the code, e.g. {@code FR-1}
         * @return their IRIs; more than one means the code is ambiguous
         */
        List<IRI> withCode(String code);

        /**
         * The deleted resource that kept a business code.
         *
         * @param code the code
         * @return the IRI the code is kept for, empty if no deleted resource kept it
         */
        Optional<IRI> deletedWithCode(String code);

        /**
         * What the store still knows of a deleted resource.
         *
         * @param resource the resource's IRI
         * @return the deletion, empty if the resource is not deleted
         */
        Optional<Deletion> deletion(IRI resource);

        /**
         * The history of a resource, oldest first.
         *
         * @param resource the resource's IRI
         * @return its entries, empty for a resource written past the versioning or never written
         */
        List<HistoryEntry> history(IRI resource);

        /**
         * Whether the resource's draft was ever published and whether it changed since.
         *
         * @param resource the resource's IRI
         * @return the state
         */
        PublishState publishState(IRI resource);

        /**
         * The living resources typed with one of {@code classes}; the caller names every subclass
         * it means.
         *
         * @param classes the classes
         * @return the resource IRIs, distinct, in no particular order
         */
        Set<IRI> typedWith(Set<IRI> classes);

        /**
         * Every stored statement whose literal contains {@code text}, case-insensitively, in any
         * language and datatype.
         *
         * @param text the text to find; must not be blank
         * @return the matching statements
         */
        ReadableGraph literalsContaining(String text);
    }
}
