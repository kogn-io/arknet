// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package de.hauschel.arknet.adr.adapter.kogniordf.migration;

import java.util.Set;
import java.util.stream.Collectors;

import io.kogn.rdf.terms.BlankNodeOrIRI;
import io.kogn.rdf.terms.IRI;
import io.kogn.rdf.terms.Literal;
import io.kogn.rdf.terms.RDF;
import io.kogn.rdf.terms.RDFTerm;
import io.kogn.rdf.terms.ReadableGraph;
import io.kogn.rdf.terms.SimpleRdf;
import io.kogn.rdf.terms.Triple;
import io.kogn.rdf.terms.vocab.VocabRdf;

/** Reads the decision records of a content graph in the form release 0.12.0 stored them. */
final class StoredRecords {

    private static final RDF RDF_FACTORY = new SimpleRdf();

    private StoredRecords() {
    }

    static IRI iri(String value) {
        return RDF_FACTORY.createIRI(value);
    }

    static boolean isRecord(ReadableGraph content, RDFTerm node) {
        return node instanceof BlankNodeOrIRI subject
                && content.stream(subject, VocabRdf.TYPE, iri(V0_12_0Iris.ADR_TYPE)).findAny().isPresent();
    }

    /** The status IRIs a record carries; one for every record a release wrote. */
    static Set<String> statuses(ReadableGraph content, BlankNodeOrIRI record) {
        return content.stream(record, iri(V0_12_0Iris.ADR_STATUS), null)
                .map(Triple::getObject)
                .filter(IRI.class::isInstance)
                .map(status -> ((IRI) status).getIRIString())
                .collect(Collectors.toSet());
    }

    /** The record's code for a report line, or the node itself where it has none. */
    static String code(ReadableGraph content, RDFTerm node) {
        if (node instanceof BlankNodeOrIRI subject) {
            return content.stream(subject, iri(V0_12_0Iris.IDENTIFIER), null)
                    .map(Triple::getObject)
                    .filter(Literal.class::isInstance)
                    .map(identifier -> ((Literal) identifier).getLexicalForm())
                    .sorted()
                    .findFirst()
                    .orElse(node.ntriplesString());
        }
        return node.ntriplesString();
    }

    /** The local name of a status IRI ({@code Proposed}), for a report line. */
    static String statusName(Set<String> statuses) {
        if (statuses.size() != 1) {
            return "without a single status";
        }
        String status = statuses.iterator().next();
        return status.substring(status.lastIndexOf('#') + 1);
    }
}
