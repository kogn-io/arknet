// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package de.hauschel.arknet.architecture;

import static org.junit.jupiter.api.Assertions.assertTrue;

import java.lang.reflect.Field;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;

import org.junit.jupiter.api.Test;

import io.kogn.rdf.rdf4j.dataset.GraphImportRdf4j;
import io.kogn.rdf.rdf4j.shacl.ShaclValidationRdf4j;
import io.kogn.rdf.terms.IRI;
import io.kogn.rdf.terms.RDF;
import io.kogn.rdf.terms.SimpleRdf;

import de.hauschel.arknet.analysis.domain.TraceabilityGraph;
import io.kogn.resourceengine.persistence.StoreIris;
import io.kogn.resourceengine.resource.adapter.kogniordf.KognioRdfResourceRepositoryFactory;
import io.kogn.resourceengine.resource.domain.ResourceSchema;
import io.kogn.resourceengine.storebackend.rdf4j.Rdf4jTurtlePrefixes;

/**
 * Nails down that the tool asked "what breaks if I change this" never contradicts the one that
 * enforces the answer.
 *
 * <p>Two descriptions of the same edges meet here from opposite ends. The delete guard of
 * {@code submit} refuses to delete a resource while another one still points at it over an edge
 * {@link ResourceSchema#edgesTo} names - every property the shipped shapes constrain to the
 * resource's class ({@code sh:class}) or the shipped ontologies give it as {@code rdfs:range}.
 * {@code TraceabilityGraph} carries the hand-written {@code DEPENDENT_EDGE_PREDICATES} (plus the
 * one-member forward set) naming the edges {@code impact_analysis} traverses. An edge in the first
 * set but not the second produces exactly the contradiction issue #293 named when it put
 * {@code arkddd:upstream}/{@code arkddd:downstream} into both, and kogn-io/arknet#405 repeated for
 * {@code arkact:filledBy}: {@code impact_analysis} answers "nothing depends on this" for exactly
 * the resource whose delete is then refused with "still referenced".</p>
 *
 * <p>{@code orphan_check} is deliberately out of scope here: it does not read this set at all, but
 * three dedicated predicate checks of its own, and whether an orphan check ought to honour a guarded
 * edge is a question about what "orphan" means per resource type, not about this consistency
 * obligation.</p>
 *
 * <p><strong>Why the obligation runs in one direction only.</strong> Every guarded edge must be
 * traversed, but not every traversed edge guards a delete: {@code arkreq:mainStep}/
 * {@code arkreq:extensionStep} are in the traversal purely to hop a reached step back to its use
 * case. So this test asserts containment, never equality.</p>
 *
 * <p><strong>Why this cannot be caught elsewhere.</strong> The guard side derives itself from the
 * shapes and ontologies, so a new edge is guarded the moment it ships. The traversal does not: it is
 * a different module's private field in a different bounded context's reading path, and
 * kogn-io/arknet#566 shipped six guarded edges it did not know about while every test in either
 * module stayed green. Nothing but this test ties the two sides together.</p>
 *
 * <p><strong>Why reflection.</strong> The traversal sets are private implementation detail, and
 * widening them just so a test can read them would turn an internal into API. A rename or move fails
 * this test loudly rather than silently skipping the check.</p>
 */
class ImpactAnalysisFollowsEveryDeleteGuardEdgeTest {

    private static final RDF RDF_FACTORY = new SimpleRdf();

    /**
     * Guarded edges impact analysis leaves out on purpose, each with its reason. {@code arkarch:relatedTo}
     * and {@code skos:related} are symmetric "see also" links: following them would make every
     * related resource reachable from every other one ({@code TraceabilityGraph}'s javadoc on
     * {@code DEPENDENT_EDGE_PREDICATES} says so for {@code relatedTo}). {@code skos:broader} is
     * directed. The delete guard blocks on it (the former typed term core did so too, at v0.13.0,
     * and so does the guard of {@code submit}, which derives its edges from the shapes), but
     * impact analysis does not follow it; whether a changed broader term should report its narrower
     * terms as affected is an open question. Listed here so the gap stays visible instead of
     * turning the check off.
     */
    private static final Set<String> NOT_TRAVERSED = Set.of(
            "https://w3id.org/arknet/architecture#relatedTo",
            "http://www.w3.org/2004/02/skos/core#related",
            "http://www.w3.org/2004/02/skos/core#broader");

    @Test
    void everyPredicateADeleteGuardBlocksOnIsTraversedByImpactAnalysis() {
        // given
        ResourceSchema schema = new KognioRdfResourceRepositoryFactory(new ShaclValidationRdf4j(),
                new GraphImportRdf4j(), new Rdf4jTurtlePrefixes(),
                new StoreIris("https://example.org/id/", "https://example.org/graph/")).schema();
        Set<String> traversed = traversedPredicates();

        // when
        Map<String, Set<String>> gapsByType = new TreeMap<>();
        for (String type : schema.resourceTypes()) {
            Set<String> gap = new TreeSet<>();
            for (IRI edge : schema.edgesTo(Set.of(RDF_FACTORY.createIRI(type)))) {
                gap.add(edge.getIRIString());
            }
            gap.removeAll(traversed);
            gap.removeAll(NOT_TRAVERSED);
            if (!gap.isEmpty()) {
                gapsByType.put(type, gap);
            }
        }

        // then
        assertTrue(!schema.resourceTypes().isEmpty(), "the schema knows no resource type - the ontology "
                + "modules are missing from this module's classpath, and the check below would pass vacuously");
        assertTrue(gapsByType.isEmpty(),
                () -> "impact_analysis does not follow these delete-blocking edges: " + gapsByType
                        + " - add them to TraceabilityGraph.DEPENDENT_EDGE_PREDICATES, or, if the edge "
                        + "is genuinely not an impact edge, say so in that field's javadoc and exclude "
                        + "it here on purpose");
    }

    /** The union of {@code TraceabilityGraph}'s backward- and forward-followed predicate sets. */
    private static Set<String> traversedPredicates() {
        Set<String> traversed = new HashSet<>(predicateSetOf("DEPENDENT_EDGE_PREDICATES"));
        traversed.addAll(predicateSetOf("FORWARD_DEPENDENT_EDGE_PREDICATES"));
        return traversed;
    }

    @SuppressWarnings("unchecked")
    private static Set<String> predicateSetOf(final String fieldName) {
        try {
            Field field = TraceabilityGraph.class.getDeclaredField(fieldName);
            field.setAccessible(true);
            return (Set<String>) field.get(null);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException("TraceabilityGraph." + fieldName
                    + " is gone or is no longer a private static Set<String> - this test reads it "
                    + "reflectively; adjust the test rather than dropping the check", e);
        }
    }
}
