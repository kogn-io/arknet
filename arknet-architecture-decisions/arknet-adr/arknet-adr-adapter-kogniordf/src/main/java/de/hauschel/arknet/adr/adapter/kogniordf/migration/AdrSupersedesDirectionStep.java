// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package de.hauschel.arknet.adr.adapter.kogniordf.migration;

import static de.hauschel.arknet.adr.adapter.kogniordf.migration.StoredRecords.code;
import static de.hauschel.arknet.adr.adapter.kogniordf.migration.StoredRecords.iri;
import static de.hauschel.arknet.adr.adapter.kogniordf.migration.StoredRecords.isRecord;
import static de.hauschel.arknet.adr.adapter.kogniordf.migration.StoredRecords.statusName;
import static de.hauschel.arknet.adr.adapter.kogniordf.migration.StoredRecords.statuses;

import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

import io.kogn.rdf.terms.BlankNodeOrIRI;
import io.kogn.rdf.terms.Graph;
import io.kogn.rdf.terms.IRI;
import io.kogn.rdf.terms.RDF;
import io.kogn.rdf.terms.RDFTerm;
import io.kogn.rdf.terms.SimpleRdf;
import io.kogn.rdf.terms.Triple;

import de.hauschel.arknet.persistence.SchemaMigrationStep;

/**
 * Turns the supersession edge of the releases before kogn-io/arknet#357 around: a stored
 * {@code A arkarch:supersedes B} becomes {@code B arkarch:supersededBy A}, the form every write
 * since then records, together with the status Superseded on B.
 *
 * <ul>
 *   <li>B is Accepted: the edge is reversed and B becomes Superseded - the regular transition, the
 *       same two triples {@code adr_supersede} writes; B's decision date stays.</li>
 *   <li>B is Superseded without a successor: the edge is reversed, the status stays.</li>
 *   <li>B already names A as its successor: the old edge is dropped, nothing is written twice.</li>
 *   <li>B is Proposed, Rejected or Deprecated, or already superseded by another decision, or A is
 *       B: only an Accepted decision can be superseded, so the edge is dropped and reported.</li>
 *   <li>B is no decision record of the dataset, or two legacy edges name B: nothing decides which
 *       successor B keeps, so the edge stays unchanged and is reported.</li>
 * </ul>
 *
 * <p>Every case reads B's status as it was before the step, so a chain {@code C supersedes B
 * supersedes A} heals both links whatever order the edges come in. On data without the old edge
 * the step does nothing.</p>
 */
public final class AdrSupersedesDirectionStep implements SchemaMigrationStep {

    static final String ID = "0110-adr-supersedes-direction";

    private final RDF rdf = new SimpleRdf();

    @Override
    public String id() {
        return ID;
    }

    @Override
    public void apply(Work work) {
        Graph content = work.content();
        IRI supersedes = iri(V0_12_0Iris.SUPERSEDES);
        List<Triple> legacy = content.stream(null, supersedes, null)
                .sorted(Comparator.comparing((Triple edge) -> edge.getSubject().ntriplesString())
                        .thenComparing(edge -> edge.getObject().ntriplesString()))
                .toList();
        Map<RDFTerm, Long> edgesPerTarget = legacy.stream()
                .collect(Collectors.groupingBy(Triple::getObject, Collectors.counting()));
        Map<BlankNodeOrIRI, Set<String>> statusBefore = new HashMap<>();
        legacy.stream()
                .map(Triple::getObject)
                .filter(target -> isRecord(content, target))
                .map(BlankNodeOrIRI.class::cast)
                .distinct()
                .forEach(target -> statusBefore.put(target, statuses(content, target)));

        for (Triple edge : legacy) {
            heal(work, edge, edgesPerTarget, statusBefore::get);
        }
    }

    private void heal(Work work, Triple edge, Map<RDFTerm, Long> edgesPerTarget,
            Function<BlankNodeOrIRI, Set<String>> statusBefore) {
        Graph content = work.content();
        BlankNodeOrIRI successor = edge.getSubject();
        RDFTerm target = edge.getObject();
        String prefix = code(content, successor) + " supersedes " + code(content, target) + ": ";
        if (successor.equals(target)) {
            content.remove(edge);
            work.note(prefix + "dropped, a decision cannot supersede itself");
            return;
        }
        if (!isRecord(content, target)) {
            work.note(prefix + "left unchanged, the superseded decision does not exist");
            return;
        }
        BlankNodeOrIRI superseded = (BlankNodeOrIRI) target;
        String supersededCode = code(content, superseded);
        long edges = edgesPerTarget.get(target);
        if (edges > 1) {
            work.note(prefix + "left unchanged, " + supersededCode + " has " + edges
                    + " legacy successors and keeps at most one");
            return;
        }
        IRI supersededBy = iri(V0_12_0Iris.SUPERSEDED_BY);
        List<RDFTerm> recorded = content.stream(superseded, supersededBy, null).map(Triple::getObject).toList();
        if (recorded.contains(successor)) {
            content.remove(edge);
            work.note(prefix + "dropped, " + supersededCode + " already records " + code(content, successor)
                    + " as its successor");
            return;
        }
        if (!recorded.isEmpty()) {
            content.remove(edge);
            work.note(prefix + "dropped, " + supersededCode + " is already superseded by "
                    + recorded.stream().map(other -> code(content, other)).sorted().collect(Collectors.joining(", ")));
            return;
        }
        Set<String> status = statusBefore.apply(superseded);
        String reversed = "reversed to " + supersededCode + " supersededBy " + code(content, successor);
        if (status.equals(Set.of(V0_12_0Iris.ACCEPTED))) {
            content.remove(edge);
            content.add(superseded, supersededBy, successor);
            content.remove(rdf.createTriple(superseded, iri(V0_12_0Iris.ADR_STATUS), iri(V0_12_0Iris.ACCEPTED)));
            content.add(superseded, iri(V0_12_0Iris.ADR_STATUS), iri(V0_12_0Iris.SUPERSEDED));
            work.note(prefix + reversed + ", " + supersededCode + " is now Superseded");
            return;
        }
        if (status.equals(Set.of(V0_12_0Iris.SUPERSEDED))) {
            content.remove(edge);
            content.add(superseded, supersededBy, successor);
            work.note(prefix + reversed);
            return;
        }
        content.remove(edge);
        work.note(prefix + "dropped, " + supersededCode + " is " + statusName(status)
                + " and only an Accepted decision can be superseded");
    }
}
