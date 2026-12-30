// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package io.kogn.resourceengine.persistence;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;
import java.time.Clock;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Consumer;
import java.util.stream.Collectors;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import io.kogn.rdf.dataset.DatasetTx;
import io.kogn.rdf.dataset.hosting.DatasetHandle;
import io.kogn.rdf.dataset.hosting.DatasetId;
import io.kogn.rdf.dataset.hosting.DatasetStoreConfig;
import io.kogn.rdf.rdf4j.dataset.hosting.DatasetLifecycleRdf4j;
import io.kogn.rdf.shacl.ShaclReport;
import io.kogn.rdf.shacl.ShaclValidation;
import io.kogn.rdf.shacl.ValidationOptions;
import io.kogn.rdf.terms.Graph;
import io.kogn.rdf.terms.IRI;
import io.kogn.rdf.terms.RDF;
import io.kogn.rdf.terms.SimpleRdf;
import io.kogn.rdf.terms.vocab.VocabDct;
import io.kogn.rdf.versioning.EntryDetails;
import io.kogn.rdf.versioning.PublishState;

import io.kogn.resourceengine.kernel.DatasetKey;
import io.kogn.resourceengine.kernel.DisplayLocale;

/**
 * The read methods of {@link StoreReader} ({@code readSnapshot}, {@code findByIdentifier},
 * {@code languageTagsByField} and {@code findDeletedByCode} by dataset, and {@code literalContaining},
 * {@code history}, {@code publishState} and {@code findDeletedByCode} inside a transaction of {@code read}) against a
 * real on-disk {@code NativeStore}, seed-free: the fixtures are written through
 * {@link VersionedWriteFunnel}. {@code draft} is not covered here; {@code findDeleted} is covered by
 * {@code StoreReaderFindDeletedRealStoreTest}.
 */
class StoreReaderRealStoreTest {

    private static final String DATASET_NAME = "test-project";
    private static final DatasetKey DATASET_KEY = new DatasetKey(DATASET_NAME);
    private static final DatasetId DATASET = new DatasetId(DATASET_NAME);
    private static final String NS = "https://example.org/";
    private static final String FIRST = NS + "req/1";
    private static final String FIRST_CODE = "FR-1";
    private static final String CHILD = FIRST + "#ac-x";
    private static final String SECOND = NS + "req/2";
    private static final String SECOND_CODE = "FR-2";
    private static final String GONE = NS + "req/3";
    private static final String GONE_CODE = "FR-3";
    private static final String UNKNOWN = NS + "req/unknown";

    private final RDF rdf = new SimpleRdf();
    private final IRI title = rdf.createIRI(NS + "title");
    private final IRI criterion = rdf.createIRI(NS + "criterion");
    private final IRI related = rdf.createIRI(NS + "related");
    private final IRI text = rdf.createIRI(NS + "text");

    @TempDir
    Path storageRoot;

    private DatasetLifecycleRdf4j lifecycle;
    private VersionedWriteFunnel funnel;
    private StoreReader reader;

    @BeforeEach
    void setUp() {
        lifecycle = new DatasetLifecycleRdf4j(DatasetStoreConfig.persistentDefault(), storageRoot);
        funnel = new VersionedWriteFunnel(lifecycle, acceptingGate(), ExampleIris.STORE,
                VersionedWriteFunnel.DEFAULT_WRITE_CONFLICT, Clock.systemUTC());
        reader = new StoreReader(lifecycle, ExampleIris.STORE);
    }

    @AfterEach
    void tearDown() {
        lifecycle.shutDownAll();
    }

    @Test
    void readSnapshotHoldsEveryStatementOfTheContentGraphAndNothingOfADeletedResource() {
        // given - two live resources (one with an owned child) and a deleted one
        writeFixtures();
        create(GONE, GONE_CODE, rdf.createGraph());
        delete(GONE, GONE_CODE);

        // when
        StoreSnapshot snapshot = reader.readSnapshot(DATASET_KEY);

        // then - 7 statements over the three subjects, none of them the deleted resource's
        assertEquals(7, snapshot.tripleCount());
        assertEquals(Set.of(FIRST, CHILD, SECOND),
                snapshot.resources().stream().map(StoreResource::iri).collect(Collectors.toSet()));
    }

    @Test
    void findByIdentifierResolvesTheBareCodeToTheSubjectIri() {
        // given
        writeFixtures();

        // when / then
        assertEquals(List.of(FIRST), reader.findByIdentifier(DATASET_KEY, FIRST_CODE));
        assertEquals(List.of(SECOND), reader.findByIdentifier(DATASET_KEY, SECOND_CODE));
    }

    @Test
    void findByIdentifierOfAnUnknownCodeIsEmpty() {
        // given
        writeFixtures();

        // when / then
        assertTrue(reader.findByIdentifier(DATASET_KEY, "FR-999").isEmpty());
    }

    @Test
    void findByIdentifierDoesNotResolveTheRetainedCodeOfADeletedResource() {
        // given - a resource that was created and then deleted
        writeFixtures();
        create(GONE, GONE_CODE, rdf.createGraph());
        delete(GONE, GONE_CODE);

        // when / then - the retained code is not a resource to resolve
        assertTrue(reader.findByIdentifier(DATASET_KEY, GONE_CODE).isEmpty());
    }

    @Test
    void literalContainingMatchesCaseInsensitivelyRegardlessOfLanguageTag() {
        // given
        writeFixtures();

        // when
        List<Triple> matches = literalContaining("WIDGET");

        // then - the english and the german literal, and the child's text
        assertEquals(3, matches.size(), matches::toString);
        assertEquals(Set.of(FIRST, CHILD), matches.stream().map(Triple::subject).collect(
                Collectors.toSet()));
    }

    @Test
    void literalContainingTreatsTheNeedleAsPlainTextAndFindsNothingForAnAbsentOne() {
        // given
        writeFixtures();

        // when / then - quote and wildcard characters are not interpreted
        assertTrue(literalContaining("\" } ?s").isEmpty());
        assertTrue(literalContaining(".*").isEmpty());
        assertTrue(literalContaining("no such text").isEmpty());
    }

    @Test
    void literalContainingRejectsABlankNeedle() {
        // given
        writeFixtures();

        // when / then
        assertThrows(IllegalArgumentException.class, () -> literalContaining("  "));
    }

    @Test
    void languageTagsByFieldListsTheTagsPerFieldAndPoolsOwnedChildrenUnderTheOwningEdge() {
        // given
        writeFixtures();

        // when
        Map<String, Set<String>> tags = reader.languageTagsByField(DATASET,
                ExampleIris.STORE.contentGraph(), FIRST_CODE);

        // then - title in two languages; the child's text pooled under "criterion"; untagged fields absent
        assertEquals(Map.of("title", Set.of("en", "de"), "criterion", Set.of("en")), tags);
    }

    @Test
    void languageTagsByFieldOfAnUnknownIdentifierOrAnUntaggedResourceIsEmpty() {
        // given
        writeFixtures();

        // when / then
        assertTrue(reader.languageTagsByField(DATASET, ExampleIris.STORE.contentGraph(), "FR-999").isEmpty());
        assertTrue(reader.languageTagsByField(DATASET, ExampleIris.STORE.contentGraph(), SECOND_CODE).isEmpty());
    }

    @Test
    void historyListsTheVersionsOldestFirstAndEndsInTheTombstoneOfADeletion() {
        // given - created, changed, deleted
        create(FIRST, FIRST_CODE, titled("v1"));
        update(FIRST, FIRST_CODE, titled("v2"));
        delete(FIRST, FIRST_CODE);

        // when
        List<VersionEntry> history = history(FIRST);

        // then
        assertEquals(List.of(false, false, true), history.stream().map(VersionEntry::tombstone).toList());
        assertTrue(history.get(0).sequence() < history.get(1).sequence());
        assertTrue(history.get(1).sequence() < history.get(2).sequence());
    }

    @Test
    void historyOfAnUnwrittenIriAndOfABlankNodeHandleIsEmpty() {
        // given
        writeFixtures();

        // when / then
        assertTrue(history(UNKNOWN).isEmpty());
        assertTrue(history("_:nobody").isEmpty());
    }

    @Test
    void publishStateIsPublishedUnchangedAfterAWriteAndDeletedAfterADeletion() {
        // given
        writeFixtures();
        create(GONE, GONE_CODE, rdf.createGraph());

        // when / then
        assertEquals(PublishState.PUBLISHED_UNCHANGED, publishState(GONE));
        delete(GONE, GONE_CODE);
        assertEquals(PublishState.DELETED, publishState(GONE));
    }

    @Test
    void publishStateOfANeverWrittenIriAndOfABlankNodeHandleIsNeverPublished() {
        // given
        writeFixtures();

        // when / then
        assertEquals(PublishState.NEVER_PUBLISHED, publishState(UNKNOWN));
        assertEquals(PublishState.NEVER_PUBLISHED, publishState("_:nobody"));
    }

    @Test
    void findDeletedByCodeResolvesTheCodeADeletionRetainedToTheDeletedResourcesIri() {
        // given
        writeFixtures();
        create(GONE, GONE_CODE, rdf.createGraph());
        delete(GONE, GONE_CODE);

        // when / then - by dataset and inside a read transaction alike
        assertEquals(Optional.of(GONE), reader.findDeletedByCode(DATASET_KEY, GONE_CODE));
        assertEquals(Optional.of(GONE), findDeletedByCode(GONE_CODE));
    }

    @Test
    void findDeletedByCodeResolvesACodeRetainedBeforeVersioningToTheIriItIsRecordedOn() {
        // given - a code retained without a tombstone, as for a resource deleted before versioning
        writeFixtures();
        String holder = NS + "revision/old";
        inWriteTransaction(tx -> VersionedWriteFunnel.retainCode(ExampleIris.STORE, tx, holder, GONE_CODE));

        // when / then
        assertEquals(Optional.of(holder), reader.findDeletedByCode(DATASET_KEY, GONE_CODE));
        assertEquals(Optional.of(holder), findDeletedByCode(GONE_CODE));
    }

    @Test
    void findDeletedByCodeOfALiveOrAnUnknownCodeIsEmpty() {
        // given
        writeFixtures();

        // when / then - a live resource's code, an unknown one, and quote characters taken as plain text
        assertTrue(reader.findDeletedByCode(DATASET_KEY, FIRST_CODE).isEmpty());
        assertTrue(reader.findDeletedByCode(DATASET_KEY, "FR-999").isEmpty());
        assertTrue(findDeletedByCode(FIRST_CODE).isEmpty());
        assertTrue(findDeletedByCode("\" } ?s").isEmpty());
    }

    private Optional<String> findDeletedByCode(String code) {
        return reader.read(DATASET_KEY, tx -> reader.findDeletedByCode(tx, code));
    }

    private void inWriteTransaction(Consumer<DatasetTx> work) {
        try (DatasetHandle handle = lifecycle.acquire(DATASET)) {
            handle.transactor().inTransaction(tx -> {
                work.accept(tx);
                return null;
            });
        }
    }

    private List<Triple> literalContaining(String needle) {
        return reader.read(DATASET_KEY, tx -> reader.literalContaining(tx, needle));
    }

    private List<VersionEntry> history(String iri) {
        return reader.read(DATASET_KEY, tx -> reader.history(tx, iri));
    }

    private PublishState publishState(String iri) {
        return reader.read(DATASET_KEY, tx -> reader.publishState(tx, iri));
    }

    private void writeFixtures() {
        Graph first = rdf.createGraph();
        IRI s = rdf.createIRI(FIRST);
        IRI child = rdf.createIRI(CHILD);
        first.add(s, title, rdf.createLiteral("Widget", "en"));
        first.add(s, title, rdf.createLiteral("Widget de", "de"));
        first.add(s, criterion, child);
        first.add(child, text, rdf.createLiteral("a widget works", "en"));
        first.add(s, related, rdf.createIRI(SECOND));
        create(FIRST, FIRST_CODE, first);
        create(SECOND, SECOND_CODE, rdf.createGraph());
    }

    private Graph titled(String value) {
        Graph graph = rdf.createGraph();
        graph.add(rdf.createIRI(FIRST), title, rdf.createLiteral(value));
        return graph;
    }

    /** Writes the slice with its {@code dcterms:identifier} statement added. */
    private void create(String subject, String code, Graph content) {
        Graph slice = withIdentifier(subject, code, content);
        funnel.writeAll(DATASET, EntryDetails.NONE, conflict -> null, batch -> batch.create(subject, code, null,
                new VersionedWriteFunnel.CreateSignals(Signals::unexpected, Signals::unexpected),
                (tx, current) -> slice));
    }

    private void update(String subject, String code, Graph content) {
        Graph slice = withIdentifier(subject, code, content);
        funnel.writeAll(DATASET, EntryDetails.NONE, conflict -> null,
                batch -> batch.update(subject, null, Signals::unexpected, (tx, current) -> slice));
    }

    private void delete(String subject, String code) {
        funnel.writeAll(DATASET, EntryDetails.NONE, conflict -> null,
                batch -> batch.delete(subject, code, Signals::unexpected, tx -> { }));
    }

    private Graph withIdentifier(String subject, String code, Graph content) {
        Graph slice = rdf.createGraph();
        content.stream().forEach(slice::add);
        slice.add(rdf.createIRI(subject), VocabDct.IDENTIFIER, rdf.createLiteral(code));
        return slice;
    }

    private ShaclWriteGate acceptingGate() {
        ShaclValidation validation = (data, shapes, options) -> new ShaclReport(true, List.of());
        return new ShaclWriteGate(validation, rdf.createGraph(), rdf.createGraph(), ValidationOptions.defaults(),
                DisplayLocale.DEFAULT);
    }

    private static final class Signals {
        static RuntimeException unexpected() {
            return new IllegalStateException("unexpected signal");
        }
    }
}
