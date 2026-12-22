// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package de.hauschel.arknet.mcp.trace;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Path;
import java.util.Locale;
import java.util.Map;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.api.io.TempDir;

import io.kogn.rdf.dataset.hosting.DatasetHandle;
import io.kogn.rdf.dataset.hosting.DatasetId;
import io.kogn.rdf.dataset.hosting.DatasetLifecycle;
import io.kogn.rdf.terms.Graph;
import io.kogn.rdf.terms.IRI;
import io.kogn.rdf.terms.RDF;
import io.kogn.rdf.terms.SimpleRdf;

import de.hauschel.arknet.analysis.domain.TraceabilityGraph;
import de.hauschel.arknet.kernel.DisplayLocale;
import de.hauschel.arknet.kernel.ProjectId;
import de.hauschel.arknet.mcp.DomainLabelPredicates;
import de.hauschel.arknet.mcp.SeededResources;
import de.hauschel.arknet.mcp.SubmitSeed;
import de.hauschel.arknet.persistence.ContentGraph;
import de.hauschel.arknet.persistence.LabelPredicates;
import de.hauschel.arknet.persistence.StoreReader;
import de.hauschel.arknet.persistence.StoreSnapshot;
import de.hauschel.arknet.resource.adapter.kogniordf.KognioRdfResourceRepositoryFactory;

/**
 * Lower-level, pure-graph tests: a real kognio-rdf store, seeded through {@code submit} the way
 * production writes it (never hand-written triples, except where a test needs a shape the write
 * path refuses), then queried through {@link TraceabilityGraph} directly - no MCP/rendering layer
 * involved.
 *
 * <p>Split into two nested classes by how each test uses the fixture (issue #367): {@link
 * BaseFixtureQueries} builds the base fixture exactly once for all its purely-reading tests,
 * while {@link FixtureExtendingQueries} keeps the original per-test fixture for the tests that
 * add their own resources on top of it. The store mints every IRI, so the base fixture's IRIs are
 * fields of the enclosing instance, set by {@link #buildBaseFixture}.</p>
 */
class TraceabilityGraphTest {

    private static final ProjectId PROJECT = new ProjectId("trace-graph-test");

    private static final String RDF_TYPE = "http://www.w3.org/1999/02/22-rdf-syntax-ns#type";
    private static final String DCTERMS_DESCRIPTION = "http://purl.org/dc/terms/description";

    private String term1;
    private String term2;
    private String term4;
    private String term5;
    private String actor;
    private String role;
    private String fr1;
    private String fr2;
    private String uc1;
    private String bc1;
    private String con1;
    private String con2;
    private String con3;

    /**
     * Builds the shared base fixture (CON-1..3, TERM-1/2/4/5, the actor, the role, FR-1/2, UC1, BC-1)
     * into {@code lifecycle} and returns the resulting graph - shared verbatim between {@link
     * BaseFixtureQueries#setUp()} (built once) and {@link FixtureExtendingQueries#setUp()} (built
     * per test), so the two nested classes cannot drift apart on what "the base fixture" means. The
     * names (TERM-4, CON-3, ...) are the fixture's own; the store assigns its codes in order.
     */
    private TraceabilityGraph buildBaseFixture(final SubmitSeed seed, final DatasetLifecycle lifecycle) {
        // CON-1: bound to FR-1 via constrainedBy. CON-2: never referenced (orphan, issue #223).
        // CON-3: bound ONLY to UC1 via constrainedBy (issue #329) - never to any requirement.
        con1 = SeededResources.create(seed, PROJECT, "a arkreq:TechnicalConstraint ; dcterms:title \"JVM only\"@en ;"
                + " arkreq:statement \"Must run on the JVM.\"@en");
        con2 = SeededResources.create(seed, PROJECT, "a arkreq:BusinessConstraint ; dcterms:title \"Budget cap\"@en ;"
                + " arkreq:statement \"Total spend must not exceed the approved budget.\"@en");
        con3 = SeededResources.create(seed, PROJECT, "a arkreq:RegulatoryConstraint ;"
                + " dcterms:title \"Accessibility\"@en ; arkreq:statement \"Must meet WCAG AA.\"@en");

        // TERM-1: used by FR-1. TERM-2: never referenced (orphan).
        term1 = term(seed, "Anmeldung", "The act of proving one's identity.");
        term2 = term(seed, "Passwort", "A secret credential.");
        // Actor (since issue #336, its own resource type in arknet-actor's register, no longer a
        // glossary term): never usesTerm'd, never filledBy'd, never referenced by any use case -
        // must show up in actorIris() regardless (issue #147).
        actor = SeededResources.create(seed, PROJECT, "a arkact:HumanActor ; arknet:name \"Customer\"@en");
        // Role (ADR-37/kogn-io/arknet#405 Part C, its own resource type in the same register):
        // never usesTerm'd but referenced as UC1's primary role - must show up in roleIris()
        // independent of that reference (issue #147), the same way the actor above does.
        role = SeededResources.create(seed, PROJECT, "a arkact:Role ; arknet:name \"Customer\"@en");
        // TERM-4: never usesTerm'd, referenced only through BC-1's ubiquitousLanguageTerm edge -
        // must NOT count as an orphan term either.
        term4 = term(seed, "Vertrag", "A binding agreement.");
        // TERM-5: used ONLY by UC1's own arkreq:usesTerm edge (issue #329) - never by a
        // requirement - must NOT count as an orphan term either.
        term5 = term(seed, "Warenkorb", "Where selected items are held before checkout.");

        // FR-1: uses TERM-1, realised by UC1. FR-2: uses nothing, realised by nothing (orphan).
        fr1 = SeededResources.create(seed, PROJECT, "a arkreq:FunctionalRequirement ; dcterms:title \"Login\"@en ;"
                + " dcterms:description \"The system shall authenticate a user.\"@en ;"
                + " arkreq:priority arkreq:MustHave ; arkreq:usesTerm <" + term1 + "> ;"
                + " oslc_rm:constrainedBy <" + con1 + "> ;"
                + " arkreq:acceptanceCriterion [ arknet:position 1 ;"
                + " arkreq:criterionText \"Login succeeds with valid credentials\"@en ]");
        fr2 = SeededResources.create(seed, PROJECT, "a arkreq:FunctionalRequirement ; dcterms:title \"Logout\"@en ;"
                + " dcterms:description \"The system shall let a user log out.\"@en ;"
                + " arkreq:priority arkreq:MustHave ;"
                + " arkreq:acceptanceCriterion [ arknet:position 1 ; arkreq:criterionText \"Logout succeeds\"@en ]");

        // UC1 additionally uses TERM-5 and is bound by CON-3 (issue #329) - neither edge exists
        // on any requirement, so isReferencedTerm(TERM-5)/isConstraintReferenced(CON-3) are only
        // true if the predicate-based traversal is genuinely subject-agnostic.
        uc1 = SeededResources.create(seed, PROJECT, "a arkreq:UseCase ; dcterms:title \"Log in\"@en ;"
                + " arkreq:goal \"Customer authenticates\"@en ; arkreq:primaryRole <" + role + "> ;"
                + " oslc_rm:satisfies <" + fr1 + "> ;"
                + " arkreq:mainStep [ arknet:position 1 ; arkreq:stepText \"Customer enters credentials\"@en ;"
                + " arkreq:realises <" + fr1 + "> ] ;"
                + " arkreq:usesTerm <" + term5 + "> ; oslc_rm:constrainedBy <" + con3 + ">");

        // BC-1: links TERM-4 via ubiquitousLanguageTerm, its own vision text does not name it -
        // graph-level accessors are what is under test here, text-mention matching is a
        // TraceabilityRenderer concern (see TraceabilityRendererTest).
        bc1 = SeededResources.create(seed, PROJECT, "a arkddd:BoundedContext ; arknet:name \"Ordering\"@en ;"
                + " arkddd:domainVision \"Wir verarbeiten Bestellungen.\"@en ;"
                + " arkddd:ubiquitousLanguageTerm <" + term4 + ">");

        StoreSnapshot snapshot = new StoreReader(lifecycle,
                    LabelPredicates.generic().with(DomainLabelPredicates.iris())).readSnapshot(PROJECT);
        return TraceabilityGraph.of(snapshot, DisplayLocale.DEFAULT);
    }

    /** Creates a glossary term with an English label and definition and returns its IRI. */
    private static String term(final SubmitSeed seed, final String label, final String definition) {
        return SeededResources.create(seed, PROJECT, "a skos:Concept ; skos:prefLabel \"" + label + "\"@en ;"
                + " skos:definition \"" + definition + "\"@en");
    }


    /**
     * The 41 tests that only read from the base fixture, never adding anything to the store -
     * they share one instance of the fixture, built once in {@link #setUp()}, instead of paying
     * for a fresh on-disk store per test (issue #367).
     */
    @Nested
    @TestInstance(TestInstance.Lifecycle.PER_CLASS)
    class BaseFixtureQueries {

        private DatasetLifecycle lifecycle;
        private SubmitSeed seed;
        private TraceabilityGraph graph;

        @BeforeAll
        void setUp(@TempDir Path storageDir) {
            lifecycle = KognioRdfResourceRepositoryFactory.persistentLifecycle(storageDir);
            seed = new SubmitSeed(lifecycle);
            graph = buildBaseFixture(seed, lifecycle);
        }

        @AfterAll
        void tearDown() {
            lifecycle.shutDown(new DatasetId(PROJECT.value()));
        }

        @Test
        void requirementIrisContainsBothFunctionalRequirements() {
            assertThat(graph.requirementIris()).containsExactlyInAnyOrder(fr1, fr2);
        }

        /**
         * Since issue #336 an actor is no longer a glossary term - {@link #actor} therefore does
         * not appear here any more, unlike before the facet was removed.
         */
        @Test
        void termIrisContainsAllFourConcepts() {
            assertThat(graph.termIris())
                    .containsExactlyInAnyOrder(term1, term2, term4, term5);
        }

        /**
         * {@code arkreq:usesTerm}'s domain was widened from {@code arkreq:Requirement} alone to a
         * union with {@code arkreq:UseCase} (issue #329) - the predicate-based traversal
         * {@link TraceabilityGraph#isReferencedTerm(String)} already ignores the subject's own type,
         * so a term used only by a use case must already count as referenced without any traversal
         * change.
         */
        @Test
        void isReferencedTermIsTrueForATermUsedOnlyByAUseCase() {
            assertThat(graph.isReferencedTerm(term5)).isTrue();
        }

        @Test
        void usedTermsOfUc1ContainsTerm5() {
            assertThat(graph.usedTerms(uc1)).containsExactly(term5);
        }

        @Test
        void dependentsOfTerm5ReachesUc1Directly() {
            assertThat(graph.dependents(term5)).containsExactly(uc1);
        }

        @Test
        void usedTermsOfFr1ContainsTerm1() {
            assertThat(graph.usedTerms(fr1)).containsExactly(term1);
        }

        @Test
        void usedTermsOfFr2IsEmpty() {
            assertThat(graph.usedTerms(fr2)).isEmpty();
        }

        @Test
        void realisingUseCasesOfFr1ContainsUc1ViaTheStepHop() {
            assertThat(graph.realisingUseCases(fr1)).containsExactly(uc1);
        }

        @Test
        void realisingUseCasesOfFr2IsEmpty() {
            assertThat(graph.realisingUseCases(fr2)).isEmpty();
        }

        @Test
        void isReferencedTermIsTrueForTheUsedTerm() {
            assertThat(graph.isReferencedTerm(term1)).isTrue();
        }

        @Test
        void isReferencedTermIsFalseForTheOrphanTerm() {
            assertThat(graph.isReferencedTerm(term2)).isFalse();
        }

        /** A term linked only through a bounded context's ubiquitous language is not orphaned either. */
        @Test
        void isReferencedTermIsTrueForATermLinkedOnlyThroughABoundedContext() {
            assertThat(graph.isReferencedTerm(term4)).isTrue();
        }

        @Test
        void broaderTermOfATermWithNoBroaderIsEmpty() {
            assertThat(graph.broaderTerm(term1)).isEmpty();
        }

        @Test
        void termFieldTextsOfATermContainsItsDefinition() {
            assertThat(graph.termFieldTexts(term1).stream().map(TraceabilityGraph.FieldText::text).toList()).containsExactly("The act of proving one's identity.");
        }

        @Test
        void boundedContextIrisContainsBc1() {
            assertThat(graph.boundedContextIris()).containsExactly(bc1);
        }

        @Test
        void linkedTermsOfBc1ContainsTerm4() {
            assertThat(graph.linkedTerms(bc1)).containsExactly(term4);
        }

        @Test
        void boundedContextFieldTextsOfBc1ContainsItsDomainVision() {
            assertThat(graph.boundedContextFieldTexts(bc1).stream().map(TraceabilityGraph.FieldText::text).toList()).containsExactly("Wir verarbeiten Bestellungen.");
        }

        @Test
        void requirementFieldTextsOfFr1ContainsDescriptionAndAcceptanceCriteria() {
            assertThat(graph.requirementFieldTexts(fr1).stream().map(TraceabilityGraph.FieldText::text).toList()).containsExactlyInAnyOrder(
                    "The system shall authenticate a user.", "Login succeeds with valid credentials");
        }

        @Test
        void termLabelsMapsEveryTermIriToItsPrefLabel() {
            // actor is deliberately absent: since issue #336 it is registered in arknet-actor's
            // own register, no longer a glossary term.
            assertThat(graph.termLabels()).containsExactlyInAnyOrderEntriesOf(Map.of(
                    term1, "Anmeldung", term2, "Passwort", term4, "Vertrag",
                    term5, "Warenkorb"));
        }

        @Test
        void dependentsOfTerm1TransitivelyReachesFr1AndUc1ButNotTheStep() {
            // TERM-1 -(usesTerm)- FR-1 -(realises, backwards through the Step)- UC1.
            assertThat(graph.dependents(term1)).containsExactlyInAnyOrder(fr1, uc1);
        }

        /**
         * Same chain as {@link #dependentsOfTerm1TransitivelyReachesFr1AndUc1ButNotTheStep}
         * (TERM-1 -&gt; FR-1 -&gt; UC1), but {@code directOnly=true} narrows it to only FR-1: UC1
         * is a second semantic hop away (the step-collapsed realises edge), not a direct
         * dependent of TERM-1 (issue #594).
         */
        @Test
        void dependentsOfTerm1WithDirectOnlyReachesOnlyFr1() {
            assertThat(graph.dependents(term1, true)).containsExactly(fr1);
        }

        /** Without {@code directOnly}, {@link #dependentsOfTerm1TransitivelyReachesFr1AndUc1ButNotTheStep}. */
        @Test
        void dependentsOfTerm1WithoutDirectOnlyStillReachesFr1AndUc1() {
            assertThat(graph.dependents(term1, false)).containsExactlyInAnyOrder(fr1, uc1);
        }

        @Test
        void dependentsOfTheRoleReachesUc1Directly() {
            assertThat(graph.dependents(role)).containsExactly(uc1);
        }

        /** {@code arkddd:ubiquitousLanguageTerm} must be a traversable dependent edge too. */
        @Test
        void dependentsOfTerm4ReachesBc1ViaTheUbiquitousLanguageTermEdge() {
            assertThat(graph.dependents(term4)).containsExactly(bc1);
        }

        @Test
        void dependentsOfFr2IsEmpty() {
            assertThat(graph.dependents(fr2)).isEmpty();
        }

        @Test
        void dependentsOfTheOrphanTermIsEmpty() {
            assertThat(graph.dependents(term2)).isEmpty();
        }

        @Test
        void constraintIrisContainsAllThreeConstraints() {
            assertThat(graph.constraintIris()).containsExactlyInAnyOrder(con1, con2, con3);
        }

        /**
         * {@code oslc_rm:constrainedBy}'s subject was never restricted to {@code arkreq:Requirement}
         * at the ontology level (no {@code rdfs:domain} at all) - {@code uc_link_constraint}
         * (issue #329) is the first writer to actually use a {@code UseCase} subject. The
         * predicate-based traversal already ignores the subject's own type, so a constraint bound
         * only by a use case must already count as referenced without any traversal change.
         */
        @Test
        void isConstraintReferencedIsTrueForAConstraintBoundOnlyByAUseCase() {
            assertThat(graph.isConstraintReferenced(con3)).isTrue();
        }

        @Test
        void dependentsOfCon3ReachesUc1Directly() {
            assertThat(graph.dependents(con3)).containsExactly(uc1);
        }

        @Test
        void isConstraintReferencedIsTrueForTheLinkedConstraint() {
            assertThat(graph.isConstraintReferenced(con1)).isTrue();
        }

        @Test
        void isConstraintReferencedIsFalseForTheOrphanConstraint() {
            assertThat(graph.isConstraintReferenced(con2)).isFalse();
        }

        /**
         * {@code oslc_rm:constrainedBy} must be a traversable dependent edge too (issue #223) - and,
         * like {@link #dependentsOfTerm1TransitivelyReachesFr1AndUc1ButNotTheStep}, the closure
         * continues transitively from FR-1 to UC-1 (which realises FR-1 via the step hop).
         */
        @Test
        void dependentsOfTheConstraintTransitivelyReachesFr1AndUc1() {
            assertThat(graph.dependents(con1)).containsExactlyInAnyOrder(fr1, uc1);
        }

        @Test
        void dependentsOfTheOrphanConstraintIsEmpty() {
            assertThat(graph.dependents(con2)).isEmpty();
        }

        @Test
        void useCaseIrisContainsUc1() {
            assertThat(graph.useCaseIris()).containsExactly(uc1);
        }

        /**
         * Since issue #336 {@link #actor} is registered in {@code arknet-actor}'s own register
         * rather than written as a term - {@link TraceabilityGraph#actorIris()} is graph-agnostic, so
         * it finds it there exactly as it used to find the old term-facetted actor. Since
         * ADR-37/kogn-io/arknet#405 Part C no use case references it any more (a use case's
         * {@code primaryRole}/{@code supportingRole} targets {@link #role} instead), so this
         * actor is unreferenced by anything in the fixture - exactly the case {@code actorIris()}
         * must still not silently drop (issue #147).
         */
        @Test
        void actorIrisContainsTheRegisteredActor() {
            assertThat(graph.actorIris()).containsExactly(actor);
        }

        /**
         * Mirrors {@link #actorIrisContainsTheRegisteredActor()} for the role register: {@link
         * #role} is registered in {@code arknet-actor}'s role graph and found there regardless
         * of the reference below (issue #147).
         */
        @Test
        void roleIrisContainsTheRegisteredRole() {
            assertThat(graph.roleIris()).containsExactly(role);
        }

        @Test
        void rolesOfUc1ContainsTheRole() {
            assertThat(graph.rolesOf(uc1)).containsExactly(role);
        }

        @Test
        void useCasesOfTheRoleContainsUc1() {
            assertThat(graph.useCasesOf(role)).containsExactly(uc1);
        }

        /**
         * The base fixture's {@link #role} is created with an empty {@code filledBy} list
         * (see {@link #buildBaseFixture(DatasetLifecycle)}), so {@link #actor} - itself never
         * named by any role's {@code filledBy} - must report no occupying role, not an absent-key
         * default that happens to look the same. This is the issue #147 promise for the reverse
         * direction: an actor no role fills yet still appears in {@code role_usecase_matrix}'s
         * "Actors" section, just with an empty role list (kogn-io/arknet#524).
         */
        @Test
        void rolesFilledByAnActorNoRoleOccupiesIsEmpty() {
            assertThat(graph.rolesFilledBy(actor)).isEmpty();
        }

        @Test
        void useCasesOfATermThatIsNeverARoleIsEmpty() {
            assertThat(graph.useCasesOf(term1)).isEmpty();
        }

        /**
         * UC1's only populated prose fields are the goal and its single main-flow step (issue #333
         * widened {@link TraceabilityGraph#useCaseFieldTexts(String)} beyond just the goal).
         */
        @Test
        void useCaseFieldTextsOfUc1ContainsItsGoalAndStepText() {
            assertThat(graph.useCaseFieldTexts(uc1).stream().map(TraceabilityGraph.FieldText::text).toList())
                    .containsExactlyInAnyOrder("Customer authenticates", "Customer enters credentials");
        }

        /**
         * UC1's goal names its own primary role ("Customer authenticates" mentions {@code
         * Customer}, {@link #role}'s name). Neither an actor nor a role is a glossary term by
         * default, so {@code Customer} is not even a mention candidate here - this holds
         * vacuously rather than by the {@code rolesOf(useCaseIri)} suppression
         * {@link TraceabilityGraph#unlinkedMentions()} still applies. That suppression remains live
         * for the (still legal) case of a resource that is both a registered role and a separately
         * registered glossary term sharing the same label - pinned by
         * {@link #unlinkedMentionsExemptsAUseCasesPrimaryRoleOnlyWhenItIsAlsoRegisteredAsATerm()},
         * the only constellation in which it actually fires; the regular case, a same-named role
         * and term with two different IRIs, is pinned as a flagged mention by
         * {@link #unlinkedMentionsFlagsATermSharingItsLabelWithTheUseCasesOwnRole()}.
         */
        @Test
        void unlinkedMentionsDoesNotFlagAUseCasesOwnPrimaryRoleMentionInItsGoal() {
            assertThat(graph.unlinkedMentions())
                    .filteredOn(mention -> mention.sourceIri().equals(uc1))
                    .isEmpty();
        }

        @Test
        void knowsIsTrueForEveryResourceWithAtLeastOneStatement() {
            assertThat(graph.knows(fr1)).isTrue();
            assertThat(graph.knows(term2)).isTrue();
            assertThat(graph.knows(bc1)).isTrue();
        }

        @Test
        void knowsIsFalseForAnIriTheStoreNeverWrote() {
            assertThat(graph.knows("https://w3id.org/arknet/id/never-written")).isFalse();
        }
    }

    /**
     * The 12 tests that add their own resources on top of the base fixture and then re-read a
     * freshly-built graph - each keeps its own store, rebuilt per test exactly as before issue
     * #367, since a shared fixture would leak one test's added resources into the next (a real
     * collision already existed: two tests independently created a second use case, which only
     * isolation, not a shared store, can tolerate).
     */
    @Nested
    class FixtureExtendingQueries {

        @TempDir
        Path storageDir;

        private DatasetLifecycle lifecycle;
        private SubmitSeed seed;
        private TraceabilityGraph graph;

        @BeforeEach
        void setUp() {
            lifecycle = KognioRdfResourceRepositoryFactory.persistentLifecycle(storageDir);
            seed = new SubmitSeed(lifecycle);
            graph = buildBaseFixture(seed, lifecycle);
        }

        @AfterEach
        void tearDown() {
            lifecycle.shutDown(new DatasetId(PROJECT.value()));
        }

        /**
         * Issue #252: an interior/root taxonomy term must stop being reported as an orphan once
         * something is hung under it via {@code skos:broader}, even though nothing else references it.
         */
        @Test
        void isReferencedTermIsTrueForATermThatIsAnotherTermsBroaderTerm() {
            String broaderIri = "https://w3id.org/arknet/id/trace-test-broader-parent";
            String narrowerIri = "https://w3id.org/arknet/id/trace-test-broader-child";
            seedTermWithBroader(broaderIri, "TERM-BROADER-1", "Actor", "Someone or something acting.", null);
            seedTermWithBroader(narrowerIri, "TERM-BROADER-2", "Human Actor", "A human acting.", broaderIri);
            StoreSnapshot snapshot = new StoreReader(lifecycle,
                    LabelPredicates.generic().with(DomainLabelPredicates.iris())).readSnapshot(PROJECT);
            TraceabilityGraph freshGraph = TraceabilityGraph.of(snapshot, DisplayLocale.DEFAULT);

            assertThat(freshGraph.isReferencedTerm(broaderIri)).isTrue();
        }

        /**
         * kogn-io/arknet#420: the symmetric relation is written in one direction only, so the term
         * at the receiving end must stop counting as an orphan without asserting anything itself.
         */
        @Test
        void isReferencedTermIsTrueForATermThatIsAnotherTermsRelatedPeer() {
            String peerIri = "https://w3id.org/arknet/id/trace-test-related-peer";
            String namerIri = "https://w3id.org/arknet/id/trace-test-related-namer";
            seedTermWithRelated(peerIri, "TERM-REL-1", "Projekt", "Ein Vorhaben.", null);
            seedTermWithRelated(namerIri, "TERM-REL-2", "Anker", "Ein opakes Merkmal.", peerIri);
            StoreSnapshot snapshot = new StoreReader(lifecycle,
                    LabelPredicates.generic().with(DomainLabelPredicates.iris())).readSnapshot(PROJECT);
            TraceabilityGraph freshGraph = TraceabilityGraph.of(snapshot, DisplayLocale.DEFAULT);

            assertThat(freshGraph.isReferencedTerm(peerIri)).isTrue();
        }

        /**
         * kogn-io/arknet#731: a term a bounded context names only to draw its boundary is woven into
         * the model as much as one of its language terms - {@code submit} refuses to delete it for
         * that edge, so the orphan check must not report it either.
         */
        @Test
        void isReferencedTermIsTrueForATermLinkedOnlyThroughABoundedContextsDelimitsTerm() {
            String delimited = term(seed, "Rechnung", "A request for payment.");
            SeededResources.create(seed, PROJECT, "a arkddd:BoundedContext ; arknet:name \"Shipping\"@en ;"
                    + " arkddd:domainVision \"Wir versenden Pakete.\"@en ;"
                    + " arkddd:delimitsTerm <" + delimited + ">");
            StoreSnapshot snapshot = new StoreReader(lifecycle,
                    LabelPredicates.generic().with(DomainLabelPredicates.iris())).readSnapshot(PROJECT);
            TraceabilityGraph freshGraph = TraceabilityGraph.of(snapshot, DisplayLocale.DEFAULT);

            assertThat(freshGraph.isReferencedTerm(delimited)).isTrue();
        }

        /**
         * kogn-io/arknet#862: a context naming in its vision the term it draws its boundary against
         * is the typical case for {@code arkddd:delimitsTerm} - that edge covers the mention, so it
         * is no unlinked mention of the context.
         */
        @Test
        void unlinkedMentionsDoesNotFlagABoundedContextsVisionMentionOfATermItDelimits() {
            String delimited = term(seed, "Rechnung", "A request for payment.");
            String context = SeededResources.create(seed, PROJECT, "a arkddd:BoundedContext ;"
                    + " arknet:name \"Shipping\"@en ;"
                    + " arkddd:domainVision \"Wir versenden Pakete, die Rechnung stellt ein anderer.\"@en ;"
                    + " arkddd:delimitsTerm <" + delimited + ">");
            StoreSnapshot snapshot = new StoreReader(lifecycle,
                    LabelPredicates.generic().with(DomainLabelPredicates.iris())).readSnapshot(PROJECT);
            TraceabilityGraph freshGraph = TraceabilityGraph.of(snapshot, DisplayLocale.DEFAULT);

            assertThat(freshGraph.classifiedMentions())
                    .filteredOn(mention -> mention.sourceIri().equals(context))
                    .extracting(TraceabilityGraph.UnlinkedMention::termIri)
                    .doesNotContain(delimited);
        }

        /**
         * The counterpart of {@link #unlinkedMentionsDoesNotFlagABoundedContextsVisionMentionOfATermItDelimits()}:
         * without the {@code delimitsTerm} edge the same vision is still flagged, so the test above
         * proves the edge and not a label that never matched.
         */
        @Test
        void unlinkedMentionsFlagsABoundedContextsVisionMentionOfATermItNeitherOwnsNorDelimits() {
            String named = term(seed, "Rechnung", "A request for payment.");
            String context = SeededResources.create(seed, PROJECT, "a arkddd:BoundedContext ;"
                    + " arknet:name \"Shipping\"@en ;"
                    + " arkddd:domainVision \"Wir versenden Pakete, die Rechnung stellt ein anderer.\"@en");
            StoreSnapshot snapshot = new StoreReader(lifecycle,
                    LabelPredicates.generic().with(DomainLabelPredicates.iris())).readSnapshot(PROJECT);
            TraceabilityGraph freshGraph = TraceabilityGraph.of(snapshot, DisplayLocale.DEFAULT);

            assertThat(freshGraph.unlinkedMentions())
                    .filteredOn(mention -> mention.sourceIri().equals(context))
                    .extracting(TraceabilityGraph.UnlinkedMention::termIri, TraceabilityGraph.UnlinkedMention::edgeLocalName)
                    .containsExactly(org.assertj.core.api.Assertions.tuple(named, "ubiquitousLanguageTerm"));
        }

        /** Both ends of the one asserted edge see the peer - that is what "symmetric" has to mean here. */
        @Test
        void relatedTermsReadsBothDirectionsOfTheOneAssertedEdge() {
            String peerIri = "https://w3id.org/arknet/id/trace-test-relatedterms-peer";
            String namerIri = "https://w3id.org/arknet/id/trace-test-relatedterms-namer";
            seedTermWithRelated(peerIri, "TERM-RT-1", "Projekt", "Ein Vorhaben.", null);
            seedTermWithRelated(namerIri, "TERM-RT-2", "Anker", "Ein opakes Merkmal.", peerIri);
            StoreSnapshot snapshot = new StoreReader(lifecycle,
                    LabelPredicates.generic().with(DomainLabelPredicates.iris())).readSnapshot(PROJECT);
            TraceabilityGraph freshGraph = TraceabilityGraph.of(snapshot, DisplayLocale.DEFAULT);

            assertThat(freshGraph.relatedTerms(namerIri)).containsExactly(peerIri);
            assertThat(freshGraph.relatedTerms(peerIri)).containsExactly(namerIri);
        }

        /**
         * The {@code skos:related} counterpart of
         * {@link #unlinkedMentionsDoesNotFlagATermsMentionOfItsOwnBroaderTerm()}: a term whose
         * definition names a peer it is already related to has recorded that link, so the mention is
         * not unlinked - and the edge counts from either end, since only one is asserted.
         */
        @Test
        void unlinkedMentionsDoesNotFlagATermsMentionOfARelatedPeer() {
            String peerIri = "https://w3id.org/arknet/id/trace-test-mention-related-peer";
            String namerIri = "https://w3id.org/arknet/id/trace-test-mention-related-namer";
            seedTermWithRelated(peerIri, "TERM-MR-1", "Projekt", "Wird durch einen Anker identifiziert.", null);
            seedTermWithRelated(namerIri, "TERM-MR-2", "Anker", "Identifiziert ein Projekt.", peerIri);
            StoreSnapshot snapshot = new StoreReader(lifecycle,
                    LabelPredicates.generic().with(DomainLabelPredicates.iris())).readSnapshot(PROJECT);
            TraceabilityGraph freshGraph = TraceabilityGraph.of(snapshot, DisplayLocale.DEFAULT);

            assertThat(freshGraph.unlinkedMentions())
                    .noneMatch(mention -> mention.sourceIri().equals(namerIri)
                            || mention.sourceIri().equals(peerIri));
        }

        @Test
        void broaderTermOfATermWithABroaderReturnsTheTarget() {
            String broaderIri = "https://w3id.org/arknet/id/trace-test-broadertermof-parent";
            String narrowerIri = "https://w3id.org/arknet/id/trace-test-broadertermof-child";
            seedTermWithBroader(broaderIri, "TERM-BT-1", "Actor", "Someone or something acting.", null);
            seedTermWithBroader(narrowerIri, "TERM-BT-2", "Human Actor", "A human acting.", broaderIri);
            StoreSnapshot snapshot = new StoreReader(lifecycle,
                    LabelPredicates.generic().with(DomainLabelPredicates.iris())).readSnapshot(PROJECT);
            TraceabilityGraph freshGraph = TraceabilityGraph.of(snapshot, DisplayLocale.DEFAULT);

            assertThat(freshGraph.broaderTerm(narrowerIri)).contains(broaderIri);
        }

        /**
         * Issue #252's positive case: a term's definition commonly mentions its own broader term's
         * label without that being an accident ("A Human Actor is an Actor who ..."), so
         * {@link TraceabilityGraph#unlinkedMentions()} must not flag it.
         */
        @Test
        void unlinkedMentionsDoesNotFlagATermsMentionOfItsOwnBroaderTerm() {
            String broaderIri = "https://w3id.org/arknet/id/trace-test-mention-broader-parent";
            String narrowerIri = "https://w3id.org/arknet/id/trace-test-mention-broader-child";
            seedTermWithBroader(broaderIri, "TERM-MB-1", "Actor", "Someone or something acting.", null);
            seedTermWithBroader(narrowerIri, "TERM-MB-2", "Human Actor", "A human Actor who buys.", broaderIri);
            StoreSnapshot snapshot = new StoreReader(lifecycle,
                    LabelPredicates.generic().with(DomainLabelPredicates.iris())).readSnapshot(PROJECT);
            TraceabilityGraph freshGraph = TraceabilityGraph.of(snapshot, DisplayLocale.DEFAULT);

            assertThat(freshGraph.unlinkedMentions())
                    .filteredOn(mention -> mention.sourceIri().equals(narrowerIri) && mention.termIri().equals(broaderIri))
                    .isEmpty();
        }

        /**
         * Issue #252's negative case: a term's definition mentioning some <em>other</em> glossary
         * term - not its own broader term - is exactly the kind of unlinked mention
         * {@code orphan_check} should surface, with {@code "broader/narrower/related"} as the
         * missing edge's name (kogn-io/arknet#595: any of the three would resolve the finding, so
         * the message names all three instead of prescribing one).
         */
        @Test
        void unlinkedMentionsFlagsATermsMentionOfAnotherTermThatIsNotItsBroaderTerm() {
            // Since issue #336 the actor is no longer a term itself, so this regression needs its own,
            // unrelated glossary term to be mentioned - it used to reuse actor's old "Customer"
            // term facet for that.
            String otherTermIri = "https://w3id.org/arknet/id/trace-test-unrelated-customer-term";
            seedTermWithBroader(otherTermIri, "TERM-MU-0", "Customer", "Someone who buys.", null);
            String mentioningIri = "https://w3id.org/arknet/id/trace-test-mention-unlinked";
            seedTermWithBroader(mentioningIri, "TERM-MU-1", "Regular Customer",
                    "A Customer who orders repeatedly.", null);
            StoreSnapshot snapshot = new StoreReader(lifecycle,
                    LabelPredicates.generic().with(DomainLabelPredicates.iris())).readSnapshot(PROJECT);
            TraceabilityGraph freshGraph = TraceabilityGraph.of(snapshot, DisplayLocale.DEFAULT);

            assertThat(freshGraph.unlinkedMentions())
                    .filteredOn(mention -> mention.sourceIri().equals(mentioningIri))
                    .extracting(TraceabilityGraph.UnlinkedMention::termIri, TraceabilityGraph.UnlinkedMention::edgeLocalName)
                    .containsExactly(org.assertj.core.api.Assertions.tuple(otherTermIri, "broader/narrower/related"));
        }

        /**
         * The reverse of {@link #unlinkedMentionsDoesNotFlagATermsMentionOfItsOwnBroaderTerm()}
         * (kogn-io/arknet#595): a taxonomy term's definition commonly names one of its own
         * narrower terms too ("An Actor, e.g. a Human Actor, ..."), and {@link
         * TraceabilityGraph#broaderTerm(String)} only ever looks outward from a term to its
         * superordinate - so before this fix the mention was flagged, even though the very same
         * {@code skos:broader} edge links the two, just asserted from the other end.
         */
        @Test
        void unlinkedMentionsDoesNotFlagATermsMentionOfANarrowerTerm() {
            String broaderIri = "https://w3id.org/arknet/id/trace-test-mention-narrower-parent";
            String narrowerIri = "https://w3id.org/arknet/id/trace-test-mention-narrower-child";
            seedTermWithBroader(narrowerIri, "TERM-MN-2", "Human Actor", "A human acting.", broaderIri);
            seedTermWithBroader(broaderIri, "TERM-MN-1", "Actor", "Someone acting, e.g. a Human Actor.", null);
            StoreSnapshot snapshot = new StoreReader(lifecycle,
                    LabelPredicates.generic().with(DomainLabelPredicates.iris())).readSnapshot(PROJECT);
            TraceabilityGraph freshGraph = TraceabilityGraph.of(snapshot, DisplayLocale.DEFAULT);

            assertThat(freshGraph.unlinkedMentions())
                    .filteredOn(mention -> mention.sourceIri().equals(broaderIri) && mention.termIri().equals(narrowerIri))
                    .isEmpty();
        }

        /**
         * Regression test for issue #141: a term with several language-tagged {@code skos:prefLabel}s
         * (SKOS textbook) used to resolve to whichever literal {@link
         * de.hauschel.arknet.persistence.StoreResource#label(de.hauschel.arknet.kernel.DisplayLocale)}'s
         * predecessor happened to read first - independent of the {@code displayLocale} the caller
         * asked for, and disagreeing with the HTML report, which resolves the very same multi-language
         * term through {@code report.Glossary}'s {@code DisplayLocale}-selected {@code Term::prefLabel}.
         * Two graphs built from the same snapshot with different requested languages must now pick the
         * matching literal each time.
         */
        @Test
        void termLabelsSelectsTheLiteralMatchingEachGraphsRequestedLanguage() {
            String multilingualTermIri = "https://w3id.org/arknet/id/trace-test-term-multilingual";
            seedMultilingualPrefLabel(multilingualTermIri, "Customer", "en", "Kunde", "de");
            StoreSnapshot snapshot = new StoreReader(lifecycle,
                    LabelPredicates.generic().with(DomainLabelPredicates.iris())).readSnapshot(PROJECT);

            TraceabilityGraph germanGraph = TraceabilityGraph.of(
                    snapshot, new DisplayLocale(Locale.GERMAN, Locale.ENGLISH));
            TraceabilityGraph englishGraph = TraceabilityGraph.of(
                    snapshot, new DisplayLocale(Locale.ENGLISH, Locale.ENGLISH));

            assertThat(germanGraph.labelOf(multilingualTermIri)).contains("Kunde");
            assertThat(englishGraph.labelOf(multilingualTermIri)).contains("Customer");
        }

        /**
         * Regression test for issue #141's user-visible effect: the exact verified scenario from the
         * issue report. A requirement's text names a term only under its German label; with a German
         * {@code displayLocale}, {@code orphan_check}'s {@link TraceabilityGraph#unlinkedMentions()}
         * must find that mention - matching against {@code label()}'s English literal (as the
         * pre-fix, locale-blind code could pick) would silently miss it.
         */
        @Test
        void unlinkedMentionsFindsAGermanMentionOfATermWhoseOtherLabelIsEnglish() {
            String multilingualTermIri = "https://w3id.org/arknet/id/trace-test-term-multilingual";
            seedMultilingualPrefLabel(multilingualTermIri, "Customer", "en", "Kunde", "de");
            seedRequirementDescription(fr2, "Der Kunde meldet sich ab.");
            StoreSnapshot snapshot = new StoreReader(lifecycle,
                    LabelPredicates.generic().with(DomainLabelPredicates.iris())).readSnapshot(PROJECT);

            TraceabilityGraph germanGraph = TraceabilityGraph.of(
                    snapshot, new DisplayLocale(Locale.GERMAN, Locale.ENGLISH));

            assertThat(germanGraph.unlinkedMentions())
                    .extracting(TraceabilityGraph.UnlinkedMention::termIri)
                    .contains(multilingualTermIri);
        }

        /** Writes a fresh {@code skos:Concept} with two language-tagged {@code skos:prefLabel}s directly. */
        private void seedMultilingualPrefLabel(
                String termIri, String labelA, String languageA, String labelB, String languageB) {
            RDF rdf = new SimpleRdf();
            Graph graph = rdf.createGraph();
            IRI term = rdf.createIRI(termIri);
            graph.add(term, rdf.createIRI(RDF_TYPE), rdf.createIRI("http://www.w3.org/2004/02/skos/core#Concept"));
            graph.add(term, rdf.createIRI("http://purl.org/dc/terms/identifier"), rdf.createLiteral("TERM-ML"));
            graph.add(term, rdf.createIRI("http://www.w3.org/2004/02/skos/core#prefLabel"),
                    rdf.createLiteral(labelA, languageA));
            graph.add(term, rdf.createIRI("http://www.w3.org/2004/02/skos/core#prefLabel"),
                    rdf.createLiteral(labelB, languageB));
            try (DatasetHandle handle = lifecycle.acquire(new DatasetId(PROJECT.value()))) {
                handle.transactor().inTransaction(tx -> {
                    tx.add(rdf.createIRI(ContentGraph.GRAPH_IRI), graph);
                    return null;
                });
            }
        }

        /**
         * Writes a fresh {@code skos:Concept} with a code, {@code skos:prefLabel}, {@code
         * skos:definition} and, if {@code broaderIri} is non-{@code null}, a {@code skos:broader}
         * edge to it - directly, bypassing {@code submit} and the write gate's checks, since these
         * graph-level tests only need the resulting triples, not the write path's own validation
         * (issue #252).
         */
        private void seedTermWithBroader(String termIri, String code, String prefLabel, String definition,
                String broaderIri) {
            RDF rdf = new SimpleRdf();
            Graph graph = rdf.createGraph();
            IRI term = rdf.createIRI(termIri);
            graph.add(term, rdf.createIRI(RDF_TYPE), rdf.createIRI("http://www.w3.org/2004/02/skos/core#Concept"));
            graph.add(term, rdf.createIRI("http://purl.org/dc/terms/identifier"), rdf.createLiteral(code));
            graph.add(term, rdf.createIRI("http://www.w3.org/2004/02/skos/core#prefLabel"), rdf.createLiteral(prefLabel));
            graph.add(term, rdf.createIRI("http://www.w3.org/2004/02/skos/core#definition"),
                    rdf.createLiteral(definition));
            if (broaderIri != null) {
                graph.add(term, rdf.createIRI("http://www.w3.org/2004/02/skos/core#broader"), rdf.createIRI(broaderIri));
            }
            try (DatasetHandle handle = lifecycle.acquire(new DatasetId(PROJECT.value()))) {
                handle.transactor().inTransaction(tx -> {
                    tx.add(rdf.createIRI(ContentGraph.GRAPH_IRI), graph);
                    return null;
                });
            }
        }

        /**
         * The {@code skos:related} counterpart of {@link #seedTermWithBroader} - one term, with the
         * forward direction of the symmetric relation asserted on it (kogn-io/arknet#420).
         */
        private void seedTermWithRelated(String termIri, String code, String prefLabel, String definition,
                String relatedIri) {
            RDF rdf = new SimpleRdf();
            Graph graph = rdf.createGraph();
            IRI term = rdf.createIRI(termIri);
            graph.add(term, rdf.createIRI(RDF_TYPE), rdf.createIRI("http://www.w3.org/2004/02/skos/core#Concept"));
            graph.add(term, rdf.createIRI("http://purl.org/dc/terms/identifier"), rdf.createLiteral(code));
            graph.add(term, rdf.createIRI("http://www.w3.org/2004/02/skos/core#prefLabel"),
                    rdf.createLiteral(prefLabel));
            graph.add(term, rdf.createIRI("http://www.w3.org/2004/02/skos/core#definition"),
                    rdf.createLiteral(definition));
            if (relatedIri != null) {
                graph.add(term, rdf.createIRI("http://www.w3.org/2004/02/skos/core#related"),
                        rdf.createIRI(relatedIri));
            }
            try (DatasetHandle handle = lifecycle.acquire(new DatasetId(PROJECT.value()))) {
                handle.transactor().inTransaction(tx -> {
                    tx.add(rdf.createIRI(ContentGraph.GRAPH_IRI), graph);
                    return null;
                });
            }
        }

        /**
         * Registers a fresh actor of {@code type} through {@code submit} and returns its IRI - no use
         * case can reference it at all any more since ADR-37/kogn-io/arknet#405 Part C repointed
         * {@code primaryRole}/{@code supportingRole} at {@code arkact:Role} - for {@link
         * #actorIrisIncludesAnActorNoUseCaseReferencesYet()} and its GROUP/LEGAL siblings.
         */
        private String seedActor(final String type, final String name) {
            return SeededResources.create(seed, PROJECT, "a arkact:" + type + " ; arknet:name \"" + name + "\"@en");
        }

        /** Creates a role through {@code submit}, filled by the given actors, and returns its IRI. */
        private String seedRole(final String name, final String description, final String... filledBy) {
            StringBuilder properties = new StringBuilder("a arkact:Role ; arknet:name \"" + name + "\"@en ;"
                    + " arknet:description \"" + description + "\"@en");
            for (String actorIri : filledBy) {
                properties.append(" ; arkact:filledBy <").append(actorIri).append('>');
            }
            return SeededResources.create(seed, PROJECT, properties.toString());
        }

        /** Creates a bounded context through {@code submit} and returns its IRI. */
        private String seedBoundedContext(final String name, final String vision, final String more) {
            return SeededResources.create(seed, PROJECT, "a arkddd:BoundedContext ; arknet:name \"" + name + "\"@en ;"
                    + " arkddd:domainVision \"" + vision + "\"@en" + more);
        }

        /** Creates a customer-supplier relationship from {@code upstream} to {@code downstream}. */
        private String seedCustomerSupplier(final String upstream, final String downstream) {
            return SeededResources.create(seed, PROJECT, "a arkddd:ContextRelationship ; arkddd:upstream <"
                    + upstream + "> ; arkddd:downstream <" + downstream + "> ;"
                    + " arkddd:relationshipType arkddd:CustomerSupplier");
        }

        /** Creates a use case with one main step through {@code submit} and returns its IRI. */
        private String seedUseCase(final String title, final String goal, final String roleIri, final String step,
                final String more) {
            return SeededResources.create(seed, PROJECT, "a arkreq:UseCase ; dcterms:title \"" + title + "\"@en ;"
                    + " arkreq:goal \"" + goal + "\"@en ; arkreq:primaryRole <" + roleIri + "> ;"
                    + " arkreq:mainStep [ arknet:position 1 ; arkreq:stepText \"" + step + "\"@en ]" + more);
        }

        /** Overwrites a requirement's {@code dcterms:description} with raw prose, for prose-matching tests. */
        private void seedRequirementDescription(String requirementIri, String description) {
            RDF rdf = new SimpleRdf();
            Graph graph = rdf.createGraph();
            graph.add(rdf.createIRI(requirementIri), rdf.createIRI(DCTERMS_DESCRIPTION),
                    rdf.createLiteral(description));
            try (DatasetHandle handle = lifecycle.acquire(new DatasetId(PROJECT.value()))) {
                handle.transactor().inTransaction(tx -> {
                    tx.add(rdf.createIRI(ContentGraph.GRAPH_IRI), graph);
                    return null;
                });
            }
        }

        /**
         * Regression test for issue #293: a recorded {@code
         * arkddd:ContextRelationship} must show up in {@code impact_analysis} on either of the two
         * bounded contexts it names - before the fix, {@code arkddd:upstream}/{@code arkddd:downstream}
         * were missing from {@link TraceabilityGraph}'s {@code DEPENDENT_EDGE_PREDICATES}, so a
         * recorded context-map relationship was invisible to a changed bounded context's impact
         * report. Both directions are checked: the relationship is reported as affected whichever of
         * its two bounded contexts changes.
         */
        /**
         * Regression test for the {@code arkact:filledBy} edge (ADR-37/kogn-io/arknet#405): the
         * same consistency obligation issue #293 pinned for {@code arkddd:upstream}/{@code
         * downstream}. The delete guard of {@code submit} refuses to remove an actor a
         * role still occupies, so {@code impact_analysis} must report that role as affected - a
         * missing entry in {@code DEPENDENT_EDGE_PREDICATES} would have the "what breaks if this
         * changes" tool answer "nothing" for exactly the actor a delete then refuses to remove.
         * Seeded through {@code submit}, never hand-written triples, like every other fixture here.
         */
        @Test
        void dependentsOfAnActorReachesTheRoleWhoseFilledByOccupiesIt() {
            String roleIri = seedRole("Requirements Engineer", "Writes and maintains requirements.", actor);

            StoreSnapshot snapshot = new StoreReader(lifecycle,
                    LabelPredicates.generic().with(DomainLabelPredicates.iris())).readSnapshot(PROJECT);
            TraceabilityGraph freshGraph = TraceabilityGraph.of(snapshot, DisplayLocale.DEFAULT);

            assertThat(freshGraph.dependents(actor)).contains(roleIri);
        }

        /**
         * Regression test for kogn-io/arknet#524 (P2 review finding): {@link
         * TraceabilityGraph#rolesFilledBy(String)} must find every role occupying an actor via
         * {@code arkact:filledBy}, not just one - two roles seeded through {@code submit}, both
         * naming the base fixture's actor, must both come back.
         */
        @Test
        void rolesFilledByAnActorContainsBothRolesThatOccupyIt() {
            String roleIri1 = seedRole("Requirements Engineer", "Writes and maintains requirements.", actor);
            String roleIri2 = seedRole("Auditor", "Reviews compliance.", actor);

            StoreSnapshot snapshot = new StoreReader(lifecycle,
                    LabelPredicates.generic().with(DomainLabelPredicates.iris())).readSnapshot(PROJECT);
            TraceabilityGraph freshGraph = TraceabilityGraph.of(snapshot, DisplayLocale.DEFAULT);

            assertThat(freshGraph.rolesFilledBy(actor)).containsExactlyInAnyOrder(roleIri1, roleIri2);
        }

        @Test
        void dependentsOfEitherBoundedContextReachesTheirContextRelationship() {
            String bc2Iri = seedBoundedContext("Billing", "Wir stellen Rechnungen.", "");
            String relationshipIri = seedCustomerSupplier(bc1, bc2Iri);

            StoreSnapshot snapshot = new StoreReader(lifecycle,
                    LabelPredicates.generic().with(DomainLabelPredicates.iris())).readSnapshot(PROJECT);
            TraceabilityGraph freshGraph = TraceabilityGraph.of(snapshot, DisplayLocale.DEFAULT);

            assertThat(freshGraph.dependents(bc1)).contains(relationshipIri);
            assertThat(freshGraph.dependents(bc2Iri)).contains(relationshipIri);
        }

        /**
         * Regression guard for issue #565: deleting a relationship removes every triple of it, so a fresh {@link TraceabilityGraph} snapshot taken after the removal must
         * no longer report it as a dependent of either bounded context - {@code impact_analysis}
         * reads the same snapshot, so this is what keeps it from naming a relationship that no
         * longer exists.
         */
        @Test
        void dependentsNoLongerReachesAContextRelationshipRemovedFromTheStore() {
            String bc2Iri = seedBoundedContext("Payments", "Wir verarbeiten Zahlungen.", "");
            String relationshipIri = seedCustomerSupplier(bc1, bc2Iri);

            seed.submit(PROJECT, "[] a arkres:Delete ; arkres:object <" + relationshipIri + "> .\n");

            StoreSnapshot snapshot = new StoreReader(lifecycle,
                    LabelPredicates.generic().with(DomainLabelPredicates.iris())).readSnapshot(PROJECT);
            TraceabilityGraph freshGraph = TraceabilityGraph.of(snapshot, DisplayLocale.DEFAULT);

            assertThat(freshGraph.dependents(bc1)).doesNotContain(relationshipIri);
            assertThat(freshGraph.dependents(bc2Iri)).doesNotContain(relationshipIri);
        }

        /**
         * Regression guard for kogn-io/arknet#567: removing a bounded context's {@code
         * arkddd:ubiquitousLanguageTerm} edge, so a fresh {@link TraceabilityGraph} snapshot taken afterwards
         * must report the term as unreferenced again - exactly the sibling regression
         * {@link #dependentsNoLongerReachesAContextRelationshipRemovedFromTheStore} guards for
         * a deleted relationship.
         */
        @Test
        void isReferencedTermIsFalseForATermUnlinkedFromItsBoundedContext() {
            String termIri = term(seed, "Lieferung", "Was versendet wird.");
            String bc2Iri = seedBoundedContext("Fulfilment", "Wir versenden Bestellungen.",
                    " ; arkddd:ubiquitousLanguageTerm <" + termIri + ">");

            seed.submit(PROJECT, "[] a arkres:RemoveFrom ; arkres:object <" + bc2Iri + "> ;"
                    + " arkres:field arkddd:ubiquitousLanguageTerm ; arkres:value <" + termIri + "> .\n");

            StoreSnapshot snapshot = new StoreReader(lifecycle,
                    LabelPredicates.generic().with(DomainLabelPredicates.iris())).readSnapshot(PROJECT);
            TraceabilityGraph freshGraph = TraceabilityGraph.of(snapshot, DisplayLocale.DEFAULT);

            assertThat(freshGraph.isReferencedTerm(termIri)).isFalse();
        }

        /**
         * Regression test for issue #147: {@link TraceabilityGraph#actorIris()} must find an actor
         * from its {@code arkact:HumanActor}/{@code SystemActor} type alone - since ADR-37/
         * kogn-io/arknet#405 Part C no use case can reference an actor at all any more (see
         * {@link #roleIrisContainsTheRegisteredRole} for the sibling regression on the role side).
         */
        @Test
        void actorIrisIncludesAnActorNoUseCaseReferencesYet() {
            String unreferencedActorIri = seedActor("HumanActor", "Auditor");
            StoreSnapshot snapshot = new StoreReader(lifecycle,
                    LabelPredicates.generic().with(DomainLabelPredicates.iris())).readSnapshot(PROJECT);

            TraceabilityGraph freshGraph = TraceabilityGraph.of(snapshot, DisplayLocale.DEFAULT);

            assertThat(freshGraph.actorIris()).containsExactlyInAnyOrder(actor, unreferencedActorIri);
            assertThat(freshGraph.useCasesOf(unreferencedActorIri)).isEmpty();
        }

        /** Same regression as {@link #actorIrisIncludesAnActorNoUseCaseReferencesYet()}, for the third actor kind. */
        @Test
        void actorIrisIncludesALegalActorNoUseCaseReferencesYet() {
            String legalActorIri = seedActor("LegalActor", "Kunde GmbH");
            StoreSnapshot snapshot = new StoreReader(lifecycle,
                    LabelPredicates.generic().with(DomainLabelPredicates.iris())).readSnapshot(PROJECT);

            TraceabilityGraph freshGraph = TraceabilityGraph.of(snapshot, DisplayLocale.DEFAULT);

            assertThat(freshGraph.actorIris()).containsExactlyInAnyOrder(actor, legalActorIri);
        }

        /**
         * Same regression as {@link #actorIrisIncludesAnActorNoUseCaseReferencesYet()}, for the
         * fourth actor kind ({@code GROUP}, issue #336) - {@code arkact:GroupActor} was missing from
         * {@link TraceabilityGraph#actorIris()}'s type filter before this fix, since it did not exist
         * yet when #147 first pinned the human/system/legal cases.
         */
        @Test
        void actorIrisIncludesAGroupActorNoUseCaseReferencesYet() {
            String groupActorIri = seedActor("GroupActor", "Compliance Team");
            StoreSnapshot snapshot = new StoreReader(lifecycle,
                    LabelPredicates.generic().with(DomainLabelPredicates.iris())).readSnapshot(PROJECT);

            TraceabilityGraph freshGraph = TraceabilityGraph.of(snapshot, DisplayLocale.DEFAULT);

            assertThat(freshGraph.actorIris()).containsExactlyInAnyOrder(actor, groupActorIri);
        }

        /**
         * Every optional prose field, every main-flow step and every extension - not just the goal
         * (issue #333).
         */
        @Test
        void useCaseFieldTextsCoversEveryOptionalFieldAndEveryStepAndExtension() {
            String uc2 = seedUseCase("Manage cart", "Customer manages the cart", role, "Customer adds an item",
                    " ; arkreq:designScope \"Checkout subsystem\"@en ; arkreq:trigger \"Customer opens the cart\"@en ;"
                    + " arkreq:precondition \"Cart is empty\"@en ; arkreq:postcondition \"Cart is saved\"@en ;"
                    + " arkreq:extensionStep [ arknet:position 1 ; arkreq:stepText \"Customer cancels\"@en ]");
            StoreSnapshot snapshot = new StoreReader(lifecycle,
                    LabelPredicates.generic().with(DomainLabelPredicates.iris())).readSnapshot(PROJECT);
            TraceabilityGraph freshGraph = TraceabilityGraph.of(snapshot, DisplayLocale.DEFAULT);

            assertThat(freshGraph.useCaseFieldTexts(uc2).stream().map(TraceabilityGraph.FieldText::text).toList()).containsExactlyInAnyOrder(
                    "Customer manages the cart", "Checkout subsystem", "Customer opens the cart",
                    "Cart is empty", "Cart is saved", "Customer adds an item", "Customer cancels");
        }

        /**
         * The exact symptom issue #333 exists for: a use-case goal names a glossary term nothing
         * links to.
         */
        @Test
        void unlinkedMentionsFlagsAUseCaseGoalMentionWithNoUsesTermEdge() {
            String uc2 = seedUseCase("Reset", "Customer resets their Passwort", role, "Customer confirms", "");
            StoreSnapshot snapshot = new StoreReader(lifecycle,
                    LabelPredicates.generic().with(DomainLabelPredicates.iris())).readSnapshot(PROJECT);
            TraceabilityGraph freshGraph = TraceabilityGraph.of(snapshot, DisplayLocale.DEFAULT);

            assertThat(freshGraph.unlinkedMentions())
                    .filteredOn(mention -> mention.sourceIri().equals(uc2))
                    .extracting(TraceabilityGraph.UnlinkedMention::termIri, TraceabilityGraph.UnlinkedMention::edgeLocalName)
                    .containsExactly(org.assertj.core.api.Assertions.tuple(term2, "usesTerm"));
        }

        /**
         * The regular case behind the widened javadoc on {@link
         * TraceabilityGraph#unlinkedMentions()} (kogn-io/arknet#524 review): a use case's goal
         * names a glossary term that happens to share its label with the use case's own primary
         * role - but since ADR-37/kogn-io/arknet#405 Part B a role and a term are separate
         * resources with separate IRIs, {@link TraceabilityGraph#rolesOf(String)}'s ROLE IRI is
         * never the TERM IRI {@code LabelMentions} reports, so the suppression the sibling
         * exemption test below relies on cannot fire here - the mention is flagged exactly like
         * any other unlinked one.
         */
        @Test
        void unlinkedMentionsFlagsATermSharingItsLabelWithTheUseCasesOwnRole() {
            String roleIri = seedRole("Reviewer", "Reviews a submission.");
            String termIri = "https://w3id.org/arknet/id/trace-test-unlinked-term-samename";
            seedTermWithBroader(termIri, "TERM-UM-1", "Reviewer", "Someone who reviews a submission.", null);

            String useCaseIri = seedUseCase("Approve submission", "Reviewer approves the submission", roleIri,
                    "Details are logged", "");
            StoreSnapshot snapshot = new StoreReader(lifecycle,
                    LabelPredicates.generic().with(DomainLabelPredicates.iris())).readSnapshot(PROJECT);
            TraceabilityGraph freshGraph = TraceabilityGraph.of(snapshot, DisplayLocale.DEFAULT);

            assertThat(freshGraph.unlinkedMentions())
                    .filteredOn(mention -> mention.sourceIri().equals(useCaseIri))
                    .extracting(TraceabilityGraph.UnlinkedMention::termIri)
                    .containsExactly(termIri);
        }

        /**
         * The only constellation in which {@link TraceabilityGraph#rolesOf(String)}'s exemption
         * actually fires (kogn-io/arknet#524 review): the role IRI and the term IRI are the very
         * same resource, multi-typed {@code arkact:Role} and {@code skos:Concept} at once with a
         * matching {@code skos:prefLabel} - the "still legal" case the predecessor test's javadoc
         * named but never pinned. A role written through {@code submit} never produces this multi-typing on
         * its own (a role's name lives under {@code arknet:name}, not {@code skos:prefLabel}), so
         * the term facet is added directly, the same way {@link #seedTermWithBroader} bypasses the
         * write path for a graph-level-only fixture.
         */
        @Test
        void unlinkedMentionsExemptsAUseCasesPrimaryRoleOnlyWhenItIsAlsoRegisteredAsATerm() {
            String roleTermIri = seedRole("Approver", "Signs off a request.");
            String useCaseIri = seedUseCase("Approve request", "Approver signs off the request", roleTermIri,
                    "Details are logged", "");
            // the term facet comes last: the write path never produces it, so nothing written after
            // it has to pass the write gate over a multi-typed resource
            RDF rdf = new SimpleRdf();
            Graph graph = rdf.createGraph();
            IRI roleTerm = rdf.createIRI(roleTermIri);
            graph.add(roleTerm, rdf.createIRI(RDF_TYPE), rdf.createIRI("http://www.w3.org/2004/02/skos/core#Concept"));
            graph.add(roleTerm, rdf.createIRI("http://www.w3.org/2004/02/skos/core#prefLabel"),
                    rdf.createLiteral("Approver"));
            try (DatasetHandle handle = lifecycle.acquire(new DatasetId(PROJECT.value()))) {
                handle.transactor().inTransaction(tx -> {
                    tx.add(rdf.createIRI(ContentGraph.GRAPH_IRI), graph);
                    return null;
                });
            }
            StoreSnapshot snapshot = new StoreReader(lifecycle,
                    LabelPredicates.generic().with(DomainLabelPredicates.iris())).readSnapshot(PROJECT);
            TraceabilityGraph freshGraph = TraceabilityGraph.of(snapshot, DisplayLocale.DEFAULT);

            assertThat(freshGraph.unlinkedMentions())
                    .filteredOn(mention -> mention.sourceIri().equals(useCaseIri))
                    .isEmpty();
        }
    }
}
