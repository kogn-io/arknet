// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package de.hauschel.arknet.resource.adapter.kogniordf;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;
import java.time.Clock;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

import io.kogn.rdf.dataset.hosting.DatasetLifecycle;
import io.kogn.rdf.dataset.hosting.DatasetStoreConfig;
import io.kogn.rdf.rdf4j.dataset.hosting.DatasetLifecycleRdf4j;

import de.hauschel.arknet.kernel.DisplayLocale;
import de.hauschel.arknet.kernel.UuidResourceIdFactory;
import de.hauschel.arknet.resource.application.SubmitService;
import de.hauschel.arknet.resource.application.port.in.ChangeExample;
import de.hauschel.arknet.resource.application.port.in.DescribeResourceType;
import de.hauschel.arknet.resource.application.port.in.FieldDescription;
import de.hauschel.arknet.resource.application.port.in.FieldDescription.Kind;
import de.hauschel.arknet.resource.application.port.in.FieldDescription.Presence;
import de.hauschel.arknet.resource.application.port.in.ResourceCatalog;
import de.hauschel.arknet.resource.application.port.in.ResourceTypeDescription;
import de.hauschel.arknet.resource.application.port.in.StatusRules;
import de.hauschel.arknet.resource.application.port.in.SubmitResult;
import de.hauschel.arknet.resource.application.port.in.SubmittedChange;
import de.hauschel.arknet.resource.application.port.in.UniqueKeyDescription;
import de.hauschel.arknet.resource.domain.SubmitRejectedException;

/**
 * Describes the shipped resource types and runs every example against a real store.
 */
class DescribeRealStoreTest {

    private static final DescribeResourceType DESCRIBER =
            KognioRdfResourceRepositoryFactory.describer(DisplayLocale.DEFAULT);

    @TempDir
    Path storageRoot;

    private DatasetLifecycle lifecycle;
    private SubmitService submit;

    @BeforeEach
    void setUp() {
        lifecycle = new DatasetLifecycleRdf4j(DatasetStoreConfig.persistentDefault(), storageRoot);
        submit = new SubmitService(KognioRdfResourceRepositoryFactory.schema(),
                KognioRdfResourceRepositoryFactory.over(lifecycle, DisplayLocale.DEFAULT),
                KognioRdfResourceRepositoryFactory.parser(), new UuidResourceIdFactory(),
                KognioRdfResourceRepositoryFactory.prefixes(), KognioRdfResourceRepositoryFactory.handles(lifecycle),
                Clock.systemDefaultZone());
    }

    @AfterEach
    void tearDown() {
        lifecycle.shutDownAll();
    }

    static Stream<String> resourceTypes() {
        return DESCRIBER.catalog(null).types().stream().map(type -> type.name());
    }

    @Test
    void theCatalogListsEveryResourceTypeOfTheSchemaAndTheActivities() {
        // when
        ResourceCatalog catalog = DESCRIBER.catalog("en");

        // then
        assertEquals(KognioRdfResourceRepositoryFactory.schema().resourceTypes(),
                catalog.types().stream().map(type -> type.iri()).collect(Collectors.toSet()));
        assertTrue(catalog.activityVocabulary().stream().anyMatch(term -> term.name().equals("arkres:Create")
                && !term.comment().isBlank()), catalog.activityVocabulary().toString());
        for (String ruleData : List.of("arkres:codePrefix", "arkres:initialStatus", "arkres:Transition",
                "arkres:transition", "arkres:fromStatus", "arkres:toStatus", "arkres:condition",
                "arkres:deletableIn", "arkres:FieldGroup", "arkres:fieldGroup", "arkres:groupField",
                "arkres:editableIn", "arkres:immutable", "arkres:Default", "arkres:default", "arkres:defaultField",
                "arkres:defaultValue", "arkres:today")) {
            assertTrue(catalog.activityVocabulary().stream().noneMatch(term -> term.name().equals(ruleData)),
                    ruleData);
        }
        assertTrue(catalog.prefixDeclarations().contains("@prefix arkres: <https://w3id.org/arknet/resource#> ."),
                catalog.prefixDeclarations());
    }

    @ParameterizedTest
    @MethodSource("resourceTypes")
    void theExampleOfEveryTypeRunsAsItStands(final String type) {
        // given
        ResourceTypeDescription description = DESCRIBER.describe(type, "en");

        // when
        SubmitResult result = submit.submit(SubmitRealStoreTest.PROJECT, description.example());

        // then
        assertTrue(result.changes().stream().allMatch(change -> change.kind() == SubmittedChange.Kind.CREATED),
                result.toString());
        assertEquals(description.summary().codePrefix().isPresent(), result.changes().stream()
                .anyMatch(change -> change.code() != null
                        && change.code().startsWith(description.summary().codePrefix().orElse("-"))),
                description.example());
    }

    @ParameterizedTest
    @MethodSource("resourceTypes")
    void theChangeExamplesOfEveryTypeRunInOrderAfterItsCreate(final String type) {
        // given
        ResourceTypeDescription description = DESCRIBER.describe(type, "en");
        Optional<String> codePrefix = description.summary().codePrefix();
        SubmittedChange created = submit.submit(SubmitRealStoreTest.PROJECT, description.example()).changes().stream()
                .filter(change -> codePrefix.map(prefix -> change.code() != null && change.code().startsWith(prefix))
                        .orElse(change.code() == null))
                .findFirst().orElseThrow();

        // when
        List<SubmitResult> results = description.changeExamples().stream()
                .map(change -> submit.submit(SubmitRealStoreTest.PROJECT,
                        change.document().replace(ChangeExample.PLACEHOLDER,
                                "<" + (created.code() != null ? created.code() : created.iri()) + ">")))
                .toList();

        // then
        List<String> activities = description.changeExamples().stream().map(ChangeExample::activity).toList();
        assertEquals("arkres:Update", activities.get(0), description.changeExamples().toString());
        assertEquals("arkres:Delete", activities.get(activities.size() - 1));
        assertEquals(description.fields().stream().anyMatch(field -> field.kind() == Kind.CHILDREN),
                activities.containsAll(List.of("arkres:AddTo", "arkres:UpdateIn", "arkres:RemoveFrom")),
                activities.toString());
        results.subList(0, results.size() - 1).forEach(result -> assertEquals(
                List.of(new SubmittedChange(SubmittedChange.Kind.UPDATED, created.iri(), created.code())),
                result.changes().stream().filter(change -> change.iri().equals(created.iri())).toList()));
        assertEquals(List.of(new SubmittedChange(SubmittedChange.Kind.DELETED, created.iri(), created.code())),
                results.get(results.size() - 1).changes());
    }

    @Test
    void theChangeExamplesNameTheResourceByAPlaceholder() {
        // when
        ResourceTypeDescription description = DESCRIBER.describe("arkreq:FunctionalRequirement", "en");

        // then
        assertEquals(List.of("arkres:Update", "arkres:AddTo", "arkres:UpdateIn", "arkres:RemoveFrom", "arkres:Delete"),
                description.changeExamples().stream().map(ChangeExample::activity).toList());
        assertTrue(description.changeExamples().stream()
                .allMatch(change -> change.document().contains("arkres:object " + ChangeExample.PLACEHOLDER)
                        && !change.document().contains("<FR-1>")
                        && change.document().contains("by <FR-12> (its code) or <IRI>, in angle brackets")
                        && change.document().contains("@prefix arkres: <https://w3id.org/arknet/resource#> .")),
                description.changeExamples().toString());
    }

    @ParameterizedTest
    @MethodSource("resourceTypes")
    void aChangeExampleSubmittedWithItsPlaceholderIsRejected(final String type) {
        // given
        ResourceTypeDescription description = DESCRIBER.describe(type, "en");
        submit.submit(SubmitRealStoreTest.PROJECT, description.example());
        ChangeExample delete = description.changeExamples().get(description.changeExamples().size() - 1);

        // when
        SubmitRejectedException rejected = assertThrows(SubmitRejectedException.class,
                () -> submit.submit(SubmitRealStoreTest.PROJECT, delete.document()));

        // then
        assertTrue(rejected.getMessage().contains("CODE-OR-IRI-RETURNED-BY-SUBMIT"), rejected.getMessage());
    }

    @Test
    void aRequirementShowsItsCodeFieldsEdgesAndChildren() {
        // when
        ResourceTypeDescription description = DESCRIBER.describe("arkreq:FunctionalRequirement", "en");
        Map<String, FieldDescription> fields = byName(description);

        // then
        assertEquals(Optional.of("FR-"), description.summary().codePrefix());
        assertTrue(fields.get("dcterms:identifier").assigned());
        FieldDescription title = fields.get("dcterms:title");
        assertEquals(Kind.TEXT, title.kind());
        assertEquals(Presence.REQUIRED, title.presence());
        assertTrue(title.onePerLanguage());
        assertFalse(title.rules().isEmpty());
        FieldDescription usesTerm = fields.get("arkreq:usesTerm");
        assertEquals(Kind.REFERENCE, usesTerm.kind());
        assertTrue(usesTerm.valueTypes().contains("skos:Concept"), usesTerm.valueTypes().toString());
        FieldDescription priority = fields.get("arkreq:priority");
        assertEquals(Kind.CHOICE, priority.kind());
        assertTrue(priority.allowedValues().contains("arkreq:MustHave"), priority.allowedValues().toString());
        FieldDescription criteria = fields.get("arkreq:acceptanceCriterion");
        assertEquals(Kind.CHILDREN, criteria.kind());
        assertEquals("AC", criteria.children().orElseThrow().kind());
        assertEquals("arknet:position", criteria.children().orElseThrow().orderedBy());
        assertFalse(criteria.children().orElseThrow().fields().isEmpty());
        assertTrue(description.example().contains("@prefix arkreq: <https://w3id.org/arknet/requirements#> ."),
                description.example());
    }

    @Test
    void aTermShowsItsMappingsToAnExternalVocabularyAsOptionalEdgesWithoutAClassAndWithAnExample() {
        // when
        Map<String, FieldDescription> fields = byName(DESCRIBER.describe("skos:Concept", "en"));

        // then
        for (String mapping : List.of("skos:exactMatch", "skos:closeMatch")) {
            FieldDescription field = fields.get(mapping);
            assertTrue(field != null, mapping + " in " + fields.keySet());
            assertEquals(Kind.REFERENCE, field.kind(), mapping);
            assertEquals(Presence.OPTIONAL, field.presence(), mapping);
            assertEquals(Optional.empty(), field.maxCount(), mapping);
            assertEquals(List.of(), field.valueTypes(), mapping);
            assertTrue(field.rules().stream().anyMatch(rule -> rule.contains("<https://")), field.rules().toString());
        }
    }

    @Test
    void theExampleOfARequirementWritesTheInitialStatusItsShapeRequires() {
        // when
        ResourceTypeDescription description = DESCRIBER.describe("arkreq:FunctionalRequirement", "en");

        // then
        assertTrue(description.example().contains("arkreq:status arkreq:Proposed"), description.example());
        assertFalse(description.example().contains("arkreq:Accepted"), description.example());
    }

    @Test
    void aContextRelationshipIsDescribedWithItsUniqueKeyAndItsUnorderedPairAndABoundedContextWithout() {
        assertEquals(List.of(new UniqueKeyDescription(
                List.of("arkddd:downstream", "arkddd:relationshipType", "arkddd:upstream"),
                Optional.of(new UniqueKeyDescription.UnorderedPair(List.of("arkddd:downstream", "arkddd:upstream"),
                        "arkddd:relationshipType",
                        List.of("arkddd:Partnership", "arkddd:SeparateWays", "arkddd:SharedKernel"))))),
                DESCRIBER.describe("arkddd:ContextRelationship", "en").uniqueKeys());
        assertEquals(List.of(), DESCRIBER.describe("arkddd:BoundedContext", "en").uniqueKeys());
    }

    @Test
    void anArchitectureDecisionShowsItsStatusTransitionsConditionsAndDefaults() {
        // when
        StatusRules status = DESCRIBER.describe("arkarch:ADR", "en").status().orElseThrow();

        // then
        assertEquals("arkarch:status", status.field());
        assertEquals("arkarch:Proposed", status.initialStatus());
        assertEquals(List.of("arkarch:Accepted -> arkarch:Deprecated", "arkarch:Accepted -> arkarch:Superseded",
                "arkarch:Proposed -> arkarch:Accepted", "arkarch:Proposed -> arkarch:Rejected",
                "arkarch:Superseded -> arkarch:Accepted"),
                status.transitions().stream().map(transition -> transition.from() + " -> " + transition.to())
                        .toList());
        StatusRules.Transition accepting = transition(status, "arkarch:Proposed", "arkarch:Accepted");
        assertEquals(List.of("ashapes:ADR-dated", "ashapes:ADR-oneChosenOption"),
                accepting.conditions().stream().map(StatusRules.Condition::shape).toList());
        assertTrue(accepting.conditions().stream().anyMatch(condition -> condition.messages().contains(
                "A decision with considered options is accepted only when exactly one arkarch:consideredOption"
                        + " has arkarch:outcome arkarch:Chosen.")), accepting.conditions().toString());
        assertEquals(List.of(new StatusRules.DefaultValue("arkarch:decisionDate", "arkres:today", true)),
                accepting.defaults());
        StatusRules.Transition superseding = transition(status, "arkarch:Accepted", "arkarch:Superseded");
        assertEquals(List.of("ashapes:ADR-supersededByAcceptedDecision"),
                superseding.conditions().stream().map(StatusRules.Condition::shape).toList());
        assertTrue(transition(status, "arkarch:Accepted", "arkarch:Deprecated").conditions().isEmpty());
        assertEquals(List.of("arkarch:Accepted", "arkarch:Proposed"), status.deletableIn());
    }

    @Test
    void anArchitectureDecisionShowsTheFieldsFrozenOnceDecided() {
        // when
        StatusRules status = DESCRIBER.describe("arkarch:ADR", "en").status().orElseThrow();

        // then
        assertEquals(1, status.frozenGroups().size());
        StatusRules.FieldGroup group = status.frozenGroups().get(0);
        assertEquals(List.of("arkarch:consequence", "arkarch:consideredOption", "arkarch:context",
                "arkarch:decision", "arkarch:decisionDate", "arknet:name"), group.fields());
        assertEquals(List.of("arkarch:Proposed"), group.editableIn());
    }

    @Test
    void conditionNamesAndDefaultsDeclareTheirPrefixes() {
        // when
        ResourceTypeDescription description = DESCRIBER.describe("arkarch:ADR", "de");

        // then
        assertTrue(description.prefixDeclarations().contains("@prefix ashapes: <"), description.prefixDeclarations());
        assertTrue(description.prefixDeclarations().contains("@prefix arkres: <"), description.prefixDeclarations());
        assertTrue(transition(description.status().orElseThrow(), "arkarch:Superseded", "arkarch:Accepted")
                .conditions().get(0).messages().contains(
                        "Wer eine Abloesung zuruecknimmt, leert arkarch:supersededBy im selben Dokument."),
                description.status().toString());
    }

    @Test
    void aRequirementShowsItsStatusRulesAndItsImmutableQualityCategory() {
        // when
        ResourceTypeDescription functional = DESCRIBER.describe("arkreq:FunctionalRequirement", "en");
        ResourceTypeDescription nonFunctional = DESCRIBER.describe("arkreq:NonFunctionalRequirement", "en");

        // then
        StatusRules status = functional.status().orElseThrow();
        assertEquals("arkreq:status", status.field());
        assertEquals("arkreq:Proposed", status.initialStatus());
        assertEquals(List.of("arkreq:Accepted -> arkreq:Proposed", "arkreq:Proposed -> arkreq:Accepted"),
                status.transitions().stream().map(transition -> transition.from() + " -> " + transition.to())
                        .toList());
        assertTrue(status.transitions().stream().allMatch(transition -> transition.conditions().isEmpty()
                && transition.defaults().isEmpty()));
        assertEquals(List.of("arkreq:Accepted", "arkreq:Proposed"), status.deletableIn());
        assertTrue(status.frozenGroups().isEmpty());
        assertTrue(byName(nonFunctional).get("arkreq:qualityCategory").immutable());
        assertFalse(byName(nonFunctional).get("dcterms:title").immutable());
    }

    @Test
    void aTypeWithoutStatusRuleDataShowsNoStatus() {
        assertTrue(DESCRIBER.describe("skos:Concept", "en").status().isEmpty());
        assertTrue(DESCRIBER.describe("arkreq:UseCase", "en").status().isEmpty());
    }

    @Test
    void theDescriptionDeclaresEveryPrefixItsFieldsNameNotOnlyThoseOfTheExample() {
        // when
        ResourceTypeDescription description = DESCRIBER.describe("arkarch:ADR", "en");

        // then
        assertTrue(byName(description).get("arkarch:usesTerm").valueTypes().contains("skos:Concept"));
        assertFalse(description.example().contains("skos:"), description.example());
        assertTrue(description.prefixDeclarations()
                .contains("@prefix skos: <http://www.w3.org/2004/02/skos/core#> ."), description.prefixDeclarations());
        assertTrue(description.prefixDeclarations().contains("@prefix arkarch: <"), description.prefixDeclarations());
    }

    @Test
    void aTypeIsNamedByItsFullIriAsWell() {
        assertEquals("arkreq:UseCase",
                DESCRIBER.describe("<https://w3id.org/arknet/requirements#UseCase>", null).summary().name());
    }

    @Test
    void textsFollowTheDisplayLanguage() {
        // when
        ResourceTypeDescription english = DESCRIBER.describe("arkreq:UseCase", "en");
        ResourceTypeDescription german = DESCRIBER.describe("arkreq:UseCase", "de");

        // then
        assertNotEquals(english.summary().label(), german.summary().label());
        assertNotEquals(byName(english).get("dcterms:title").rules(), byName(german).get("dcterms:title").rules());
        assertTrue(german.example().contains("\"@de"), german.example());
    }

    @Test
    void anUnknownTypeIsRejectedWithTheKnownTypes() {
        IllegalArgumentException rejected = assertThrows(IllegalArgumentException.class,
                () -> DESCRIBER.describe("arkreq:Unknown", null));

        assertTrue(rejected.getMessage().contains("arkreq:UseCase"), rejected.getMessage());
        assertTrue(rejected.getMessage().contains("@prefix arkreq:"), rejected.getMessage());
    }

    private static StatusRules.Transition transition(final StatusRules status, final String from, final String to) {
        return status.transitions().stream()
                .filter(transition -> transition.from().equals(from) && transition.to().equals(to))
                .findFirst().orElseThrow(() -> new AssertionError("no transition " + from + " -> " + to));
    }

    private static Map<String, FieldDescription> byName(final ResourceTypeDescription description) {
        return description.fields().stream().collect(Collectors.toMap(FieldDescription::name, Function.identity()));
    }
}
