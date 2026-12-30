// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package io.kogn.resourceengine.resource.adapter.kogniordf;

import static io.kogn.resourceengine.resource.adapter.kogniordf.OnRdf4j.RESOURCES;
import static io.kogn.resourceengine.resource.adapter.kogniordf.OnRdf4j.TURTLE;
import static io.kogn.resourceengine.resource.adapter.kogniordf.ShippedModelFixtures.DATASET;
import static io.kogn.resourceengine.resource.adapter.kogniordf.ShippedModelFixtures.PREFIXES;
import static io.kogn.resourceengine.resource.adapter.kogniordf.ShippedModelFixtures.iriOf;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;
import java.time.Clock;
import java.util.List;
import java.util.stream.Stream;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;

import io.kogn.rdf.dataset.hosting.DatasetLifecycle;
import io.kogn.rdf.dataset.hosting.DatasetStoreConfig;
import io.kogn.rdf.rdf4j.dataset.hosting.DatasetLifecycleRdf4j;

import io.kogn.resourceengine.kernel.DisplayLocale;
import io.kogn.resourceengine.kernel.UuidResourceIdFactory;
import io.kogn.resourceengine.persistence.RdfNode;
import io.kogn.resourceengine.persistence.StoreReader;
import io.kogn.resourceengine.persistence.Triple;
import io.kogn.resourceengine.resource.application.SubmitService;
import io.kogn.resourceengine.resource.application.port.in.SubmitResult;
import io.kogn.resourceengine.resource.application.port.in.SubmittedChange;
import io.kogn.resourceengine.resource.application.port.in.SubmittedChange.Kind;
import io.kogn.resourceengine.resource.domain.ResourceIriBase;
import io.kogn.resourceengine.resource.domain.SubmitRejectedException;

/**
 * The end-state rules of the Domain Modelling context (glossary terms, bounded contexts, context
 * relationships) as its shapes carry them: one violating document per rule, rejected through
 * {@code submit} against a real store, the rejection naming the rule, and the store left as it was.
 */
class DomainModellingRulesRealStoreTest {

    private static final String SKOS = "http://www.w3.org/2004/02/skos/core#";
    private static final String DDD = "https://w3id.org/arknet/ddd#";
    private static final String CORE = "https://w3id.org/arknet/core#";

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

    static Stream<Arguments> termsBreakingAFieldRule() {
        return Stream.of(
                Arguments.of("skos:prefLabel \"Resource\"@en", SKOS + "definition"),
                Arguments.of("skos:prefLabel \"Resource\"@en ; skos:definition \"   \"@en", SKOS + "definition"),
                Arguments.of("skos:prefLabel \"Resource\"@en ; skos:definition \"\"@en", SKOS + "definition"),
                Arguments.of("skos:prefLabel \"  \"@en ; skos:definition \"Kept under an identity.\"@en",
                        SKOS + "prefLabel"));
    }

    @ParameterizedTest
    @MethodSource("termsBreakingAFieldRule")
    void aTermWithoutADefinitionOrWithABlankTextIsRejected(final String fields, final String path) {
        // when
        SubmitRejectedException rejected = assertThrows(SubmitRejectedException.class, () -> submit.submit(DATASET,
                PREFIXES + "[] a arkres:Create ; arkres:object _:t .\n_:t a skos:Concept ; " + fields + " .\n"));

        // then
        assertRejectedOn(rejected, path);
        assertEquals(List.of(), reader.findByIdentifier(DATASET, "TERM-1"));
    }

    /**
     * Every text {@link String#isBlank()} calls blank is rejected (the read path drops such a
     * resource), and the no-break space beyond it: em space, ideographic space, no-break space, a
     * control character, tab plus line break - written as Turtle escapes.
     */
    @ParameterizedTest
    @ValueSource(strings = {"\\u2003\\u2003", "\\u3000\\u3000", "\\u00A0\\u00A0", "\\u001F\\u001F",
            "\\t\\n"})
    void aTermDefinitionAndABoundedContextNameOfOnlyBlankCharactersAreRejected(final String blank) {
        // when
        SubmitRejectedException term = assertThrows(SubmitRejectedException.class, () -> submit.submit(DATASET,
                PREFIXES + "[] a arkres:Create ; arkres:object _:t .\n_:t a skos:Concept ;"
                        + " skos:prefLabel \"Resource\"@en ; skos:definition \"" + blank + "\"@en .\n"));
        SubmitRejectedException bc = assertThrows(SubmitRejectedException.class, () -> submit.submit(DATASET,
                PREFIXES + "[] a arkres:Create ; arkres:object _:bc .\n_:bc a arkddd:BoundedContext ;"
                        + " arknet:name \"" + blank + "\"@en ; arkddd:domainVision \"Keeps the model consistent.\"@en .\n"));

        // then
        assertRejectedOn(term, SKOS + "definition");
        assertRejectedOn(bc, CORE + "name");
        assertEquals(List.of(), reader.findByIdentifier(DATASET, "TERM-1"));
        assertEquals(List.of(), reader.findByIdentifier(DATASET, "BC-1"));
    }

    @Test
    void aTermLabelledWithAnotherWordInAnotherLanguageIsRejected() {
        // when
        SubmitRejectedException rejected = assertThrows(SubmitRejectedException.class, () -> submit.submit(DATASET,
                PREFIXES + "[] a arkres:Create ; arkres:object _:t .\n_:t a skos:Concept ;"
                        + " skos:prefLabel \"Resource\"@en , \"Ressource\"@de ; skos:definition \"Kept.\"@en .\n"));

        // then
        assertMessage(rejected, "one word under every language tag");
        assertEquals(List.of(), reader.findByIdentifier(DATASET, "TERM-1"));
    }

    @Test
    void aTermLabelledWithTheSameWordInSeveralLanguagesIsAccepted() {
        assertDoesNotThrow(() -> submit.submit(DATASET, PREFIXES + "[] a arkres:Create ; arkres:object _:t .\n"
                + "_:t a skos:Concept ; skos:prefLabel \"Resource\"@en , \"Resource\"@de ;"
                + " skos:definition \"Kept.\"@en , \"Gehalten.\"@de .\n"));
    }

    @Test
    void aTermMapsToSeveralConceptsOfAnExternalVocabularyThatAreNoResourcesOfTheStore() {
        // given
        String term = iriOf(submit.submit(DATASET, PREFIXES + "[] a arkres:Create ; arkres:object _:t .\n"
                + "_:t a skos:Concept ; skos:prefLabel \"Order\"@en ; skos:definition \"A request to buy.\"@en ;"
                + " skos:exactMatch <https://vocab.example.org/commerce#Order> ;"
                + " skos:closeMatch <https://vocab.example.org/commerce#PurchaseOrder> .\n"), "TERM-1");

        // when
        assertDoesNotThrow(() -> submit.submit(DATASET, PREFIXES + "[] a arkres:AddTo ; arkres:object <" + term
                + "> ; arkres:field skos:closeMatch ; arkres:value <https://other.example.org/ns/Bestellung> .\n"));

        // then
        assertEquals(2, StoreReads.history(reader, DATASET, term).size());
        assertEquals(List.of("https://vocab.example.org/commerce#Order"), mappings(term, "exactMatch"));
        assertEquals(List.of("https://other.example.org/ns/Bestellung", "https://vocab.example.org/commerce#PurchaseOrder"),
                mappings(term, "closeMatch"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"exactMatch", "closeMatch"})
    void aMappingToAResourceOfAnArknetStoreIsRejectedByCodeAndByFullIri(final String field) {
        // given
        String term = storedTerm("Order");

        // when
        SubmitRejectedException byCode = assertThrows(SubmitRejectedException.class, () -> submit.submit(DATASET,
                PREFIXES + "[] a arkres:Create ; arkres:object _:t .\n_:t a skos:Concept ;"
                        + " skos:prefLabel \"Purchase\"@en ; skos:definition \"A request to buy.\"@en ; skos:" + field
                        + " <TERM-1> .\n"));
        SubmitRejectedException byIri = assertThrows(SubmitRejectedException.class, () -> submit.submit(DATASET,
                PREFIXES + "[] a arkres:Create ; arkres:object _:t .\n_:t a skos:Concept ;"
                        + " skos:prefLabel \"Purchase\"@en ; skos:definition \"A request to buy.\"@en ; skos:" + field
                        + " <https://w3id.org/arknet/id/0b6c1b70-4a39-4f0e-9d1a-5a7c3e1f2d11> .\n"));

        // then
        assertRejectedOn(byCode, SKOS + field);
        assertRejectedOn(byIri, SKOS + field);
        assertEquals(List.of(), reader.findByIdentifier(DATASET, "TERM-2"));
        assertEquals(1, StoreReads.history(reader, DATASET, term).size());
    }

    @Test
    void aMappingToAClassOfAnArknetOntologyIsAccepted() {
        assertDoesNotThrow(() -> submit.submit(DATASET, PREFIXES + "[] a arkres:Create ; arkres:object _:t .\n"
                + "_:t a skos:Concept ; skos:prefLabel \"Bounded Context\"@en ; skos:definition \"A boundary.\"@en ;"
                + " skos:exactMatch arkddd:BoundedContext .\n"));
    }

    private List<String> mappings(final String term, final String field) {
        return StoreReads.outgoing(reader, DATASET, term).stream()
                .filter(triple -> triple.predicate().equals(SKOS + field))
                .map(triple -> ((RdfNode.Resource) triple.object()).iri())
                .sorted()
                .toList();
    }

    static Stream<Arguments> mappingsThatAreNoIri() {
        return Stream.of(Arguments.of("skos:exactMatch \"https://vocab.example.org/commerce#Order\"",
                        SKOS + "exactMatch"),
                Arguments.of("skos:closeMatch [ ]", SKOS + "closeMatch"));
    }

    @ParameterizedTest
    @MethodSource("mappingsThatAreNoIri")
    void aMappingToAnExternalVocabularyThatIsNoIriIsRejected(final String mapping, final String path) {
        // when
        SubmitRejectedException rejected = assertThrows(SubmitRejectedException.class, () -> submit.submit(DATASET,
                PREFIXES + "[] a arkres:Create ; arkres:object _:t .\n_:t a skos:Concept ;"
                        + " skos:prefLabel \"Order\"@en ; skos:definition \"A request to buy.\"@en ; " + mapping
                        + " .\n"));

        // then
        assertRejectedOn(rejected, path);
        assertEquals(List.of(), reader.findByIdentifier(DATASET, "TERM-1"));
    }

    static Stream<Arguments> selfReferences() {
        return Stream.of(Arguments.of("skos:broader", "its own broader term"),
                Arguments.of("skos:related", "related to itself"));
    }

    @ParameterizedTest
    @MethodSource("selfReferences")
    void aTermReferencingItselfIsRejected(final String field, final String rule) {
        // given
        String term = storedTerm("Resource");

        // when
        SubmitRejectedException rejected = assertThrows(SubmitRejectedException.class, () -> submit.submit(DATASET,
                PREFIXES + "[] a arkres:Update ; arkres:object <" + term + "> ; arkres:set [ " + field + " <" + term
                        + "> ] .\n"));

        // then
        assertMessage(rejected, rule);
        assertEquals(1, StoreReads.history(reader, DATASET, term).size());
    }

    @Test
    void aBroaderChainIsAcceptedButClosingItIntoACycleIsRejected() {
        // given - Resource -> Thing -> Entity
        String resource = storedTerm("Resource");
        String thing = iriOf(submit.submit(DATASET, PREFIXES + "[] a arkres:Create ; arkres:object _:t .\n"
                + "_:t a skos:Concept ; skos:prefLabel \"Thing\"@en ; skos:definition \"Anything.\"@en ;"
                + " skos:broader <" + resource + "> .\n"), "TERM-2");
        String entity = iriOf(submit.submit(DATASET, PREFIXES + "[] a arkres:Create ; arkres:object _:t .\n"
                + "_:t a skos:Concept ; skos:prefLabel \"Entity\"@en ; skos:definition \"Has an identity.\"@en ;"
                + " skos:broader <" + thing + "> .\n"), "TERM-3");

        // when
        SubmitRejectedException rejected = assertThrows(SubmitRejectedException.class, () -> submit.submit(DATASET,
                PREFIXES + "[] a arkres:Update ; arkres:object <" + resource + "> ; arkres:set [ skos:broader <"
                        + entity + "> ] .\n"));

        // then
        assertMessage(rejected, "cycle");
        assertEquals(1, StoreReads.history(reader, DATASET, resource).size());
    }

    /**
     * Deviation G-9c of {@code docs/rules-inventory.md}: relating a term to a term that already
     * points back at it is rejected, not ignored.
     */
    @Test
    void relatingATermToATermThatAlreadyPointsBackIsRejected() {
        // given
        String order = storedTerm("Order");
        String basket = iriOf(submit.submit(DATASET, PREFIXES + "[] a arkres:Create ; arkres:object _:t .\n"
                + "_:t a skos:Concept ; skos:prefLabel \"Basket\"@en ; skos:definition \"Holds items.\"@en ;"
                + " skos:related <" + order + "> .\n"), "TERM-2");

        // when
        SubmitRejectedException rejected = assertThrows(SubmitRejectedException.class, () -> submit.submit(DATASET,
                PREFIXES + "[] a arkres:AddTo ; arkres:object <" + order + "> ; arkres:field skos:related ;"
                        + " arkres:value <" + basket + "> .\n"));

        // then
        assertMessage(rejected, "in one direction only");
        assertEquals(1, StoreReads.history(reader, DATASET, order).size());
    }

    /**
     * Deviation G-10 of {@code docs/rules-inventory.md}: a document names the term that holds a
     * {@code skos:related} edge; removing it from the other term is rejected, not ignored, and the
     * edge stays where it is.
     */
    @Test
    void unlinkingARelatedTermFromTheTermThatDoesNotHoldTheEdgeIsRejected() {
        // given: Basket holds the edge to Order
        String order = storedTerm("Order");
        String basket = iriOf(submit.submit(DATASET, PREFIXES + "[] a arkres:Create ; arkres:object _:t .\n"
                + "_:t a skos:Concept ; skos:prefLabel \"Basket\"@en ; skos:definition \"Holds items.\"@en ;"
                + " skos:related <" + order + "> .\n"), "TERM-2");

        // when
        SubmitRejectedException rejected = assertThrows(SubmitRejectedException.class, () -> submit.submit(DATASET,
                PREFIXES + "[] a arkres:RemoveFrom ; arkres:object <" + order + "> ; arkres:field skos:related ;"
                        + " arkres:value <" + basket + "> .\n"));

        // then
        assertMessage(rejected, "holds no");
        assertEquals(1, StoreReads.history(reader, DATASET, order).size());
        assertTrue(StoreReads.outgoing(reader, DATASET, basket).stream()
                .anyMatch(triple -> triple.predicate().equals(SKOS + "related")
                        && triple.object() instanceof RdfNode.Resource resource && resource.iri().equals(order)));
    }

    /**
     * Deviation G-9 of {@code docs/rules-inventory.md}: adding a term the bounded context already
     * carries is rejected, not ignored.
     */
    @Test
    void linkingATermTheBoundedContextAlreadyCarriesIsRejected() {
        // given
        String term = storedTerm("Order");
        String bc = iriOf(submit.submit(DATASET, PREFIXES + "[] a arkres:Create ; arkres:object _:bc .\n"
                + "_:bc a arkddd:BoundedContext ; arknet:name \"Ordering\"@en ;"
                + " arkddd:domainVision \"Keeps the orders consistent.\"@en ;"
                + " arkddd:ubiquitousLanguageTerm <" + term + "> .\n"), "BC-1");

        // when
        SubmitRejectedException rejected = assertThrows(SubmitRejectedException.class, () -> submit.submit(DATASET,
                PREFIXES + "[] a arkres:AddTo ; arkres:object <" + bc + "> ;"
                        + " arkres:field arkddd:ubiquitousLanguageTerm ; arkres:value <" + term + "> .\n"));

        // then
        assertMessage(rejected, "already holds");
        assertEquals(1, StoreReads.history(reader, DATASET, bc).size());
    }

    static Stream<Arguments> boundedContextsBreakingAFieldRule() {
        return Stream.of(
                Arguments.of("arknet:name \"   \"@en ; arkddd:domainVision \"Keeps the model consistent.\"@en",
                        CORE + "name"),
                Arguments.of("arknet:name \"Modelling\"@en ; arkddd:domainVision \"            \"@en",
                        DDD + "domainVision"),
                Arguments.of("arknet:name \"Modelling\"@en ; arkddd:domainVision \"Keeps the model consistent.\"@en ;"
                        + " arkddd:ownedBy \"  \"", DDD + "ownedBy"),
                Arguments.of("arknet:name \"Modelling\"@en ; arkddd:domainVision \"Keeps the model consistent.\"@en ;"
                        + " arkddd:ownedBy \"Core team\"@en", DDD + "ownedBy"),
                Arguments.of("arknet:name \"Modelling\"@en ; arkddd:domainVision \"Keeps the model consistent.\"@en ;"
                        + " arkddd:ownedBy <https://example.org/team>", DDD + "ownedBy"));
    }

    @ParameterizedTest
    @MethodSource("boundedContextsBreakingAFieldRule")
    void aBoundedContextWithABlankOrMistypedTextIsRejected(final String fields, final String path) {
        // when
        SubmitRejectedException rejected = assertThrows(SubmitRejectedException.class, () -> submit.submit(DATASET,
                PREFIXES + "[] a arkres:Create ; arkres:object _:bc .\n_:bc a arkddd:BoundedContext ; " + fields
                        + " .\n"));

        // then
        assertRejectedOn(rejected, path);
        assertEquals(List.of(), reader.findByIdentifier(DATASET, "BC-1"));
    }

    @Test
    void aBoundedContextOwnedByATeamIsAccepted() {
        assertDoesNotThrow(() -> submit.submit(DATASET, PREFIXES + "[] a arkres:Create ; arkres:object _:bc .\n"
                + "_:bc a arkddd:BoundedContext ; arknet:name \"Modelling\"@en ;"
                + " arkddd:domainVision \"Keeps the model consistent.\"@en ; arkddd:ownedBy \"Core team\" .\n"));
    }

    @Test
    void aContextRelationshipFromAContextToItselfIsRejected() {
        // given
        String bc = iriOf(submit.submit(DATASET, PREFIXES + "[] a arkres:Create ; arkres:object _:bc .\n"
                + "_:bc a arkddd:BoundedContext ; arknet:name \"Modelling\"@en ;"
                + " arkddd:domainVision \"Keeps the model consistent.\"@en .\n"), "BC-1");

        // when
        SubmitRejectedException rejected = assertThrows(SubmitRejectedException.class, () -> submit.submit(DATASET,
                PREFIXES + "[] a arkres:Create ; arkres:object _:rel .\n_:rel a arkddd:ContextRelationship ;"
                        + " arkddd:upstream <" + bc + "> ; arkddd:downstream <" + bc + "> ;"
                        + " arkddd:relationshipType arkddd:Partnership .\n"));

        // then
        assertRejectedOn(rejected, DDD + "upstream");
        assertEquals(1, StoreReads.history(reader, DATASET, bc).size());
    }

    /**
     * A context relationship is unique by upstream, downstream and relationship type
     * ({@code arkres:uniqueKey} on {@code arkddd:ContextRelationship}): a second one with the same
     * three is rejected naming the first, and the store keeps one.
     */
    @Test
    void aSecondContextRelationshipWithTheSameUpstreamDownstreamAndTypeIsRejectedNamingTheFirst() {
        // given
        String upstream = storedContext("Ordering", "BC-1");
        String downstream = storedContext("Billing", "BC-2");
        String first = relationshipIri(submit.submit(DATASET, relationship(upstream, downstream, "CustomerSupplier")));

        // when
        SubmitRejectedException rejected = assertThrows(SubmitRejectedException.class,
                () -> submit.submit(DATASET, relationship(upstream, downstream, "CustomerSupplier")));

        // then
        assertMessage(rejected, first + " already holds the same " + DDD + "downstream, " + DDD
                + "relationshipType, " + DDD + "upstream");
        assertMessage(rejected, "https://w3id.org/arknet/resource#uniqueKey of " + DDD + "ContextRelationship");
        assertEquals(List.of(first), relationshipsFrom(upstream));
    }

    @Test
    void theSameContextRelationshipAgainIsUnchangedUnderItsGivenIriAndRejectedUnderAnother() {
        // given
        String upstream = storedContext("Ordering", "BC-1");
        String downstream = storedContext("Billing", "BC-2");
        String iri = ArknetIris.STORE.resourceBase() + "ordering-supplies-billing";
        String document = relationship("<" + iri + ">", upstream, downstream, "CustomerSupplier");
        SubmitResult created = submit.submit(DATASET, document);

        // when
        SubmitResult repeated = submit.submit(DATASET, document);
        SubmitRejectedException rejected = assertThrows(SubmitRejectedException.class, () -> submit.submit(DATASET,
                relationship("<" + iri + "-2>", upstream, downstream, "CustomerSupplier")));

        // then
        assertEquals(List.of(Kind.CREATED), created.changes().stream().map(SubmittedChange::kind).toList());
        assertEquals(List.of(Kind.UNCHANGED), repeated.changes().stream().map(SubmittedChange::kind).toList());
        assertMessage(rejected, iri + " already holds the same " + DDD + "downstream");
        assertEquals(List.of(iri), relationshipsFrom(upstream));
        assertEquals(1, StoreReads.history(reader, DATASET, iri).size());
    }

    @Test
    void twoContextRelationshipsWithTheSameTripleInOneDocumentAreRejected() {
        // given
        String upstream = storedContext("Ordering", "BC-1");
        String downstream = storedContext("Billing", "BC-2");
        String create = "[] a arkres:Create ; arkres:object _:%1$s .\n_:%1$s a arkddd:ContextRelationship ;"
                + " arkddd:upstream <" + upstream + "> ; arkddd:downstream <" + downstream + "> ;"
                + " arkddd:relationshipType arkddd:Partnership .\n";

        // when
        SubmitRejectedException rejected = assertThrows(SubmitRejectedException.class,
                () -> submit.submit(DATASET, PREFIXES + create.formatted("a") + create.formatted("b")));

        // then
        assertMessage(rejected, "https://w3id.org/arknet/resource#uniqueKey");
        assertEquals(List.of(), relationshipsFrom(upstream));
    }

    @Test
    void changingTheTypeOfARelationshipToTheTypeOfAnotherBetweenTheSameContextsIsRejected() {
        // given
        String upstream = storedContext("Ordering", "BC-1");
        String downstream = storedContext("Billing", "BC-2");
        String partnership = relationshipIri(submit.submit(DATASET, relationship(upstream, downstream, "Partnership")));
        String conformist = relationshipIri(submit.submit(DATASET, relationship(upstream, downstream, "Conformist")));

        // when
        SubmitRejectedException rejected = assertThrows(SubmitRejectedException.class, () -> submit.submit(DATASET,
                PREFIXES + "[] a arkres:Update ; arkres:object <" + conformist + "> ;"
                        + " arkres:set [ arkddd:relationshipType arkddd:Partnership ] .\n"));

        // then
        assertMessage(rejected, conformist + " is not written: " + partnership + " already holds the same");
        assertEquals(1, StoreReads.history(reader, DATASET, conformist).size());
    }

    /**
     * A Partnership, a Shared Kernel and Separate Ways relate two contexts without a direction
     * ({@code arkres:unorderedPair} on the key): one that connects the contexts of a recorded one of
     * the same type in reverse is the same relationship, rejected naming the recorded one.
     */
    @ParameterizedTest
    @ValueSource(strings = {"Partnership", "SharedKernel", "SeparateWays"})
    void aSymmetricRelationshipInReverseOfARecordedOneOfTheSameTypeIsRejectedNamingIt(final String type) {
        // given
        String upstream = storedContext("Ordering", "BC-1");
        String downstream = storedContext("Billing", "BC-2");
        String first = relationshipIri(submit.submit(DATASET, relationship(upstream, downstream, type)));

        // when
        SubmitRejectedException rejected = assertThrows(SubmitRejectedException.class,
                () -> submit.submit(DATASET, relationship(downstream, upstream, type)));

        // then
        assertMessage(rejected, first + " already holds the same " + DDD + "downstream, " + DDD
                + "relationshipType, " + DDD + "upstream with " + DDD + "downstream and " + DDD + "upstream swapped");
        assertMessage(rejected, "because " + DDD + "relationshipType holds [" + DDD + type + "]");
        assertEquals(List.of(first), relationshipsFrom(upstream));
        assertEquals(List.of(), relationshipsFrom(downstream));
    }

    @ParameterizedTest
    @ValueSource(strings = {"CustomerSupplier", "Conformist", "AnticorruptionLayer", "OpenHostService",
            "PublishedLanguage"})
    void anAsymmetricRelationshipInReverseOfARecordedOneOfTheSameTypeIsAccepted(final String type) {
        // given
        String upstream = storedContext("Ordering", "BC-1");
        String downstream = storedContext("Billing", "BC-2");
        submit.submit(DATASET, relationship(upstream, downstream, type));

        // when
        SubmitResult reverse = submit.submit(DATASET, relationship(downstream, upstream, type));

        // then
        assertEquals(List.of(relationshipIri(reverse)), relationshipsFrom(downstream));
    }

    @Test
    void theSameTwoContextsRelatedByDifferentTypesInEitherDirectionAreAccepted() {
        // given
        String upstream = storedContext("Ordering", "BC-1");
        String downstream = storedContext("Billing", "BC-2");
        submit.submit(DATASET, relationship(upstream, downstream, "Partnership"));

        // when / then
        assertDoesNotThrow(() -> submit.submit(DATASET, relationship(downstream, upstream, "SharedKernel")));
        assertDoesNotThrow(() -> submit.submit(DATASET, relationship(upstream, downstream, "SeparateWays")));
    }

    @Test
    void changingTheUpstreamOfASharedKernelSoItMirrorsAnotherIsRejectedNamingIt() {
        // given
        String ordering = storedContext("Ordering", "BC-1");
        String billing = storedContext("Billing", "BC-2");
        String shipping = storedContext("Shipping", "BC-3");
        String recorded = relationshipIri(submit.submit(DATASET, relationship(ordering, billing, "SharedKernel")));
        String changed = relationshipIri(submit.submit(DATASET, relationship(shipping, ordering, "SharedKernel")));

        // when
        SubmitRejectedException rejected = assertThrows(SubmitRejectedException.class, () -> submit.submit(DATASET,
                PREFIXES + "[] a arkres:Update ; arkres:object <" + changed + "> ;"
                        + " arkres:set [ arkddd:upstream <" + billing + "> ] .\n"));

        // then
        assertMessage(rejected, changed + " is not written: " + recorded + " already holds the same");
        assertEquals(1, StoreReads.history(reader, DATASET, changed).size());
    }

    @Test
    void changingAnAsymmetricTypeToASymmetricOneWhoseMirrorIsRecordedIsRejectedNamingIt() {
        // given
        String upstream = storedContext("Ordering", "BC-1");
        String downstream = storedContext("Billing", "BC-2");
        String partnership = relationshipIri(submit.submit(DATASET, relationship(upstream, downstream, "Partnership")));
        String conformist = relationshipIri(submit.submit(DATASET, relationship(downstream, upstream, "Conformist")));

        // when
        SubmitRejectedException rejected = assertThrows(SubmitRejectedException.class, () -> submit.submit(DATASET,
                PREFIXES + "[] a arkres:Update ; arkres:object <" + conformist + "> ;"
                        + " arkres:set [ arkddd:relationshipType arkddd:Partnership ] .\n"));

        // then
        assertMessage(rejected, conformist + " is not written: " + partnership + " already holds the same");
        assertEquals(1, StoreReads.history(reader, DATASET, conformist).size());
    }

    @Test
    void twoMirroredSeparateWaysInOneDocumentAreRejected() {
        // given
        String upstream = storedContext("Ordering", "BC-1");
        String downstream = storedContext("Billing", "BC-2");
        String create = "[] a arkres:Create ; arkres:object _:%1$s .\n_:%1$s a arkddd:ContextRelationship ;"
                + " arkddd:upstream <%2$s> ; arkddd:downstream <%3$s> ; arkddd:relationshipType arkddd:SeparateWays .\n";

        // when
        SubmitRejectedException rejected = assertThrows(SubmitRejectedException.class, () -> submit.submit(DATASET,
                PREFIXES + create.formatted("a", upstream, downstream) + create.formatted("b", downstream, upstream)));

        // then
        assertMessage(rejected, "https://w3id.org/arknet/resource#uniqueKey");
        assertMessage(rejected, DDD + "downstream and " + DDD + "upstream swapped");
        assertEquals(List.of(), relationshipsFrom(upstream));
        assertEquals(List.of(), relationshipsFrom(downstream));
    }

    @Test
    void swappingUpstreamAndDownstreamOfAPartnershipIsAccepted() {
        // given
        String upstream = storedContext("Ordering", "BC-1");
        String downstream = storedContext("Billing", "BC-2");
        String partnership = relationshipIri(submit.submit(DATASET, relationship(upstream, downstream, "Partnership")));

        // when
        submit.submit(DATASET, PREFIXES + "[] a arkres:Update ; arkres:object <" + partnership + "> ;"
                + " arkres:set [ arkddd:upstream <" + downstream + "> ; arkddd:downstream <" + upstream + "> ] .\n");

        // then
        assertEquals(List.of(partnership), relationshipsFrom(downstream));
        assertEquals(List.of(), relationshipsFrom(upstream));
    }

    private String storedContext(final String name, final String code) {
        return iriOf(submit.submit(DATASET, PREFIXES + "[] a arkres:Create ; arkres:object _:bc .\n"
                + "_:bc a arkddd:BoundedContext ; arknet:name \"" + name + "\"@en ;"
                + " arkddd:domainVision \"Keeps " + name + " consistent.\"@en .\n"), code);
    }

    private static String relationship(final String upstream, final String downstream, final String type) {
        return relationship("_:rel", upstream, downstream, type);
    }

    private static String relationship(final String node, final String upstream, final String downstream,
            final String type) {
        return PREFIXES + "[] a arkres:Create ; arkres:object " + node + " .\n"
                + node + " a arkddd:ContextRelationship ;"
                + " arkddd:upstream <" + upstream + "> ; arkddd:downstream <" + downstream + "> ;"
                + " arkddd:relationshipType arkddd:" + type + " .\n";
    }

    private static String relationshipIri(final SubmitResult result) {
        return result.changes().get(0).iri();
    }

    private List<String> relationshipsFrom(final String upstream) {
        return StoreReads.incoming(reader, DATASET, upstream).stream()
                .filter(triple -> triple.predicate().equals(DDD + "upstream"))
                .map(Triple::subject)
                .toList();
    }

    /**
     * The subdomain classification is a flat field of the bounded context: one of the three
     * SubdomainType individuals is accepted, any other value is rejected on that field.
     */
    @Test
    void aBoundedContextWithASubdomainTypeOutsideTheThreeIsRejected() {
        // given
        String context = PREFIXES + "[] a arkres:Create ; arkres:object _:bc .\n_:bc a arkddd:BoundedContext ;"
                + " arknet:name \"Modelling\"@en ; arkddd:domainVision \"Keeps the model consistent.\"@en ;"
                + " arkddd:subdomainType arkddd:";

        // when
        SubmitRejectedException rejected = assertThrows(SubmitRejectedException.class,
                () -> submit.submit(DATASET, context + "CentralDomain .\n"));

        // then
        assertRejectedOn(rejected, DDD + "subdomainType");
        assertEquals(List.of(), reader.findByIdentifier(DATASET, "BC-1"));
        assertDoesNotThrow(() -> submit.submit(DATASET, context + "CoreDomain .\n"));
    }

    /** At most one classification: two of the three known values on one context are rejected on that field. */
    @Test
    void aBoundedContextWithTwoSubdomainTypesIsRejected() {
        // when
        SubmitRejectedException rejected = assertThrows(SubmitRejectedException.class, () -> submit.submit(DATASET,
                PREFIXES + "[] a arkres:Create ; arkres:object _:bc .\n_:bc a arkddd:BoundedContext ;"
                        + " arknet:name \"Modelling\"@en ; arkddd:domainVision \"Keeps the model consistent.\"@en ;"
                        + " arkddd:subdomainType arkddd:CoreDomain , arkddd:GenericDomain .\n"));

        // then
        assertRejectedOn(rejected, DDD + "subdomainType");
        assertEquals(List.of(), reader.findByIdentifier(DATASET, "BC-1"));
    }

    private String storedTerm(final String label) {
        return iriOf(submit.submit(DATASET, PREFIXES + "[] a arkres:Create ; arkres:object _:t .\n"
                + "_:t a skos:Concept ; skos:prefLabel \"" + label + "\"@en ; skos:definition \"Kept.\"@en .\n"),
                "TERM-1");
    }

    private static void assertRejectedOn(final SubmitRejectedException rejected, final String path) {
        String message = rejected.getMessage();
        assertTrue(message.matches("(?s).*path=<?" + java.util.regex.Pattern.quote(path) + ".*"), message);
    }

    private static void assertMessage(final SubmitRejectedException rejected, final String rule) {
        assertTrue(rejected.getMessage().contains(rule), rejected.getMessage());
    }
}
