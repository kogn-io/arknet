// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package de.hauschel.arknet.mcp.trace;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Path;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import io.kogn.rdf.dataset.hosting.DatasetHandle;
import io.kogn.rdf.dataset.hosting.DatasetId;
import io.kogn.rdf.dataset.hosting.DatasetLifecycle;

import de.hauschel.arknet.analysis.domain.TraceabilityGraph;
import de.hauschel.arknet.kernel.DisplayLocale;
import de.hauschel.arknet.kernel.ProjectId;
import de.hauschel.arknet.mcp.DomainLabelPredicates;
import de.hauschel.arknet.mcp.SeededResources;
import de.hauschel.arknet.mcp.SubmitSeed;
import de.hauschel.arknet.persistence.LabelPredicates;
import de.hauschel.arknet.persistence.StoreReader;
import de.hauschel.arknet.persistence.StoreSnapshot;
import de.hauschel.arknet.resource.adapter.kogniordf.KognioRdfResourceRepositoryFactory;
import de.hauschel.arknet.resource.application.port.in.SubmitResult;

/**
 * The ADR side of the traceability traversal (issue #69), seeded through {@code submit} the way
 * production writes it - hand-written triples only for the legacy edge no write path produces any
 * more - and queried through {@link TraceabilityGraph} directly.
 *
 * <p>Kept in its own class rather than folded into {@link TraceabilityGraphTest}: an ADR pointing at
 * that fixture's requirements and bounded context would enlarge every one of its
 * {@code dependents}-based expectations, turning a focused regression suite into one that has to be
 * re-counted whenever a new edge type joins the graph.</p>
 */
class TraceabilityGraphAdrEdgesTest {

    private static final ProjectId PROJECT = new ProjectId("trace-graph-adr-test");

    private static final String ADR_GRAPH = "https://w3id.org/arknet/model/content";

    @TempDir
    Path storageDir;

    private DatasetLifecycle lifecycle;
    private TraceabilityGraph graph;

    private String fr1;
    private String bc1;
    private String term1;
    private String term2;
    private String adr1;
    private String adr2;
    private String adr3;
    private String adr4;
    private String adr5;
    private String adr6;

    @BeforeEach
    void setUp() {
        lifecycle = KognioRdfResourceRepositoryFactory.persistentLifecycle(storageDir);
        SubmitSeed seed = new SubmitSeed(lifecycle);

        // TERM-2 (issue #406): never usesTerm'd by anything - mentioned only in ADR prose, once
        // without the edge (ADR-5) and once with it (ADR-6).
        SubmitResult model = seed.submit(PROJECT, """
                [] a arkres:Create ; arkres:object _:term1 .
                _:term1 a skos:Concept ; skos:prefLabel "Bounded Context"@en ;
                    skos:definition "Eine explizite Grenze, innerhalb derer ein Domaenenmodell gilt."@en .
                [] a arkres:Create ; arkres:object _:term2 .
                _:term2 a skos:Concept ; skos:prefLabel "Checkpoint"@en ;
                    skos:definition "Ein wiederherstellbarer Zwischenstand."@en .
                [] a arkres:Create ; arkres:object _:fr1 .
                _:fr1 a arkreq:FunctionalRequirement ; dcterms:title "Login"@en ;
                    dcterms:description "The system shall authenticate a user."@en ; arkreq:priority arkreq:MustHave ;
                    arkreq:acceptanceCriterion [ arknet:position 1 ;
                        arkreq:criterionText "Login succeeds with valid credentials"@en ] .
                [] a arkres:Create ; arkres:object _:bc1 .
                _:bc1 a arkddd:BoundedContext ; arknet:name "Ordering"@en ;
                    arkddd:domainVision "Wir verarbeiten Bestellungen."@en .
                """);
        term1 = SeededResources.iriOf(model, "TERM-1");
        term2 = SeededResources.iriOf(model, "TERM-2");
        fr1 = SeededResources.iriOf(model, "FR-1");
        bc1 = SeededResources.iriOf(model, "BC-1");

        // ADR-1 addresses FR-1 and affects BC-1; ADR-2 supersedes ADR-1 (kogn-io/arknet#357: the
        // supersededBy edge - and the SUPERSEDED status it is coupled to - is written on the
        // superseded decision, ADR-1, pointing at its successor ADR-2). ADR-2 also uses TERM-1
        // (kogn-io/arknet#393). ADR-5 (issue #406) names TERM-2's label ("Checkpoint") in context,
        // decision, a consequence's statement and a considered option's name/rationale - none of
        // that prose is backed by an arkarch:usesTerm edge, the exact gap orphan_check's mention
        // scan used to miss for ADRs. ADR-6 names the same label but DOES carry the
        // arkarch:usesTerm edge to TERM-2 - the relationship is already recorded, so this must not
        // be reported as an unlinked mention. The store assigns the codes in document order.
        SubmitResult decisions = seed.submit(PROJECT, """
                [] a arkres:Create ; arkres:object _:adr1 .
                _:adr1 a arkarch:ADR ; arknet:name "Use an embedded triple store"@de ;
                    arkarch:context "A single-user client must work without a server."@de ;
                    arkarch:decision "Use kognio-rdf behind an out-port."@de ;
                    arkarch:addressesRequirement <%s> ; arkarch:affectsContext <%s> .
                [] a arkres:Create ; arkres:object _:adr2 .
                _:adr2 a arkarch:ADR ; arknet:name "Swap the store"@de ;
                    arkarch:context "The embedded store no longer covers the team case."@de ;
                    arkarch:decision "Move to a remote endpoint behind the same out-port."@de ;
                    arkarch:usesTerm <%s> .
                [] a arkres:Create ; arkres:object _:adr3 .
                _:adr3 a arkarch:ADR ; arknet:name "Store data in files"@de ;
                    arkarch:context "An earlier storage choice."@de ;
                    arkarch:decision "Use plain files behind an out-port."@de .
                [] a arkres:Create ; arkres:object _:adr4 .
                _:adr4 a arkarch:ADR ; arknet:name "Swap to files, then back"@de ;
                    arkarch:context "The file-based approach did not scale either."@de ;
                    arkarch:decision "Revisit the embedded triple store."@de .
                [] a arkres:Create ; arkres:object _:adr5 .
                _:adr5 a arkarch:ADR ; arknet:name "Add checkpoints"@en ;
                    arkarch:context "Recovery needs a way to resume from a Checkpoint after a crash."@en ;
                    arkarch:decision "Introduce periodic checkpoints."@en ;
                    arkarch:consequence [ arknet:position 1 ; arkarch:statement "Adds Checkpoint overhead on write."@en ;
                        arkarch:consequenceType arkarch:Neutral ] ;
                    arkarch:consideredOption [ arknet:position 1 ; arknet:name "Checkpoint replay"@en ;
                        arkarch:rationale "Never adds a Checkpoint but is slower."@en ;
                        arkarch:outcome arkarch:OptionRejected ] .
                [] a arkres:Create ; arkres:object _:adr6 .
                _:adr6 a arkarch:ADR ; arknet:name "Reuse the checkpoint format"@en ;
                    arkarch:context "This decision also introduces a Checkpoint mechanism."@en ;
                    arkarch:decision "Reuse the same Checkpoint format as ADR-5."@en ;
                    arkarch:usesTerm <%s> .
                """.formatted(fr1, bc1, term1, term2));
        adr1 = SeededResources.iriOf(decisions, "ADR-1");
        adr2 = SeededResources.iriOf(decisions, "ADR-2");
        adr3 = SeededResources.iriOf(decisions, "ADR-3");
        adr4 = SeededResources.iriOf(decisions, "ADR-4");
        adr5 = SeededResources.iriOf(decisions, "ADR-5");
        adr6 = SeededResources.iriOf(decisions, "ADR-6");

        // ADR-1 and ADR-2 accepted, ADR-1 superseded by ADR-2; ADR-3 accepted and deprecated.
        seed.submit(PROJECT, """
                [] a arkres:Update ; arkres:object <%s> ; arkres:set [ arkarch:status arkarch:Accepted ] .
                [] a arkres:Update ; arkres:object <%s> ; arkres:set [ arkarch:status arkarch:Accepted ] .
                [] a arkres:Update ; arkres:object <%s> ; arkres:set [ arkarch:status arkarch:Accepted ] .
                """.formatted(adr1, adr2, adr3));
        seed.submit(PROJECT, """
                [] a arkres:Update ; arkres:object <%s> ;
                    arkres:set [ arkarch:status arkarch:Superseded ; arkarch:supersededBy <%s> ] .
                [] a arkres:Update ; arkres:object <%s> ; arkres:set [ arkarch:status arkarch:Deprecated ] .
                """.formatted(adr1, adr2, adr3));

        // ADR-4 legacy-supersedes ADR-3 (no write path produces it, the schema migration removes it): a
        // raw triple of the parked property arkarch:supersedes.
        try (DatasetHandle handle = lifecycle.acquire(new DatasetId(PROJECT.value()))) {
            handle.transactor().inTransaction(tx -> {
                tx.update("INSERT DATA { GRAPH <" + ADR_GRAPH + "> { <" + adr4
                        + "> <https://w3id.org/arknet/architecture#supersedes> <" + adr3 + "> } }");
                return null;
            });
        }

        StoreSnapshot snapshot = new StoreReader(lifecycle,
                    LabelPredicates.generic().with(DomainLabelPredicates.iris())).readSnapshot(PROJECT);
        graph = TraceabilityGraph.of(snapshot, DisplayLocale.DEFAULT);
    }

    @AfterEach
    void tearDown() {
        lifecycle.shutDown(new DatasetId(PROJECT.value()));
    }

    /**
     * Changing a requirement affects the decision that addresses it - and, transitively, the decision
     * that supersedes that one.
     */
    @Test
    void dependentsOfARequirementReachTheAddressingAdrAndItsSuccessor() {
        assertThat(graph.dependents(fr1)).containsExactlyInAnyOrder(adr1, adr2);
    }

    /** Changing a bounded context affects the decision that declares itself affected by it. */
    @Test
    void dependentsOfABoundedContextReachTheAffectingAdr() {
        assertThat(graph.dependents(bc1)).containsExactlyInAnyOrder(adr1, adr2);
    }

    /** Changing a decision affects the decision that supersedes it. */
    @Test
    void dependentsOfASupersededAdrReachItsSuccessor() {
        assertThat(graph.dependents(adr1)).containsExactly(adr2);
    }

    /**
     * The backward closure is one-directional: the newest decision is the one nothing points at, so
     * nothing depends on it.
     */
    @Test
    void dependentsOfTheSupersedingAdrAreEmpty() {
        assertThat(graph.dependents(adr2)).isEmpty();
    }

    /**
     * A stored {@code arkarch:supersedes} triple is no succession: the property is parked, the delete
     * guard of {@code submit} derives no edge from it, and impact analysis follows none either.
     */
    @Test
    void aStoredParkedSupersedesTripleIsNotFollowed() {
        assertThat(graph.dependents(adr3)).isEmpty();
    }

    /** The digest names decisions by their business code, never by their opaque IRI. */
    @Test
    void adrsCarryTheirBusinessCodeAsTheirDisplayHandle() {
        assertThat(graph.identifierOf(adr1)).contains("ADR-1");
        assertThat(graph.identifierOf(adr2)).contains("ADR-2");
    }

    /**
     * Changing a glossary term affects the decision that uses it via {@code arkarch:usesTerm}
     * (kogn-io/arknet#393) - the same backward reasoning already exercised for
     * {@code addressesRequirement}/{@code affectsContext} above.
     */
    @Test
    void dependentsOfATermReachTheAdrThatUsesIt() {
        assertThat(graph.dependents(term1)).contains(adr2);
    }

    /** A term used only by an ADR must not be reported as an orphan by {@code orphan_check}. */
    @Test
    void aTermUsedOnlyByAnAdrIsNotAnOrphan() {
        assertThat(graph.isReferencedTerm(term1)).isTrue();
    }

    /**
     * {@link TraceabilityGraph#adrFieldTexts(String)} must read every prose field the issue names:
     * name, context, decision, each consequence's statement, each considered option's own name and
     * rationale.
     */
    @Test
    void adrFieldTextsOfAdr5CoversNameContextDecisionConsequenceAndConsideredOption() {
        assertThat(graph.adrFieldTexts(adr5).stream().map(TraceabilityGraph.FieldText::text).toList()).containsExactlyInAnyOrder(
                "Add checkpoints",
                "Recovery needs a way to resume from a Checkpoint after a crash.",
                "Introduce periodic checkpoints.",
                "Adds Checkpoint overhead on write.",
                "Checkpoint replay",
                "Never adds a Checkpoint but is slower.");
    }

    /**
     * The exact symptom issue #406 exists for: an ADR's own prose names a glossary term no
     * {@code arkarch:usesTerm} edge backs up. {@code orphan_check}'s "Mentioned in text but not
     * linked" list must surface it, exactly as it already does for a requirement, use case or
     * bounded context.
     */
    @Test
    void unlinkedMentionsFlagsAnAdrsProseMentionWithNoUsesTermEdge() {
        assertThat(graph.unlinkedMentions())
                .filteredOn(mention -> mention.sourceIri().equals(adr5))
                .extracting(TraceabilityGraph.UnlinkedMention::termIri, TraceabilityGraph.UnlinkedMention::edgeLocalName)
                .containsExactly(org.assertj.core.api.Assertions.tuple(term2, "usesTerm"));
    }

    /**
     * The negative case: an ADR that already carries {@code arkarch:usesTerm} to the term its prose
     * names must not be reported - the relationship is already recorded, mirroring how a use case's
     * own {@code primaryRole} mention in its goal is not flagged either (issue #333).
     */
    @Test
    void unlinkedMentionsDoesNotFlagAnAdrsMentionOfItsOwnLinkedTerm() {
        assertThat(graph.unlinkedMentions())
                .filteredOn(mention -> mention.sourceIri().equals(adr6))
                .isEmpty();
    }
}
