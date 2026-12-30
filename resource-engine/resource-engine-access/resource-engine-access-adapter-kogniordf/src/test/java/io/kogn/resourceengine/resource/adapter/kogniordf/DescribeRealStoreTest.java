// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package io.kogn.resourceengine.resource.adapter.kogniordf;

import static io.kogn.resourceengine.resource.adapter.kogniordf.OnRdf4j.RESOURCES;
import static io.kogn.resourceengine.resource.adapter.kogniordf.OnRdf4j.TURTLE;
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
import java.util.Set;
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

import io.kogn.resourceengine.kernel.DisplayLocale;
import io.kogn.resourceengine.kernel.UuidResourceIdFactory;
import io.kogn.resourceengine.resource.application.SubmitService;
import io.kogn.resourceengine.resource.application.port.in.ChangeExample;
import io.kogn.resourceengine.resource.application.port.in.DescribeResourceType;
import io.kogn.resourceengine.resource.application.port.in.FieldDescription;
import io.kogn.resourceengine.resource.application.port.in.FieldDescription.Kind;
import io.kogn.resourceengine.resource.application.port.in.FieldDescription.Presence;
import io.kogn.resourceengine.resource.application.port.in.ResourceCatalog;
import io.kogn.resourceengine.resource.application.port.in.ResourceTypeDescription;
import io.kogn.resourceengine.resource.application.port.in.StatusRules;
import io.kogn.resourceengine.resource.application.port.in.SubmitResult;
import io.kogn.resourceengine.resource.application.port.in.SubmittedChange;
import io.kogn.resourceengine.resource.application.port.in.UniqueKeyDescription;
import io.kogn.resourceengine.resource.domain.ResourceIriBase;
import io.kogn.resourceengine.resource.domain.SubmitRejectedException;

/**
 * Describes the resource types of the example vocabulary and runs every example against a real store.
 */
class DescribeRealStoreTest {

    private static final DescribeResourceType DESCRIBER =
            RESOURCES.describer(DisplayLocale.DEFAULT);

    @TempDir
    Path storageRoot;

    private DatasetLifecycle lifecycle;
    private SubmitService submit;

    @BeforeEach
    void setUp() {
        lifecycle = new DatasetLifecycleRdf4j(DatasetStoreConfig.persistentDefault(), storageRoot);
        submit = new SubmitService(RESOURCES.schema(),
                RESOURCES.over(lifecycle, DisplayLocale.DEFAULT),
                TURTLE, new UuidResourceIdFactory(ExampleIris.STORE.resourceBase()),
                new ResourceIriBase(ExampleIris.STORE.resourceBase()),
                RESOURCES.prefixes(), KognioRdfResourceRepositoryFactory.handles(lifecycle, ExampleIris.STORE),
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
        assertEquals(RESOURCES.schema().resourceTypes(),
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
        SubmitResult result = submit.submit(SubmitRealStoreTest.DATASET, description.example());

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
        SubmittedChange created = submit.submit(SubmitRealStoreTest.DATASET, description.example()).changes().stream()
                .filter(change -> codePrefix.map(prefix -> change.code() != null && change.code().startsWith(prefix))
                        .orElse(change.code() == null))
                .findFirst().orElseThrow();

        // when
        List<SubmitResult> results = description.changeExamples().stream()
                .map(change -> submit.submit(SubmitRealStoreTest.DATASET,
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
                result.changes().stream().filter(change -> change.iri().equals(created.iri()))
                        .map(change -> new SubmittedChange(change.kind(), change.iri(), change.code())).toList()));
        assertEquals(List.of(new SubmittedChange(SubmittedChange.Kind.DELETED, created.iri(), created.code())),
                results.get(results.size() - 1).changes());
    }

    @Test
    void theChangeExamplesNameTheResourceByAPlaceholder() {
        // when
        ResourceTypeDescription description = DESCRIBER.describe("lib:Book", "en");

        // then
        assertEquals(List.of("arkres:Update", "arkres:AddTo", "arkres:UpdateIn", "arkres:RemoveFrom", "arkres:Delete"),
                description.changeExamples().stream().map(ChangeExample::activity).toList());
        assertTrue(description.changeExamples().stream()
                .allMatch(change -> change.document().contains("arkres:object " + ChangeExample.PLACEHOLDER)
                        && !change.document().contains("<BOOK-1>")
                        && change.document().contains("by <BOOK-12> (its code) or <IRI>, in angle brackets")
                        && change.document().contains("@prefix arkres: <https://w3id.org/arknet/resource#> .")),
                description.changeExamples().toString());
    }

    @ParameterizedTest
    @MethodSource("resourceTypes")
    void aChangeExampleSubmittedWithItsPlaceholderIsRejected(final String type) {
        // given
        ResourceTypeDescription description = DESCRIBER.describe(type, "en");
        submit.submit(SubmitRealStoreTest.DATASET, description.example());
        ChangeExample delete = description.changeExamples().get(description.changeExamples().size() - 1);

        // when
        SubmitRejectedException rejected = assertThrows(SubmitRejectedException.class,
                () -> submit.submit(SubmitRealStoreTest.DATASET, delete.document()));

        // then
        assertTrue(rejected.getMessage().contains("CODE-OR-IRI-RETURNED-BY-SUBMIT"), rejected.getMessage());
    }

    @Test
    void aBookShowsItsCodeFieldsEdgesAndChildren() {
        // when
        ResourceTypeDescription description = DESCRIBER.describe("lib:Book", "en");
        Map<String, FieldDescription> fields = byName(description);

        // then
        assertEquals(Optional.of("BOOK-"), description.summary().codePrefix());
        assertTrue(fields.get("dcterms:identifier").assigned());
        FieldDescription title = fields.get("lib:title");
        assertEquals(Kind.TEXT, title.kind());
        assertEquals(Presence.REQUIRED, title.presence());
        assertTrue(title.onePerLanguage());
        assertFalse(title.rules().isEmpty());
        FieldDescription about = fields.get("lib:about");
        assertEquals(Kind.REFERENCE, about.kind());
        assertEquals(List.of("top:Topic"), about.valueTypes());
        FieldDescription genre = fields.get("lib:genre");
        assertEquals(Kind.CHOICE, genre.kind());
        assertEquals(Set.of("lib:Fiction", "lib:NonFiction"), Set.copyOf(genre.allowedValues()));
        FieldDescription chapters = fields.get("lib:chapter");
        assertEquals(Kind.CHILDREN, chapters.kind());
        assertEquals("Chapter", chapters.children().orElseThrow().kind());
        assertEquals("lib:position", chapters.children().orElseThrow().orderedBy());
        assertFalse(chapters.children().orElseThrow().fields().isEmpty());
        assertTrue(description.example().contains("@prefix lib: <https://example.org/library#> ."),
                description.example());
    }

    @Test
    void anEdgeOutOfTheStoreIsAnOptionalReferenceWithoutAClassAndWithAnExample() {
        // when
        FieldDescription field = byName(DESCRIBER.describe("top:Topic", "en")).get("top:sameAsIn");

        // then
        assertEquals(Kind.REFERENCE, field.kind());
        assertEquals(Presence.OPTIONAL, field.presence());
        assertEquals(Optional.empty(), field.maxCount());
        assertEquals(List.of(), field.valueTypes());
        assertTrue(field.rules().stream().anyMatch(rule -> rule.contains("<https://")), field.rules().toString());
    }

    @Test
    void theExampleOfABookWritesTheInitialStatusItsShapeRequires() {
        // when
        ResourceTypeDescription description = DESCRIBER.describe("lib:Book", "en");

        // then: the shape lists lib:Released first
        assertTrue(description.example().contains("lib:status lib:Draft"), description.example());
        assertFalse(description.example().contains("lib:Released"), description.example());
    }

    @Test
    void aTransferIsDescribedWithItsUniqueKeyAndItsUnorderedPairAndASectionWithout() {
        assertEquals(List.of(new UniqueKeyDescription(List.of("lib:from", "lib:kind", "lib:to"),
                Optional.of(new UniqueKeyDescription.UnorderedPair(List.of("lib:from", "lib:to"), "lib:kind",
                        List.of("lib:Exchange", "lib:Pooling"))))),
                DESCRIBER.describe("lib:Transfer", "en").uniqueKeys());
        assertEquals(List.of(), DESCRIBER.describe("lib:Section", "en").uniqueKeys());
    }

    @Test
    void aPolicyShowsItsStatusTransitionsConditionsAndDefaults() {
        // when
        StatusRules status = DESCRIBER.describe("lib:Policy", "en").status().orElseThrow();

        // then
        assertEquals("lib:state", status.field());
        assertEquals("lib:Planned", status.initialStatus());
        assertEquals(List.of("lib:InForce -> lib:Replaced", "lib:InForce -> lib:Retired",
                "lib:Planned -> lib:InForce", "lib:Planned -> lib:Refused", "lib:Replaced -> lib:InForce"),
                status.transitions().stream().map(transition -> transition.from() + " -> " + transition.to())
                        .toList());
        StatusRules.Transition enacting = transition(status, "lib:Planned", "lib:InForce");
        assertEquals(List.of("libs:Policy-dated", "libs:Policy-withEffect"),
                enacting.conditions().stream().map(StatusRules.Condition::shape).toList());
        assertTrue(enacting.conditions().stream().anyMatch(condition -> condition.messages().contains(
                "A policy comes into force only with an effect.")), enacting.conditions().toString());
        assertEquals(List.of(new StatusRules.DefaultValue("lib:decidedOn", "arkres:today", true)),
                enacting.defaults());
        StatusRules.Transition replacing = transition(status, "lib:InForce", "lib:Replaced");
        assertEquals(List.of("libs:Policy-replacedByPolicyInForce"),
                replacing.conditions().stream().map(StatusRules.Condition::shape).toList());
        assertTrue(transition(status, "lib:InForce", "lib:Retired").conditions().isEmpty());
        assertEquals(List.of("lib:InForce", "lib:Planned"), status.deletableIn());
    }

    @Test
    void aPolicyShowsTheFieldsFrozenOnceItIsInForce() {
        // when
        StatusRules status = DESCRIBER.describe("lib:Policy", "en").status().orElseThrow();

        // then
        assertEquals(1, status.frozenGroups().size());
        StatusRules.FieldGroup group = status.frozenGroups().get(0);
        assertEquals(List.of("lib:decidedOn", "lib:effect", "lib:name", "lib:reason", "lib:rule"), group.fields());
        assertEquals(List.of("lib:Planned"), group.editableIn());
    }

    @Test
    void conditionNamesAndDefaultsDeclareTheirPrefixes() {
        // when
        ResourceTypeDescription description = DESCRIBER.describe("lib:Policy", "de");

        // then
        assertTrue(description.prefixDeclarations().contains("@prefix libs: <"), description.prefixDeclarations());
        assertTrue(description.prefixDeclarations().contains("@prefix arkres: <"), description.prefixDeclarations());
        assertTrue(transition(description.status().orElseThrow(), "lib:Replaced", "lib:InForce")
                .conditions().get(0).messages().contains(
                        "Wer eine Ersetzung zuruecknimmt, leert lib:replacedBy im selben Dokument."),
                description.status().toString());
    }

    @Test
    void aWorkShowsItsStatusRulesAndAMagazineItsImmutableFrequency() {
        // when
        ResourceTypeDescription book = DESCRIBER.describe("lib:Book", "en");
        ResourceTypeDescription magazine = DESCRIBER.describe("lib:Magazine", "en");

        // then
        StatusRules status = book.status().orElseThrow();
        assertEquals("lib:status", status.field());
        assertEquals("lib:Draft", status.initialStatus());
        assertEquals(List.of("lib:Draft -> lib:Released", "lib:Released -> lib:Draft"),
                status.transitions().stream().map(transition -> transition.from() + " -> " + transition.to())
                        .toList());
        assertTrue(status.transitions().stream().allMatch(transition -> transition.conditions().isEmpty()
                && transition.defaults().isEmpty()));
        assertEquals(List.of("lib:Draft", "lib:Released"), status.deletableIn());
        assertTrue(status.frozenGroups().isEmpty());
        assertTrue(byName(magazine).get("lib:frequency").immutable());
        assertEquals(Presence.RECOMMENDED, byName(magazine).get("lib:frequency").presence());
        assertFalse(byName(magazine).get("lib:title").immutable());
    }

    @Test
    void aTypeWithoutStatusRuleDataShowsNoStatus() {
        assertTrue(DESCRIBER.describe("top:Topic", "en").status().isEmpty());
        assertTrue(DESCRIBER.describe("lib:ReadingPlan", "en").status().isEmpty());
    }

    @Test
    void theDescriptionDeclaresEveryPrefixItsFieldsNameNotOnlyThoseOfTheExample() {
        // when
        ResourceTypeDescription description = DESCRIBER.describe("lib:Policy", "en");

        // then
        assertTrue(byName(description).get("lib:usesTopic").valueTypes().contains("top:Topic"));
        assertFalse(description.example().contains("top:"), description.example());
        assertTrue(description.prefixDeclarations().contains("@prefix top: <https://example.org/topics#> ."),
                description.prefixDeclarations());
        assertTrue(description.prefixDeclarations().contains("@prefix lib: <"), description.prefixDeclarations());
    }

    @Test
    void aTypeIsNamedByItsFullIriAsWell() {
        assertEquals("lib:ReadingPlan",
                DESCRIBER.describe("<https://example.org/library#ReadingPlan>", null).summary().name());
    }

    @Test
    void textsFollowTheDisplayLanguage() {
        // when
        ResourceTypeDescription english = DESCRIBER.describe("lib:ReadingPlan", "en");
        ResourceTypeDescription german = DESCRIBER.describe("lib:ReadingPlan", "de");

        // then
        assertNotEquals(english.summary().label(), german.summary().label());
        assertNotEquals(byName(english).get("lib:title").rules(), byName(german).get("lib:title").rules());
        assertTrue(german.example().contains("\"@de"), german.example());
    }

    @Test
    void anUnknownTypeIsRejectedWithTheKnownTypes() {
        IllegalArgumentException rejected = assertThrows(IllegalArgumentException.class,
                () -> DESCRIBER.describe("lib:Unknown", null));

        assertTrue(rejected.getMessage().contains("lib:ReadingPlan"), rejected.getMessage());
        assertTrue(rejected.getMessage().contains("@prefix lib:"), rejected.getMessage());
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
