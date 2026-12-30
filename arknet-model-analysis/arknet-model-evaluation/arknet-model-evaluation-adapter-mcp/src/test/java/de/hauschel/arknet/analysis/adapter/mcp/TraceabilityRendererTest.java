// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package de.hauschel.arknet.analysis.adapter.mcp;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import org.junit.jupiter.api.Test;

import de.hauschel.arknet.analysis.domain.TraceabilityGraph;
import io.kogn.resourceengine.kernel.DatasetKey;
import io.kogn.resourceengine.kernel.DisplayLocale;
import io.kogn.resourceengine.persistence.Prefixes;
import io.kogn.resourceengine.persistence.RdfNode;
import io.kogn.resourceengine.persistence.StoreSnapshot;
import io.kogn.resourceengine.persistence.Triple;

/**
 * Unit tests for {@link TraceabilityRenderer}. Builds snapshots from hand-made triples (same
 * pattern as {@code DigestRendererTest}) so the rendering is exercised without any store,
 * including the one case that is hard to provoke through the real repositories: a step-typed
 * intermediate node that must be traversed but never reported.
 */
class TraceabilityRendererTest {

    private static final String ID = "https://w3id.org/arknet/id/";
    private static final String ARKREQ = "https://w3id.org/arknet/requirements#";
    private static final String ARKDDD = "https://w3id.org/arknet/ddd#";
    private static final String ARKPROC = "https://w3id.org/arknet/actor#";
    private static final String SKOS = "http://www.w3.org/2004/02/skos/core#";
    private static final String RDF_TYPE = "http://www.w3.org/1999/02/22-rdf-syntax-ns#type";
    private static final String TITLE = "http://purl.org/dc/terms/title";
    private static final String DESCRIPTION = "http://purl.org/dc/terms/description";
    private static final String PREF_LABEL = SKOS + "prefLabel";
    private static final String IDENTIFIER = "http://purl.org/dc/terms/identifier";
    private static final String USES_TERM = ARKREQ + "usesTerm";
    private static final String MAIN_STEP = ARKREQ + "mainStep";
    private static final String STEP_REALISES = ARKREQ + "realises";
    private static final String PRIMARY_ROLE = ARKREQ + "primaryRole";
    private static final String SUPPORTING_ROLE = ARKREQ + "supportingRole";
    private static final String USE_CASE_GOAL = ARKREQ + "goal";
    private static final String ACCEPTANCE_CRITERION = ARKREQ + "acceptanceCriterion";
    private static final String CRITERION_TEXT = ARKREQ + "criterionText";
    private static final String ROLE_TYPE = ARKPROC + "Role";
    private static final String HUMAN_ACTOR_TYPE = ARKPROC + "HumanActor";
    private static final String FILLED_BY = ARKPROC + "filledBy";

    private static final String FR_1 = ID + "fr-1";
    private static final String FR_2 = ID + "fr-2";
    private static final String FR_10 = ID + "fr-10";
    private static final String TERM_1 = ID + "term-1";
    private static final String TERM_A = ID + "term-a";
    private static final String TERM_B = ID + "term-b";
    private static final String CRITERION_10 = ID + "criterion-10";
    private static final String TERM_C = ID + "term-c";
    private static final String STEP_1 = ID + "step-1";
    private static final String UC_1 = ID + "uc-1";
    private static final String UC_A = ID + "uc-a";
    private static final String UC_B = ID + "uc-b";
    private static final String UC_10 = ID + "uc-10";
    private static final String ROLE_A = ID + "role-a";
    private static final String ROLE_B = ID + "role-b";
    private static final String ROLE_C = ID + "role-c";
    private static final String ACTOR_A = ID + "actor-a";
    private static final String ACTOR_B = ID + "actor-b";

    private final TraceabilityRenderer renderer = new TraceabilityRenderer(TestPrefixes.domain());
    private static final DatasetKey DATASET = new DatasetKey("sample-project");

    @Test
    void traceMatrixReportsUsedTermsAndRealisingUseCasePerRequirement() {
        TraceabilityGraph graph = TraceabilityGraph.of(fixtureSnapshot(), DisplayLocale.DEFAULT);

        String matrix = renderer.traceMatrix(DATASET, graph);

        assertThat(matrix).contains("# Traceability matrix -- dataset sample-project -- 2 requirement(s)");
        assertThat(matrix).contains("FR-1 \"Login\"\n    uses terms  : TERM-1\n    realised by : UC1\n");
        assertThat(matrix).contains("FR-2 \"Logout\"\n    uses terms  : (none)\n    realised by : (none)\n");
        assertThat(matrix).endsWith(TraceabilityRenderer.TRACE_MATRIX_SCOPE);
    }

    @Test
    void traceMatrixLeavesOutTheTypeTagABusinessCodeAlreadyCarries() {
        TraceabilityGraph graph = TraceabilityGraph.of(fixtureSnapshot(), DisplayLocale.DEFAULT);

        String matrix = renderer.traceMatrix(DATASET, graph);

        assertThat(matrix).doesNotContain("[FunctionalRequirement]");
    }

    @Test
    void traceMatrixKeepsTheTypeTagForARequirementWithoutBusinessCode() {
        TraceabilityGraph graph = TraceabilityGraph.of(StoreSnapshot.of(ID, List.of(
                iri(FR_10, RDF_TYPE, ARKREQ + "NonFunctionalRequirement"),
                lit(FR_10, TITLE, "Fast"))), DisplayLocale.DEFAULT);

        String matrix = renderer.traceMatrix(DATASET, graph);

        assertThat(matrix).contains("fr-10 [NonFunctionalRequirement] \"Fast\"\n");
    }

    @Test
    void traceMatrixWithoutTermsDropsOnlyTheUsesTermsLines() {
        TraceabilityGraph graph = TraceabilityGraph.of(fixtureSnapshot(), DisplayLocale.DEFAULT);

        String matrix = renderer.traceMatrix(DATASET, graph, false);

        assertThat(matrix).contains("# Traceability matrix -- dataset sample-project -- 2 requirement(s)");
        assertThat(matrix).contains("FR-1 \"Login\"\n    realised by : UC1\n");
        assertThat(matrix).contains("FR-2 \"Logout\"\n    realised by : (none)\n");
        assertThat(matrix).doesNotContain("uses terms").doesNotContain("TERM-1");
        assertThat(matrix).endsWith(TraceabilityRenderer.TRACE_MATRIX_SCOPE_WITHOUT_TERMS);
    }

    @Test
    void traceMatrixWithTermsEqualsTheDefaultCall() {
        TraceabilityGraph graph = TraceabilityGraph.of(fixtureSnapshot(), DisplayLocale.DEFAULT);

        assertThat(renderer.traceMatrix(DATASET, graph, true)).isEqualTo(renderer.traceMatrix(DATASET, graph));
    }

    // The orphan check itself moved to OrphanCheckTest (core module) with kogn-io/arknet#473;
    // its rendering (now table-shaped, shared by store_check ORPHAN and the deprecated
    // orphan_check alias) is tested in StoreCheckRendererTest.

    /**
     * The load-bearing assertion: {@code impact_analysis} on TERM-1 must reach FR-1 (direct
     * {@code usesTerm} reference) and UC1 (through the {@code realises} then {@code
     * mainStep} hop) - but never STEP-1 itself, which is an aggregate-internal value object,
     * not a reportable artifact (see {@link TraceabilityGraph#dependents(String, boolean)}).
     */
    @Test
    void impactAnalysisCollapsesTheStepHopAndNeverReportsTheStepItself() {
        TraceabilityGraph graph = TraceabilityGraph.of(fixtureSnapshot(), DisplayLocale.DEFAULT);

        String impact = renderer.impactAnalysis(DATASET, graph, TERM_1, false);

        assertThat(impact).contains("# Impact analysis -- dataset sample-project -- target: TERM-1");
        assertThat(impact).contains("## Transitively affected (2)");
        assertThat(impact).contains("FR-1").contains("UC1");
        assertThat(impact).doesNotContain(STEP_1);
    }

    /**
     * {@code directOnly=true} narrows the same TERM-1 target to only FR-1: UC1 is two semantic
     * hops away (TERM-1 -&gt; FR-1 via {@code usesTerm}, FR-1 -&gt; UC1 via the step-collapsed
     * {@code realises} hop), so it must drop out of the depth-1 view (issue #594).
     */
    @Test
    void impactAnalysisWithDirectOnlyReportsOnlyTheDirectDependent() {
        TraceabilityGraph graph = TraceabilityGraph.of(fixtureSnapshot(), DisplayLocale.DEFAULT);

        String impact = renderer.impactAnalysis(DATASET, graph, TERM_1, true);

        assertThat(impact).contains("## Directly affected (1)");
        assertThat(impact).contains("FR-1").doesNotContain("UC1");
    }

    @Test
    void impactAnalysisOfAnUnreferencedResourceReportsNone() {
        TraceabilityGraph graph = TraceabilityGraph.of(fixtureSnapshot(), DisplayLocale.DEFAULT);

        String impact = renderer.impactAnalysis(DATASET, graph, FR_2, false);

        assertThat(impact).contains("## Transitively affected (0)");
        assertThat(impact).contains("- none");
    }

    /**
     * FR_2 carries no statements of its own kind here - it exists in the graph, just with no
     * incoming edge, which is what {@link #impactAnalysisOfAnUnreferencedResourceReportsNone}
     * covers. This is the different, previously unguarded case: a target IRI the graph has never
     * seen at all must render the same not-found notice {@code resource_get} uses instead of a
     * misleadingly complete "Transitively affected (0)" (issue #135).
     */
    @Test
    void impactAnalysisOfAnUnknownIriReportsNotFoundInsteadOfZeroAffected() {
        TraceabilityGraph graph = TraceabilityGraph.of(fixtureSnapshot(), DisplayLocale.DEFAULT);
        String unknownIri = ID + "fr-999";

        String impact = renderer.impactAnalysis(DATASET, graph, unknownIri, false);

        assertThat(impact).isEqualTo("Resource not found (no statements): " + unknownIri + "\n<" + unknownIri + ">");
        assertThat(impact).doesNotContain("Transitively affected");
    }

    @Test
    void roleUseCaseMatrixReportsBothDirectionsOfRoleInvolvement() {
        TraceabilityGraph graph = TraceabilityGraph.of(roleUseCaseFixtureSnapshot(), DisplayLocale.DEFAULT);

        String matrix = renderer.roleUseCaseMatrix(DATASET, graph);

        assertThat(matrix).contains("# Role/use-case matrix -- dataset sample-project");
        assertThat(matrix).contains("## Roles (2)");
        assertThat(matrix).contains("## Use cases (2)");
        String rolesSection = matrix.substring(matrix.indexOf("## Roles"), matrix.indexOf("## Use cases"));
        assertThat(rolesSection).contains("ROLE-A").contains("use cases : UCA, UCB");
        assertThat(rolesSection).contains("ROLE-B").contains("use cases : UCA");
        String useCasesSection = matrix.substring(matrix.indexOf("## Use cases"));
        assertThat(useCasesSection).contains("UCA").contains("roles     : ROLE-A, ROLE-B");
        assertThat(useCasesSection).contains("UCB").contains("roles     : ROLE-A");
    }

    /**
     * ROLE_C carries no {@code primaryRole}/{@code supportingRole} edge from any use case -
     * the exact gap issue #147 reports: the tool's own description promises "for every role",
     * but the "Roles" section used to be built exclusively from
     * {@link TraceabilityGraph#rolesOf(String)}, so a role no use case references yet never
     * appeared and the section's count silently under-reported. It must now show up, with
     * "(none)" for its use cases - the strongest signal that a use case is missing or that this
     * role belongs to a different bounded context.
     */
    @Test
    void roleUseCaseMatrixIncludesARoleNoUseCaseReferencesYet() {
        TraceabilityGraph graph = TraceabilityGraph.of(roleWithoutUseCaseFixtureSnapshot(), DisplayLocale.DEFAULT);

        String matrix = renderer.roleUseCaseMatrix(DATASET, graph);

        assertThat(matrix).contains("## Roles (2)");
        String rolesSection = matrix.substring(matrix.indexOf("## Roles"), matrix.indexOf("## Use cases"));
        assertThat(rolesSection).contains("ROLE-A").contains("use cases : UCA");
        assertThat(rolesSection).contains("ROLE-C").contains("use cases : (none)");
    }

    @Test
    void roleUseCaseMatrixReportsNoneForADatasetWithoutUseCases() {
        TraceabilityGraph graph = TraceabilityGraph.of(fixtureSnapshot(), DisplayLocale.DEFAULT);

        String matrix = renderer.roleUseCaseMatrix(DATASET, graph);

        assertThat(matrix).contains("## Roles (0)").contains("## Use cases (1)");
    }

    /**
     * Regression test for kogn-io/arknet#524 (P2 review finding): the "Actors" section re-wires
     * {@link TraceabilityGraph#actorIris()}, which lost its last production caller when
     * ADR-37/kogn-io/arknet#405 Part C repointed {@code primaryRole}/{@code supportingRole} away
     * from {@code arkact:Actor} at {@code arkact:Role}. {@link #ACTOR_A} is occupied by {@link
     * #ROLE_A} via {@code arkact:filledBy}; {@link #ACTOR_B} is occupied by nothing - the same
     * issue #147 promise the "Roles" section already keeps ({@link
     * #roleUseCaseMatrixIncludesARoleNoUseCaseReferencesYet()}), extended one hop further out to
     * the carrier side: an actor no role fills yet must still appear, with "(none)" rather than
     * silently dropping out of the inventory.
     */
    @Test
    void roleUseCaseMatrixIncludesActorsWithAndWithoutAFillingRole() {
        TraceabilityGraph graph = TraceabilityGraph.of(actorRoleFixtureSnapshot(), DisplayLocale.DEFAULT);

        String matrix = renderer.roleUseCaseMatrix(DATASET, graph);

        assertThat(matrix).contains("## Actors (2)");
        String actorsSection = matrix.substring(matrix.indexOf("## Actors"));
        assertThat(actorsSection).contains("ACTOR-A").contains("roles     : ROLE-A");
        assertThat(actorsSection).contains("ACTOR-B").contains("roles     : (none)");
    }

    @Test
    void termCooccurrenceFindsTermsNamedTogetherInRequirementAndUseCaseText() {
        TraceabilityGraph graph = TraceabilityGraph.of(termCooccurrenceFixtureSnapshot(), DisplayLocale.DEFAULT);

        String report = renderer.termCooccurrence(DATASET, graph);

        assertThat(report).contains("# Term co-occurrence -- dataset sample-project");
        assertThat(report).contains("## Term pairs named together in the same text (1)");
        assertThat(report).contains("TERM-A").contains("TERM-B").contains("2 text(s)");
        assertThat(report).contains("FR-10").contains("UC10");
        assertThat(report).doesNotContain("TERM-C");
    }

    /**
     * Regression test for issue #298: two terms sharing the exact same {@code skos:prefLabel}
     * (a homonym) must break their matching tie the same way {@code orphan_check}'s {@link
     * TraceabilityGraph#unlinkedMentions()} does - by business code ({@code
     * dcterms:identifier}), not by term IRI. The fixture deliberately picks IRIs and codes whose
     * sort orders disagree (the IRI-smaller term carries the code-larger, IRI-larger term carries
     * the code-smaller): before the fix, {@code termCooccurrences} sorted by IRI and would have
     * matched the mention to {@code TERM-HOMONYM-Z}; after the fix it must match the same
     * code-smallest term ({@code TERM-HOMONYM-A}) {@code unlinkedMentions} would pick for the
     * identical ambiguous mention.
     */
    @Test
    void termCooccurrenceBreaksAHomonymTieByBusinessCodeNotByTermIri() {
        String homonymIriSmaller = ID + "aaa-homonym";
        String homonymIriLarger = ID + "zzz-homonym";
        TraceabilityGraph graph = TraceabilityGraph.of(StoreSnapshot.of(ID, List.of(
                // IRI-smaller, but the code-*larger* of the two homonyms.
                iri(homonymIriSmaller, RDF_TYPE, SKOS + "Concept"),
                lit(homonymIriSmaller, PREF_LABEL, "Order"),
                lit(homonymIriSmaller, IDENTIFIER, "TERM-HOMONYM-Z"),

                // IRI-larger, but the code-*smaller* of the two homonyms - must win the tie.
                iri(homonymIriLarger, RDF_TYPE, SKOS + "Concept"),
                lit(homonymIriLarger, PREF_LABEL, "Order"),
                lit(homonymIriLarger, IDENTIFIER, "TERM-HOMONYM-A"),

                iri(TERM_C, RDF_TYPE, SKOS + "Concept"),
                lit(TERM_C, PREF_LABEL, "Kunde"),
                lit(TERM_C, IDENTIFIER, "TERM-C"),

                iri(FR_10, RDF_TYPE, ARKREQ + "FunctionalRequirement"),
                lit(FR_10, TITLE, "Bestellung"),
                lit(FR_10, IDENTIFIER, "FR-10"),
                lit(FR_10, DESCRIPTION, "Der Kunde platziert eine Order."))), DisplayLocale.DEFAULT);

        String report = renderer.termCooccurrence(DATASET, graph);

        assertThat(report).contains("## Term pairs named together in the same text (1)");
        assertThat(report).contains("TERM-C").contains("TERM-HOMONYM-A");
        assertThat(report).doesNotContain("TERM-HOMONYM-Z");
    }

    @Test
    void termCooccurrenceReportsNoneWhenNoTwoTermsShareAText() {
        TraceabilityGraph graph = TraceabilityGraph.of(fixtureSnapshot(), DisplayLocale.DEFAULT);

        String report = renderer.termCooccurrence(DATASET, graph);

        assertThat(report).contains("## Term pairs named together in the same text (0)");
        assertThat(report).contains("- none");
    }

    /**
     * Also pins kogn-io/arknet#697: {@code store_check ORPHAN} downgrades a term named only in an
     * acceptance criterion to a hint, but co-occurrence is a plain text statistic and still counts
     * the criterion-only term ("Bestellung" here) - the downgrade must not leak into it.
     */
    @Test
    void termCooccurrenceFindsTermsAcrossDifferentProseFieldsOfTheSameRequirement() {
        TraceabilityGraph graph = TraceabilityGraph.of(StoreSnapshot.of(ID, List.of(
                iri(TERM_A, RDF_TYPE, SKOS + "Concept"),
                lit(TERM_A, PREF_LABEL, "Kunde"),
                lit(TERM_A, IDENTIFIER, "TERM-A"),

                iri(TERM_B, RDF_TYPE, SKOS + "Concept"),
                lit(TERM_B, PREF_LABEL, "Bestellung"),
                lit(TERM_B, IDENTIFIER, "TERM-B"),

                iri(FR_10, RDF_TYPE, ARKREQ + "FunctionalRequirement"),
                lit(FR_10, TITLE, "Bestandsdaten"),
                lit(FR_10, IDENTIFIER, "FR-10"),
                lit(FR_10, DESCRIPTION, "Der Kunde meldet sich an."),
                iri(FR_10, ACCEPTANCE_CRITERION, CRITERION_10),
                iri(CRITERION_10, RDF_TYPE, ARKREQ + "AcceptanceCriterion"),
                lit(CRITERION_10, CRITERION_TEXT, "Die Bestellung wird angezeigt."))), DisplayLocale.DEFAULT);

        String report = renderer.termCooccurrence(DATASET, graph);

        assertThat(report).as("pair (1) exists only because criterion-only term TERM-B still counts (#697)")
                .contains("## Term pairs named together in the same text (1)");
        assertThat(report).contains("TERM-A").contains("TERM-B").contains("1 text(s)");
    }

    /** kogn-io/arknet#696: the same capitalisation and hyphen rules as {@code store_check ORPHAN}. */
    @Test
    void termCooccurrenceIgnoresALowercaseModalVerbAsTheCapitalisedTermInGermanText() {
        String report = renderer.termCooccurrence(DATASET,
                twoTermGraph("Soll", "Kunde", "Der Kunde soll zahlen.", "de"));

        assertThat(report).contains("## Term pairs named together in the same text (0)");
    }

    @Test
    void termCooccurrenceCountsTheCapitalisedTermInGermanText() {
        String report = renderer.termCooccurrence(DATASET,
                twoTermGraph("Soll", "Kunde", "Der Kunde und das Soll.", "de"));

        assertThat(report).contains("## Term pairs named together in the same text (1)");
    }

    @Test
    void termCooccurrenceKeepsCaseInsensitiveMatchingForEnglishAndUntaggedText() {
        assertThat(renderer.termCooccurrence(DATASET,
                twoTermGraph("Customer", "Order", "the customer places an order", "en")))
                .contains("## Term pairs named together in the same text (1)");
        assertThat(renderer.termCooccurrence(DATASET,
                twoTermGraph("Customer", "Order", "the customer places an order", null)))
                .contains("## Term pairs named together in the same text (1)");
    }

    @Test
    void termCooccurrenceIgnoresAHyphenatedCompoundAsItsPartTerm() {
        String report = renderer.termCooccurrence(DATASET,
                twoTermGraph("Kontoauszug", "Kunde", "Der Kunde startet den Kontoauszug-Import.", null));

        assertThat(report).contains("## Term pairs named together in the same text (0)");
    }

    private static TraceabilityGraph twoTermGraph(String labelA, String labelB, String description, String tag) {
        return TraceabilityGraph.of(StoreSnapshot.of(ID, List.of(
                iri(TERM_A, RDF_TYPE, SKOS + "Concept"),
                lit(TERM_A, PREF_LABEL, labelA),
                lit(TERM_A, IDENTIFIER, "TERM-A"),
                iri(TERM_B, RDF_TYPE, SKOS + "Concept"),
                lit(TERM_B, PREF_LABEL, labelB),
                lit(TERM_B, IDENTIFIER, "TERM-B"),
                iri(FR_10, RDF_TYPE, ARKREQ + "FunctionalRequirement"),
                lit(FR_10, IDENTIFIER, "FR-10"),
                new Triple(FR_10, DESCRIPTION, new RdfNode.Literal(description,
                        "http://www.w3.org/2001/XMLSchema#string", tag)))), DisplayLocale.DEFAULT);
    }

    private static StoreSnapshot roleUseCaseFixtureSnapshot() {
        return StoreSnapshot.of(ID, List.of(
                iri(ROLE_A, RDF_TYPE, ROLE_TYPE),
                lit(ROLE_A, PREF_LABEL, "Customer"),
                lit(ROLE_A, IDENTIFIER, "ROLE-A"),

                iri(ROLE_B, RDF_TYPE, ROLE_TYPE),
                lit(ROLE_B, PREF_LABEL, "Support agent"),
                lit(ROLE_B, IDENTIFIER, "ROLE-B"),

                iri(UC_A, RDF_TYPE, ARKREQ + "UseCase"),
                lit(UC_A, TITLE, "Place order"),
                lit(UC_A, IDENTIFIER, "UCA"),
                iri(UC_A, PRIMARY_ROLE, ROLE_A),
                iri(UC_A, SUPPORTING_ROLE, ROLE_B),

                iri(UC_B, RDF_TYPE, ARKREQ + "UseCase"),
                lit(UC_B, TITLE, "Cancel order"),
                lit(UC_B, IDENTIFIER, "UCB"),
                iri(UC_B, PRIMARY_ROLE, ROLE_A)));
    }

    private static StoreSnapshot roleWithoutUseCaseFixtureSnapshot() {
        return StoreSnapshot.of(ID, List.of(
                iri(ROLE_A, RDF_TYPE, ROLE_TYPE),
                lit(ROLE_A, PREF_LABEL, "Customer"),
                lit(ROLE_A, IDENTIFIER, "ROLE-A"),

                // Never referenced by any use case's primaryRole/supportingRole edge.
                iri(ROLE_C, RDF_TYPE, ROLE_TYPE),
                lit(ROLE_C, PREF_LABEL, "Auditor"),
                lit(ROLE_C, IDENTIFIER, "ROLE-C"),

                iri(UC_A, RDF_TYPE, ARKREQ + "UseCase"),
                lit(UC_A, TITLE, "Place order"),
                lit(UC_A, IDENTIFIER, "UCA"),
                iri(UC_A, PRIMARY_ROLE, ROLE_A)));
    }

    private static StoreSnapshot actorRoleFixtureSnapshot() {
        return StoreSnapshot.of(ID, List.of(
                iri(ACTOR_A, RDF_TYPE, HUMAN_ACTOR_TYPE),
                lit(ACTOR_A, IDENTIFIER, "ACTOR-A"),

                // Never occupied by any role's filledBy edge - the issue #147 promise (kogn-io/arknet#524).
                iri(ACTOR_B, RDF_TYPE, HUMAN_ACTOR_TYPE),
                lit(ACTOR_B, IDENTIFIER, "ACTOR-B"),

                iri(ROLE_A, RDF_TYPE, ROLE_TYPE),
                lit(ROLE_A, PREF_LABEL, "Customer"),
                lit(ROLE_A, IDENTIFIER, "ROLE-A"),
                iri(ROLE_A, FILLED_BY, ACTOR_A)));
    }

    private static StoreSnapshot termCooccurrenceFixtureSnapshot() {
        return StoreSnapshot.of(ID, List.of(
                iri(TERM_A, RDF_TYPE, SKOS + "Concept"),
                lit(TERM_A, PREF_LABEL, "Kunde"),
                lit(TERM_A, IDENTIFIER, "TERM-A"),

                iri(TERM_B, RDF_TYPE, SKOS + "Concept"),
                lit(TERM_B, PREF_LABEL, "Bestellung"),
                lit(TERM_B, IDENTIFIER, "TERM-B"),

                iri(TERM_C, RDF_TYPE, SKOS + "Concept"),
                lit(TERM_C, PREF_LABEL, "Vertrag"),
                lit(TERM_C, IDENTIFIER, "TERM-C"),

                iri(FR_10, RDF_TYPE, ARKREQ + "FunctionalRequirement"),
                lit(FR_10, TITLE, "Bestandsdaten"),
                lit(FR_10, IDENTIFIER, "FR-10"),
                lit(FR_10, DESCRIPTION, "Der Kunde sieht seine Bestellung ein."),

                iri(UC_10, RDF_TYPE, ARKREQ + "UseCase"),
                lit(UC_10, TITLE, "View order"),
                lit(UC_10, IDENTIFIER, "UC10"),
                lit(UC_10, USE_CASE_GOAL, "Kunde bestaetigt die Bestellung")));
    }

    private static StoreSnapshot fixtureSnapshot() {
        return StoreSnapshot.of(ID, List.of(
                iri(FR_1, RDF_TYPE, ARKREQ + "FunctionalRequirement"),
                lit(FR_1, TITLE, "Login"),
                lit(FR_1, IDENTIFIER, "FR-1"),
                iri(FR_1, USES_TERM, TERM_1),

                iri(FR_2, RDF_TYPE, ARKREQ + "FunctionalRequirement"),
                lit(FR_2, TITLE, "Logout"),
                lit(FR_2, IDENTIFIER, "FR-2"),

                iri(TERM_1, RDF_TYPE, SKOS + "Concept"),
                lit(TERM_1, PREF_LABEL, "Anmeldung"),
                lit(TERM_1, IDENTIFIER, "TERM-1"),

                iri(STEP_1, RDF_TYPE, ARKREQ + "Step"),
                iri(STEP_1, STEP_REALISES, FR_1),

                iri(UC_1, RDF_TYPE, ARKREQ + "UseCase"),
                lit(UC_1, TITLE, "Log in"),
                lit(UC_1, IDENTIFIER, "UC1"),
                iri(UC_1, MAIN_STEP, STEP_1)));
    }

    private static Triple iri(String subject, String predicate, String objectIri) {
        return new Triple(subject, predicate, new RdfNode.Resource(objectIri));
    }

    private static Triple lit(String subject, String predicate, String lexical) {
        return new Triple(subject, predicate,
                new RdfNode.Literal(lexical, "http://www.w3.org/2001/XMLSchema#string", null));
    }
}
