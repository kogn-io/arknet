// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package io.kogn.resourceengine.resource.adapter.kogniordf;

import static io.kogn.resourceengine.resource.adapter.kogniordf.OnRdf4j.RESOURCES;
import static io.kogn.resourceengine.resource.adapter.kogniordf.OnRdf4j.TURTLE;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;
import java.time.Clock;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import io.kogn.rdf.dataset.hosting.DatasetLifecycle;
import io.kogn.rdf.dataset.hosting.DatasetStoreConfig;
import io.kogn.rdf.rdf4j.dataset.hosting.DatasetLifecycleRdf4j;

import io.kogn.resourceengine.kernel.DisplayLocale;
import io.kogn.resourceengine.kernel.UuidResourceIdFactory;
import io.kogn.resourceengine.persistence.RdfNode;
import io.kogn.resourceengine.persistence.StoreReader;
import io.kogn.resourceengine.resource.application.SubmitService;
import io.kogn.resourceengine.resource.application.port.in.SubmitResult;
import io.kogn.resourceengine.resource.application.port.out.ResourceRepository;
import io.kogn.resourceengine.resource.domain.ResourceIriBase;
import io.kogn.resourceengine.resource.domain.SubmitRejectedException;

/**
 * The engine reads other resources inside its transaction - every neighbour a written slice reaches
 * goes into the gate's asserted context. Here a concurrent writer deletes such a neighbour after the
 * engine read it and before it commits: the engine's commit must not land a reference to the
 * deleted resource. It loses the commit race, runs the document again against the new state, and
 * the shapes reject the reference.
 *
 * <p>The other direction pins the delete guard: a concurrent writer adds an edge to a resource after
 * the engine read the edges pointing at it and before the delete commits. The read happens inside
 * the write transaction, so the delete loses its commit, runs again, and the guard finds the new
 * edge.</p>
 *
 * <p>A third pins the condition of a status transition: the condition reads the edge target after
 * the document inside the write transaction, so a concurrent writer that changes the target between
 * that read and the commit costs the transition its commit, and the second run checks the condition
 * against the new state.</p>
 *
 * <p>A fourth pins the rules that compare a resource before and after a document: the state before
 * is the slice read inside the write transaction, so a concurrent writer that publishes a paper
 * between that read and the commit costs an edit of its frozen title the commit, and the second run
 * judges the edit by the published status.</p>
 */
class SubmitRealStoreConcurrencyTest {

    private static final long WAIT_SECONDS = 30;

    @TempDir
    Path storageRoot;

    private DatasetLifecycle lifecycle;
    private ResourceRepository repository;
    private StoreReader reader;
    private ExecutorService executor;

    @BeforeEach
    void setUp() {
        lifecycle = new DatasetLifecycleRdf4j(DatasetStoreConfig.persistentDefault(), storageRoot);
        repository = RESOURCES.over(lifecycle, DisplayLocale.DEFAULT);
        reader = new StoreReader(lifecycle, ExampleIris.STORE);
        executor = Executors.newFixedThreadPool(2);
    }

    @AfterEach
    void tearDown() {
        executor.shutdownNow();
        lifecycle.shutDownAll();
    }

    @Test
    void aNeighbourDeletedAfterTheEngineReadItIsNotReferencedByTheCommit() throws Exception {
        // given
        SubmitService plain = service(repository);
        String topic = SubmitRealStoreTest.iriOf(plain.submit(SubmitRealStoreTest.DATASET, SubmitRealStoreTest.PREFIXES
                + "[] a arkres:Create ; arkres:object _:t .\n_:t a top:Topic ; top:word \"A\"@en ;"
                + " top:meaning \"Defined.\"@en .\n"), "TOPIC-1");
        CountDownLatch topicRead = new CountDownLatch(1);
        CountDownLatch topicDeleted = new CountDownLatch(1);
        AtomicBoolean firstRead = new AtomicBoolean(true);
        AtomicInteger attempts = new AtomicInteger();
        ResourceRepository pausing = (datasetKey, authorship, writes) -> {
            attempts.incrementAndGet();
            repository.writeAll(datasetKey, authorship, batch -> writes.accept(
                    new PausingBatch(batch, PausingBatch.Read.SLICE, topic, firstRead, topicRead, topicDeleted)));
        };

        // when
        Future<SubmitResult> racer = executor.submit(() -> service(pausing).submit(SubmitRealStoreTest.DATASET,
                SubmitRealStoreTest.PREFIXES + "[] a arkres:Create ; arkres:object _:book .\n"
                        + "_:book a lib:Book ; lib:title \"Moby-Dick\"@en ;"
                        + " lib:summary \"A captain hunts a whale.\"@en ; lib:about <" + topic + "> ;"
                        + " lib:chapter [ lib:position 1 ; lib:heading \"Opens.\"@en ] .\n"));
        assertTrue(topicRead.await(WAIT_SECONDS, TimeUnit.SECONDS), "the engine never read the topic");
        Future<SubmitResult> deleter = executor.submit(() -> plain.submit(SubmitRealStoreTest.DATASET,
                SubmitRealStoreTest.PREFIXES + "[] a arkres:Delete ; arkres:object <" + topic + "> .\n"));
        deleter.get(WAIT_SECONDS, TimeUnit.SECONDS);
        topicDeleted.countDown();

        // then
        ExecutionException failure = assertThrows(ExecutionException.class,
                () -> racer.get(WAIT_SECONDS, TimeUnit.SECONDS));
        assertInstanceOf(SubmitRejectedException.class, failure.getCause());
        assertTrue(failure.getCause().getMessage().contains("https://example.org/library#about"),
                failure.getCause().getMessage());
        assertEquals(2, attempts.get(), "the lost commit runs the document once more");
        assertTrue(reader.findByIdentifier(SubmitRealStoreTest.DATASET, "BOOK-1").isEmpty());
        assertTrue(StoreReads.outgoing(reader, SubmitRealStoreTest.DATASET, topic).isEmpty());
    }

    @Test
    void anEdgeCommittedAfterTheDeleteReadTheEdgesKeepsTheResource() throws Exception {
        // given
        SubmitService plain = service(repository);
        String topic = SubmitRealStoreTest.iriOf(plain.submit(SubmitRealStoreTest.DATASET, SubmitRealStoreTest.PREFIXES
                + "[] a arkres:Create ; arkres:object _:t .\n_:t a top:Topic ; top:word \"A\"@en ;"
                + " top:meaning \"Defined.\"@en .\n"), "TOPIC-1");
        CountDownLatch edgesRead = new CountDownLatch(1);
        CountDownLatch edgeCommitted = new CountDownLatch(1);
        AtomicBoolean firstRead = new AtomicBoolean(true);
        AtomicInteger attempts = new AtomicInteger();
        ResourceRepository pausing = (datasetKey, authorship, writes) -> {
            attempts.incrementAndGet();
            repository.writeAll(datasetKey, authorship, batch -> writes.accept(
                    new PausingBatch(batch, PausingBatch.Read.EDGES, topic, firstRead, edgesRead, edgeCommitted)));
        };

        // when
        Future<SubmitResult> deleter = executor.submit(() -> service(pausing).submit(SubmitRealStoreTest.DATASET,
                SubmitRealStoreTest.PREFIXES + "[] a arkres:Delete ; arkres:object <" + topic + "> .\n"));
        assertTrue(edgesRead.await(WAIT_SECONDS, TimeUnit.SECONDS), "the engine never read the edges to the topic");
        Future<SubmitResult> writer = executor.submit(() -> plain.submit(SubmitRealStoreTest.DATASET,
                SubmitRealStoreTest.PREFIXES + "[] a arkres:Create ; arkres:object _:book .\n"
                        + "_:book a lib:Book ; lib:title \"Moby-Dick\"@en ;"
                        + " lib:summary \"A captain hunts a whale.\"@en ; lib:about <" + topic + "> ;"
                        + " lib:chapter [ lib:position 1 ; lib:heading \"Opens.\"@en ] .\n"));
        writer.get(WAIT_SECONDS, TimeUnit.SECONDS);
        edgeCommitted.countDown();

        // then
        ExecutionException failure = assertThrows(ExecutionException.class,
                () -> deleter.get(WAIT_SECONDS, TimeUnit.SECONDS));
        assertInstanceOf(SubmitRejectedException.class, failure.getCause());
        assertTrue(failure.getCause().getMessage().contains("https://example.org/library#about"),
                failure.getCause().getMessage());
        assertEquals(2, attempts.get(), "the lost commit runs the document once more");
        assertFalse(reader.findByIdentifier(SubmitRealStoreTest.DATASET, "TOPIC-1").isEmpty());
        assertFalse(reader.findByIdentifier(SubmitRealStoreTest.DATASET, "BOOK-1").isEmpty());
    }

    @Test
    void anEdgeTargetChangedAfterTheConditionReadItFailsTheTransitionOnItsSecondRun() throws Exception {
        // given a done ticket replaced by a done ticket, over the ticket fixture's rule data
        ResourceRepository tickets = StatusTransitionsRealStoreTest.repository(lifecycle);
        SubmitService plain = StatusTransitionsRealStoreTest.service(lifecycle, tickets);
        String replacement = doneTicket(plain, "New");
        String old = doneTicket(plain, "Old");
        plain.submit(StatusTransitionsRealStoreTest.DATASET, StatusTransitionsRealStoreTest.PREFIXES
                + "[] a arkres:Update ; arkres:object <" + old + "> ; arkres:set [ fx:replacedBy <" + replacement
                + "> ] .\n");
        CountDownLatch targetRead = new CountDownLatch(1);
        CountDownLatch targetReopened = new CountDownLatch(1);
        AtomicBoolean firstRead = new AtomicBoolean(true);
        AtomicInteger attempts = new AtomicInteger();
        ResourceRepository pausing = (datasetKey, authorship, writes) -> {
            attempts.incrementAndGet();
            tickets.writeAll(datasetKey, authorship, batch -> writes.accept(
                    new PausingBatch(batch, PausingBatch.Read.SLICE, replacement, firstRead, targetRead,
                            targetReopened)));
        };

        // when the old ticket closes while the replacement is reopened between the read and the commit
        Future<SubmitResult> closer = executor.submit(() -> StatusTransitionsRealStoreTest.service(lifecycle, pausing)
                .submit(StatusTransitionsRealStoreTest.DATASET, StatusTransitionsRealStoreTest.PREFIXES
                        + "[] a arkres:Update ; arkres:object <" + old + "> ; arkres:set [ fx:state fx:Closed ] .\n"));
        assertTrue(targetRead.await(WAIT_SECONDS, TimeUnit.SECONDS), "the engine never read the edge target");
        executor.submit(() -> plain.submit(StatusTransitionsRealStoreTest.DATASET,
                StatusTransitionsRealStoreTest.PREFIXES + "[] a arkres:Update ; arkres:object <" + replacement
                        + "> ; arkres:set [ fx:state fx:Open ] .\n")).get(WAIT_SECONDS, TimeUnit.SECONDS);
        targetReopened.countDown();

        // then
        ExecutionException failure = assertThrows(ExecutionException.class,
                () -> closer.get(WAIT_SECONDS, TimeUnit.SECONDS));
        assertInstanceOf(SubmitRejectedException.class, failure.getCause());
        assertTrue(failure.getCause().getMessage().contains("A ticket is closed only when a done ticket replaces it."),
                failure.getCause().getMessage());
        assertEquals(2, attempts.get(), "the lost commit runs the document once more");
        assertTrue(StoreReads.outgoing(reader, StatusTransitionsRealStoreTest.DATASET, old).stream()
                .anyMatch(triple -> triple.predicate().equals(StatusTransitionsRealStoreTest.FX + "state")
                        && triple.object().equals(new RdfNode.Resource(StatusTransitionsRealStoreTest.FX + "Done"))));
    }

    @Test
    void aStatusCommittedAfterTheSliceReadFreezesTheGroupOnTheSecondRun() throws Exception {
        // given a draft paper, over the paper fixture's rule data
        ResourceRepository papers = BeforeAfterRulesRealStoreTest.repository(lifecycle);
        SubmitService plain = BeforeAfterRulesRealStoreTest.service(lifecycle, papers);
        String paper = BeforeAfterRulesRealStoreTest.created(plain.submit(BeforeAfterRulesRealStoreTest.DATASET,
                BeforeAfterRulesRealStoreTest.PREFIXES + "[] a arkres:Create ; arkres:object _:p .\n"
                        + "_:p a fx:Paper ; fx:title \"Title\"@en ; fx:acronym \"PP\"@en .\n"));
        CountDownLatch sliceRead = new CountDownLatch(1);
        CountDownLatch published = new CountDownLatch(1);
        AtomicBoolean firstRead = new AtomicBoolean(true);
        AtomicInteger attempts = new AtomicInteger();
        ResourceRepository pausing = (datasetKey, authorship, writes) -> {
            attempts.incrementAndGet();
            papers.writeAll(datasetKey, authorship, batch -> writes.accept(
                    new PausingBatch(batch, PausingBatch.Read.SLICE, paper, firstRead, sliceRead, published)));
        };

        // when the title is edited while a concurrent writer publishes the paper
        Future<SubmitResult> editor = executor.submit(() -> BeforeAfterRulesRealStoreTest.service(lifecycle, pausing)
                .submit(BeforeAfterRulesRealStoreTest.DATASET, BeforeAfterRulesRealStoreTest.PREFIXES
                        + "[] a arkres:Update ; arkres:object <" + paper + "> ;"
                        + " arkres:set [ fx:title \"Rewritten\"@en ] .\n"));
        assertTrue(sliceRead.await(WAIT_SECONDS, TimeUnit.SECONDS), "the engine never read the paper");
        executor.submit(() -> plain.submit(BeforeAfterRulesRealStoreTest.DATASET,
                BeforeAfterRulesRealStoreTest.PREFIXES + "[] a arkres:Update ; arkres:object <" + paper
                        + "> ; arkres:set [ fx:state fx:Published ] .\n")).get(WAIT_SECONDS, TimeUnit.SECONDS);
        published.countDown();

        // then
        ExecutionException failure = assertThrows(ExecutionException.class,
                () -> editor.get(WAIT_SECONDS, TimeUnit.SECONDS));
        assertInstanceOf(SubmitRejectedException.class, failure.getCause());
        assertTrue(failure.getCause().getMessage().contains("https://w3id.org/arknet/resource#fieldGroup"),
                failure.getCause().getMessage());
        assertEquals(2, attempts.get(), "the lost commit runs the document once more");
        assertTrue(StoreReads.outgoing(reader, BeforeAfterRulesRealStoreTest.DATASET, paper).stream()
                .anyMatch(triple -> triple.predicate().equals(BeforeAfterRulesRealStoreTest.FX + "title")
                        && triple.object() instanceof RdfNode.Literal literal
                        && literal.lexicalForm().equals("Title")));
    }

    private static String doneTicket(final SubmitService service, final String title) {
        String ticket = StatusTransitionsRealStoreTest.created(service.submit(StatusTransitionsRealStoreTest.DATASET,
                StatusTransitionsRealStoreTest.PREFIXES + "[] a arkres:Create ; arkres:object _:t .\n"
                        + "_:t a fx:Ticket ; fx:title \"" + title + "\" .\n"));
        service.submit(StatusTransitionsRealStoreTest.DATASET, StatusTransitionsRealStoreTest.PREFIXES
                + "[] a arkres:Update ; arkres:object <" + ticket + "> ;"
                + " arkres:set [ fx:state fx:Done ; fx:note \"Fixed.\" ] .\n");
        return ticket;
    }

    private SubmitService service(final ResourceRepository store) {
        return new SubmitService(RESOURCES.schema(), store,
                TURTLE, new UuidResourceIdFactory(ExampleIris.STORE.resourceBase()),
                new ResourceIriBase(ExampleIris.STORE.resourceBase()),
                RESOURCES.prefixes(), KognioRdfResourceRepositoryFactory.handles(lifecycle, ExampleIris.STORE),
                Clock.systemDefaultZone());
    }
}
