// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package io.kogn.resourceengine.resource.application.port.in;

import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;

import io.kogn.rdf.terms.BlankNode;
import io.kogn.rdf.terms.IRI;
import io.kogn.rdf.terms.ReadableGraph;

import io.kogn.resourceengine.kernel.DatasetKey;
import io.kogn.resourceengine.permission.User;
import io.kogn.resourceengine.resource.domain.Deletion;
import io.kogn.resourceengine.resource.domain.HistoryEntry;
import io.kogn.resourceengine.resource.domain.PublishState;
import io.kogn.resourceengine.resource.domain.ResourceReadConflictException;

/**
 * Reads resources as they are stored, as RDF (ADR-82). It knows nothing about rendering: it picks no
 * language and fills in no name of another resource. A caller that needs a serialized document uses
 * {@link ReadResourceDocument}.
 *
 * <pre>{@code
 * ReadableGraph task = resources.read(dataset, User.NOT_NAMED,
 *         stored -> stored.resource(stored.named("TASK-1").getFirst()));
 * }</pre>
 */
public interface ReadStoredResources {

    /**
     * Runs {@code reading} against one consistent state of a dataset: everything it reads comes from the
     * same state, whatever is written meanwhile. If a write gets in the way, {@code reading} runs again
     * against the new state; the call fails if that keeps happening.
     *
     * @param datasetKey the dataset to read
     * @param user       the user on whose behalf the call reads, {@link User#NOT_NAMED} if there is none.
     *                   It has no effect yet: it is not checked, resolved or stored
     * @param reading    the reads; it must not write and may run more than once. The {@link Stored} it gets
     *                   must not be used after it returned; what it read may
     * @param <T>        the result type
     * @return what {@code reading} returned
     * @throws ResourceReadConflictException if writes got in the way on every attempt
     */
    <T> T read(DatasetKey datasetKey, User user, Function<Stored, T> reading);

    /**
     * What one {@link #read} call can read. A resource has an IRI without a {@code #}; any other IRI,
     * such as that of a child, or a string that is no IRI names no resource and is answered like an
     * unknown one. A blank node is
     * the same node in every answer of one call and means nothing in another.
     */
    interface Stored {

        /**
         * A resource: its own statements, those of the children it owns and of the blank nodes
         * reachable from them.
         *
         * @param resource the resource's IRI
         * @return the statements, empty if the dataset holds no such resource
         */
        ReadableGraph resource(IRI resource);

        /**
         * The IRIs a handle stands for.
         *
         * <p>A business code stands for the resources carrying it, or, if none does, for the deleted
         * resource that kept it. A prefixed name over the prefixes of the shipped files, or a full IRI,
         * stands for that one IRI, whether or not the dataset holds a resource under it.</p>
         *
         * @param handle a business code such as {@code TASK-1}, a prefixed name or a full IRI
         * @return the IRIs; empty if the handle stands for none, more than one if a code is ambiguous
         */
        List<IRI> named(String handle);

        /**
         * The statements of any resource, its children and blank nodes included, that point at an IRI.
         *
         * @param object the IRI pointed at: of a resource, or of a child
         * @return the statements, empty if nothing points at it
         */
        ReadableGraph pointingAt(IRI object);

        /**
         * The resource a blank node belongs to.
         *
         * @param node a blank node of a statement this call returned
         * @return the resource's IRI; empty if the node hangs under none, or comes from the last version of
         *         a deleted resource, which {@link Deletion#resource} names
         */
        Optional<IRI> resourceHolding(BlankNode node);

        /**
         * The history of a resource, deleted or not.
         *
         * @param resource the resource's IRI
         * @return its entries, oldest first; empty if none is recorded
         */
        List<HistoryEntry> history(IRI resource);

        /**
         * The publish state of a resource.
         *
         * @param resource the resource's IRI
         * @return the state; {@link PublishState#NEVER_PUBLISHED} also for an unknown resource
         */
        PublishState publishState(IRI resource);

        /**
         * When a resource was deleted, and its last version.
         *
         * @param resource the resource's IRI
         * @return the deletion, empty if the resource is not deleted
         */
        Optional<Deletion> deletion(IRI resource);

        /**
         * The resources of any of the given classes. No class hierarchy is applied: the caller names
         * each subclass it means.
         *
         * @param classes the classes
         * @return the IRIs of the resources, in no particular order
         */
        Set<IRI> typedWith(Set<IRI> classes);

        /**
         * The statements whose literal contains a text, in any language and datatype, ignoring case.
         *
         * @param text the text to find
         * @return the statements
         * @throws IllegalArgumentException if the text is blank
         */
        ReadableGraph literalsContaining(String text);
    }
}
