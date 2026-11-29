// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package de.hauschel.arknet.adr.adapter.kogniordf.migration;

import static de.hauschel.arknet.adr.adapter.kogniordf.migration.StoredRecords.code;
import static de.hauschel.arknet.adr.adapter.kogniordf.migration.StoredRecords.iri;
import static de.hauschel.arknet.adr.adapter.kogniordf.migration.StoredRecords.isRecord;

import java.util.Comparator;
import java.util.List;
import java.util.stream.Collectors;

import io.kogn.rdf.terms.BlankNodeOrIRI;
import io.kogn.rdf.terms.Graph;
import io.kogn.rdf.terms.IRI;
import io.kogn.rdf.terms.Literal;
import io.kogn.rdf.terms.Triple;

import de.hauschel.arknet.persistence.SchemaMigrationStep;

/**
 * Removes the decision date of a Proposed decision record. Releases before the date rule
 * (kogn-io/arknet#374) stored the day a record was written as its decision date; the day a decision
 * is taken is recorded when it is accepted or rejected, and {@code ashapes:ADR-proposedUndated}
 * rejects every write that leaves such a record Proposed. A decided record keeps its date. On data
 * without a dated Proposed record the step does nothing.
 */
public final class AdrProposedDateStep implements SchemaMigrationStep {

    static final String ID = "0120-adr-proposed-date";

    @Override
    public String id() {
        return ID;
    }

    @Override
    public void apply(Work work) {
        Graph content = work.content();
        IRI decisionDate = iri(V0_12_0Iris.DECISION_DATE);
        List<BlankNodeOrIRI> proposed = content.stream(null, iri(V0_12_0Iris.ADR_STATUS), iri(V0_12_0Iris.PROPOSED))
                .map(Triple::getSubject)
                .filter(record -> isRecord(content, record))
                .distinct()
                .sorted(Comparator.comparing(BlankNodeOrIRI::ntriplesString))
                .toList();
        for (BlankNodeOrIRI record : proposed) {
            List<Triple> dates = content.stream(record, decisionDate, null).toList();
            if (dates.isEmpty()) {
                continue;
            }
            dates.forEach(content::remove);
            String removed = dates.stream()
                    .map(Triple::getObject)
                    .map(date -> date instanceof Literal literal ? literal.getLexicalForm() : date.ntriplesString())
                    .sorted()
                    .collect(Collectors.joining(", "));
            work.note(code(content, record) + ": removed the decision date " + removed + " of a Proposed decision");
        }
    }
}
