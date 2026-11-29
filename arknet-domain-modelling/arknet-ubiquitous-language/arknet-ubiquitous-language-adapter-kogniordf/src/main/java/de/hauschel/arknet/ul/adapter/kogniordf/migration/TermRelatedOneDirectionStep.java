// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package de.hauschel.arknet.ul.adapter.kogniordf.migration;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

import de.hauschel.arknet.persistence.SchemaMigrationStep;
import io.kogn.rdf.terms.Graph;
import io.kogn.rdf.terms.IRI;
import io.kogn.rdf.terms.RDF;
import io.kogn.rdf.terms.SimpleRdf;
import io.kogn.rdf.terms.Triple;

/**
 * Keeps one direction of a pair of terms related both ways ({@code A skos:related B} and
 * {@code B skos:related A}), which {@code ulshapes:Term-related-oneDirection} forbids.
 *
 * <p>The edge of the term with the lower running number stays, the other one is removed and
 * reported. Nothing a reader sees changes: {@code skos:related} is symmetric, and every read path
 * merges the reverse direction back in. A one-sided edge and an edge of a term onto itself are
 * left alone; the latter is {@code ulshapes:Term-related-notSelf}'s concern.</p>
 */
public final class TermRelatedOneDirectionStep implements SchemaMigrationStep {

    /** The step id; frozen once it reached a release. */
    public static final String ID = "0310-term-related-one-direction";

    private final RDF rdf = new SimpleRdf();

    @Override
    public String id() {
        return ID;
    }

    @Override
    public void apply(Work work) {
        Graph content = work.content();
        IRI related = rdf.createIRI(V0_12_0Iris.RELATED);
        Comparator<IRI> order = TermCodes.byRunningNumber(content);
        List<Triple> dropped = new ArrayList<>();
        content.stream(null, related, null)
                .filter(edge -> edge.getSubject() instanceof IRI && edge.getObject() instanceof IRI)
                .filter(edge -> !edge.getSubject().equals(edge.getObject()))
                .filter(edge -> content.contains(rdf.createTriple((IRI) edge.getObject(), related, edge.getSubject())))
                .filter(edge -> order.compare((IRI) edge.getSubject(), (IRI) edge.getObject()) > 0)
                .forEach(dropped::add);
        dropped.sort(Comparator.comparing((Triple edge) -> (IRI) edge.getObject(), order)
                .thenComparing(edge -> (IRI) edge.getSubject(), order));
        for (Triple edge : dropped) {
            String kept = TermCodes.name(content, (IRI) edge.getObject());
            String removed = TermCodes.name(content, (IRI) edge.getSubject());
            work.note("kept " + kept + " skos:related " + removed + ", removed the reverse edge " + removed
                    + " skos:related " + kept);
        }
        dropped.forEach(content::remove);
    }
}
