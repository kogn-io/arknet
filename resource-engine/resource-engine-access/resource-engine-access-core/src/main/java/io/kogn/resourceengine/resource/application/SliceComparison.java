// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package io.kogn.resourceengine.resource.application;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;

import io.kogn.rdf.terms.BlankNode;
import io.kogn.rdf.terms.BlankNodeOrIRI;
import io.kogn.rdf.terms.IRI;
import io.kogn.rdf.terms.RDFTerm;
import io.kogn.rdf.terms.ReadableGraph;
import io.kogn.rdf.terms.Triple;
import io.kogn.rdf.terms.vocab.VocabDct;

import io.kogn.resourceengine.resource.domain.ResourceSchema;

/**
 * Compares the stored slice of a resource with the slice a create of the same IRI would write
 *: equal means the same content, not that one contains the other.
 *
 * <p>What only the engine assigns does not count: the business code, and the names of owned children,
 * which are compared by their fields, their position included. A blank node is compared by its
 * content too, since its name means nothing. Everything else counts, a stored value outside the
 * fields of the type included.</p>
 */
final class SliceComparison {

    private final ResourceSchema schema;
    private final IRI subject;
    /** One number per distinct content of a nameless node, shared by both slices. */
    private final Map<Map<Statement, Integer>, Integer> contents = new HashMap<>();

    private SliceComparison(final ResourceSchema schema, final IRI subject) {
        this.schema = schema;
        this.subject = subject;
    }

    /**
     * The properties of {@code subject} whose values differ between the two slices.
     *
     * @param schema  names the fields that own their children
     * @param subject the resource
     * @param stored  its stored slice
     * @param created the slice the create would write, with or without a code
     * @return the property IRIs, sorted, empty if both slices hold the same content
     */
    static List<String> differences(final ResourceSchema schema, final IRI subject, final ReadableGraph stored,
            final ReadableGraph created) {
        SliceComparison comparison = new SliceComparison(schema, subject);
        Side left = comparison.new Side(stored);
        Side right = comparison.new Side(created);
        Map<Statement, Integer> storedStatements = left.statements(subject);
        Map<Statement, Integer> createdStatements = right.statements(subject);
        Set<String> differing = new TreeSet<>();
        Set<Statement> all = new HashSet<>(storedStatements.keySet());
        all.addAll(createdStatements.keySet());
        all.stream()
                .filter(statement -> !Objects.equals(storedStatements.get(statement), createdStatements.get(statement)))
                .forEach(statement -> differing.add(statement.predicate().getIRIString()));
        if (differing.isEmpty()) {
            left.unreached().forEach(triple -> differing.add(triple.getPredicate().getIRIString()));
            right.unreached().forEach(triple -> differing.add(triple.getPredicate().getIRIString()));
        }
        return new ArrayList<>(differing);
    }

    /** One value of one property; the object of a nameless node is a {@link Content}. */
    private record Statement(IRI predicate, Object object) {
    }

    /** The content of a nameless node, by its number. */
    private record Content(int number) {
    }

    /** One of the two slices. */
    private final class Side {

        private final ReadableGraph slice;
        private final Set<RDFTerm> children = new HashSet<>();
        private final Map<RDFTerm, Object> read = new HashMap<>();

        private Side(final ReadableGraph slice) {
            this.slice = slice;
            String ownFragments = subject.getIRIString() + "#";
            slice.stream(subject, null, null)
                    .filter(triple -> schema.ownedField(triple.getPredicate()).isPresent())
                    .map(Triple::getObject)
                    .filter(object -> object instanceof IRI child && child.getIRIString().startsWith(ownFragments))
                    .forEach(children::add);
        }

        private Map<Statement, Integer> statements(final BlankNodeOrIRI node) {
            Map<Statement, Integer> statements = new HashMap<>();
            slice.stream(node, null, null)
                    .filter(triple -> !assignedCode(triple))
                    .forEach(triple -> statements.merge(
                            new Statement(triple.getPredicate(), comparable(triple.getObject())), 1, Integer::sum));
            return statements;
        }

        private Object comparable(final RDFTerm object) {
            if (!(object instanceof BlankNode) && !children.contains(object)) {
                return object;
            }
            Object known = read.get(object);
            if (known != null) {
                return known;
            }
            // A stored cycle of nameless nodes meets this unique mark and so equals nothing a create writes.
            read.put(object, new Object());
            Map<Statement, Integer> statements = statements((BlankNodeOrIRI) object);
            Integer number = contents.computeIfAbsent(statements, key -> contents.size());
            Content content = new Content(number);
            read.put(object, content);
            return content;
        }

        /** The triples of the slice no value of the resource leads to, such as those of an orphaned child. */
        private List<Triple> unreached() {
            return slice.stream()
                    .filter(triple -> !subject.equals(triple.getSubject()) && !read.containsKey(triple.getSubject()))
                    .toList();
        }

        private boolean assignedCode(final Triple triple) {
            return subject.equals(triple.getSubject()) && VocabDct.IDENTIFIER.equals(triple.getPredicate());
        }
    }
}
