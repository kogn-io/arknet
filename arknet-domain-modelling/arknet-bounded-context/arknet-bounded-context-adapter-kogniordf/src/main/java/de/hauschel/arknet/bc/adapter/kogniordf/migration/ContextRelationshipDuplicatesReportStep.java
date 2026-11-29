// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package de.hauschel.arknet.bc.adapter.kogniordf.migration;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import java.util.TreeSet;

import de.hauschel.arknet.persistence.SchemaMigrationStep;
import io.kogn.rdf.terms.IRI;
import io.kogn.rdf.terms.Literal;
import io.kogn.rdf.terms.RDF;
import io.kogn.rdf.terms.RDFTerm;
import io.kogn.rdf.terms.ReadableGraph;
import io.kogn.rdf.terms.SimpleRdf;
import io.kogn.rdf.terms.Triple;

/**
 * Reports context relationships that join the same upstream and downstream context with the same
 * relationship type, and changes nothing. The typed core returns the existing relationship for such
 * a triple; only a document could create a second one.
 *
 * <p>Report only, because a step may change a resource but not remove it, and removing a
 * relationship is the one way to heal a duplicate. The way out: {@code bc_unlink_context} with the
 * reported triple removes every relationship carrying it, and {@code bc_link_context} with the same
 * triple then creates one again.</p>
 */
public final class ContextRelationshipDuplicatesReportStep implements SchemaMigrationStep {

    /** The step id; frozen once it reached a release. */
    public static final String ID = "0340-context-relationship-duplicates-report";

    private final RDF rdf = new SimpleRdf();

    @Override
    public String id() {
        return ID;
    }

    @Override
    public void apply(Work work) {
        ReadableGraph content = work.content();
        IRI upstream = rdf.createIRI(V0_12_0Iris.UPSTREAM);
        IRI downstream = rdf.createIRI(V0_12_0Iris.DOWNSTREAM);
        IRI relationshipType = rdf.createIRI(V0_12_0Iris.RELATIONSHIP_TYPE);
        Map<String, TreeSet<String>> relationshipsByTriple = new TreeMap<>();
        content.stream(null, rdf.createIRI(V0_12_0Iris.RDF_TYPE), rdf.createIRI(V0_12_0Iris.CONTEXT_RELATIONSHIP))
                .map(Triple::getSubject)
                .filter(IRI.class::isInstance)
                .map(IRI.class::cast)
                .distinct()
                .forEach(relationship -> {
                    Optional<RDFTerm> from = single(content, relationship, upstream);
                    Optional<RDFTerm> to = single(content, relationship, downstream);
                    Optional<RDFTerm> kind = single(content, relationship, relationshipType);
                    if (from.isEmpty() || to.isEmpty() || kind.isEmpty()) {
                        return;
                    }
                    String triple = name(content, from.get()) + " -> " + name(content, to.get()) + " ("
                            + localName(kind.get()) + ")";
                    relationshipsByTriple.computeIfAbsent(triple, key -> new TreeSet<>())
                            .add(relationship.getIRIString());
                });
        relationshipsByTriple.forEach((triple, relationships) -> {
            if (relationships.size() > 1) {
                work.note("left " + relationships.size() + " context relationships " + triple + " in place: "
                        + String.join(", ", relationships)
                        + "; bc_unlink_context removes all of them, bc_link_context then creates one again");
            }
        });
    }

    /** The one value of {@code property}; none when it is missing or several - not a duplicate to report then. */
    private static Optional<RDFTerm> single(ReadableGraph content, IRI subject, IRI property) {
        List<RDFTerm> values = content.stream(subject, property, null).map(Triple::getObject).toList();
        return values.size() == 1 ? Optional.of(values.getFirst()) : Optional.empty();
    }

    private String name(ReadableGraph content, RDFTerm context) {
        if (!(context instanceof IRI iri)) {
            return context.ntriplesString();
        }
        return content.stream(iri, rdf.createIRI(V0_12_0Iris.IDENTIFIER), null)
                .map(Triple::getObject)
                .filter(Literal.class::isInstance)
                .map(code -> ((Literal) code).getLexicalForm())
                .sorted()
                .findFirst()
                .orElse(iri.getIRIString());
    }

    private static String localName(RDFTerm term) {
        String value = term instanceof IRI iri ? iri.getIRIString() : term.ntriplesString();
        return value.substring(value.lastIndexOf('#') + 1);
    }
}
