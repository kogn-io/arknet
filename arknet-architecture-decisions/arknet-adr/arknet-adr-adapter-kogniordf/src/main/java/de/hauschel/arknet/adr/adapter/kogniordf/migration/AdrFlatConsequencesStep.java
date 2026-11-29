// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package de.hauschel.arknet.adr.adapter.kogniordf.migration;

import static de.hauschel.arknet.adr.adapter.kogniordf.migration.StoredRecords.code;
import static de.hauschel.arknet.adr.adapter.kogniordf.migration.StoredRecords.iri;
import static de.hauschel.arknet.adr.adapter.kogniordf.migration.StoredRecords.isRecord;

import java.util.Comparator;
import java.util.List;
import java.util.Map;

import io.kogn.rdf.terms.BlankNodeOrIRI;
import io.kogn.rdf.terms.Graph;
import io.kogn.rdf.terms.IRI;
import io.kogn.rdf.terms.Literal;
import io.kogn.rdf.terms.RDFTerm;
import io.kogn.rdf.terms.Triple;

import de.hauschel.arknet.persistence.SchemaMigrationStep;

/**
 * Removes the flat {@code arkarch:adrConsequences} and {@code arkarch:adrAlternatives} literals of a
 * decision record. Releases before the structured consequences and considered options
 * (kogn-io/arknet#357) stored both as free text; no tool writes them any more, and the text carries
 * no type or outcome a structured child could be built from without inventing one. The step removes
 * them from every record, whatever its status, and writes each removed text in full into the report,
 * so it survives there; nothing else of the record changes. On data without a flat literal the step
 * does nothing. A node that carries one but is no decision record keeps it and is reported.
 */
public final class AdrFlatConsequencesStep implements SchemaMigrationStep {

    static final String ID = "0130-adr-flat-consequences";

    /** The flat fields in report order, each with the name a report line gives it. */
    private static final List<Map.Entry<String, String>> FIELDS = List.of(
            Map.entry(V0_12_0Iris.ADR_CONSEQUENCES, "adrConsequences"),
            Map.entry(V0_12_0Iris.ADR_ALTERNATIVES, "adrAlternatives"));

    @Override
    public String id() {
        return ID;
    }

    @Override
    public void apply(Work work) {
        Graph content = work.content();
        for (Map.Entry<String, String> field : FIELDS) {
            IRI property = iri(field.getKey());
            List<Triple> flat = content.stream(null, property, null)
                    .sorted(Comparator.comparing((Triple triple) -> triple.getSubject().ntriplesString())
                            .thenComparing(triple -> triple.getObject().ntriplesString()))
                    .toList();
            for (Triple triple : flat) {
                BlankNodeOrIRI subject = triple.getSubject();
                if (!isRecord(content, subject)) {
                    work.note(subject.ntriplesString() + ": kept the flat " + field.getValue()
                            + " of a node that is no decision record");
                    continue;
                }
                content.remove(triple);
                work.note(code(content, subject) + ": removed the flat " + field.getValue() + " text"
                        + language(triple.getObject()) + ": " + text(triple.getObject()));
            }
        }
    }

    private static String language(RDFTerm value) {
        if (value instanceof Literal literal) {
            return literal.getLanguageTag().map(tag -> " @" + tag).orElse("");
        }
        return "";
    }

    private static String text(RDFTerm value) {
        return value instanceof Literal literal ? literal.getLexicalForm() : value.ntriplesString();
    }
}
