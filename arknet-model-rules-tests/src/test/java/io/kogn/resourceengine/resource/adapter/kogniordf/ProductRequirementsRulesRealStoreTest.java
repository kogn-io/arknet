// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package io.kogn.resourceengine.resource.adapter.kogniordf;

import static io.kogn.resourceengine.resource.adapter.kogniordf.OnRdf4j.RESOURCES;
import static io.kogn.resourceengine.resource.adapter.kogniordf.OnRdf4j.TURTLE;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Clock;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;

import io.kogn.rdf.dataset.hosting.DatasetHandle;
import io.kogn.rdf.dataset.hosting.DatasetId;
import io.kogn.rdf.dataset.hosting.DatasetLifecycle;
import io.kogn.rdf.dataset.hosting.DatasetStoreConfig;
import io.kogn.rdf.rdf4j.dataset.hosting.DatasetLifecycleRdf4j;
import io.kogn.rdf.rdf4j.shacl.ShaclValidationRdf4j;
import io.kogn.rdf.shacl.ValidationOptions;
import io.kogn.rdf.terms.Graph;
import io.kogn.rdf.terms.SimpleRdf;

import io.kogn.resourceengine.kernel.DisplayLocale;
import io.kogn.resourceengine.kernel.UuidResourceIdFactory;
import io.kogn.resourceengine.persistence.RdfNode;
import io.kogn.resourceengine.persistence.ShaclWriteGate;
import io.kogn.resourceengine.persistence.StoreReader;
import io.kogn.resourceengine.resource.application.SubmitService;
import io.kogn.resourceengine.resource.domain.ResourceIriBase;
import io.kogn.resourceengine.resource.domain.SubmitRejectedException;

/**
 * The end-state rules of the Product &amp; Requirements context (BC-1), each driven through
 * {@code submit} against a real store: one document that breaks the rule is rejected and names
 * it, the same document made right is accepted, and a rejected document leaves nothing behind.
 */
class ProductRequirementsRulesRealStoreTest {

    private static final String PREFIXES = ShippedModelFixtures.PREFIXES;
    private static final String REQ = "https://w3id.org/arknet/requirements#";

    private static final String CREATE_ROLE = "[] a arkres:Create ; arkres:object _:role .\n"
            + "_:role a arkact:Role ; arknet:name \"Modeller\"@en .\n";

    @TempDir
    Path storageRoot;

    private DatasetLifecycle lifecycle;
    private SubmitService submit;
    private StoreReader reader;

    @BeforeEach
    void setUp() {
        lifecycle = new DatasetLifecycleRdf4j(DatasetStoreConfig.persistentDefault(), storageRoot);
        submit = new SubmitService(RESOURCES.schema(),
                RESOURCES.over(lifecycle, DisplayLocale.DEFAULT),
                TURTLE, new UuidResourceIdFactory(ArknetIris.STORE.resourceBase()),
                new ResourceIriBase(ArknetIris.STORE.resourceBase()),
                RESOURCES.prefixes(), KognioRdfResourceRepositoryFactory.handles(lifecycle, ArknetIris.STORE),
                Clock.systemDefaultZone());
        reader = new StoreReader(lifecycle, ArknetIris.STORE);
    }

    @AfterEach
    void tearDown() {
        lifecycle.shutDownAll();
    }

    private static String functionalRequirement(final String extraFields) {
        return "[] a arkres:Create ; arkres:object _:fr .\n"
                + "_:fr a arkreq:FunctionalRequirement ; dcterms:title \"Write\"@en ;"
                + " dcterms:description \"Writes it.\"@en ; " + extraFields
                + " arkreq:acceptanceCriterion [ arknet:position 1 ; arkreq:criterionText \"Works fine.\"@en ] .\n";
    }

    private static String useCase(final String role, final String... fields) {
        return useCaseTitled("Model a decision", role, fields);
    }

    private static String useCaseTitled(final String title, final String role, final String... fields) {
        StringBuilder document = new StringBuilder("[] a arkres:Create ; arkres:object _:uc .\n")
                .append("_:uc a arkreq:UseCase ; dcterms:title \"").append(title).append("\"@en ;")
                .append(" arkreq:primaryRole <").append(role).append(">");
        for (String field : fields) {
            document.append(" ;\n    ").append(field);
        }
        return document.append(" .\n").toString();
    }

    private static final String GOAL = "arkreq:goal \"A decision is recorded.\"@en";
    private static final String STEP = "arkreq:mainStep [ arknet:position 1 ;"
            + " arkreq:stepText \"Writes the decision.\"@en ]";

    private String storedRole() {
        return ShippedModelFixtures.iriOf(submit.submit(ShippedModelFixtures.DATASET, PREFIXES + CREATE_ROLE),
                "ROLE-1");
    }

    private String storedRequirement() {
        return ShippedModelFixtures.iriOf(submit.submit(ShippedModelFixtures.DATASET,
                PREFIXES + functionalRequirement("")), "FR-1");
    }

    private SubmitRejectedException rejected(final String document) {
        return assertThrows(SubmitRejectedException.class,
                () -> submit.submit(ShippedModelFixtures.DATASET, PREFIXES + document));
    }

    private void assertNothingStored(final String code) {
        assertTrue(reader.findByIdentifier(ShippedModelFixtures.DATASET, code).isEmpty(), code);
    }

    // -- requirement status, priority, quality category ---------------------------------------

    @Test
    void aRequirementStartsProposedWithoutAStatusInTheDocument() {
        // given
        String requirement = storedRequirement();

        // then
        assertEquals(Set.of(REQ + "Proposed"), statusOf(requirement));
    }

    @Test
    void aRequirementCreatedProposedIsAcceptedAndOneCreatedAcceptedIsRejected() {
        // when
        assertDoesNotThrow(() -> submit.submit(ShippedModelFixtures.DATASET,
                PREFIXES + functionalRequirement("arkreq:status arkreq:Proposed ;")));
        SubmitRejectedException rejected = rejected(functionalRequirement("arkreq:status arkreq:Accepted ;"));

        // then
        assertTrue(rejected.getMessage().contains(REQ + "status"), rejected.getMessage());
        assertNothingStored("FR-2");
    }

    @Test
    void aRequirementMovesBetweenProposedAndAccepted() {
        // given
        String requirement = storedRequirement();

        // when
        submit.submit(ShippedModelFixtures.DATASET, PREFIXES + setStatus(requirement, "Accepted"));
        Set<String> accepted = statusOf(requirement);
        submit.submit(ShippedModelFixtures.DATASET, PREFIXES + setStatus(requirement, "Proposed"));

        // then
        assertEquals(Set.of(REQ + "Accepted"), accepted);
        assertEquals(Set.of(REQ + "Proposed"), statusOf(requirement));
    }

    @ParameterizedTest
    @ValueSource(strings = {"Implemented", "Verified", "Rejected", "Deprecated"})
    void aRequirementCannotMoveToAStatusNoTransitionLeadsTo(final String status) {
        // given
        String requirement = storedRequirement();

        // when
        SubmitRejectedException rejected = rejected(setStatus(requirement, status));

        // then
        assertTrue(rejected.getMessage().contains("no https://w3id.org/arknet/resource#transition"),
                rejected.getMessage());
        assertEquals(Set.of(REQ + "Proposed"), statusOf(requirement));
    }

    @Test
    void clearingTheStatusOfARequirementIsRejectedByTheEngine() {
        // when
        SubmitRejectedException rejected = rejected(
                "[] a arkres:Update ; arkres:object <" + storedRequirement() + "> ; arkres:clear arkreq:status .\n");

        // then
        assertTrue(rejected.getMessage().contains("is its status and holds exactly one value"),
                rejected.getMessage());
    }

    /** The engine checks come first on submit; the shape itself is shown against the gate's own shapes. */
    @Test
    void theStatusShapeRequiresExactlyOneOfProposedAndAccepted() {
        // given
        ShaclWriteGate gate = new ShaclWriteGate(new ShaclValidationRdf4j(), RESOURCES.shapes(),
                new SimpleRdf().createGraph(), new ValidationOptions(true), DisplayLocale.DEFAULT);
        String subject = "<https://example.org/fr> a <" + REQ + "Requirement> ; ";

        // when / then
        assertTrue(statusViolations(gate, subject + "<" + REQ + "status> <" + REQ + "Proposed> .").isEmpty());
        assertTrue(statusViolations(gate, subject + "<" + REQ + "status> <" + REQ + "Accepted> .").isEmpty());
        List<String> implemented = statusViolations(gate, subject + "<" + REQ + "status> <" + REQ
                + "Implemented> .");
        assertFalse(implemented.isEmpty(), implemented.toString());
        assertFalse(statusViolations(gate, subject + "<" + REQ + "priority> <" + REQ + "MustHave> .").isEmpty());
        assertFalse(statusViolations(gate, subject + "<" + REQ + "status> <" + REQ + "Proposed> , <" + REQ
                + "Accepted> .").isEmpty());
    }

    private static List<String> statusViolations(final ShaclWriteGate gate, final String turtle) {
        Graph candidate = TURTLE.readTurtle(new ByteArrayInputStream(turtle.getBytes(StandardCharsets.UTF_8)));
        return gate.violations(candidate, new SimpleRdf().createGraph()).stream()
                .filter(violation -> violation.contains("status")).toList();
    }

    @ParameterizedTest
    @ValueSource(strings = {"Proposed", "Accepted"})
    void aRequirementIsDeletableInEveryStatus(final String status) {
        // given
        String requirement = storedRequirement();
        if (status.equals("Accepted")) {
            submit.submit(ShippedModelFixtures.DATASET, PREFIXES + setStatus(requirement, status));
        }

        // when
        submit.submit(ShippedModelFixtures.DATASET,
                PREFIXES + "[] a arkres:Delete ; arkres:object <" + requirement + "> .\n");

        // then
        assertTrue(statusOf(requirement).isEmpty());
    }

    @Test
    void theTypeOfARequirementAndOfAConstraintStays() {
        // given
        String requirement = storedRequirement();
        String constraint = ShippedModelFixtures.iriOf(submit.submit(ShippedModelFixtures.DATASET, PREFIXES
                + "[] a arkres:Create ; arkres:object _:con .\n"
                + "_:con a arkreq:TechnicalConstraint ; dcterms:title \"Java 25\"@en ;"
                + " arkreq:statement \"Runs on Java 25.\"@en .\n"), "TCON-1");

        // when / then
        for (String resource : new String[] {requirement, constraint}) {
            SubmitRejectedException rejected = rejected("[] a arkres:Update ; arkres:object <" + resource
                    + "> ; arkres:set [ a arkreq:NonFunctionalRequirement ] .\n");
            assertTrue(rejected.getMessage().contains("the type stays"), rejected.getMessage());
        }
    }

    @Test
    void theQualityCategoryOfANonFunctionalRequirementStaysAsTheCreateWroteIt() {
        // given
        String nfr = ShippedModelFixtures.iriOf(submit.submit(ShippedModelFixtures.DATASET, PREFIXES
                + nonFunctionalRequirement("arkreq:qualityCategory \"performance\" ;")), "NFR-1");

        // when
        SubmitRejectedException changed = rejected("[] a arkres:Update ; arkres:object <" + nfr
                + "> ; arkres:set [ arkreq:qualityCategory \"security\" ] .\n");
        SubmitRejectedException cleared = rejected(
                "[] a arkres:Update ; arkres:object <" + nfr + "> ; arkres:clear arkreq:qualityCategory .\n");

        // then
        assertTrue(changed.getMessage().contains(REQ + "qualityCategory"), changed.getMessage());
        assertTrue(cleared.getMessage().contains(REQ + "qualityCategory"), cleared.getMessage());
        assertEquals(Set.of("performance"), valuesOf(nfr, REQ + "qualityCategory"));
    }

    @Test
    void aQualityCategoryCannotBeAddedAfterTheCreateLeftItOut() {
        // given
        String nfr = ShippedModelFixtures.iriOf(submit.submit(ShippedModelFixtures.DATASET, PREFIXES
                + nonFunctionalRequirement("")), "NFR-1");

        // when
        SubmitRejectedException rejected = rejected("[] a arkres:Update ; arkres:object <" + nfr
                + "> ; arkres:set [ arkreq:qualityCategory \"performance\" ] .\n");

        // then
        assertTrue(rejected.getMessage().contains(REQ + "qualityCategory"), rejected.getMessage());
        assertTrue(valuesOf(nfr, REQ + "qualityCategory").isEmpty());
    }

    private static String setStatus(final String requirement, final String status) {
        return "[] a arkres:Update ; arkres:object <" + requirement + "> ; arkres:set [ arkreq:status arkreq:"
                + status + " ] .\n";
    }

    private static String nonFunctionalRequirement(final String extraFields) {
        return "[] a arkres:Create ; arkres:object _:nfr .\n"
                + "_:nfr a arkreq:NonFunctionalRequirement ; dcterms:title \"Fast\"@en ;"
                + " dcterms:description \"Within a second.\"@en ; " + extraFields
                + " arkreq:acceptanceCriterion [ arknet:position 1 ; arkreq:criterionText \"Below one second.\"@en ] .\n";
    }

    private Set<String> statusOf(final String requirement) {
        return valuesOf(requirement, REQ + "status");
    }

    private Set<String> valuesOf(final String resource, final String property) {
        return StoreReads.outgoing(reader, ShippedModelFixtures.DATASET, resource).stream()
                .filter(triple -> triple.predicate().equals(property))
                .map(triple -> switch (triple.object()) {
                    case RdfNode.Resource node -> node.iri();
                    case RdfNode.Literal literal -> literal.lexicalForm();
                })
                .collect(Collectors.toSet());
    }

    @Test
    void aRequirementPriorityOutsideMoscowIsRejected() {
        // when
        SubmitRejectedException rejected = rejected(functionalRequirement("arkreq:priority arkreq:Urgent ;"));

        // then
        assertTrue(rejected.getMessage().contains(REQ + "priority"), rejected.getMessage());
        assertNothingStored("FR-1");
    }

    @Test
    void aFunctionalRequirementWithAQualityCategoryIsRejected() {
        // when
        SubmitRejectedException rejected = rejected(functionalRequirement("arkreq:qualityCategory \"performance\" ;"));

        // then
        assertTrue(rejected.getMessage().contains(REQ + "qualityCategory"), rejected.getMessage());
        assertNothingStored("FR-1");
    }

    @Test
    void aNonFunctionalRequirementWithAQualityCategoryIsAccepted() {
        assertDoesNotThrow(() -> submit.submit(ShippedModelFixtures.DATASET, PREFIXES
                + "[] a arkres:Create ; arkres:object _:nfr .\n"
                + "_:nfr a arkreq:NonFunctionalRequirement ; dcterms:title \"Fast\"@en ;"
                + " dcterms:description \"Within a second.\"@en ; arkreq:qualityCategory \"performance\" ;"
                + " arkreq:acceptanceCriterion [ arknet:position 1 ; arkreq:criterionText \"Below one second.\"@en ] .\n"));
    }

    // -- text that is only whitespace -----------------------------------------------------------

    static Stream<Arguments> blankTexts() {
        String blank = "\"      \"@en";
        return Stream.of(
                Arguments.of("FR-1", "requirement title",
                        "[] a arkres:Create ; arkres:object _:fr .\n_:fr a arkreq:FunctionalRequirement ;"
                                + " dcterms:title \"   \"@en ; dcterms:description \"Writes it.\"@en ;"
                                + " arkreq:acceptanceCriterion [ arknet:position 1 ;"
                                + " arkreq:criterionText \"Works fine.\"@en ] .\n",
                        "http://purl.org/dc/terms/title"),
                Arguments.of("FR-1", "requirement description",
                        "[] a arkres:Create ; arkres:object _:fr .\n_:fr a arkreq:FunctionalRequirement ;"
                                + " dcterms:title \"Write\"@en ; dcterms:description " + blank + " ;"
                                + " arkreq:acceptanceCriterion [ arknet:position 1 ;"
                                + " arkreq:criterionText \"Works fine.\"@en ] .\n",
                        "http://purl.org/dc/terms/description"),
                Arguments.of("FR-1", "requirement rationale", functionalRequirement("arkreq:rationale " + blank + " ;"),
                        REQ + "rationale"),
                Arguments.of("FR-1", "acceptance criterion text",
                        "[] a arkres:Create ; arkres:object _:fr .\n_:fr a arkreq:FunctionalRequirement ;"
                                + " dcterms:title \"Write\"@en ; dcterms:description \"Writes it.\"@en ;"
                                + " arkreq:acceptanceCriterion [ arknet:position 1 ; arkreq:criterionText "
                                + blank + " ] .\n",
                        REQ + "criterionText"),
                Arguments.of("TCON-1", "constraint title",
                        "[] a arkres:Create ; arkres:object _:c .\n_:c a arkreq:TechnicalConstraint ;"
                                + " dcterms:title \"   \"@en ; arkreq:statement \"Runs on Java 25.\"@en .\n",
                        "http://purl.org/dc/terms/title"),
                Arguments.of("TCON-1", "constraint statement",
                        "[] a arkres:Create ; arkres:object _:c .\n_:c a arkreq:TechnicalConstraint ;"
                                + " dcterms:title \"Java 25\"@en ; arkreq:statement " + blank + " .\n",
                        REQ + "statement"));
    }

    @ParameterizedTest(name = "{1}")
    @MethodSource("blankTexts")
    void aTextOfOnlyWhitespaceIsRejected(final String code, final String field, final String document,
            final String path) {
        // when
        SubmitRejectedException rejected = rejected(document);

        // then
        assertTrue(rejected.getMessage().contains(path), rejected.getMessage());
        assertTrue(rejected.getMessage().contains("non-whitespace"), rejected.getMessage());
        assertNothingStored(code);
    }

    @ParameterizedTest
    @ValueSource(strings = {"\\u2003", "\\u3000", "\\u00A0", "\\u001F", "\\t", "\\n", " "})
    void everyKindOfBlankCharacterCountsAsWhitespace(final String blankCharacter) {
        // given - five of the character, long enough for the length rule, so only the blank rule can reject it
        String blank = "\"" + blankCharacter.repeat(5) + "\"@en";

        // when
        SubmitRejectedException rejected = rejected(functionalRequirement("arkreq:rationale " + blank + " ;"));

        // then
        assertTrue(rejected.getMessage().contains("non-whitespace"), rejected.getMessage());
        assertNothingStored("FR-1");
    }

    @Test
    void aUseCaseTitleGoalOrStepTextOfOnlyWhitespaceIsRejected() {
        // given
        String role = storedRole();
        String[] documents = {
            useCaseTitled("   ", role, GOAL, STEP),
            useCase(role, "arkreq:goal \"      \"@en", STEP),
            useCase(role, GOAL, "arkreq:mainStep [ arknet:position 1 ; arkreq:stepText \"     \"@en ]")
        };
        String[] paths = {"http://purl.org/dc/terms/title", REQ + "goal", REQ + "stepText"};

        for (int i = 0; i < documents.length; i++) {
            // when
            SubmitRejectedException rejected = rejected(documents[i]);

            // then
            assertTrue(rejected.getMessage().contains(paths[i]), rejected.getMessage());
            assertTrue(rejected.getMessage().contains("non-whitespace"), rejected.getMessage());
            assertNothingStored("UC1");
        }
    }

    // -- acceptance criteria ---------------------------------------------------------------------

    @Test
    void twoAcceptanceCriteriaWithTheSameTextAreRejected() {
        // when
        SubmitRejectedException rejected = rejected("[] a arkres:Create ; arkres:object _:fr .\n"
                + "_:fr a arkreq:FunctionalRequirement ; dcterms:title \"Write\"@en ;"
                + " dcterms:description \"Writes it.\"@en ;"
                + " arkreq:acceptanceCriterion [ arknet:position 1 ; arkreq:criterionText \"Works fine.\"@en ] ,"
                + " [ arknet:position 2 ; arkreq:criterionText \"Works fine.\"@en ] .\n");

        // then
        assertTrue(rejected.getMessage().contains("must not carry the same arkreq:criterionText"),
                rejected.getMessage());
        assertNothingStored("FR-1");
    }

    /** Untagged texts are left out: submit rejects a text without a language tag before this rule. */
    static Stream<Arguments> collidingCriteria() {
        return Stream.of(
                Arguments.of("en and en", "\"Works fine.\"@en", "\"Works fine.\"@en"),
                Arguments.of("en and de", "\"Works fine.\"@en", "\"Works fine.\"@de"),
                Arguments.of("de and de, the first also in en", "\"Other text.\"@en ; arkreq:criterionText"
                        + " \"Works fine.\"@de", "\"Works fine.\"@de"));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("collidingCriteria")
    void twoCriteriaSharingAStringUnderAnyTagsAreRejected(final String tags, final String first,
            final String second) {
        // when
        SubmitRejectedException rejected = rejected("[] a arkres:Create ; arkres:object _:fr .\n"
                + "_:fr a arkreq:FunctionalRequirement ; dcterms:title \"Write\"@en ;"
                + " dcterms:description \"Writes it.\"@en ;"
                + " arkreq:acceptanceCriterion [ arknet:position 1 ; arkreq:criterionText " + first + " ] ,"
                + " [ arknet:position 2 ; arkreq:criterionText " + second + " ] .\n");

        // then
        assertTrue(rejected.getMessage().contains("must not carry the same arkreq:criterionText"),
                rejected.getMessage());
        assertNothingStored("FR-1");
    }

    @Test
    void twoCriteriaWithDifferentTextsAreAcceptedInSeveralLanguages() {
        assertDoesNotThrow(() -> submit.submit(ShippedModelFixtures.DATASET, PREFIXES
                + "[] a arkres:Create ; arkres:object _:fr .\n"
                + "_:fr a arkreq:FunctionalRequirement ; dcterms:title \"Write\"@en ;"
                + " dcterms:description \"Writes it.\"@en ;"
                + " arkreq:acceptanceCriterion [ arknet:position 1 ; arkreq:criterionText \"Works fine.\"@en ;"
                + " arkreq:criterionText \"Funktioniert.\"@de ] ,"
                + " [ arknet:position 2 ; arkreq:criterionText \"Reads back.\"@en ;"
                + " arkreq:criterionText \"Liest zurueck.\"@de ] .\n"));
    }

    @Test
    void anAcceptanceCriterionAddedWithATextTheRequirementAlreadyHasIsRejected() {
        // given
        String fr = storedRequirement();

        // when
        SubmitRejectedException rejected = rejected("[] a arkres:AddTo ; arkres:object <" + fr + "> ;"
                + " arkres:field arkreq:acceptanceCriterion ;"
                + " arkres:value [ arkreq:criterionText \"Works fine.\"@en ] .\n");

        // then
        assertTrue(rejected.getMessage().contains("must not carry the same arkreq:criterionText"),
                rejected.getMessage());
    }

    @Test
    void aCriterionAddedWithTheTextOfAStoredUntaggedCriterionIsRejected() {
        // given: an untagged criterion text stored past the gate, as written before the tag was mandatory
        String fr = storedRequirement();
        String criterion = StoreReads.outgoing(reader, ShippedModelFixtures.DATASET, fr).stream()
                .filter(triple -> (REQ + "acceptanceCriterion").equals(triple.predicate()))
                .map(triple -> ((RdfNode.Resource) triple.object()).iri())
                .findFirst().orElseThrow();
        try (DatasetHandle handle = lifecycle.acquire(new DatasetId(ShippedModelFixtures.DATASET.value()))) {
            handle.transactor().inTransaction(tx -> {
                tx.update("INSERT DATA { GRAPH <https://w3id.org/arknet/model/content> { <" + criterion + "> <"
                        + REQ + "criterionText> \"Legacy text.\" } }");
                return null;
            });
        }

        // when
        SubmitRejectedException rejected = rejected("[] a arkres:AddTo ; arkres:object <" + fr + "> ;"
                + " arkres:field arkreq:acceptanceCriterion ;"
                + " arkres:value [ arkreq:criterionText \"Legacy text.\"@en ] .\n");

        // then
        assertTrue(rejected.getMessage().contains("must not carry the same arkreq:criterionText"),
                rejected.getMessage());
        assertEquals(1, StoreReads.history(reader, ShippedModelFixtures.DATASET, fr).size());
    }

    @Test
    void twoRequirementsMayShareACriterionText() {
        // given
        storedRequirement();

        // when / then
        assertDoesNotThrow(() -> submit.submit(ShippedModelFixtures.DATASET, PREFIXES + functionalRequirement("")));
    }

    // -- use case goal and main flow --------------------------------------------------------------

    @Test
    void aUseCaseWithoutAGoalIsRejected() {
        // given
        String role = storedRole();

        // when
        SubmitRejectedException rejected = rejected(useCase(role, STEP));

        // then
        assertTrue(rejected.getMessage().contains(REQ + "goal"), rejected.getMessage());
        assertNothingStored("UC1");
    }

    @Test
    void aUseCaseWithoutAMainStepIsRejected() {
        // given
        String role = storedRole();

        // when
        SubmitRejectedException rejected = rejected(useCase(role, GOAL));

        // then
        assertTrue(rejected.getMessage().contains(REQ + "mainStep"), rejected.getMessage());
        assertNothingStored("UC1");
    }

    @Test
    void aUseCaseWithAGoalAndAMainStepIsAccepted() {
        // given
        String role = storedRole();

        // when / then
        assertDoesNotThrow(() -> submit.submit(ShippedModelFixtures.DATASET,
                PREFIXES + useCase(role, GOAL, STEP)));
    }

    // -- references of a use case --------------------------------------------------------------------

    @Test
    void aSupportingRoleThatIsNoRoleIsRejected() {
        // given
        String role = storedRole();
        String term = ShippedModelFixtures.iriOf(submit.submit(ShippedModelFixtures.DATASET, PREFIXES
                + "[] a arkres:Create ; arkres:object _:t .\n_:t a skos:Concept ; skos:prefLabel \"Term\"@en ;"
                + " skos:definition \"A term.\"@en .\n"), "TERM-1");

        // when
        SubmitRejectedException rejected = rejected(useCase(role, GOAL, STEP, "arkreq:supportingRole <" + term + ">"));

        // then
        assertTrue(rejected.getMessage().contains(REQ + "supportingRole"), rejected.getMessage());
        assertNothingStored("UC1");
    }

    @Test
    void aSupportingRoleThatIsARoleIsAccepted() {
        // given
        String role = storedRole();

        // when / then
        assertDoesNotThrow(() -> submit.submit(ShippedModelFixtures.DATASET,
                PREFIXES + useCase(role, GOAL, STEP, "arkreq:supportingRole <" + role + ">")));
    }

    @ParameterizedTest
    @ValueSource(strings = {"includesUseCase", "extendsUseCase"})
    void anIncludedOrExtendedResourceThatIsNoUseCaseIsRejected(final String property) {
        // given
        String role = storedRole();
        String fr = storedRequirement();

        // when
        SubmitRejectedException rejected = rejected(
                useCase(role, GOAL, STEP, "arkreq:" + property + " <" + fr + ">"));

        // then
        assertTrue(rejected.getMessage().contains(REQ + property), rejected.getMessage());
        assertNothingStored("UC1");
    }

    @ParameterizedTest
    @ValueSource(strings = {"includesUseCase", "extendsUseCase"})
    void anIncludedOrExtendedUseCaseIsAccepted(final String property) {
        // given
        String role = storedRole();
        String other = ShippedModelFixtures.iriOf(submit.submit(ShippedModelFixtures.DATASET,
                PREFIXES + useCase(role, GOAL, STEP)), "UC1");

        // when / then
        assertDoesNotThrow(() -> submit.submit(ShippedModelFixtures.DATASET,
                PREFIXES + useCase(role, GOAL, STEP, "arkreq:" + property + " <" + other + ">")));
    }

    // -- satisfies is the set the main steps realise -------------------------------------------------

    private static String realisingStep(final String requirement) {
        return "arkreq:mainStep [ arknet:position 1 ; arkreq:stepText \"Writes the decision.\"@en ;"
                + " arkreq:realises <" + requirement + "> ]";
    }

    @Test
    void aUseCaseWhoseStepRealisesARequirementItDoesNotSatisfyIsRejected() {
        // given
        String role = storedRole();
        String fr = storedRequirement();

        // when
        SubmitRejectedException rejected = rejected(useCase(role, GOAL, realisingStep(fr)));

        // then
        assertTrue(rejected.getMessage().contains("exactly the set of requirements"), rejected.getMessage());
        assertNothingStored("UC1");
    }

    @Test
    void aUseCaseSatisfyingARequirementNoStepRealisesIsRejected() {
        // given
        String role = storedRole();
        String fr = storedRequirement();

        // when
        SubmitRejectedException rejected = rejected(useCase(role, GOAL, STEP, "oslc_rm:satisfies <" + fr + ">"));

        // then
        assertTrue(rejected.getMessage().contains("exactly the set of requirements"), rejected.getMessage());
        assertNothingStored("UC1");
    }

    @Test
    void aUseCaseSatisfyingExactlyWhatItsStepsRealiseIsAccepted() {
        // given
        String role = storedRole();
        String fr = storedRequirement();

        // when / then
        assertDoesNotThrow(() -> submit.submit(ShippedModelFixtures.DATASET,
                PREFIXES + useCase(role, GOAL, realisingStep(fr), "oslc_rm:satisfies <" + fr + ">")));
    }

    @Test
    void aStepAddedWithoutTheMatchingSatisfiesIsRejectedAndAcceptedWithIt() {
        // given
        String role = storedRole();
        String fr = storedRequirement();
        String uc = ShippedModelFixtures.iriOf(submit.submit(ShippedModelFixtures.DATASET,
                PREFIXES + useCase(role, GOAL, STEP)), "UC1");
        String addStep = "[] a arkres:AddTo ; arkres:object <" + uc + "> ; arkres:field arkreq:mainStep ;"
                + " arkres:value [ arkreq:stepText \"Reads it back.\"@en ; arkreq:realises <" + fr + "> ] .\n";

        // when - only the step
        SubmitRejectedException rejected = rejected(addStep);

        // then
        assertTrue(rejected.getMessage().contains("exactly the set of requirements"), rejected.getMessage());
        assertEquals(1, StoreReads.history(reader, ShippedModelFixtures.DATASET, uc).size());

        // when - the step and the edge in one document
        assertDoesNotThrow(() -> submit.submit(ShippedModelFixtures.DATASET, PREFIXES + addStep
                + "[] a arkres:AddTo ; arkres:object <" + uc + "> ; arkres:field oslc_rm:satisfies ;"
                + " arkres:value <" + fr + "> .\n"));
    }

    // -- an edge a resource already holds, the shortest texts of a constraint ------------------------

    static Stream<Arguments> edgesAlreadyHeld() {
        return Stream.of(
                Arguments.of("requirement", "arkreq:usesTerm", "TERM-1"),
                Arguments.of("requirement", "oslc_rm:constrainedBy", "TCON-1"),
                Arguments.of("use case", "arkreq:usesTerm", "TERM-1"),
                Arguments.of("use case", "oslc_rm:constrainedBy", "TCON-1"));
    }

    /**
     * Deviations G-9a and G-9b of {@code docs/rules-inventory.md}: adding a term or a constraint the
     * resource already holds is rejected, not ignored.
     */
    @ParameterizedTest(name = "{0} {1}")
    @MethodSource("edgesAlreadyHeld")
    void linkingAnEdgeTheResourceAlreadyHoldsIsRejected(final String holder, final String field,
            final String targetCode) {
        // given
        String term = ShippedModelFixtures.iriOf(submit.submit(ShippedModelFixtures.DATASET, PREFIXES
                + "[] a arkres:Create ; arkres:object _:t .\n_:t a skos:Concept ; skos:prefLabel \"Order\"@en ;"
                + " skos:definition \"A placed order.\"@en .\n"), "TERM-1");
        String constraint = ShippedModelFixtures.iriOf(submit.submit(ShippedModelFixtures.DATASET, PREFIXES
                + "[] a arkres:Create ; arkres:object _:c .\n_:c a arkreq:TechnicalConstraint ;"
                + " dcterms:title \"Java 25\"@en ; arkreq:statement \"Runs on Java 25.\"@en .\n"), "TCON-1");
        String target = "TERM-1".equals(targetCode) ? term : constraint;
        String linked = field + " <" + target + ">";
        String resource = "requirement".equals(holder)
                ? ShippedModelFixtures.iriOf(submit.submit(ShippedModelFixtures.DATASET,
                        PREFIXES + functionalRequirement(linked + " ;")), "FR-1")
                : ShippedModelFixtures.iriOf(submit.submit(ShippedModelFixtures.DATASET,
                        PREFIXES + useCase(storedRole(), GOAL, STEP, linked)), "UC1");

        // when
        SubmitRejectedException rejected = rejected("[] a arkres:AddTo ; arkres:object <" + resource + "> ;"
                + " arkres:field " + field + " ; arkres:value <" + target + "> .\n");

        // then
        assertTrue(rejected.getMessage().contains("already holds"), rejected.getMessage());
        assertEquals(1, StoreReads.history(reader, ShippedModelFixtures.DATASET, resource).size());
    }

    static Stream<Arguments> constraintTextsTooShort() {
        return Stream.of(
                Arguments.of("title of one character",
                        "dcterms:title \"J\"@en ; arkreq:statement \"Runs on Java 25.\"@en",
                        "http://purl.org/dc/terms/title", "A Constraint needs at least one dcterms:title"),
                Arguments.of("statement of four characters",
                        "dcterms:title \"Java 25\"@en ; arkreq:statement \"Java\"@en",
                        REQ + "statement", "min. 5 characters"));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("constraintTextsTooShort")
    void aConstraintTextShorterThanItsShapeAllowsIsRejected(final String text, final String fields,
            final String path, final String rule) {
        // when
        SubmitRejectedException rejected = rejected("[] a arkres:Create ; arkres:object _:c .\n"
                + "_:c a arkreq:TechnicalConstraint ; " + fields + " .\n");

        // then
        assertTrue(rejected.getMessage().contains(path), rejected.getMessage());
        assertTrue(rejected.getMessage().contains(rule), rejected.getMessage());
        assertNothingStored("TCON-1");
    }
}
