// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package de.hauschel.arknet.resource.adapter.kogniordf;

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

import de.hauschel.arknet.kernel.DisplayLocale;
import de.hauschel.arknet.kernel.ProjectId;
import de.hauschel.arknet.kernel.UuidResourceIdFactory;
import de.hauschel.arknet.persistence.StoreReader;
import de.hauschel.arknet.persistence.VersionEntry;
import de.hauschel.arknet.resource.application.ReadService;
import de.hauschel.arknet.resource.application.SubmitService;
import de.hauschel.arknet.resource.application.port.in.HistoryReading;
import de.hauschel.arknet.resource.application.port.in.RenderedValue;
import de.hauschel.arknet.resource.application.port.in.SubmitResult;
import de.hauschel.arknet.resource.application.port.in.SubmittedChange;
import de.hauschel.arknet.resource.application.port.in.Submitter;
import de.hauschel.arknet.resource.application.port.out.ResourceRepository;
import de.hauschel.arknet.resource.domain.SubmitRejectedException;

/**
 * The creator of a write against a real store: the actor a submitter names becomes the creator of
 * every history entry the document adds, its client software the comment; a code that names no
 * actor of the project rejects the document, and no actor at all writes without a creator.
 */
class SubmitCreatorRealStoreTest {

    private static final ProjectId OTHER_PROJECT = new ProjectId("other-project");
    private static final String CLIENT = "claude-code 2.1.0";
    private static final String CLIENT_COMMENT = "client: " + CLIENT;
    private static final String PROCESS = "https://w3id.org/arknet/actor#";
    private static final String TERM = "[] a arkres:Create ; arkres:object _:%1$s .\n"
            + "_:%1$s a skos:Concept ; skos:prefLabel \"%1$s\"@en ; skos:definition \"Defined.\"@en .\n";

    @TempDir
    Path storageRoot;

    private DatasetLifecycle lifecycle;
    private SubmitService submit;
    private ReadService reading;
    private StoreReader reader;

    @BeforeEach
    void setUp() {
        lifecycle = new DatasetLifecycleRdf4j(DatasetStoreConfig.persistentDefault(), storageRoot);
        submit = new SubmitService(KognioRdfResourceRepositoryFactory.schema(),
                KognioRdfResourceRepositoryFactory.over(lifecycle, DisplayLocale.DEFAULT),
                KognioRdfResourceRepositoryFactory.parser(), new UuidResourceIdFactory(),
                KognioRdfResourceRepositoryFactory.prefixes(), KognioRdfResourceRepositoryFactory.handles(lifecycle),
                Clock.systemDefaultZone());
        reading = KognioRdfResourceRepositoryFactory.reading(lifecycle, DisplayLocale.DEFAULT);
        reader = new StoreReader(lifecycle);
    }

    @AfterEach
    void tearDown() {
        lifecycle.shutDownAll();
    }

    @Test
    void withoutAnActorTheWriteIsAppliedWithoutCreatorAndTheClientIsStillRecorded() {
        // when
        SubmittedChange term = single(submit.submit(SubmitRealStoreTest.PROJECT, term("Resource"),
                new Submitter(Optional.empty(), Optional.of(CLIENT))));

        // then
        VersionEntry entry = single(history(SubmitRealStoreTest.PROJECT, term.iri()));
        assertNull(entry.creator());
        assertEquals(CLIENT_COMMENT, entry.comment());
    }

    @Test
    void aResolvableActorIsTheCreatorOfEveryEntryTheDocumentAdds() {
        // given
        SubmittedChange actor = actor(SubmitRealStoreTest.PROJECT, "arkact:HumanActor", "Fred");

        // when
        SubmitResult result = submit.submit(SubmitRealStoreTest.PROJECT, term("Resource") + term("Store"),
                new Submitter(Optional.of(actor.code()), Optional.of(CLIENT)));

        // then
        assertEquals(2, result.changes().size());
        result.changes().forEach(change -> {
            VersionEntry entry = single(history(SubmitRealStoreTest.PROJECT, change.iri()));
            assertEquals(actor.iri(), entry.creator());
            assertEquals(CLIENT_COMMENT, entry.comment());
        });
    }

    @Test
    void theTombstoneOfADeleteCarriesTheCreatorToo() {
        // given
        SubmittedChange actor = actor(SubmitRealStoreTest.PROJECT, "arkact:SystemActor", "Agent");
        SubmittedChange term = single(submit.submit(SubmitRealStoreTest.PROJECT, term("Resource")));

        // when
        submit.submit(SubmitRealStoreTest.PROJECT, "[] a arkres:Delete ; arkres:object <" + term.code() + "> .\n",
                new Submitter(Optional.of(actor.code()), Optional.empty()));

        // then
        List<VersionEntry> entries = history(SubmitRealStoreTest.PROJECT, term.iri());
        assertEquals(2, entries.size(), entries.toString());
        assertNull(entries.get(0).creator());
        assertTrue(entries.get(1).tombstone(), entries.toString());
        assertEquals(actor.iri(), entries.get(1).creator());
    }

    @Test
    void anUnknownCodeRejectsTheDocumentAndNamesWhereTheActorsAreListed() {
        // when
        SubmitRejectedException rejected = assertThrows(SubmitRejectedException.class,
                () -> submit.submit(SubmitRealStoreTest.PROJECT, term("Resource"),
                        new Submitter(Optional.of("ACTOR-9"), Optional.of(CLIENT))));

        // then
        assertTrue(rejected.getMessage().contains("the actor ACTOR-9"), rejected.getMessage());
        assertTrue(rejected.getMessage().contains("project " + SubmitRealStoreTest.PROJECT.value()),
                rejected.getMessage());
        assertTrue(rejected.getMessage().contains("resource_list with type <" + PROCESS + "Actor>"),
                rejected.getMessage());
        assertTrue(rejected.getMessage().contains("Nothing was written."), rejected.getMessage());
        assertEquals(0, terms(SubmitRealStoreTest.PROJECT));
    }

    @Test
    void theCodeOfAResourceThatIsNoActorRejectsTheDocument() {
        // given
        SubmittedChange role = single(submit.submit(SubmitRealStoreTest.PROJECT,
                "[] a arkres:Create ; arkres:object _:r .\n_:r a arkact:Role ; arknet:name \"Modeller\"@en .\n"));

        // when
        SubmitRejectedException rejected = assertThrows(SubmitRejectedException.class,
                () -> submit.submit(SubmitRealStoreTest.PROJECT, term("Resource"),
                        new Submitter(Optional.of(role.code()), Optional.empty())));

        // then
        assertTrue(rejected.getMessage().contains("<" + role.iri() + ">, typed <" + PROCESS + "Role>"),
                rejected.getMessage());
        assertTrue(rejected.getMessage().contains("no instance of <http://www.w3.org/ns/prov#Agent>"),
                rejected.getMessage());
        assertEquals(0, terms(SubmitRealStoreTest.PROJECT));
    }

    @Test
    void aCodeCountsOnlyInTheProjectThatAssignedIt() {
        // given
        SubmittedChange actor = actor(SubmitRealStoreTest.PROJECT, "arkact:LegalActor", "Fred");

        // when
        SubmitRejectedException rejected = assertThrows(SubmitRejectedException.class,
                () -> submit.submit(OTHER_PROJECT, term("Resource"),
                        new Submitter(Optional.of(actor.code()), Optional.empty())));

        // then
        assertTrue(rejected.getMessage().contains("project " + OTHER_PROJECT.value()), rejected.getMessage());
        assertEquals(0, terms(OTHER_PROJECT));
    }

    @Test
    void aDeletedActorStaysTheCreatorOfItsEntriesAndNamesNoCreatorAfterwards() {
        // given
        SubmittedChange actor = actor(SubmitRealStoreTest.PROJECT, "arkact:HumanActor", "Fred");
        SubmittedChange term = single(submit.submit(SubmitRealStoreTest.PROJECT, term("Resource"),
                new Submitter(Optional.of(actor.code()), Optional.empty())));
        HistoryReading before = reading.history(SubmitRealStoreTest.PROJECT, term.code(), "en");

        // when
        submit.submit(SubmitRealStoreTest.PROJECT, "[] a arkres:Delete ; arkres:object <" + actor.code() + "> .\n");

        // then
        assertEquals(Optional.of(new RenderedValue.Reference(actor.iri(), actor.code(), "Fred")),
                before.entries().get(0).creator());
        assertEquals(actor.iri(), single(history(SubmitRealStoreTest.PROJECT, term.iri())).creator());
        RenderedValue.Reference after = reading.history(SubmitRealStoreTest.PROJECT, term.code(), "en").entries()
                .get(0).creator().orElseThrow();
        assertEquals(actor.iri(), after.iri());
        assertThrows(SubmitRejectedException.class, () -> submit.submit(SubmitRealStoreTest.PROJECT,
                term("Store"), new Submitter(Optional.of(actor.code()), Optional.empty())));
    }

    /**
     * The guard in the write transaction: the actor is resolved before the transaction, so a delete
     * landing in between must still keep it out of the history. The store below deletes the actor
     * right before it opens the transaction of the document under test.
     */
    @Test
    void anActorDeletedBetweenLookupAndWriteRejectsTheDocument() {
        // given
        SubmittedChange actor = actor(SubmitRealStoreTest.PROJECT, "arkact:HumanActor", "Fred");
        ResourceRepository store = KognioRdfResourceRepositoryFactory.over(lifecycle, DisplayLocale.DEFAULT);
        ResourceRepository deletingFirst = (projectId, authorship, writes) -> {
            submit.submit(projectId, "[] a arkres:Delete ; arkres:object <" + actor.code() + "> .\n");
            store.writeAll(projectId, authorship, writes);
        };
        SubmitService racing = new SubmitService(KognioRdfResourceRepositoryFactory.schema(), deletingFirst,
                KognioRdfResourceRepositoryFactory.parser(), new UuidResourceIdFactory(),
                KognioRdfResourceRepositoryFactory.prefixes(), KognioRdfResourceRepositoryFactory.handles(lifecycle),
                Clock.systemDefaultZone());

        // when
        SubmitRejectedException rejected = assertThrows(SubmitRejectedException.class,
                () -> racing.submit(SubmitRealStoreTest.PROJECT, term("Resource"),
                        new Submitter(Optional.of(actor.code()), Optional.empty())));

        // then
        assertTrue(rejected.getMessage().contains("it names no living resource"), rejected.getMessage());
        assertEquals(0, terms(SubmitRealStoreTest.PROJECT));
    }

    private SubmittedChange actor(final ProjectId project, final String type, final String name) {
        return single(submit.submit(project, "[] a arkres:Create ; arkres:object _:a .\n_:a a " + type
                + " ; arknet:name \"" + name + "\"@en .\n"));
    }

    private int terms(final ProjectId project) {
        return reading.list(project, "skos:Concept", null, "en", false, 0).total();
    }

    private List<VersionEntry> history(final ProjectId project, final String iri) {
        return StoreReads.history(reader, project, iri);
    }

    private static String term(final String label) {
        return TERM.formatted(label);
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
