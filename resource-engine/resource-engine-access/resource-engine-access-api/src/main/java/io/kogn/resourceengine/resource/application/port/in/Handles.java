// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package io.kogn.resourceengine.resource.application.port.in;

import java.util.List;
import java.util.Objects;
import java.util.Optional;

import io.kogn.rdf.terms.IRI;
import io.kogn.rdf.terms.RDF;
import io.kogn.rdf.terms.SimpleRdf;

import io.kogn.resourceengine.resource.domain.PrefixBindings;

/**
 * Resolves a handle - a business code, a full IRI or a prefixed name over the prefixes of the shipped
 * files - to the one resource it names, or says why it names none. One place, so every read on top of
 * {@link ReadStoredResources} takes the same handles and gives the same reasons.
 */
public final class Handles {

    private static final RDF RDF_FACTORY = new SimpleRdf();
    private static final char FRAGMENT = '#';
    private static final String BLANK_NODE_PREFIX = "_:";

    private final PrefixBindings prefixes;
    private final String whereAPartIsFound;

    /**
     * Creates the resolver.
     *
     * @param prefixes          the prefixes of the shipped files
     * @param whereAPartIsFound ends the reason for a handle that names a part of a resource: what reading
     *                          the resource itself does with its parts
     */
    public Handles(final PrefixBindings prefixes, final String whereAPartIsFound) {
        this.prefixes = Objects.requireNonNull(prefixes, "prefixes");
        this.whereAPartIsFound = Objects.requireNonNull(whereAPartIsFound, "whereAPartIsFound");
    }

    /**
     * A handle resolved to an IRI, or why it resolves to none.
     *
     * @param iri     the IRI, which need not name a resource; empty if the handle stands for none
     * @param problem why there is no IRI, empty if there is one
     */
    public record Resolution(Optional<IRI> iri, String problem) {

        /** Checks the components. */
        public Resolution {
            Objects.requireNonNull(iri, "iri");
            Objects.requireNonNull(problem, "problem");
        }

        private static Resolution of(final IRI iri) {
            return new Resolution(Optional.of(iri), "");
        }

        private static Resolution failed(final String problem) {
            return new Resolution(Optional.empty(), problem);
        }
    }

    /**
     * Resolves a handle to the one IRI a resource can have.
     *
     * @param written the handle as written
     * @param stored  the state the handle is looked up in
     * @return the IRI, which need not name a resource, or the reason there is none
     */
    public Resolution resolve(final String written, final ReadStoredResources.Stored stored) {
        String handle = written.strip();
        if (handle.isEmpty()) {
            return Resolution.failed("an empty handle names no resource; pass a business code such as"
                    + " ITEM-1, a full IRI or a prefixed name");
        }
        if (handle.startsWith(BLANK_NODE_PREFIX)) {
            return Resolution.failed("a blank node \"" + handle + "\" has no handle that stays the same"
                    + " between two reads; pass the business code or IRI of the resource holding it");
        }
        List<IRI> iris = stored.named(handle);
        if (iris.size() > 1) {
            return Resolution.failed("the code " + handle + " names several resources: "
                    + iris.stream().map(IRI::getIRIString).sorted().toList()
                    + "; pass the IRI of the one you mean");
        }
        if (iris.isEmpty()) {
            if (isCode(handle)) {
                return Resolution.failed("no resource carries the code " + handle);
            }
            return Resolution.failed(prefixes.expand(handle).isPresent()
                    ? "\"" + handle + "\" is no valid IRI; pass a business code, a full IRI or a prefixed name"
                    : "the prefix of \"" + handle + "\" is not bound; the prefixes are "
                            + prefixes.byPrefix().keySet().stream().sorted().toList()
                            + ". Pass a full IRI or a business code instead");
        }
        String iri = iris.getFirst().getIRIString();
        int fragment = iri.indexOf(FRAGMENT);
        if (fragment < 0) {
            return Resolution.of(iris.getFirst());
        }
        String base = iri.substring(0, fragment);
        return Resolution.failed(!stored.resource(RDF_FACTORY.createIRI(base)).isEmpty()
                ? "<" + iri + "> is part of <" + base + ">; read that resource, " + whereAPartIsFound
                : "<" + iri + "> names no resource, the IRI of a resource carries no '#';"
                        + " it is a term of the ontology, which describe explains, or part of a resource that"
                        + " does not exist");
    }

    /**
     * Whether a handle is written like a business code: every other handle carries a colon.
     *
     * @param handle a handle without surrounding white space
     * @return true for a business code, whether or not a resource carries it
     */
    public static boolean isCode(final String handle) {
        return !handle.isEmpty() && handle.indexOf(':') < 0;
    }
}
