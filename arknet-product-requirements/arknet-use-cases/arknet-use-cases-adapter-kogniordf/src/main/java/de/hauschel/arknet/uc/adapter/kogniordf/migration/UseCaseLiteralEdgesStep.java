// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package de.hauschel.arknet.uc.adapter.kogniordf.migration;

import java.util.Comparator;
import java.util.List;

import io.kogn.rdf.terms.BlankNodeOrIRI;
import io.kogn.rdf.terms.Graph;
import io.kogn.rdf.terms.IRI;
import io.kogn.rdf.terms.Literal;
import io.kogn.rdf.terms.RDF;
import io.kogn.rdf.terms.SimpleRdf;
import io.kogn.rdf.terms.Triple;

import de.hauschel.arknet.persistence.SchemaMigrationStep;

/**
 * Drops a literal where a use case's {@code supportingRole} or {@code extensionStep} edge needs a
 * resource. Both edges point at another resource (a role, a step); a literal there references
 * nothing and the shape requires an IRI. An edge to an IRI stays, whatever it points at.
 */
public final class UseCaseLiteralEdgesStep implements SchemaMigrationStep {

    static final String ID = "0420-use-case-literal-edges-dropped";

    private final RDF rdf = new SimpleRdf();
    private final List<IRI> edges = List.of(rdf.createIRI(V0_12_0Iris.SUPPORTING_ROLE),
            rdf.createIRI(V0_12_0Iris.EXTENSION_STEP));

    @Override
    public String id() {
        return ID;
    }

    @Override
    public void apply(final Work work) {
        final Graph content = work.content();
        final List<Triple> literalEdges = edges.stream()
                .flatMap(edge -> content.stream(null, edge, null))
                .filter(triple -> triple.getObject() instanceof Literal)
                .sorted(Comparator.comparing(UseCaseLiteralEdgesStep::describe))
                .toList();
        for (final Triple triple : literalEdges) {
            content.remove(triple);
            work.note("dropped, the object must be a resource, not a literal: " + describe(triple));
        }
    }

    private static String describe(final Triple triple) {
        final BlankNodeOrIRI subject = triple.getSubject();
        return subject.ntriplesString() + " " + triple.getPredicate().ntriplesString() + " "
                + triple.getObject().ntriplesString();
    }
}
