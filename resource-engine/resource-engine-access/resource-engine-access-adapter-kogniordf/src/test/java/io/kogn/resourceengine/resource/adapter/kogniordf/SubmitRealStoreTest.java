// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package io.kogn.resourceengine.resource.adapter.kogniordf;

import static io.kogn.resourceengine.resource.adapter.kogniordf.OnRdf4j.RESOURCES;
import static io.kogn.resourceengine.resource.adapter.kogniordf.OnRdf4j.TURTLE;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;
import java.time.Clock;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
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

import io.kogn.rdf.dataset.hosting.DatasetLifecycle;
import io.kogn.rdf.dataset.hosting.DatasetStoreConfig;
import io.kogn.rdf.rdf4j.dataset.hosting.DatasetLifecycleRdf4j;

import io.kogn.resourceengine.kernel.DatasetKey;
import io.kogn.resourceengine.kernel.DisplayLocale;
import io.kogn.resourceengine.kernel.UuidResourceIdFactory;
import io.kogn.resourceengine.persistence.RdfNode;
import io.kogn.resourceengine.persistence.StoreReader;
import io.kogn.resourceengine.persistence.Triple;
import io.kogn.resourceengine.persistence.VersionEntry;
import io.kogn.resourceengine.persistence.testsupport.LibraryVocabulary;
import io.kogn.resourceengine.resource.application.SubmitService;
import io.kogn.resourceengine.resource.application.port.in.SubmitResult;
import io.kogn.resourceengine.resource.application.port.in.SubmittedChange;
import io.kogn.resourceengine.resource.application.port.out.ResourceRepository;
import io.kogn.resourceengine.resource.domain.HandleReferences;
import io.kogn.resourceengine.resource.domain.ResourceIriBase;
import io.kogn.resourceengine.resource.domain.SubmitRejectedException;

/**
 * Drives {@code submit} against a real store: every resource type created, changed and deleted
 * through a document, read back over the generic store read path, and a rejected document leaving
 * the store as it was.
 */
class SubmitRealStoreTest {

    static final DatasetKey DATASET = new DatasetKey("test-project");

    static final String PREFIXES = """
            @prefix arkres:  <https://w3id.org/arknet/resource#> .
            @prefix lib:     <https://example.org/library#> .
            @prefix top:     <https://example.org/topics#> .
            @prefix dcterms: <http://purl.org/dc/terms/> .
            """;

    private static final String LIB = LibraryVocabulary.NAMESPACE;
    private static final String TOP = LibraryVocabulary.TOPICS_NAMESPACE;
    private static final String DCT = "http://purl.org/dc/terms/";
    private static final String RDF_TYPE = "http://www.w3.org/1999/02/22-rdf-syntax-ns#type";

    @TempDir
    Path storageRoot;

    private DatasetLifecycle lifecycle;
    private ResourceRepository repository;
    private SubmitService submit;
    private StoreReader reader;

    @BeforeEach
    void setUp() {
        lifecycle = new DatasetLifecycleRdf4j(DatasetStoreConfig.persistentDefault(), storageRoot);
        repository = RESOURCES.over(lifecycle, DisplayLocale.DEFAULT);
        submit = service(repository);
        reader = new StoreReader(lifecycle, ExampleIris.STORE);
    }

    @AfterEach
    void tearDown() {
        lifecycle.shutDownAll();
    }

    SubmitService service(final ResourceRepository store) {
        return new SubmitService(RESOURCES.schema(), store,
                TURTLE, new UuidResourceIdFactory(ExampleIris.STORE.resourceBase()),
                new ResourceIriBase(ExampleIris.STORE.resourceBase()),
                RESOURCES.prefixes(), KognioRdfResourceRepositoryFactory.handles(lifecycle, ExampleIris.STORE),
                Clock.systemDefaultZone());
    }

    @Test
    void oneDocumentCreatesAResourceOfEveryTypeWiredToEachOther() {
        // when
        SubmitResult result = submit.submit(DATASET, PREFIXES + """
                [] a arkres:Create ; arkres:object _:topic .
                _:topic a top:Topic ; top:word "Whales"@en ; top:meaning "Large sea mammals."@en .
                [] a arkres:Create ; arkres:object _:book .
                _:book a lib:Book ; lib:title "Moby-Dick"@en ;
                    lib:summary "A captain hunts a whale."@en ; lib:about _:topic ;
                    lib:chapter [ lib:position 2 ; lib:heading "The Carpet-Bag"@en ] ,
                                [ lib:position 1 ; lib:heading "Loomings"@en ] .
                [] a arkres:Create ; arkres:object _:magazine .
                _:magazine a lib:Magazine ; lib:title "Sea Life"@en ;
                    lib:summary "News from the oceans."@en ; lib:frequency "weekly" ;
                    lib:chapter [ lib:position 1 ; lib:heading "Editorial"@en ] .
                [] a arkres:Create ; arkres:object _:reader .
                _:reader a lib:Reader ; lib:name "Ada"@en .
                [] a arkres:Create ; arkres:object _:institution .
                _:institution a lib:Institution ; lib:name "City school"@en .
                [] a arkres:Create ; arkres:object _:desk .
                _:desk a lib:Desk ; lib:name "Information"@en ; lib:staffedBy _:reader , _:institution .
                [] a arkres:Create ; arkres:object _:plan .
                _:plan a lib:ReadingPlan ; lib:title "Whales in a month"@en ;
                    lib:goal "The reader knows whales."@en ; lib:offeredAt _:desk ;
                    lib:covers _:book ;
                    lib:step [ lib:position 1 ; lib:instruction "Read the first half."@en ;
                               lib:reads _:book ] ;
                    lib:detour [ lib:position 1 ; lib:instruction "The book is lent out."@en ] .
                [] a arkres:Create ; arkres:object _:novels .
                _:novels a lib:Section ; lib:name "Novels"@en ; lib:purpose "Lends novels."@en .
                [] a arkres:Create ; arkres:object _:archive .
                _:archive a lib:Section ; lib:name "Archive"@en ; lib:purpose "Keeps old editions."@en .
                [] a arkres:Create ; arkres:object _:transfer .
                _:transfer a lib:Transfer ; lib:from _:novels ; lib:to _:archive ; lib:kind lib:Supply .
                [] a arkres:Create ; arkres:object _:policy .
                _:policy a lib:Policy ; lib:name "Lend novels for a month"@en ;
                    lib:state lib:Planned ;
                    lib:reason "Novels are long."@en ;
                    lib:rule "A novel is lent for a month."@en ;
                    lib:appliesTo _:novels ; lib:usesTopic _:topic ;
                    lib:effect [ lib:position 1 ; lib:statement "Fewer reminders."@en ;
                                 lib:tone lib:Welcome ] .
                """);

        // then
        assertEquals(Set.of("TOPIC-1", "BOOK-1", "MAG-1", "MEMBER-1", "MEMBER-2", "DESK-1", "PLAN1", "SECTION-1",
                "SECTION-2", "POLICY-1"),
                result.changes().stream().map(SubmittedChange::code).filter(code -> code != null)
                        .collect(Collectors.toSet()));
        assertEquals(11, result.changes().size());
        assertTrue(result.changes().stream().allMatch(change -> change.kind() == SubmittedChange.Kind.CREATED));
        assertEquals(RESOURCES.schema().resourceTypes(), result.changes().stream()
                .map(change -> single(fields(change.iri()), RDF_TYPE)).collect(Collectors.toSet()),
                "the document creates every resource type");
        for (SubmittedChange change : result.changes()) {
            assertEquals(1, history(change.iri()).size(), "one revision for " + change);
        }

        String book = iriOf(result, "BOOK-1");
        Map<String, Set<String>> stored = fields(book);
        assertEquals(Set.of(LIB + "Book"), stored.get(RDF_TYPE));
        assertEquals(Set.of(iriOf(result, "TOPIC-1")), stored.get(LIB + "about"));
        Set<String> chapters = stored.get(LIB + "chapter");
        assertEquals(2, chapters.size());
        assertTrue(chapters.stream().allMatch(child -> child.startsWith(book + "#Chapter-")), chapters.toString());
        Map<Integer, String> headingByPosition = chapters.stream().collect(Collectors.toMap(
                child -> Integer.valueOf(single(fields(child), LibraryVocabulary.POSITION)),
                child -> single(fields(child), LIB + "heading")));
        assertEquals(Map.of(1, "Loomings@en", 2, "The Carpet-Bag@en"), headingByPosition);
        chapters.forEach(child -> assertEquals(Set.of(LIB + "Chapter"), fields(child).get(RDF_TYPE)));

        String policy = iriOf(result, "POLICY-1");
        assertTrue(single(fields(policy), LIB + "effect").startsWith(policy + "#Effect-"));
        String plan = iriOf(result, "PLAN1");
        assertTrue(single(fields(plan), LIB + "step").startsWith(plan + "#Step-"));
        assertTrue(single(fields(plan), LIB + "detour").startsWith(plan + "#Detour-"));
    }

    static Stream<Arguments> everyResourceType() {
        return Stream.of(
                Arguments.of("top:Topic ; top:word \"Whales\"@en ; top:meaning \"Old text.\"@en", "top:meaning",
                        "TOPIC-1"),
                Arguments.of("lib:Book ; lib:title \"Moby-Dick\"@en ; lib:summary \"Old text.\"@en ;"
                        + " lib:chapter [ lib:position 1 ; lib:heading \"Loomings\"@en ]", "lib:summary", "BOOK-1"),
                Arguments.of("lib:Magazine ; lib:title \"Sea Life\"@en ; lib:summary \"Old text.\"@en ;"
                        + " lib:frequency \"weekly\" ; lib:chapter [ lib:position 1 ; lib:heading \"Editorial\"@en ]",
                        "lib:summary", "MAG-1"),
                Arguments.of("lib:Reader ; lib:name \"Ada\"@en ; lib:description \"Old text.\"@en",
                        "lib:description", "MEMBER-1"),
                Arguments.of("lib:Institution ; lib:name \"City school\"@en ; lib:description \"Old text.\"@en",
                        "lib:description", "MEMBER-1"),
                Arguments.of("lib:Desk ; lib:name \"Information\"@en ; lib:description \"Old text.\"@en",
                        "lib:description", "DESK-1"),
                Arguments.of("lib:Section ; lib:name \"Archive\"@en ; lib:purpose \"Old text.\"@en", "lib:purpose",
                        "SECTION-1"),
                Arguments.of("lib:Policy ; lib:name \"Lend novels\"@en ; lib:state lib:Planned ;"
                        + " lib:reason \"Old text.\"@en ; lib:rule \"Novels are lent.\"@en", "lib:reason", "POLICY-1"));
    }

    @ParameterizedTest
    @MethodSource("everyResourceType")
    void aResourceOfEachTypeIsCreatedUpdatedAndDeleted(final String typeAndFields, final String field,
            final String code) {
        // given
        String iri = iriOf(submit.submit(DATASET, PREFIXES
                + "[] a arkres:Create ; arkres:object _:new .\n_:new a " + typeAndFields + " .\n"), code);

        // when
        submit.submit(DATASET, PREFIXES + "[] a arkres:Update ; arkres:object <" + iri + "> ;"
                + " arkres:set [ " + field + " \"New text.\"@en ] .\n");

        // then
        assertTrue(fields(iri).values().stream().flatMap(Set::stream).anyMatch("New text.@en"::equals));
        assertTrue(fields(iri).values().stream().flatMap(Set::stream).noneMatch(value -> value.startsWith("Old text")));
        assertEquals(2, history(iri).size());

        // when
        SubmitResult deleted = submit.submit(DATASET, PREFIXES + "[] a arkres:Delete ; arkres:object <" + iri + "> .\n");

        // then
        assertEquals(List.of(new SubmittedChange(SubmittedChange.Kind.DELETED, iri, code)), deleted.changes());
        assertTrue(StoreReads.outgoing(reader, DATASET, iri).isEmpty());
        assertTrue(history(iri).get(history(iri).size() - 1).tombstone());
    }

    @Test
    void aTransferWithoutCodeIsCreatedUpdatedAndDeleted() {
        // given
        SubmitResult sections = submit.submit(DATASET, PREFIXES + """
                [] a arkres:Create ; arkres:object _:a .
                _:a a lib:Section ; lib:name "Novels"@en ; lib:purpose "Lends novels."@en .
                [] a arkres:Create ; arkres:object _:b .
                _:b a lib:Section ; lib:name "Archive"@en ; lib:purpose "Keeps old editions."@en .
                [] a arkres:Create ; arkres:object _:rel .
                _:rel a lib:Transfer ; lib:from _:a ; lib:to _:b ;
                    lib:kind lib:Supply .
                """);
        SubmittedChange transfer = sections.changes().stream().filter(change -> change.code() == null)
                .findFirst().orElseThrow();
        assertNull(transfer.code());

        // when
        submit.submit(DATASET, PREFIXES + "[] a arkres:Update ; arkres:object <" + transfer.iri() + "> ;"
                + " arkres:set [ lib:kind lib:Clearing ] .\n");

        // then
        assertEquals(Set.of(LIB + "Clearing"),
                fields(transfer.iri()).get(LIB + "kind"));

        // when
        submit.submit(DATASET, PREFIXES + "[] a arkres:Delete ; arkres:object <" + transfer.iri() + "> .\n");

        // then
        assertTrue(StoreReads.outgoing(reader, DATASET, transfer.iri()).isEmpty());
    }

    @Test
    void addToAndRemoveFromKeepTheNamesOfTheChildrenThatStay() {
        // given
        String book = iriOf(submit.submit(DATASET, PREFIXES + """
                [] a arkres:Create ; arkres:object _:book .
                _:book a lib:Book ; lib:title "Moby-Dick"@en ; lib:summary "A captain hunts a whale."@en ;
                    lib:chapter [ lib:position 1 ; lib:heading "First one."@en ] ,
                                               [ lib:position 2 ; lib:heading "Second one."@en ] .
                """), "BOOK-1");
        Map<String, String> before = chapterIriByHeading(book);

        // when
        submit.submit(DATASET, PREFIXES + "[] a arkres:AddTo ; arkres:object <" + book + "> ;"
                + " arkres:field lib:chapter ;"
                + " arkres:value [ lib:position 1 ; lib:heading \"New first.\"@en ] .\n"
                + "[] a arkres:RemoveFrom ; arkres:object <" + book + "> ; arkres:field lib:chapter ;"
                + " arkres:position 1 .\n"
                + "[] a arkres:Update ; arkres:object <" + book + "> ;"
                + " arkres:set [ lib:title \"Moby-Dick, or The Whale\"@en ] .\n");

        // then
        Map<String, String> after = chapterIriByHeading(book);
        assertEquals(Set.of("New first.@en", "Second one.@en"), after.keySet());
        assertEquals(before.get("Second one.@en"), after.get("Second one.@en"));
        assertEquals("1", single(fields(after.get("New first.@en")), LibraryVocabulary.POSITION));
        assertEquals("2", single(fields(after.get("Second one.@en")), LibraryVocabulary.POSITION));
        assertTrue(StoreReads.outgoing(reader, DATASET, before.get("First one.@en")).isEmpty());
        assertEquals(Set.of("Moby-Dick, or The Whale@en"), fields(book).get(LIB + "title"));
        assertEquals(2, history(book).size());
    }

    @Test
    void anUpdateInChangesAChildInPlaceAndAddsALanguage() {
        // given
        String book = iriOf(submit.submit(DATASET, PREFIXES + """
                [] a arkres:Create ; arkres:object _:book .
                _:book a lib:Book ; lib:title "Moby-Dick"@en ; lib:summary "A captain hunts a whale."@en ;
                    lib:chapter [ lib:position 1 ; lib:heading "First one."@en ] ,
                                               [ lib:position 2 ; lib:heading "Second one."@en ] .
                """), "BOOK-1");
        Map<String, String> before = chapterIriByHeading(book);
        String second = before.get("Second one.@en");

        // when
        submit.submit(DATASET, PREFIXES + "[] a arkres:UpdateIn ; arkres:object <" + book + "> ;"
                + " arkres:field lib:chapter ; arkres:position 2 ;"
                + " arkres:set [ lib:heading \"Second, corrected.\"@en ] .\n");
        submit.submit(DATASET, PREFIXES + "[] a arkres:UpdateIn ; arkres:object <" + book + "> ;"
                + " arkres:field lib:chapter ; arkres:position 2 ;"
                + " arkres:set [ lib:heading \"Zweitens.\"@de ] .\n");

        // then
        assertEquals(Set.of(before.get("First one.@en"), second), fields(book).get(LIB + "chapter"));
        assertEquals(Set.of("Second, corrected.@en", "Zweitens.@de"), fields(second).get(LIB + "heading"));
        assertEquals("2", single(fields(second), LibraryVocabulary.POSITION));
        assertEquals("First one.@en", single(fields(before.get("First one.@en")), LIB + "heading"));
        assertEquals(3, history(book).size());
    }

    static Stream<Arguments> rejectedUpdatesIn() {
        String chapters = " arkres:field lib:chapter ;";
        return Stream.of(
                Arguments.of(chapters + " arkres:position 3 ; arkres:set [ lib:heading \"Third.\"@en ]",
                        "holds no child at position 3"),
                Arguments.of(" arkres:field lib:title ; arkres:position 1 ;"
                        + " arkres:set [ lib:heading \"First.\"@en ]", "owns no children"),
                Arguments.of(chapters + " arkres:set [ lib:heading \"First.\"@en ]", "position"),
                Arguments.of(chapters + " arkres:position 1", "at least one"),
                Arguments.of(chapters + " arkres:position 1 ; arkres:set [ lib:position 2 ]", "numbers"),
                Arguments.of(chapters + " arkres:position 1 ; arkres:set [ lib:title \"First.\"@en ]",
                        "is no field of"),
                Arguments.of(chapters + " arkres:position 1 ; arkres:set [ lib:heading \"First.\" ]",
                        "language tag"),
                Arguments.of(chapters + " arkres:position 1 ; arkres:set [ lib:heading \"First.\"@en ] ."
                        + "\n[] a arkres:RemoveFrom ; arkres:object <BOOK> ;" + chapters + " arkres:position 1",
                        "changed and removed"),
                Arguments.of(chapters + " arkres:position 1 ; arkres:set [ lib:heading \"First.\"@en ] ."
                        + "\n[] a arkres:UpdateIn ; arkres:object <BOOK> ;" + chapters + " arkres:position 1 ;"
                        + " arkres:set [ lib:heading \"Erstens.\"@de ]", "names the child at position 1"),
                Arguments.of(chapters + " arkres:position 1 ; arkres:clear lib:heading ;"
                        + " arkres:set [ lib:heading \"First.\"@en ]", "contradict"));
    }

    @ParameterizedTest
    @MethodSource("rejectedUpdatesIn")
    void anUpdateInNamingNoChildOrWritingNoFieldOfItIsRejected(final String rest, final String reason) {
        // given
        String book = iriOf(submit.submit(DATASET, PREFIXES + """
                [] a arkres:Create ; arkres:object _:book .
                _:book a lib:Book ; lib:title "Moby-Dick"@en ; lib:summary "A captain hunts a whale."@en ;
                    lib:chapter [ lib:position 1 ; lib:heading "First one."@en ] ,
                                               [ lib:position 2 ; lib:heading "Second one."@en ] .
                """), "BOOK-1");

        // when
        SubmitRejectedException rejected = assertThrows(SubmitRejectedException.class, () -> submit.submit(DATASET,
                PREFIXES + ("[] a arkres:UpdateIn ; arkres:object <BOOK> ;" + rest + " .\n").replace("<BOOK>",
                        "<" + book + ">")));

        // then
        assertTrue(rejected.getMessage().contains(reason), rejected.getMessage());
        assertEquals(1, history(book).size());
    }

    @Test
    void aDeletedCodeIsNeverAssignedAgain() {
        // given
        String topic = iriOf(submit.submit(DATASET, PREFIXES
                + "[] a arkres:Create ; arkres:object _:t .\n_:t a top:Topic ; top:word \"A\"@en ;"
                + " top:meaning \"Defined.\"@en .\n"), "TOPIC-1");
        submit.submit(DATASET, PREFIXES + "[] a arkres:Delete ; arkres:object <" + topic + "> .\n");

        // when
        SubmitResult next = submit.submit(DATASET, PREFIXES
                + "[] a arkres:Create ; arkres:object _:t .\n_:t a top:Topic ; top:word \"B\"@en ;"
                + " top:meaning \"Defined.\"@en .\n");

        // then
        assertEquals("TOPIC-2", next.changes().get(0).code());
    }

    @Test
    void aDocumentWithOneInvalidActivityChangesNothing() {
        // given
        String topic = iriOf(submit.submit(DATASET, PREFIXES
                + "[] a arkres:Create ; arkres:object _:t .\n_:t a top:Topic ; top:word \"A\"@en ;"
                + " top:meaning \"Defined.\"@en .\n"), "TOPIC-1");

        // when
        SubmitRejectedException rejected = assertThrows(SubmitRejectedException.class, () -> submit.submit(DATASET,
                PREFIXES + "[] a arkres:Update ; arkres:object <" + topic + "> ; arkres:set [ top:word \"B\"@en ] .\n"
                        + "[] a arkres:Create ; arkres:object _:c .\n_:c a top:Topic ; top:word \"C\"@en ;"
                        + " top:meaning \"Defined.\"@en .\n"
                        + "[] a arkres:Create ; arkres:object _:book .\n"
                        + "_:book a lib:Book ; lib:title \"No description\"@en ;"
                        + " lib:chapter [ lib:position 1 ; lib:heading \"Opens.\"@en ] .\n"));

        // then
        assertTrue(rejected.getMessage().contains(LIB + "summary"), rejected.getMessage());
        assertEquals(Set.of("A@en"), fields(topic).get(TOP + "word"));
        assertEquals(1, history(topic).size());
        assertTrue(reader.findByIdentifier(DATASET, "TOPIC-2").isEmpty());
        assertTrue(reader.findByIdentifier(DATASET, "BOOK-1").isEmpty());
    }

    @Test
    void aReferenceToNoResourceIsRejected() {
        // when
        SubmitRejectedException rejected = assertThrows(SubmitRejectedException.class, () -> submit.submit(DATASET,
                PREFIXES + "[] a arkres:Create ; arkres:object _:book .\n"
                        + "_:book a lib:Book ; lib:title \"Moby-Dick\"@en ;"
                        + " lib:summary \"A captain hunts a whale.\"@en ;"
                        + " lib:about <https://example.org/id/missing> ;"
                        + " lib:chapter [ lib:position 1 ; lib:heading \"Opens.\"@en ] .\n"));

        // then
        assertTrue(rejected.getMessage().contains(LIB + "about"), rejected.getMessage());
        assertTrue(rejected.getMessage().contains("@prefix lib: <" + LIB + "> ."), rejected.getMessage());
        assertTrue(rejected.getMessage().contains("Call describe"), rejected.getMessage());
        assertTrue(reader.findByIdentifier(DATASET, "BOOK-1").isEmpty());
    }

    @Test
    void aDocumentWritesTheKnownPrefixesWithoutDeclaringThem() {
        // when
        SubmitResult result = submit.submit(DATASET, """
                [] a arkres:Create ; arkres:object _:t .
                _:t a top:Topic ; top:word "Whales"@en ; top:meaning "Defined."@en .
                """);

        // then
        assertEquals(Set.of("Whales@en"),
                fields(iriOf(result, "TOPIC-1")).get(TOP + "word"));
    }

    @Test
    void aDocumentsOwnPrefixDeclarationWinsAndAParseErrorKeepsItsLine() {
        // when
        SubmitRejectedException rejected = assertThrows(SubmitRejectedException.class, () -> submit.submit(DATASET,
                "@prefix top: <urn:not-top#> .\n[] a arkres:Create ; arkres:object _:t .\n"
                        + "_:t a top:Topic ; top:word \"A\"@en .\n"));
        SubmitRejectedException unparseable = assertThrows(SubmitRejectedException.class,
                () -> submit.submit(DATASET, "# first line\n[] a arkres:Create ;\n  arkres:object _:t _:u .\n"));

        // then
        assertTrue(rejected.getMessage().contains("urn:not-top#Topic"), rejected.getMessage());
        assertTrue(unparseable.getMessage().contains("line 3"), unparseable.getMessage());
    }

    @Test
    void aHandleNamesAnExistingResource() {
        // given
        String topic = iriOf(submit.submit(DATASET, PREFIXES
                + "[] a arkres:Create ; arkres:object _:t .\n_:t a top:Topic ; top:word \"A\"@en ;"
                + " top:meaning \"Defined.\"@en .\n"), "TOPIC-1");
        String book = iriOf(submit.submit(DATASET, PREFIXES + """
                [] a arkres:Create ; arkres:object _:book .
                _:book a lib:Book ; lib:title "Moby-Dick"@en ; lib:summary "A captain hunts a whale."@en ;
                    lib:chapter [ lib:position 1 ; lib:heading "Opens."@en ] .
                """), "BOOK-1");

        // when
        submit.submit(DATASET, """
                [] a arkres:Update ; arkres:object <BOOK-1> ; arkres:set [ lib:about <TOPIC-1> ] .
                [] a arkres:AddTo ; arkres:object <BOOK-1> ; arkres:field lib:chapter ;
                    arkres:value [ lib:position 2 ; lib:heading "Still works."@en ] .
                """);

        // then
        assertEquals(Set.of(topic), fields(book).get(LIB + "about"));
        assertEquals(2, fields(book).get(LIB + "chapter").size());
        assertTrue(reader.readSnapshot(DATASET).resources().stream().flatMap(resource -> resource.outgoing().stream())
                .noneMatch(triple -> triple.subject().startsWith(HandleReferences.BASE)
                        || triple.object() instanceof RdfNode.Resource object
                                && object.iri().startsWith(HandleReferences.BASE)),
                "the handle base never reaches the store");
    }

    @Test
    void aDocumentWithItsOwnBaseWritesNoHandles() {
        // given
        String book = iriOf(submit.submit(DATASET, PREFIXES + """
                [] a arkres:Create ; arkres:object _:book .
                _:book a lib:Book ; lib:title "Moby-Dick"@en ; lib:summary "A captain hunts a whale."@en ;
                    lib:chapter [ lib:position 1 ; lib:heading "Opens."@en ] .
                """), "BOOK-1");

        // when
        SubmitRejectedException rejected = assertThrows(SubmitRejectedException.class, () -> submit.submit(DATASET,
                "@base <https://example.org/own/> .\n"
                        + "[] a arkres:Update ; arkres:object <BOOK-1> ; arkres:set [ lib:title \"Other\"@en ] .\n"));

        // then
        assertTrue(rejected.getMessage().contains("https://example.org/own/BOOK-1"), rejected.getMessage());
        assertEquals(Set.of("Moby-Dick@en"), fields(book).get(LIB + "title"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"<./lib:BOOK-1>", "<./_:b1>", "<./BOOK-1/x>"})
    void aHandleThatIsNoBareCodeIsRejected(final String handle) {
        // given
        submit.submit(DATASET, PREFIXES + """
                [] a arkres:Create ; arkres:object _:book .
                _:book a lib:Book ; lib:title "Moby-Dick"@en ; lib:summary "A captain hunts a whale."@en ;
                    lib:chapter [ lib:position 1 ; lib:heading "Opens."@en ] .
                """);

        // when
        SubmitRejectedException rejected = assertThrows(SubmitRejectedException.class, () -> submit.submit(DATASET,
                "[] a arkres:Delete ; arkres:object " + handle + " .\n"));

        // then
        assertTrue(rejected.getMessage().contains("a handle is a bare business code"), rejected.getMessage());
        assertFalse(reader.findByIdentifier(DATASET, "BOOK-1").isEmpty());
    }

    @Test
    void aHandleThatNamesNoResourceIsRejected() {
        // when
        SubmitRejectedException rejected = assertThrows(SubmitRejectedException.class, () -> submit.submit(DATASET, """
                [] a arkres:Create ; arkres:object _:book .
                _:book a lib:Book ; lib:title "Moby-Dick"@en ; lib:summary "A captain hunts a whale."@en ;
                    lib:about <TOPIC-9> ;
                    lib:chapter [ lib:position 1 ; lib:heading "Opens."@en ] .
                """));

        // then
        assertTrue(rejected.getMessage().contains("<TOPIC-9>"), rejected.getMessage());
        assertTrue(rejected.getMessage().contains("No resource found for id 'TOPIC-9'"), rejected.getMessage());
        assertTrue(rejected.getMessage().contains("Call describe"), rejected.getMessage());
        assertTrue(reader.findByIdentifier(DATASET, "BOOK-1").isEmpty());
    }

    @Test
    void aHandleWhereAFieldBelongsIsRejected() {
        // when
        SubmitRejectedException rejected = assertThrows(SubmitRejectedException.class, () -> submit.submit(DATASET,
                "[] a arkres:Create ; arkres:object _:t .\n_:t a top:Topic ; <TOPIC-1> \"A\"@en .\n"));

        // then
        assertTrue(rejected.getMessage().contains("where a field belongs"), rejected.getMessage());
        assertTrue(reader.findByIdentifier(DATASET, "TOPIC-1").isEmpty());
    }

    @Test
    void aTripleOutsideEveryActivityIsRejected() {
        // when
        SubmitRejectedException rejected = assertThrows(SubmitRejectedException.class, () -> submit.submit(DATASET,
                PREFIXES + "<https://example.org/id/x> top:word \"Stray\"@en .\n"
                        + "[] a arkres:Create ; arkres:object _:t .\n_:t a top:Topic ; top:word \"A\"@en .\n"));

        // then
        assertTrue(rejected.getMessage().contains("belongs to no activity"), rejected.getMessage());
        assertTrue(reader.findByIdentifier(DATASET, "TOPIC-1").isEmpty());
    }

    @Test
    void anUpdateMayNotTouchTheCodeOrAnOwnedField() {
        // given
        String book = iriOf(submit.submit(DATASET, PREFIXES + """
                [] a arkres:Create ; arkres:object _:book .
                _:book a lib:Book ; lib:title "Moby-Dick"@en ; lib:summary "A captain hunts a whale."@en ;
                    lib:chapter [ lib:position 1 ; lib:heading "First one."@en ] .
                """), "BOOK-1");

        // when
        SubmitRejectedException rejected = assertThrows(SubmitRejectedException.class, () -> submit.submit(DATASET,
                PREFIXES + "[] a arkres:Update ; arkres:object <" + book + "> ;"
                        + " arkres:set [ dcterms:identifier \"BOOK-9\" ] ; arkres:clear lib:chapter .\n"));

        // then
        assertTrue(rejected.getMessage().contains(DCT + "identifier"), rejected.getMessage());
        assertTrue(rejected.getMessage().contains(LIB + "chapter"), rejected.getMessage());
        assertEquals(1, history(book).size());
    }

    @Test
    void aLanguageTaggedSetReplacesOnlyItsLanguage() {
        // given
        String topic = iriOf(submit.submit(DATASET, PREFIXES + "[] a arkres:Create ; arkres:object _:t .\n"
                + "_:t a top:Topic ; top:word \"Resource\"@en , \"Resource\"@de ;"
                + " top:meaning \"Old.\"@en , \"Alt.\"@de .\n"), "TOPIC-1");

        // when
        submit.submit(DATASET, PREFIXES + "[] a arkres:Update ; arkres:object <" + topic + "> ;"
                + " arkres:set [ top:meaning \"Neu.\"@de ] .\n");

        // then
        assertEquals(Set.of("Old.@en", "Neu.@de"), fields(topic).get(TOP + "meaning"));
    }

    static Stream<Arguments> everyOwnedField() {
        return Stream.of(
                Arguments.of("lib:ReadingPlan ; lib:title \"Whales\"@en ; lib:goal \"Knows whales.\"@en ;"
                        + " lib:offeredAt <DESK> ; lib:detour", "lib:position 1 ; lib:instruction", "#Detour-",
                        LIB + "instruction"),
                Arguments.of("lib:ReadingPlan ; lib:title \"Whales\"@en ; lib:goal \"Knows whales.\"@en ;"
                        + " lib:offeredAt <DESK> ; lib:step", "lib:position 1 ; lib:instruction", "#Step-",
                        LIB + "instruction"),
                Arguments.of("lib:Book ; lib:title \"Moby-Dick\"@en ; lib:summary \"A whale.\"@en ; lib:chapter",
                        "lib:position 1 ; lib:heading", "#Chapter-", LIB + "heading"),
                Arguments.of("lib:Policy ; lib:name \"Lend novels\"@en ; lib:state lib:Planned ;"
                        + " lib:reason \"Novels are long.\"@en ; lib:rule \"Novels are lent.\"@en ; lib:effect",
                        "lib:position 1 ; lib:tone lib:Welcome ; lib:statement", "#Effect-", LIB + "statement"));
    }

    @ParameterizedTest
    @MethodSource("everyOwnedField")
    void anUntypedChildIsValidatedByTheShapeOfItsField(final String ownerAndField, final String childFields,
            final String fragmentKind, final String textProperty) {
        // given
        String desk = iriOf(submit.submit(DATASET, PREFIXES
                + "[] a arkres:Create ; arkres:object _:d .\n_:d a lib:Desk ; lib:name \"Information\"@en .\n"),
                "DESK-1");
        String owner = "[] a arkres:Create ; arkres:object _:new .\n_:new a " + ownerAndField.replace("DESK", desk);

        // when - a child without rdf:type whose text breaks its shape (too short, twice in one language)
        SubmitRejectedException rejected = assertThrows(SubmitRejectedException.class, () -> submit.submit(DATASET,
                PREFIXES + owner + " [ " + childFields + " \"x\"@en , \"y\"@en ] .\n"));

        // then - the child's own node shape rejected its text
        assertChildTextRejected(rejected, fragmentKind, textProperty);
        assertEquals(List.of(), reader.findByIdentifier(DATASET, "PLAN1"));
        assertEquals(List.of(), reader.findByIdentifier(DATASET, "BOOK-1"));
        assertEquals(List.of(), reader.findByIdentifier(DATASET, "POLICY-1"));
    }

    @Test
    void anUntypedChildAddedToAStoredResourceIsValidatedByTheShapeOfItsField() {
        // given
        String book = storedBook();

        // when
        SubmitRejectedException rejected = assertThrows(SubmitRejectedException.class, () -> submit.submit(DATASET,
                PREFIXES + "[] a arkres:AddTo ; arkres:object <" + book + "> ; arkres:field lib:chapter ;"
                        + " arkres:value [ lib:heading \"x\"@en ] .\n"));

        // then
        assertChildTextRejected(rejected, "#Chapter-", LIB + "heading");
        assertEquals(1, history(book).size());
    }

    @Test
    void aChildAddedWithAnotherOrASecondTypeIsRejected() {
        // given
        String book = storedBook();

        for (String types : List.of("a lib:Step", "a lib:Chapter , lib:Step")) {
            // when
            SubmitRejectedException rejected = assertThrows(SubmitRejectedException.class, () -> submit.submit(
                    DATASET, PREFIXES + "[] a arkres:AddTo ; arkres:object <" + book + "> ;"
                            + " arkres:field lib:chapter ; arkres:value [ " + types + " ;"
                            + " lib:heading \"It works.\"@en ] .\n"));

            // then
            assertTrue(rejected.getMessage().contains("is a " + LIB + "Chapter and nothing else, not "
                    + LIB + "Step"), rejected.getMessage());
            assertEquals(1, history(book).size());
        }
    }

    private String storedBook() {
        return iriOf(submit.submit(DATASET, PREFIXES + """
                [] a arkres:Create ; arkres:object _:book .
                _:book a lib:Book ; lib:title "Moby-Dick"@en ; lib:summary "A captain hunts a whale."@en ;
                    lib:chapter [ lib:position 1 ; lib:heading "First one."@en ] .
                """), "BOOK-1");
    }

    private static void assertChildTextRejected(final SubmitRejectedException rejected, final String fragmentKind,
            final String textProperty) {
        String message = rejected.getMessage();
        assertTrue(message.matches("(?s).*focusNode=https://example\\.org/id/[^,#]+" + fragmentKind
                + "[^,]*, path=<?" + java.util.regex.Pattern.quote(textProperty) + ".*"), message);
    }

    @Test
    void aChildTypedWithAnotherClassThanItsFieldRequiresIsRejected() {
        // when
        SubmitRejectedException rejected = assertThrows(SubmitRejectedException.class, () -> submit.submit(DATASET,
                PREFIXES + "[] a arkres:Create ; arkres:object _:book .\n"
                        + "_:book a lib:Book ; lib:title \"Moby-Dick\"@en ;"
                        + " lib:summary \"A captain hunts a whale.\"@en ; lib:chapter"
                        + " [ a lib:Step ; lib:position 1 ; lib:heading \"It works.\"@en ] .\n"));

        // then
        assertTrue(rejected.getMessage().contains("is a " + LIB + "Chapter and nothing else, not "
                + LIB + "Step"), rejected.getMessage());
        assertTrue(reader.findByIdentifier(DATASET, "BOOK-1").isEmpty());
    }

    static Stream<Arguments> contradictingWrites() {
        return Stream.of(
                Arguments.of("arkres:set [ top:meaning \"Plain.\" ] .\n[] a arkres:Update ; arkres:object <T> ;"
                        + " arkres:set [ top:meaning \"Deutsch.\"@de ]"),
                Arguments.of("arkres:clear top:meaning .\n[] a arkres:Update ; arkres:object <T> ;"
                        + " arkres:set [ top:meaning \"New.\"@en ]"),
                Arguments.of("arkres:set [ top:related <T> ] .\n[] a arkres:AddTo ; arkres:object <T> ;"
                        + " arkres:field top:related ; arkres:value <T>"),
                Arguments.of("arkres:set [ top:meaning \"One.\"@en ] .\n[] a arkres:Update ;"
                        + " arkres:object <T> ; arkres:set [ top:meaning \"Two.\"@en ]"));
    }

    @ParameterizedTest
    @MethodSource("contradictingWrites")
    void twoActivitiesWhoseOrderWouldDecideTheResultAreRejected(final String rest) {
        // given
        String topic = iriOf(submit.submit(DATASET, PREFIXES + "[] a arkres:Create ; arkres:object _:t .\n"
                + "_:t a top:Topic ; top:word \"Resource\"@en ; top:meaning \"Old.\"@en .\n"), "TOPIC-1");

        // when
        SubmitRejectedException rejected = assertThrows(SubmitRejectedException.class, () -> submit.submit(DATASET,
                PREFIXES + ("[] a arkres:Update ; arkres:object <T> ; " + rest + " .\n").replace("<T>",
                        "<" + topic + ">")));

        // then
        assertTrue(rejected.getMessage().contains("contradict"), rejected.getMessage());
        assertEquals(1, history(topic).size());
    }

    @Test
    void setsOfDistinctLanguagesOnOneFieldAreIndependent() {
        // given
        String topic = iriOf(submit.submit(DATASET, PREFIXES + "[] a arkres:Create ; arkres:object _:t .\n"
                + "_:t a top:Topic ; top:word \"Resource\"@en ; top:meaning \"Old.\"@en .\n"), "TOPIC-1");

        // when
        submit.submit(DATASET, PREFIXES + "[] a arkres:Update ; arkres:object <" + topic + "> ;"
                + " arkres:set [ top:meaning \"New.\"@en ] .\n[] a arkres:Update ; arkres:object <" + topic + "> ;"
                + " arkres:set [ top:meaning \"Neu.\"@de ] .\n");

        // then
        assertEquals(Set.of("New.@en", "Neu.@de"), fields(topic).get(TOP + "meaning"));
    }

    static String iriOf(final SubmitResult result, final String code) {
        return result.changes().stream().filter(change -> code.equals(change.code())).findFirst().orElseThrow().iri();
    }

    Map<String, Set<String>> fields(final String iri) {
        Map<String, Set<String>> fields = new TreeMap<>();
        for (Triple triple : StoreReads.outgoing(reader, DATASET, iri)) {
            fields.computeIfAbsent(triple.predicate(), key -> new TreeSet<>()).add(render(triple.object()));
        }
        return fields;
    }

    private Map<String, String> chapterIriByHeading(final String book) {
        return fields(book).get(LIB + "chapter").stream().collect(Collectors.toMap(
                child -> single(fields(child), LIB + "heading"), child -> child));
    }

    List<VersionEntry> history(final String iri) {
        return StoreReads.history(reader, DATASET, iri);
    }

    private static String single(final Map<String, Set<String>> fields, final String property) {
        Set<String> values = fields.get(property);
        assertEquals(1, values == null ? 0 : values.size(), property + " in " + fields);
        return values.iterator().next();
    }

    private static String render(final RdfNode node) {
        return switch (node) {
            case RdfNode.Resource resource -> resource.iri();
            case RdfNode.Literal literal -> literal.lexicalForm()
                    + (literal.languageTag() == null || literal.languageTag().isEmpty() ? "" : "@" + literal.languageTag());
        };
    }
}
