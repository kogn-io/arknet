// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package io.kogn.resourceengine.resource.adapter.kogniordf;

import static io.kogn.resourceengine.resource.adapter.kogniordf.OnRdf4j.RESOURCES;
import static io.kogn.resourceengine.resource.adapter.kogniordf.OnRdf4j.TURTLE;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;
import java.time.Clock;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.stream.Collectors;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import io.kogn.rdf.dataset.hosting.DatasetId;
import io.kogn.rdf.dataset.hosting.DatasetHandle;
import io.kogn.rdf.dataset.hosting.DatasetLifecycle;
import io.kogn.rdf.dataset.hosting.DatasetStoreConfig;
import io.kogn.rdf.rdf4j.dataset.hosting.DatasetLifecycleRdf4j;

import io.kogn.resourceengine.kernel.DatasetKey;
import io.kogn.resourceengine.kernel.DisplayLocale;
import io.kogn.resourceengine.kernel.UuidResourceIdFactory;
import io.kogn.resourceengine.persistence.RdfNode;
import io.kogn.resourceengine.persistence.StoreReader;
import io.kogn.resourceengine.persistence.Triple;
import io.kogn.resourceengine.persistence.testsupport.LibraryVocabulary;
import io.kogn.resourceengine.resource.application.SubmitService;
import io.kogn.resourceengine.resource.domain.ResourceIriBase;
import io.kogn.resourceengine.resource.domain.SubmitRejectedException;

/**
 * The engine guarantees of {@code submit} against a real store: the cases the typed read paths
 * would not see or not read, which no shape rules out because no document can produce them. The
 * engine assigns every code and IRI, never changes a type, keeps every resource and owned child
 * under an IRI and numbers child positions itself. Each case here is a document trying anyway,
 * rejected and leaving the store as it was, or the numbering the engine applies instead.
 */
class EngineGuaranteesRealStoreTest {

    private static final DatasetKey DATASET = new DatasetKey("test-project");

    private static final String PREFIXES = SubmitRealStoreTest.PREFIXES;

    private static final String LIB = LibraryVocabulary.NAMESPACE;
    private static final String TOP = LibraryVocabulary.TOPICS_NAMESPACE;

    private static final String BOOK = "[] a arkres:Create ; arkres:object _:book .\n"
            + "_:book a lib:Book ; lib:title \"Moby-Dick\"@en ;"
            + " lib:summary \"A captain hunts a whale.\"@en ;"
            + " lib:chapter [ lib:position 1 ; lib:heading \"First one.\"@en ] ";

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
                TURTLE, new UuidResourceIdFactory(ExampleIris.STORE.resourceBase()),
                new ResourceIriBase(ExampleIris.STORE.resourceBase()),
                RESOURCES.prefixes(), KognioRdfResourceRepositoryFactory.handles(lifecycle, ExampleIris.STORE),
                Clock.systemDefaultZone());
        reader = new StoreReader(lifecycle, ExampleIris.STORE);
    }

    @AfterEach
    void tearDown() {
        lifecycle.shutDownAll();
    }

    // --- codes: the store assigns them -------------------------------------------------------

    @Test
    void aCreateWritingItsOwnIdentifierIsRejected() {
        // when
        SubmitRejectedException rejected = rejected(BOOK + "; dcterms:identifier \"BOOK-7\" .\n");

        // then
        assertTrue(rejected.getMessage().contains("the store assigns its code"), rejected.getMessage());
        assertTrue(reader.findByIdentifier(DATASET, "BOOK-7").isEmpty());
        assertTrue(reader.findByIdentifier(DATASET, "BOOK-1").isEmpty());
    }

    @Test
    void clearingTheIdentifierIsRejected() {
        // given
        String book = storedBook();

        // when
        SubmitRejectedException rejected = rejected("[] a arkres:Update ; arkres:object <" + book + "> ;"
                + " arkres:clear dcterms:identifier .\n");

        // then
        assertTrue(rejected.getMessage().contains("the store assigns the code"), rejected.getMessage());
        assertEquals(1, StoreReads.history(reader, DATASET, book).size());
        assertTrue(!reader.findByIdentifier(DATASET, "BOOK-1").isEmpty());
    }

    // --- types: a create names a concrete resource type, nothing changes it afterwards --------

    @ParameterizedTest
    @ValueSource(strings = {"lib:Work", "lib:Member"})
    void aResourceTypedOnlyWithAnAbstractSuperclassIsNoResourceType(final String type) {
        // when
        SubmitRejectedException rejected = rejected("[] a arkres:Create ; arkres:object _:x .\n_:x a " + type
                + " ; lib:title \"Moby-Dick\"@en ; lib:summary \"A captain hunts a whale.\"@en .\n");

        // then
        assertTrue(rejected.getMessage().contains("a created resource is typed with one resource type"),
                rejected.getMessage());
    }

    @Test
    void clearingTheTypeIsRejected() {
        // given
        String book = storedBook();

        // when
        SubmitRejectedException rejected = rejected("[] a arkres:Update ; arkres:object <" + book + "> ;"
                + " arkres:clear rdf:type .\n");

        // then
        assertTrue(rejected.getMessage().contains("the type stays"), rejected.getMessage());
        assertEquals(1, StoreReads.history(reader, DATASET, book).size());
    }

    // --- IRIs: no resource and no owned child is a blank node ---------------------------------

    @Test
    void aCreatedResourceAndItsChildrenAreStoredUnderIris() {
        // when
        String book = storedBook();

        // then
        assertTrue(book.startsWith("https://"), book);
        List<String> chapters = values(book, LIB + "chapter");
        assertEquals(1, chapters.size());
        assertTrue(chapters.get(0).startsWith(book + "#Chapter-"), chapters.toString());
    }

    @Test
    void anEdgeToAResourceWrittenInlineAsABlankNodeIsRejected() {
        // when
        SubmitRejectedException rejected = rejected(BOOK + "; lib:about [ a top:Topic ;"
                + " top:word \"Whales\"@en ; top:meaning \"Large sea mammals.\"@en ] .\n");

        // then
        assertTrue(rejected.getMessage().contains(LIB + "about"), rejected.getMessage());
        assertTrue(reader.findByIdentifier(DATASET, "BOOK-1").isEmpty());
    }

    @Test
    void anEdgeWithoutANodeKindRuleToAResourceWrittenInlineAsABlankNodeIsRejected() {
        // when
        SubmitRejectedException rejected = rejected("[] a arkres:Create ; arkres:object _:rel .\n"
                + "_:rel a lib:Transfer ; lib:kind lib:Exchange ;"
                + " lib:from [ a lib:Section ; lib:name \"Up\"@en ;"
                + " lib:purpose \"Lends novels.\"@en ] ;"
                + " lib:to [ a lib:Section ; lib:name \"Down\"@en ;"
                + " lib:purpose \"Lends atlases.\"@en ] .\n");

        // then
        assertTrue(rejected.getMessage().contains(LIB + "from"), rejected.getMessage());
        assertTrue(rejected.getMessage().contains("a class of resources"), rejected.getMessage());
    }

    // --- positions: the engine numbers children from 1 without gaps ---------------------------

    @Test
    void positionsADocumentGivesOnlyOrderTheChildrenAndTheStoreNumbersThemFromOne() {
        // when
        String book = SubmitRealStoreTest.iriOf(submit.submit(DATASET, PREFIXES
                + "[] a arkres:Create ; arkres:object _:book .\n_:book a lib:Book ;"
                + " lib:title \"Moby-Dick\"@en ; lib:summary \"A captain hunts a whale.\"@en ;"
                + " lib:chapter [ lib:position 9 ; lib:heading \"Second one.\"@en ] ,"
                + " [ lib:position 5 ; lib:heading \"First one.\"@en ] .\n"), "BOOK-1");

        // then
        assertEquals(Map.of("First one.", "1", "Second one.", "2"), positionByText(book));
    }

    @Test
    void aChildAddedBeyondTheLastPositionIsAppendedRightAfterIt() {
        // given
        String book = storedBook();

        // when
        submit.submit(DATASET, PREFIXES + "[] a arkres:AddTo ; arkres:object <" + book + "> ;"
                + " arkres:field lib:chapter ;"
                + " arkres:value [ lib:position 99 ; lib:heading \"Second one.\"@en ] .\n");

        // then
        assertEquals(Map.of("First one.", "1", "Second one.", "2"), positionByText(book));
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
        "lib:position 1 ; lib:heading \"Second one.\"@en | ask for position 1",
        "lib:heading \"Second one.\"@en | carries its position"})
    void childrenOfACreateWithoutOrWithTheSamePositionAreRejected(final String secondChild, final String rule) {
        // when
        SubmitRejectedException rejected = rejected(BOOK + ", [ " + secondChild + " ] .\n");

        // then
        assertTrue(rejected.getMessage().contains(rule), rejected.getMessage());
        assertTrue(reader.findByIdentifier(DATASET, "BOOK-1").isEmpty());
    }

    // --- language tags: every text a document writes carries one ------------------------------

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
        "a top:Topic ; top:word \"Whales\" ; top:meaning \"Large sea mammals.\"@en"
                + " | https://example.org/topics#word",
        "a lib:Book ; lib:title \"Moby-Dick\"@en ; lib:summary \"A captain hunts a whale.\" ;"
                + " lib:chapter [ lib:position 1 ; lib:heading \"First one.\"@en ]"
                + " | https://example.org/library#summary",
        "a lib:Book ; lib:title \"Moby-Dick\"@en ; lib:summary \"A captain hunts a whale.\"@en ;"
                + " lib:chapter [ lib:position 1 ; lib:heading \"First one.\" ]"
                + " | https://example.org/library#heading"})
    void aTextWrittenWithoutALanguageTagIsRejected(final String resource, final String field) {
        // when
        SubmitRejectedException rejected = rejected("[] a arkres:Create ; arkres:object _:x .\n_:x " + resource
                + " .\n");

        // then
        assertTrue(rejected.getMessage().contains(field), rejected.getMessage());
        assertTrue(rejected.getMessage().contains("language tag"), rejected.getMessage());
    }

    @Test
    void aTextSetWithoutALanguageTagIsRejected() {
        // given
        String book = storedBook();

        // when
        SubmitRejectedException rejected = rejected("[] a arkres:Update ; arkres:object <" + book + "> ;"
                + " arkres:set [ lib:title \"Rewrite\" ] .\n");

        // then
        assertTrue(rejected.getMessage().contains(LIB + "title of " + book), rejected.getMessage());
        assertTrue(rejected.getMessage().contains("language tag"), rejected.getMessage());
        assertEquals(1, StoreReads.history(reader, DATASET, book).size());
    }

    @Test
    void aStoredTextWithoutALanguageTagBlocksNeitherItsResourceNorItsNeighbours() {
        // given: a topic with a meaning stored untagged, as written before the tag was mandatory
        String topic = SubmitRealStoreTest.iriOf(submit.submit(DATASET, PREFIXES
                + "[] a arkres:Create ; arkres:object _:t .\n_:t a top:Topic ;"
                + " top:word \"Order\"@en ; top:meaning \"A request to buy.\"@en .\n"), "TOPIC-1");
        try (DatasetHandle handle = lifecycle.acquire(new DatasetId(DATASET.value()))) {
            handle.transactor().inTransaction(tx -> {
                tx.update("INSERT DATA { GRAPH <https://example.org/graph/content> { <" + topic
                        + "> <" + TOP + "meaning> \"A request, untagged\" } }");
                return null;
            });
        }

        // when
        submit.submit(DATASET, PREFIXES + "[] a arkres:Update ; arkres:object <" + topic + "> ;"
                + " arkres:set [ top:word \"Purchase order\"@en ] .\n");
        submit.submit(DATASET, PREFIXES + BOOK + "; lib:about <" + topic + "> .\n");

        // then
        assertTrue(values(topic, TOP + "meaning").contains("A request, untagged"));
        assertTrue(!reader.findByIdentifier(DATASET, "BOOK-1").isEmpty());
    }

    // --- helpers -------------------------------------------------------------------------------

    private String storedBook() {
        return SubmitRealStoreTest.iriOf(submit.submit(DATASET, PREFIXES + BOOK + ".\n"), "BOOK-1");
    }

    private SubmitRejectedException rejected(final String document) {
        return assertThrows(SubmitRejectedException.class, () -> submit.submit(DATASET, PREFIXES + document));
    }

    private List<String> values(final String iri, final String property) {
        return StoreReads.outgoing(reader, DATASET, iri).stream()
                .filter(triple -> property.equals(triple.predicate()))
                .map(Triple::object)
                .map(EngineGuaranteesRealStoreTest::lexical)
                .sorted()
                .toList();
    }

    private Map<String, String> positionByText(final String book) {
        return values(book, LIB + "chapter").stream().collect(Collectors.toMap(
                chapter -> values(chapter, LIB + "heading").get(0),
                chapter -> values(chapter, LibraryVocabulary.POSITION).get(0), (first, second) -> first, TreeMap::new));
    }

    private static String lexical(final RdfNode node) {
        return switch (node) {
            case RdfNode.Resource resource -> resource.iri();
            case RdfNode.Literal literal -> literal.lexicalForm();
        };
    }
}
