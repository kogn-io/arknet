// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package de.hauschel.arknet.persistence.migration;

import java.util.Comparator;
import java.util.List;

import io.kogn.rdf.terms.BlankNodeOrIRI;
import io.kogn.rdf.terms.Graph;
import io.kogn.rdf.terms.IRI;
import io.kogn.rdf.terms.Literal;
import io.kogn.rdf.terms.RDF;
import io.kogn.rdf.terms.RDFTerm;
import io.kogn.rdf.terms.SimpleRdf;
import io.kogn.rdf.terms.Triple;
import io.kogn.rdf.terms.vocab.VocabDct;
import io.kogn.rdf.terms.vocab.VocabRdf;

import de.hauschel.arknet.persistence.SchemaMigrationStep;

/**
 * Removes the legacy succession edge a v0.13.0 store may still carry: a stored
 * {@code A arkarch:supersedes B} becomes {@code B arkarch:supersededBy A}, the only form any write
 * records. Where B does not record that succession yet, the step adds it before removing the legacy
 * edge and lists the addition in the migration report; where B already names another successor - an
 * earlier {@code supersededBy}, or a second legacy edge pointing at B - it adds the edge all the same
 * and says so in the report, and the final-state check of the migration lists the resulting violation.
 * The status of B stays as it is.
 *
 * <p>A legacy edge whose target is no stored decision (no IRI typed {@code arkarch:ADR} in the content
 * graph) is removed without a counterpart and listed with its target: adding a triple to a subject
 * without a resource of its own would create one. No legacy edge stays.</p>
 *
 * <p>The step names the properties it changes itself, never through {@code ArkarchVocabulary}. On
 * data without the legacy edge it does nothing.</p>
 */
public final class AdrLegacySupersedesRemovedStep implements SchemaMigrationStep {

    static final String ID = "0910-adr-legacy-supersedes-removed";

    private static final String ARKARCH = "https://w3id.org/arknet/architecture#";

    private final RDF rdf = new SimpleRdf();
    private final IRI adr = rdf.createIRI(ARKARCH + "ADR");
    private final IRI supersedes = rdf.createIRI(ARKARCH + "supersedes");
    private final IRI supersededBy = rdf.createIRI(ARKARCH + "supersededBy");

    @Override
    public String id() {
        return ID;
    }

    @Override
    public void apply(final Work work) {
        final Graph content = work.content();
        final List<Triple> legacy = content.stream(null, supersedes, null)
                .sorted(Comparator.comparing((Triple edge) -> code(content, edge.getSubject()))
                        .thenComparing(edge -> code(content, edge.getObject())))
                .toList();
        int removed = 0;
        for (final Triple edge : legacy) {
            final String successor = code(content, edge.getSubject());
            final String superseded = code(content, edge.getObject());
            if (!(edge.getObject() instanceof IRI target) || !isDecision(content, target)) {
                work.note(successor + " supersedes " + superseded + ": removed, " + superseded
                        + " is no stored decision");
            } else if (!content.contains(rdf.createTriple(target, supersededBy, edge.getSubject()))) {
                work.note(successor + " supersedes " + superseded + ": added " + superseded + " superseded by "
                        + successor + otherSuccessors(content, target, edge.getSubject()));
                content.add(target, supersededBy, edge.getSubject());
            }
            content.remove(edge);
            removed++;
        }
        if (removed > 0) {
            work.note("removed " + removed + " legacy supersedes edge(s)");
        }
    }

    private boolean isDecision(final Graph content, final IRI node) {
        return content.contains(rdf.createTriple(node, VocabRdf.TYPE, adr));
    }

    /** The report suffix naming the successors {@code target} already records besides {@code successor}. */
    private String otherSuccessors(final Graph content, final IRI target, final BlankNodeOrIRI successor) {
        final List<String> others = content.stream(target, supersededBy, null)
                .map(Triple::getObject)
                .filter(other -> !other.equals(successor))
                .map(other -> code(content, other))
                .sorted()
                .toList();
        if (others.isEmpty()) {
            return "";
        }
        return "; " + code(content, target) + " already names " + String.join(", ", others) + " as its successor";
    }

    /** The business code of a node, or its N-Triples form if it carries none. */
    private static String code(final Graph content, final RDFTerm node) {
        if (!(node instanceof BlankNodeOrIRI subject)) {
            return node.ntriplesString();
        }
        return content.stream(subject, VocabDct.IDENTIFIER, null)
                .map(Triple::getObject)
                .filter(Literal.class::isInstance)
                .map(literal -> ((Literal) literal).getLexicalForm())
                .sorted()
                .findFirst()
                .orElse(node.ntriplesString());
    }
}
