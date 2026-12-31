// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package io.kogn.resourceengine.resource.adapter.kogniordf;

import static io.kogn.resourceengine.resource.adapter.kogniordf.OnRdf4j.RESOURCES;
import static io.kogn.resourceengine.resource.adapter.kogniordf.OnRdf4j.TURTLE;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;
import java.time.Clock;
import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import io.kogn.rdf.dataset.hosting.DatasetLifecycle;
import io.kogn.rdf.dataset.hosting.DatasetStoreConfig;
import io.kogn.rdf.rdf4j.dataset.hosting.DatasetLifecycleRdf4j;

import io.kogn.resourceengine.kernel.DatasetKey;
import io.kogn.resourceengine.kernel.DisplayLocale;
import io.kogn.resourceengine.kernel.UuidResourceIdFactory;
import io.kogn.resourceengine.permission.User;
import io.kogn.resourceengine.persistence.StoreReader;
import io.kogn.resourceengine.persistence.VersionEntry;
import io.kogn.resourceengine.persistence.testsupport.LibraryVocabulary;
import io.kogn.resourceengine.resource.application.SubmitService;
import io.kogn.resourceengine.resource.application.port.in.SubmitResult;
import io.kogn.resourceengine.resource.application.port.in.SubmittedChange;
import io.kogn.resourceengine.resource.application.port.in.Submitter;
import io.kogn.resourceengine.resource.application.port.out.ResourceRepository;
import io.kogn.resourceengine.resource.domain.ResourceIriBase;
import io.kogn.resourceengine.resource.domain.SubmitRejectedException;
import io.kogn.resourceengine.resource.rendering.application.ReadService;
import io.kogn.resourceengine.resource.rendering.application.port.in.HistoryReading;
import io.kogn.resourceengine.resource.rendering.application.port.in.RenderedValue;

/**
 * The creator of a write against a real store: the actor a submitter names becomes the creator of
 * every history entry the document adds, its client software the comment; a code that names no
 * actor of the dataset rejects the document, and no actor at all writes without a creator.
 */
class SubmitCreatorRealStoreTest {

    private static final DatasetKey OTHER_DATASET = new DatasetKey("other-project");
    private static final String CLIENT = "claude-code 2.1.0";
    private static final String CLIENT_COMMENT = "client: " + CLIENT;
    private static final String LIB = LibraryVocabulary.NAMESPACE;
    private static final String TOPIC = "[] a arkres:Create ; arkres:object _:%1$s .\n"
            + "_:%1$s a top:Topic ; top:word \"%1$s\"@en ; top:meaning \"Defined.\"@en .\n";

    @TempDir
    Path storageRoot;

    private DatasetLifecycle lifecycle;
    private SubmitService submit;
    private ReadService reading;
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
        reading = new ReadService(RESOURCES.stored(lifecycle), RESOURCES.types(), DisplayLocale.DEFAULT);
        reader = new StoreReader(lifecycle, ExampleIris.STORE);
    }

    @AfterEach
    void tearDown() {
        lifecycle.shutDownAll();
    }

    @Test
    void withoutAnActorTheWriteIsAppliedWithoutCreatorAndTheClientIsStillRecorded() {
        // when
        SubmittedChange topic = single(submit.submit(SubmitRealStoreTest.DATASET, topic("Resource"),
                new Submitter(Optional.empty(), Optional.of(CLIENT))));

        // then
        VersionEntry entry = single(history(SubmitRealStoreTest.DATASET, topic.iri()));
        assertNull(entry.creator());
        assertEquals(CLIENT_COMMENT, entry.comment());
    }

    @Test
    void aResolvableActorIsTheCreatorOfEveryEntryTheDocumentAdds() {
        // given
        SubmittedChange actor = actor(SubmitRealStoreTest.DATASET, "lib:Reader", "Fred");

        // when
        SubmitResult result = submit.submit(SubmitRealStoreTest.DATASET, topic("Resource") + topic("Store"),
                new Submitter(Optional.of(actor.code()), Optional.of(CLIENT)));

        // then
        assertEquals(2, result.changes().size());
        result.changes().forEach(change -> {
            VersionEntry entry = single(history(SubmitRealStoreTest.DATASET, change.iri()));
            assertEquals(actor.iri(), entry.creator());
            assertEquals(CLIENT_COMMENT, entry.comment());
        });
    }

    @Test
    void theTombstoneOfADeleteCarriesTheCreatorToo() {
        // given
        SubmittedChange actor = actor(SubmitRealStoreTest.DATASET, "lib:Institution", "Agent");
        SubmittedChange topic = single(submit.submit(SubmitRealStoreTest.DATASET, topic("Resource")));

        // when
        submit.submit(SubmitRealStoreTest.DATASET, "[] a arkres:Delete ; arkres:object <" + topic.code() + "> .\n",
                new Submitter(Optional.of(actor.code()), Optional.empty()));

        // then
        List<VersionEntry> entries = history(SubmitRealStoreTest.DATASET, topic.iri());
        assertEquals(2, entries.size(), entries.toString());
        assertNull(entries.get(0).creator());
        assertTrue(entries.get(1).tombstone(), entries.toString());
        assertEquals(actor.iri(), entries.get(1).creator());
    }

    @Test
    void anUnknownCodeRejectsTheDocumentAndNamesWhereTheActorsAreListed() {
        // when
        SubmitRejectedException rejected = assertThrows(SubmitRejectedException.class,
                () -> submit.submit(SubmitRealStoreTest.DATASET, topic("Resource"),
                        new Submitter(Optional.of("MEMBER-9"), Optional.of(CLIENT))));

        // then
        assertTrue(rejected.getMessage().contains("the actor MEMBER-9"), rejected.getMessage());
        assertTrue(rejected.getMessage().contains("dataset " + SubmitRealStoreTest.DATASET.value()),
                rejected.getMessage());
        assertTrue(rejected.getMessage().contains("resource_list with type <" + LIB + "Member>"),
                rejected.getMessage());
        assertTrue(rejected.getMessage().contains("Nothing was written."), rejected.getMessage());
        assertEquals(0, topics(SubmitRealStoreTest.DATASET));
    }

    @Test
    void theCodeOfAResourceThatIsNoActorRejectsTheDocument() {
        // given
        SubmittedChange desk = single(submit.submit(SubmitRealStoreTest.DATASET,
                "[] a arkres:Create ; arkres:object _:d .\n_:d a lib:Desk ; lib:name \"Information\"@en .\n"));

        // when
        SubmitRejectedException rejected = assertThrows(SubmitRejectedException.class,
                () -> submit.submit(SubmitRealStoreTest.DATASET, topic("Resource"),
                        new Submitter(Optional.of(desk.code()), Optional.empty())));

        // then
        assertTrue(rejected.getMessage().contains("<" + desk.iri() + ">, typed <" + LIB + "Desk>"),
                rejected.getMessage());
        assertTrue(rejected.getMessage().contains("no instance of <http://www.w3.org/ns/prov#Agent>"),
                rejected.getMessage());
        assertEquals(0, topics(SubmitRealStoreTest.DATASET));
    }

    @Test
    void aCodeCountsOnlyInTheDatasetThatAssignedIt() {
        // given
        SubmittedChange actor = actor(SubmitRealStoreTest.DATASET, "lib:Institution", "Fred");

        // when
        SubmitRejectedException rejected = assertThrows(SubmitRejectedException.class,
                () -> submit.submit(OTHER_DATASET, topic("Resource"),
                        new Submitter(Optional.of(actor.code()), Optional.empty())));

        // then
        assertTrue(rejected.getMessage().contains("dataset " + OTHER_DATASET.value()), rejected.getMessage());
        assertEquals(0, topics(OTHER_DATASET));
    }

    @Test
    void aDeletedActorStaysTheCreatorOfItsEntriesAndNamesNoCreatorAfterwards() {
        // given
        SubmittedChange actor = actor(SubmitRealStoreTest.DATASET, "lib:Reader", "Fred");
        SubmittedChange topic = single(submit.submit(SubmitRealStoreTest.DATASET, topic("Resource"),
                new Submitter(Optional.of(actor.code()), Optional.empty())));
        HistoryReading before = reading.history(SubmitRealStoreTest.DATASET, User.NOT_NAMED, topic.code(), "en");

        // when
        submit.submit(SubmitRealStoreTest.DATASET, "[] a arkres:Delete ; arkres:object <" + actor.code() + "> .\n");

        // then
        assertEquals(Optional.of(new RenderedValue.Reference(actor.iri(), actor.code(), "Fred")),
                before.entries().get(0).creator());
        assertEquals(actor.iri(), single(history(SubmitRealStoreTest.DATASET, topic.iri())).creator());
        RenderedValue.Reference after = reading.history(SubmitRealStoreTest.DATASET, User.NOT_NAMED,
                topic.code(), "en").entries()
                .get(0).creator().orElseThrow();
        assertEquals(actor.iri(), after.iri());
        assertThrows(SubmitRejectedException.class, () -> submit.submit(SubmitRealStoreTest.DATASET,
                topic("Store"), new Submitter(Optional.of(actor.code()), Optional.empty())));
    }

    /**
     * The guard in the write transaction: the actor is resolved before the transaction, so a delete
     * landing in between must still keep it out of the history. The store below deletes the actor
     * right before it opens the transaction of the document under test.
     */
    @Test
    void anActorDeletedBetweenLookupAndWriteRejectsTheDocument() {
        // given
        SubmittedChange actor = actor(SubmitRealStoreTest.DATASET, "lib:Reader", "Fred");
        ResourceRepository store = RESOURCES.over(lifecycle, DisplayLocale.DEFAULT);
        ResourceRepository deletingFirst = (datasetKey, authorship, writes) -> {
            submit.submit(datasetKey, "[] a arkres:Delete ; arkres:object <" + actor.code() + "> .\n");
            store.writeAll(datasetKey, authorship, writes);
        };
        SubmitService racing = new SubmitService(RESOURCES.schema(), deletingFirst,
                TURTLE, new UuidResourceIdFactory(ExampleIris.STORE.resourceBase()),
                new ResourceIriBase(ExampleIris.STORE.resourceBase()),
                RESOURCES.prefixes(), KognioRdfResourceRepositoryFactory.handles(lifecycle, ExampleIris.STORE),
                Clock.systemDefaultZone());

        // when
        SubmitRejectedException rejected = assertThrows(SubmitRejectedException.class,
                () -> racing.submit(SubmitRealStoreTest.DATASET, topic("Resource"),
                        new Submitter(Optional.of(actor.code()), Optional.empty())));

        // then
        assertTrue(rejected.getMessage().contains("it names no living resource"), rejected.getMessage());
        assertEquals(0, topics(SubmitRealStoreTest.DATASET));
    }

    private SubmittedChange actor(final DatasetKey dataset, final String type, final String name) {
        return single(submit.submit(dataset, "[] a arkres:Create ; arkres:object _:a .\n_:a a " + type
                + " ; lib:name \"" + name + "\"@en .\n"));
    }

    private int topics(final DatasetKey dataset) {
        return reading.list(dataset, User.NOT_NAMED, "top:Topic", null, "en", false, 0).total();
    }

    private List<VersionEntry> history(final DatasetKey dataset, final String iri) {
        return StoreReads.history(reader, dataset, iri);
    }

    private static String topic(final String label) {
        return TOPIC.formatted(label);
    }

    private static SubmittedChange single(final SubmitResult result) {
        assertEquals(1, result.changes().size(), result.changes().toString());
        return result.changes().get(0);
    }

    private static <T> T single(final List<T> values) {
        assertEquals(1, values.size(), values.toString());
        return values.get(0);
    }
}
