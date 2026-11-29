// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package de.hauschel.arknet.ul.adapter.kogniordf.migration;

import java.util.Comparator;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

import de.hauschel.arknet.persistence.SchemaMigrationStep;
import io.kogn.rdf.terms.Graph;
import io.kogn.rdf.terms.IRI;
import io.kogn.rdf.terms.Literal;
import io.kogn.rdf.terms.RDF;
import io.kogn.rdf.terms.RDFTerm;
import io.kogn.rdf.terms.SimpleRdf;
import io.kogn.rdf.terms.Triple;

/**
 * Removes the former actor facet from a glossary term that nothing refers to as an actor: the
 * {@code arkproc:} actor types on a {@code skos:Concept} and its {@code arkproc:actorRole}. A
 * glossary term has been a {@code skos:Concept} and nothing more since actors became a resource of
 * their own, and the actor shapes reject the leftover facet.
 *
 * <p>"Nothing refers to it as an actor" means: no triple has the term as its object except the
 * glossary edges ({@code skos:broader}, {@code skos:related}, the language and delimited terms of a
 * bounded context, {@code usesTerm} of a requirement, use case or decision). A term some other edge
 * points at - a role's {@code arkproc:filledBy}, say - is left unchanged and reported: whether it
 * is split into a term and an actor is not decided here.</p>
 */
public final class TermActorTypeWithoutEdgeStep implements SchemaMigrationStep {

    /** The step id; frozen once it reached a release. */
    public static final String ID = "0330-term-actor-type-without-edge";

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
        Set<IRI> actorTypes = V0_12_0Iris.ACTOR_TYPES.stream().map(rdf::createIRI).collect(Collectors.toSet());
        Set<IRI> glossaryEdges = V0_12_0Iris.GLOSSARY_EDGES.stream().map(rdf::createIRI)
                .collect(Collectors.toSet());
        List<IRI> terms = content.stream(null, type, concept)
                .map(Triple::getSubject)
                .filter(IRI.class::isInstance)
                .map(IRI.class::cast)
                .filter(term -> content.stream(term, type, null).anyMatch(t -> actorTypes.contains(t.getObject())))
                .distinct()
                .sorted(TermCodes.byRunningNumber(content))
                .toList();
        IRI actorRole = rdf.createIRI(V0_12_0Iris.ACTOR_ROLE);
        for (IRI term : terms) {
            String name = TermCodes.name(content, term);
            List<String> referencedVia = content.stream(null, null, term)
                    .map(Triple::getPredicate)
                    .filter(predicate -> !glossaryEdges.contains(predicate))
                    .map(IRI::getIRIString)
                    .distinct()
                    .sorted()
                    .toList();
            if (!referencedVia.isEmpty()) {
                work.note("left " + name + " unchanged: it carries an actor type and is referenced via "
                        + String.join(", ", referencedVia));
                continue;
            }
            List<Triple> facet = content.stream(term, null, null)
                    .filter(t -> t.getPredicate().equals(type) && actorTypes.contains(t.getObject())
                            || t.getPredicate().equals(actorRole))
                    .toList();
            String removed = facet.stream()
                    .map(t -> t.getPredicate().equals(type) ? ((IRI) t.getObject()).getIRIString()
                            : V0_12_0Iris.ACTOR_ROLE + " " + shown(t.getObject()))
                    .sorted(Comparator.naturalOrder())
                    .collect(Collectors.joining(", "));
            facet.forEach(content::remove);
            work.note("removed the actor facet of " + name + ": " + removed);
        }
    }

    private static String shown(RDFTerm value) {
        return value instanceof Literal literal ? "\"" + literal.getLexicalForm() + "\"" : value.ntriplesString();
    }
}
