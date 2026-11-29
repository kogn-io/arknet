// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package de.hauschel.arknet.ul.adapter.kogniordf.migration;

import java.util.List;

import de.hauschel.arknet.persistence.SchemaMigrationStep;
import io.kogn.rdf.terms.Graph;
import io.kogn.rdf.terms.IRI;
import io.kogn.rdf.terms.RDF;
import io.kogn.rdf.terms.SimpleRdf;
import io.kogn.rdf.terms.Triple;

/**
 * Removes {@code skos:inScheme} from every glossary term. The glossary is the project's dataset,
 * not a scheme node: no write path stores the scheme, no read path follows the edge, and terms
 * created through {@code submit} never carried it.
 *
 * <p>A scheme node a dataset happens to hold is left in place: a step may change a resource but not
 * remove it. The report gives the number of terms the edge was removed from.</p>
 */
public final class TermSchemeEdgeRemovedStep implements SchemaMigrationStep {

    /** The step id; frozen once it reached a release. */
    public static final String ID = "0320-term-scheme-edge-removed";

    private final RDF rdf = new SimpleRdf();

    @Override
    public String id() {
        return ID;
    }

    @Override
    public void apply(Work work) {
        Graph content = work.content();
        IRI type = rdf.createIRI(V0_12_0Iris.RDF_TYPE);
        IRI concept = rdf.createIRI(V0_12_0Iris.CONCEPT);
        List<Triple> edges = content.stream(null, rdf.createIRI(V0_12_0Iris.IN_SCHEME), null)
                .filter(edge -> content.contains(rdf.createTriple(edge.getSubject(), type, concept)))
                .toList();
        if (edges.isEmpty()) {
            return;
        }
        long terms = edges.stream().map(Triple::getSubject).distinct().count();
        edges.forEach(content::remove);
        work.note("removed skos:inScheme from " + terms + " terms");
    }
}
