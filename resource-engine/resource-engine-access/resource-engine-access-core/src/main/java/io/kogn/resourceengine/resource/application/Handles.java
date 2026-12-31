// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package io.kogn.resourceengine.resource.application;

import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Function;
import java.util.function.Predicate;

import io.kogn.rdf.terms.IRI;
import io.kogn.rdf.terms.RDF;
import io.kogn.rdf.terms.SimpleRdf;

import io.kogn.resourceengine.resource.application.port.out.ResourceReader;
import io.kogn.resourceengine.resource.domain.PrefixBindings;

/**
 * What a handle means: a business code, a full IRI or a prefixed name over the prefixes of the shipped
 * files. One place, so every read takes the same handles and gives the same reasons.
 */
final class Handles {

    private static final RDF RDF_FACTORY = new SimpleRdf();
    private static final char FRAGMENT = '#';
    private static final String BLANK_NODE_PREFIX = "_:";

    private final PrefixBindings prefixes;
    private final String whereAPartIsFound;

    /**
     * @param prefixes          the prefixes of the shipped files
     * @param whereAPartIsFound ends the reason for a handle that names a part of a resource: what reading
     *                          the resource itself does with its parts
     */
    Handles(final PrefixBindings prefixes, final String whereAPartIsFound) {
        this.prefixes = Objects.requireNonNull(prefixes, "prefixes");
        this.whereAPartIsFound = Objects.requireNonNull(whereAPartIsFound, "whereAPartIsFound");
    }

    /** A handle resolved to an IRI, or why it resolves to none. */
    record Resolution(Optional<IRI> iri, String problem) {

        private static Resolution of(final IRI iri) {
            return new Resolution(Optional.of(iri), "");
        }

        private static Resolution failed(final String problem) {
            return new Resolution(Optional.empty(), problem);
        }
    }

    /**
     * The IRIs a handle stands for: the living resources carrying a code, without one the deleted resource
     * that kept it; the one IRI a prefixed name or a full IRI means.
     *
     * @param snapshot the state the codes are looked up in
     * @param prefixes the prefixes of the shipped files
     * @param written  the handle as written
     * @return the IRIs, none if the handle stands for nothing
     */
    static List<IRI> named(final ResourceReader.Snapshot snapshot, final PrefixBindings prefixes,
            final String written) {
        String handle = written.strip();
        if (handle.isEmpty() || handle.startsWith(BLANK_NODE_PREFIX)) {
            return List.of();
        }
        if (isCode(handle)) {
            List<IRI> living = snapshot.withCode(handle);
            return living.isEmpty() ? snapshot.deletedWithCode(handle).stream().toList() : living;
        }
        return prefixes.expand(handle).map(RDF_FACTORY::createIRI).stream().toList();
    }

    /**
     * Resolves a handle to the one IRI a resource can have.
     *
     * @param written the handle as written
     * @param named   the IRIs a handle stands for, see {@link #named}; none for a string that is no IRI, if the
     *                caller sorts those out
     * @param stored  whether the dataset holds a living resource under an IRI without a {@code #}
     * @return the IRI, which need not name a resource, or the reason there is none
     */
    Resolution resolve(final String written, final Function<String, List<IRI>> named, final Predicate<IRI> stored) {
        String handle = written.strip();
        if (handle.isEmpty()) {
            return Resolution.failed("an empty handle names no resource; pass a business code such as"
                    + " ITEM-1, a full IRI or a prefixed name");
        }
        if (handle.startsWith(BLANK_NODE_PREFIX)) {
            return Resolution.failed("a blank node \"" + handle + "\" has no handle that stays the same"
                    + " between two reads; pass the business code or IRI of the resource holding it");
        }
        List<IRI> iris = named.apply(handle);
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
        return Resolution.failed(stored.test(RDF_FACTORY.createIRI(base))
                ? "<" + iri + "> is part of <" + base + ">; read that resource, " + whereAPartIsFound
                : "<" + iri + "> names no resource, the IRI of a resource carries no '#';"
                        + " it is a term of the ontology, which describe explains, or part of a resource that"
                        + " does not exist");
    }

    private static boolean isCode(final String handle) {
        return handle.indexOf(':') < 0;
    }
}
