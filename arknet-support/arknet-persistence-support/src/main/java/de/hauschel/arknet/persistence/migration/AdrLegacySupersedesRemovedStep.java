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

import de.hauschel.arknet.persistence.SchemaMigrationStep;

/**
 * Removes the legacy succession edge a v0.13.0 store may still carry: a stored
 * {@code A arkarch:supersedes B} goes where {@code B arkarch:supersededBy A} records the same
 * succession, the only form any write records. A legacy edge without that counterpart stays and is
 * listed in the migration report: nothing in the store says whether the succession it states holds.
 *
 * <p>The step names the property it removes itself, never through {@code ArkarchVocabulary}. On data
 * without the legacy edge it does nothing.</p>
 */
public final class AdrLegacySupersedesRemovedStep implements SchemaMigrationStep {

    static final String ID = "0910-adr-legacy-supersedes-removed";

    private static final String ARKARCH = "https://w3id.org/arknet/architecture#";

    private final RDF rdf = new SimpleRdf();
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
            if (counterpartExists(content, edge)) {
                content.remove(edge);
                removed++;
                continue;
            }
            final String successor = code(content, edge.getSubject());
            final String superseded = code(content, edge.getObject());
            work.note(successor + " supersedes " + superseded + ": kept, " + superseded + " does not record "
                    + successor + " as its successor");
        }
        if (removed > 0) {
            work.note("removed " + removed + " legacy supersedes edge(s) whose successor edge exists");
        }
    }

    private boolean counterpartExists(final Graph content, final Triple edge) {
        return edge.getObject() instanceof BlankNodeOrIRI superseded
                && content.contains(rdf.createTriple(superseded, supersededBy, edge.getSubject()));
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
