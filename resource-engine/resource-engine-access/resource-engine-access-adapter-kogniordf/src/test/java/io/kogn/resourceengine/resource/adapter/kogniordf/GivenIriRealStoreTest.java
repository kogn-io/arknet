// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package io.kogn.resourceengine.resource.adapter.kogniordf;

import static io.kogn.resourceengine.resource.adapter.kogniordf.OnRdf4j.RESOURCES;
import static io.kogn.resourceengine.resource.adapter.kogniordf.OnRdf4j.TURTLE;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;
import java.time.Clock;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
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
import io.kogn.resourceengine.resource.application.port.in.SubmittedChange.Kind;
import io.kogn.resourceengine.resource.domain.ResourceIriBase;
import io.kogn.resourceengine.resource.domain.SubmitRejectedException;

/**
 * A create that names the whole IRI of its new resource (ADR-77), through {@code submit} on a real
 * store: the IRI is taken over, the same create again changes nothing, any difference from the
 * current content rejects the document, and only IRIs under the base are taken.
 */
class GivenIriRealStoreTest {

    private static final DatasetKey DATASET = new DatasetKey("test-project");
    private static final String BASE = ExampleIris.STORE.resourceBase();
    private static final String IRI = BASE + "catalogue/moby-dick";
    private static final String OTHER_IRI = BASE + "catalogue/typee";

    private static final String BOOK_FIELDS = " a lib:Book ; lib:title \"Moby-Dick\"@en ;"
            + " lib:summary \"A captain hunts a whale.\"@en ;"
            + " lib:chapter [ lib:position 1 ; lib:heading \"Loomings\"@en ] ,"
            + " [ lib:position 2 ; lib:heading \"The Carpet-Bag\"@en ] .\n";
    private static final String BOOK = create("<" + IRI + ">", BOOK_FIELDS);
    private static final String TOPIC = create("<" + IRI + ">", " a top:Topic ; top:word \"Whales\"@en ;"
            + " top:meaning \"Large sea mammals.\"@en .\n");

    @TempDir
    Path storageRoot;

    private DatasetLifecycle lifecycle;
    private SubmitService submit;
    private StoreReader reader;

    @BeforeEach
    void setUp() {
        lifecycle = new DatasetLifecycleRdf4j(DatasetStoreConfig.persistentDefault(), storageRoot);
        submit = submitOver(BASE);
        reader = new StoreReader(lifecycle, ExampleIris.STORE);
    }

    @AfterEach
    void tearDown() {
        lifecycle.shutDownAll();
    }

    // --- creating ---------------------------------------------------------------------------

    @Test
    void aGivenIriIsTakenOverAndCodeAndChildNamesStayAssigned() {
        // when
        SubmitResult result = submit(BOOK);

        // then
        assertEquals(List.of(new SubmittedChange(Kind.CREATED, IRI, "BOOK-1")), result.changes());
        List<String> chapters = objects(IRI, LibraryVocabulary.CHAPTER);
        assertEquals(2, chapters.size());
        assertTrue(chapters.stream().allMatch(chapter -> chapter.startsWith(IRI + "#Chapter-")), chapters.toString());
        assertEquals(1, history(IRI).size());
    }

    @Test
    void withoutAGivenIriEveryCreateGetsAnIriOfItsOwn() {
        // when
        SubmittedChange first = submit(create("_:book", "_:book" + BOOK_FIELDS)).changes().getFirst();
        SubmittedChange second = submit(create("_:book", "_:book" + BOOK_FIELDS)).changes().getFirst();

        // then
        assertEquals(List.of(Kind.CREATED, Kind.CREATED), List.of(first.kind(), second.kind()));
        assertEquals(List.of("BOOK-1", "BOOK-2"), List.of(first.code(), second.code()));
        assertTrue(first.iri().startsWith(BASE), first.iri());
        assertFalse(first.iri().equals(second.iri()));
    }

    @Test
    void anIriOnlyPointedAtIsNotTaken() {
        // given a topic naming the IRI in a field that takes any IRI
        submit(create("_:t", "_:t a top:Topic ; top:word \"Whales\"@en ; top:meaning \"Sea mammals.\"@en ;"
                + " top:sameAsIn <" + IRI + "> .\n"));

        // when
        SubmitResult result = submit(BOOK);

        // then
        assertEquals(Kind.CREATED, result.changes().getFirst().kind());
    }

    @Test
    void resourcesOfOneDocumentReferToEachOtherByTheirGivenIris() {
        // when
        SubmitResult result = submit(TOPIC.replace(IRI, OTHER_IRI)
                + BOOK.replace("lib:title", "lib:about <" + OTHER_IRI + "> ; lib:title"));

        // then
        assertEquals(2, result.changes().size());
        assertEquals(List.of(OTHER_IRI), objects(IRI, LibraryVocabulary.NAMESPACE + "about"));
    }

    // --- the same content again -------------------------------------------------------------

    @Test
    void theSameCreateAgainSucceedsWithoutAChangeAHistoryEntryOrACode() {
        // given
        submit(BOOK);
        Set<Triple> before = stored(IRI);

        // when
        SubmitResult again = submit(BOOK);

        // then
        assertEquals(List.of(new SubmittedChange(Kind.UNCHANGED, IRI, "BOOK-1")), again.changes());
        assertEquals(before, stored(IRI));
        assertEquals(1, history(IRI).size());
        assertEquals("BOOK-2", submit(create("_:book", "_:book" + BOOK_FIELDS)).changes().getFirst().code());
    }

    @ParameterizedTest
    @ValueSource(strings = {
            // the initial status written out
            " a lib:Book ; lib:status lib:Draft ; lib:title \"Moby-Dick\"@en ;"
                    + " lib:summary \"A captain hunts a whale.\"@en ;"
                    + " lib:chapter [ lib:position 1 ; lib:heading \"Loomings\"@en ] ,"
                    + " [ lib:position 2 ; lib:heading \"The Carpet-Bag\"@en ] .\n",
            // another order, other positions in the same order, the language tag in other case
            " lib:chapter [ lib:heading \"The Carpet-Bag\"@en ; lib:position 9 ] ,"
                    + " [ lib:heading \"Loomings\"@EN ; lib:position 5 ] ;"
                    + " lib:summary \"A captain hunts a whale.\"@en ; lib:title \"Moby-Dick\"@EN ; a lib:Book .\n"})
    void theSameContentWrittenDifferentlyIsNoDifference(final String fields) {
        // given
        submit(BOOK);

        // when
        SubmitResult again = submit(create("<" + IRI + ">", fields));

        // then
        assertEquals(Kind.UNCHANGED, again.changes().getFirst().kind());
        assertEquals(1, history(IRI).size());
    }

    @Test
    void aChangeTakenBackLeavesTheSameContent() {
        // given
        submit(BOOK);
        submit("[] a arkres:Update ; arkres:object <" + IRI + "> ; arkres:set [ lib:title \"The Whale\"@en ] .\n");
        submit("[] a arkres:Update ; arkres:object <" + IRI + "> ; arkres:set [ lib:title \"Moby-Dick\"@en ] .\n");

        // when
        SubmitResult again = submit(BOOK);

        // then
        assertEquals(Kind.UNCHANGED, again.changes().getFirst().kind());
        assertEquals(3, history(IRI).size());
    }

    @Test
    void aTypeWithoutACodeAndWithAUniqueKeyIsRepeatedUnderItsIriOnly() {
        // given
        submit(section("up") + section("down"));
        String transfer = create("<" + IRI + ">", " a lib:Transfer ; lib:kind lib:Exchange ; lib:from <" + BASE
                + "up> ; lib:to <" + BASE + "down> .\n");
        assertEquals(List.of(new SubmittedChange(Kind.CREATED, IRI, null)), submit(transfer).changes());

        // when
        SubmitResult again = submit(transfer);
        SubmitRejectedException duplicate = rejected(transfer.replace(IRI, OTHER_IRI));

        // then
        assertEquals(List.of(new SubmittedChange(Kind.UNCHANGED, IRI, null)), again.changes());
        assertTrue(duplicate.getMessage().contains("already holds the same"), duplicate.getMessage());
        assertTrue(stored(OTHER_IRI).isEmpty());
    }

    // --- other content ----------------------------------------------------------------------

    @ParameterizedTest
    @ValueSource(strings = {
            // another text
            " a lib:Book ; lib:title \"The Whale\"@en ; lib:summary \"A captain hunts a whale.\"@en ;"
                    + " lib:chapter [ lib:position 1 ; lib:heading \"Loomings\"@en ] ,"
                    + " [ lib:position 2 ; lib:heading \"The Carpet-Bag\"@en ] .\n",
            // the same text under another language tag
            " a lib:Book ; lib:title \"Moby-Dick\"@de ; lib:summary \"A captain hunts a whale.\"@en ;"
                    + " lib:chapter [ lib:position 1 ; lib:heading \"Loomings\"@en ] ,"
                    + " [ lib:position 2 ; lib:heading \"The Carpet-Bag\"@en ] .\n",
            // one language more
            " a lib:Book ; lib:title \"Moby-Dick\"@en , \"Moby-Dick\"@de ;"
                    + " lib:summary \"A captain hunts a whale.\"@en ;"
                    + " lib:chapter [ lib:position 1 ; lib:heading \"Loomings\"@en ] ,"
                    + " [ lib:position 2 ; lib:heading \"The Carpet-Bag\"@en ] .\n",
            // the children in another order
            " a lib:Book ; lib:title \"Moby-Dick\"@en ; lib:summary \"A captain hunts a whale.\"@en ;"
                    + " lib:chapter [ lib:position 2 ; lib:heading \"Loomings\"@en ] ,"
                    + " [ lib:position 1 ; lib:heading \"The Carpet-Bag\"@en ] .\n",
            // one child less: less content is no smaller claim about the same resource
            " a lib:Book ; lib:title \"Moby-Dick\"@en ; lib:summary \"A captain hunts a whale.\"@en ;"
                    + " lib:chapter [ lib:position 1 ; lib:heading \"Loomings\"@en ] .\n",
            // another resource type
            " a top:Topic ; top:word \"Moby-Dick\"@en ; top:meaning \"A white whale.\"@en .\n",
            " a lib:Magazine ; lib:title \"Moby-Dick\"@en ; lib:summary \"A captain hunts a whale.\"@en ;"
                    + " lib:chapter [ lib:position 1 ; lib:heading \"Loomings\"@en ] ,"
                    + " [ lib:position 2 ; lib:heading \"The Carpet-Bag\"@en ] .\n"})
    void anyOtherContentIsRejectedAndLeavesTheResourceAsItIs(final String fields) {
        // given
        submit(BOOK);
        Set<Triple> before = stored(IRI);

        // when
        SubmitRejectedException rejected = rejected(create("<" + IRI + ">", fields));

        // then
        assertTrue(rejected.getMessage().contains("BOOK-1 " + IRI + " exists already"), rejected.getMessage());
        assertFalse(rejected.getMessage().contains("concurrent"), rejected.getMessage());
        assertEquals(before, stored(IRI));
        assertEquals(1, history(IRI).size());
    }

    @Test
    void aRejectionNamesTheFieldsThatDiffer() {
        // given
        submit(BOOK);

        // when
        SubmitRejectedException rejected = rejected(BOOK.replace("Moby-Dick", "The Whale").replace("Loomings", "Looming"));

        // then
        assertTrue(rejected.getMessage().contains("they differ in " + LibraryVocabulary.CHAPTER + ", "
                + LibraryVocabulary.TITLE + "."), rejected.getMessage());
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "[] a arkres:Update ; arkres:object <BOOK-1> ; arkres:set [ lib:status lib:Released ] .\n",
            "[] a arkres:Update ; arkres:object <BOOK-1> ; arkres:set [ lib:title \"Moby-Dick\"@de ] .\n",
            "[] a arkres:Update ; arkres:object <BOOK-1> ; arkres:set [ lib:genre lib:Fiction ] .\n",
            "[] a arkres:UpdateIn ; arkres:object <BOOK-1> ; arkres:field lib:chapter ; arkres:position 2 ;"
                    + " arkres:set [ lib:heading \"The Spouter-Inn\"@en ] .\n",
            "[] a arkres:RemoveFrom ; arkres:object <BOOK-1> ; arkres:field lib:chapter ; arkres:position 2 .\n"})
    void aResourceChangedSinceItsCreateNoLongerMatchesIt(final String change) {
        // given
        submit(BOOK);
        submit(change);
        Set<Triple> before = stored(IRI);

        // when
        SubmitRejectedException rejected = rejected(BOOK);

        // then
        assertTrue(rejected.getMessage().contains("exists already"), rejected.getMessage());
        assertEquals(before, stored(IRI));
        assertEquals(2, history(IRI).size());
    }

    // --- deleted ----------------------------------------------------------------------------

    @Test
    void theIriOfADeletedResourceIsFreeAgainAndTheNewResourceGetsANewCode() {
        // given
        submit(BOOK);
        submit("[] a arkres:Delete ; arkres:object <BOOK-1> .\n");

        // when
        SubmitResult anew = submit(BOOK);

        // then
        assertEquals(List.of(new SubmittedChange(Kind.CREATED, IRI, "BOOK-2")), anew.changes());
        assertEquals(List.of(false, true, false), history(IRI).stream().map(VersionEntry::tombstone).toList());
        assertEquals(List.of(new SubmittedChange(Kind.UNCHANGED, IRI, "BOOK-2")), submit(BOOK).changes());

        // and the former code leads to the resource as well
        SubmittedChange byFormerCode = submit("[] a arkres:Update ; arkres:object <BOOK-1> ;"
                + " arkres:set [ lib:genre lib:Fiction ] .\n").changes().getFirst();
        assertEquals(new SubmittedChange(Kind.UPDATED, IRI, "BOOK-2"), byFormerCode);
    }

    @Test
    void aResourceCreatedAnewIsDeletedAndCreatedOnceMore() {
        // given
        submit(BOOK);
        submit("[] a arkres:Delete ; arkres:object <" + IRI + "> .\n");
        submit(BOOK);
        submit("[] a arkres:Delete ; arkres:object <" + IRI + "> .\n");

        // when
        SubmitResult anew = submit(BOOK);

        // then
        assertEquals(List.of(new SubmittedChange(Kind.CREATED, IRI, "BOOK-3")), anew.changes());
    }

    // --- documents of several activities ----------------------------------------------------

    @Test
    void aFulfilledCreateLetsTheRestOfTheDocumentApply() {
        // given
        submit(BOOK);

        // when
        SubmitResult result = submit(BOOK + create("_:book", "_:book" + BOOK_FIELDS)
                + TOPIC.replace(IRI, OTHER_IRI));

        // then
        assertEquals(Set.of("CREATED BOOK-2", "CREATED TOPIC-1", "UNCHANGED BOOK-1"), result.changes().stream()
                .map(change -> change.kind() + " " + change.code()).collect(Collectors.toSet()));
        assertEquals(new SubmittedChange(Kind.UNCHANGED, IRI, "BOOK-1"), result.changes().getLast());
        assertEquals(1, history(IRI).size());
    }

    @Test
    void aCreateWithOtherContentRejectsTheWholeDocument() {
        // given
        submit(BOOK);

        // when
        rejected(BOOK.replace("Moby-Dick", "The Whale") + TOPIC.replace(IRI, OTHER_IRI));

        // then
        assertTrue(stored(OTHER_IRI).isEmpty());
        assertEquals(List.of("Moby-Dick"), titles(IRI));
    }

    @Test
    void aRepeatedReferenceToAResourceWithoutAGivenIriIsADifference() {
        // given a book about a topic whose IRI the store assigns, anew on every run
        String document = BOOK.replace("lib:title", "lib:about _:topic ; lib:title")
                + create("_:topic", "_:topic a top:Topic ; top:word \"Whales\"@en ; top:meaning \"Mammals.\"@en .\n");
        submit(document);

        // when
        SubmitRejectedException rejected = rejected(document);

        // then
        assertTrue(rejected.getMessage().contains("they differ in " + LibraryVocabulary.NAMESPACE + "about."),
                rejected.getMessage());
        assertTrue(reader.findByIdentifier(DATASET, "TOPIC-2").isEmpty());
    }

    @Test
    void aFulfilledCreateStillGuardsWhatItPointsAt() {
        // given
        String topic = TOPIC.replace(IRI, OTHER_IRI);
        String book = BOOK.replace("lib:title", "lib:about <" + OTHER_IRI + "> ; lib:title");
        submit(topic + book);

        // when
        SubmitRejectedException rejected = rejected(book + "[] a arkres:Delete ; arkres:object <TOPIC-1> .\n");

        // then
        assertTrue(rejected.getMessage().contains("still points at it"), rejected.getMessage());
        assertFalse(stored(OTHER_IRI).isEmpty());
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "[] a arkres:Create ; arkres:object <%s> .\n",
            "[] a arkres:Update ; arkres:object <%s> ; arkres:set [ lib:genre lib:Fiction ] .\n",
            "[] a arkres:AddTo ; arkres:object <%s> ; arkres:field lib:chapter ;"
                    + " arkres:value [ lib:heading \"The Spouter-Inn\"@en ] .\n",
            "[] a arkres:RemoveFrom ; arkres:object <%s> ; arkres:field lib:chapter ; arkres:position 1 .\n",
            "[] a arkres:UpdateIn ; arkres:object <%s> ; arkres:field lib:chapter ; arkres:position 1 ;"
                    + " arkres:set [ lib:heading \"Looming\"@en ] .\n",
            "[] a arkres:Delete ; arkres:object <%s> .\n"})
    void aDocumentCreatingAResourceDoesNothingElseToItsIri(final String activity) {
        // when neither on the first run nor once the resource exists
        SubmitRejectedException first = rejected(BOOK + activity.formatted(IRI));
        assertTrue(stored(IRI).isEmpty());
        submit(BOOK);
        SubmitRejectedException second = rejected(BOOK + activity.formatted(IRI));

        // then
        assertTrue(first.getMessage().contains(IRI + " is "), first.getMessage());
        assertEquals(first.getMessage(), second.getMessage());
        assertEquals(1, history(IRI).size());
    }

    // --- which IRIs a create may name -------------------------------------------------------

    @ParameterizedTest
    @ValueSource(strings = {
            "https://example.com/id/x",
            "https://example.org/id",
            "https://example.org/idx/x",
            "https://example.org/graph/x",
            "http://example.org/id/x",
            "https://example.org/id/",
            "https://example.org/id/x#Chapter-1",
            "https://example.org/id/../graph/x",
            "https://example.org/id/%2E%2e/graph/x",
            "urn:isbn:9780142437247"})
    void anIriOutsideTheBaseIsRejected(final String iri) {
        // when
        SubmitRejectedException rejected = rejected(BOOK.replace(IRI, iri));

        // then
        assertTrue(rejected.getMessage().contains("a create may not name its new resource"), rejected.getMessage());
        assertTrue(rejected.getMessage().contains("starts with <" + BASE + ">"), rejected.getMessage());
        assertTrue(rejected.getMessage().contains("let the store assign the IRI"), rejected.getMessage());
        assertTrue(reader.findByIdentifier(DATASET, "BOOK-1").isEmpty());
    }

    @Test
    void afterAChangeOfTheBaseTheIriOfAStoredResourceIsRejectedToo() {
        // given
        submit(BOOK);
        Set<Triple> before = stored(IRI);
        String otherBase = "https://example.com/id/";

        // when the same create reaches a store service over another base
        SubmitRejectedException rejected = assertThrows(SubmitRejectedException.class,
                () -> submitOver(otherBase).submit(DATASET, SubmitRealStoreTest.PREFIXES + BOOK));

        // then
        assertTrue(rejected.getMessage().contains("a create may not name its new resource"), rejected.getMessage());
        assertTrue(rejected.getMessage().contains("starts with <" + otherBase + ">"), rejected.getMessage());
        assertEquals(before, stored(IRI));
        assertEquals(1, history(IRI).size());
    }

    @ParameterizedTest
    @ValueSource(strings = {"BOOK-1", "BOOK-7", "moby-dick"})
    void aRelativeIriIsNoNameForANewResource(final String handle) {
        // given a resource the first of these codes names
        submit(create("_:book", "_:book" + BOOK_FIELDS));

        // when
        SubmitRejectedException rejected = rejected(BOOK.replace(IRI, handle));

        // then
        assertTrue(rejected.getMessage().contains("by the relative IRI <" + handle + ">"), rejected.getMessage());
        assertTrue(rejected.getMessage().contains("let the store assign the IRI"), rejected.getMessage());
    }

    @Test
    void anIriIsTakenPerDataset() {
        // given
        submit(BOOK);

        // when
        SubmitResult other = submit.submit(new DatasetKey("other-project"), SubmitRealStoreTest.PREFIXES + TOPIC);

        // then
        assertEquals(List.of(new SubmittedChange(Kind.CREATED, IRI, "TOPIC-1")), other.changes());
    }

    // --- helpers ----------------------------------------------------------------------------

    /** A create of {@code node}; {@code fields} are its statements, led by the node only if it is blank. */
    private static String create(final String node, final String fields) {
        return "[] a arkres:Create ; arkres:object " + node + " .\n" + (node.startsWith("_:") ? "" : node) + fields;
    }

    private static String section(final String name) {
        return create("<" + BASE + name + ">", " a lib:Section ; lib:name \"" + name + "\"@en ;"
                + " lib:purpose \"Lends novels.\"@en .\n");
    }

    private SubmitService submitOver(final String base) {
        return new SubmitService(RESOURCES.schema(), RESOURCES.over(lifecycle, DisplayLocale.DEFAULT), TURTLE,
                new UuidResourceIdFactory(base), new ResourceIriBase(base), RESOURCES.prefixes(),
                KognioRdfResourceRepositoryFactory.handles(lifecycle, ExampleIris.STORE), Clock.systemDefaultZone());
    }

    private SubmitResult submit(final String body) {
        return submit.submit(DATASET, SubmitRealStoreTest.PREFIXES + body);
    }

    private SubmitRejectedException rejected(final String body) {
        return assertThrows(SubmitRejectedException.class, () -> submit(body));
    }

    private List<VersionEntry> history(final String iri) {
        return StoreReads.history(reader, DATASET, iri);
    }

    /** Every stored statement of the resource and its children. */
    private Set<Triple> stored(final String iri) {
        return reader.readSnapshot(DATASET).resources().stream()
                .filter(resource -> resource.iri().equals(iri) || resource.iri().startsWith(iri + "#"))
                .flatMap(resource -> resource.outgoing().stream()).collect(Collectors.toSet());
    }

    private List<String> objects(final String iri, final String property) {
        return StoreReads.outgoing(reader, DATASET, iri).stream()
                .filter(triple -> triple.predicate().equals(property))
                .map(triple -> ((RdfNode.Resource) triple.object()).iri()).toList();
    }

    private List<String> titles(final String iri) {
        return StoreReads.outgoing(reader, DATASET, iri).stream()
                .filter(triple -> triple.predicate().equals(LibraryVocabulary.TITLE))
                .map(triple -> ((RdfNode.Literal) triple.object()).lexicalForm())
                .toList();
    }
}
