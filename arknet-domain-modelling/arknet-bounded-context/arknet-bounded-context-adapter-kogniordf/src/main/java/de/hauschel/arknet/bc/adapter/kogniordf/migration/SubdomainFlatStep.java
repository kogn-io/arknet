// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package de.hauschel.arknet.bc.adapter.kogniordf.migration;

import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

import de.hauschel.arknet.persistence.SchemaMigrationStep;
import io.kogn.rdf.terms.Graph;
import io.kogn.rdf.terms.IRI;
import io.kogn.rdf.terms.RDF;
import io.kogn.rdf.terms.RDFTerm;
import io.kogn.rdf.terms.SimpleRdf;
import io.kogn.rdf.terms.Triple;

/**
 * Moves the subdomain classification of a bounded context from the subdomain node release 0.12.0
 * wrote onto the context itself: {@code <bc> arkddd:partOf <bc>#Subdomain . <bc>#Subdomain a
 * arkddd:Subdomain ; arkddd:subdomainType <type>} becomes {@code <bc> arkddd:subdomainType <type>},
 * and the node and its {@code partOf} edge go (kogn-io/arknet#584). Runs after step {@code 0000},
 * which gives the node its fragment name.
 *
 * <p>Healed only where the reading is unambiguous: one subdomain node, a fragment of the context
 * no other subject points at, with at most one classification, which is one of the three subdomain
 * types, on a context that carries no flat classification yet. A node without a classification
 * goes without leaving one. Everything else - several subdomain nodes, a node with several
 * classifications, a classification that is none of the three subdomain types (the context's shape
 * would refuse it, and with it every later write on the context), a node outside the context's own
 * slice, a context that already carries a flat classification, a {@code partOf} edge to a node that
 * is no subdomain (a real {@code arkddd:Domain}), a subdomain node no context points at - is left
 * as it is and reported.</p>
 */
public final class SubdomainFlatStep implements SchemaMigrationStep {

    /** The step id; frozen once it reached a release. */
    public static final String ID = "0510-subdomain-flat";

    /** The classifications the context's shape admits; any other value stays on its node. */
    private static final List<String> SUBDOMAIN_TYPES = List.of(V0_12_0Iris.CORE_DOMAIN,
            V0_12_0Iris.SUPPORTING_DOMAIN, V0_12_0Iris.GENERIC_DOMAIN);

    private final RDF rdf = new SimpleRdf();
    private final IRI type = rdf.createIRI(V0_12_0Iris.RDF_TYPE);
    private final IRI boundedContext = rdf.createIRI(V0_12_0Iris.BOUNDED_CONTEXT);
    private final IRI partOf = rdf.createIRI(V0_12_0Iris.PART_OF);
    private final IRI subdomain = rdf.createIRI(V0_12_0Iris.SUBDOMAIN);
    private final IRI subdomainType = rdf.createIRI(V0_12_0Iris.SUBDOMAIN_TYPE);

    @Override
    public String id() {
        return ID;
    }

    @Override
    public void apply(final Work work) {
        Graph content = work.content();
        List<IRI> contexts = content.stream(null, type, boundedContext)
                .map(Triple::getSubject)
                .filter(IRI.class::isInstance)
                .map(IRI.class::cast)
                .distinct()
                .sorted((left, right) -> left.getIRIString().compareTo(right.getIRIString()))
                .toList();
        int flattened = 0;
        for (IRI context : contexts) {
            if (flatten(content, context, work)) {
                flattened++;
            }
        }
        if (flattened > 0) {
            work.note("moved the subdomain classification of " + flattened
                    + " bounded contexts from their subdomain node onto the context");
        }
        content.stream(null, type, subdomain)
                .map(Triple::getSubject)
                .distinct()
                .filter(node -> content.stream(null, partOf, node).findAny().isEmpty())
                .map(SubdomainFlatStep::text)
                .sorted()
                .forEach(node -> work.note("left subdomain node " + node
                        + " in place: no bounded context points at it"));
    }

    /** @return whether the context's classification was moved onto it */
    private boolean flatten(final Graph content, final IRI context, final Work work) {
        List<RDFTerm> parts = content.stream(context, partOf, null).map(Triple::getObject).toList();
        Set<RDFTerm> subdomainNodes = content.stream(null, type, subdomain).map(Triple::getSubject)
                .collect(Collectors.toSet());
        List<RDFTerm> nodes = parts.stream().filter(subdomainNodes::contains).toList();
        parts.stream()
                .filter(part -> !nodes.contains(part))
                .forEach(part -> work.note("left " + text(context) + " partOf " + text(part)
                        + " in place: it points at no subdomain node"));
        if (nodes.isEmpty()) {
            return false;
        }
        if (nodes.size() > 1) {
            work.note("left " + text(context) + " with " + nodes.size()
                    + " subdomain nodes in place: which one classifies it is not decidable");
            return false;
        }
        RDFTerm node = nodes.getFirst();
        if (!(node instanceof IRI nodeIri) || !nodeIri.getIRIString().startsWith(context.getIRIString() + "#")) {
            work.note("left " + text(context) + " partOf " + text(node)
                    + " in place: the subdomain node is not a fragment of the context");
            return false;
        }
        if (content.stream(null, null, node).anyMatch(edge -> !edge.getSubject().equals(context))) {
            work.note("left " + text(context) + " partOf " + text(node)
                    + " in place: another subject points at the subdomain node too");
            return false;
        }
        List<RDFTerm> types = content.stream(nodeIri, subdomainType, null).map(Triple::getObject).toList();
        if (types.size() > 1) {
            work.note("left " + text(context) + " partOf " + text(node) + " in place: the subdomain node carries "
                    + types.size() + " classifications");
            return false;
        }
        if (!types.isEmpty() && !SUBDOMAIN_TYPES.contains(text(types.getFirst()))) {
            work.note("left " + text(context) + " partOf " + text(node) + " in place: its classification "
                    + text(types.getFirst()) + " is none of " + String.join(", ", SUBDOMAIN_TYPES));
            return false;
        }
        if (content.stream(context, subdomainType, null).findAny().isPresent()) {
            work.note("left " + text(context) + " partOf " + text(node)
                    + " in place: the context already carries a classification of its own");
            return false;
        }
        List<Triple> nodeTriples = content.stream(nodeIri, null, null).toList();
        nodeTriples.forEach(content::remove);
        content.remove(rdf.createTriple(context, partOf, node));
        if (types.isEmpty()) {
            work.note("removed the subdomain node " + text(node) + " of " + text(context)
                    + ": it carried no classification");
            return false;
        }
        content.add(context, subdomainType, types.getFirst());
        return true;
    }

    private static String text(final RDFTerm term) {
        return term instanceof IRI iri ? iri.getIRIString() : term.ntriplesString();
    }
}
