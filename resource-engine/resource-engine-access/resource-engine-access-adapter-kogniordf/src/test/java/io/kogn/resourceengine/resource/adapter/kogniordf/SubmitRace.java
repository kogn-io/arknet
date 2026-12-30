// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package io.kogn.resourceengine.resource.adapter.kogniordf;

import static io.kogn.resourceengine.resource.adapter.kogniordf.OnRdf4j.RESOURCES;
import static io.kogn.resourceengine.resource.adapter.kogniordf.OnRdf4j.TURTLE;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;
import java.time.Clock;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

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
import io.kogn.resourceengine.resource.application.port.out.ResourceRepository;
import io.kogn.resourceengine.resource.domain.ResourceIriBase;

/**
 * Two writers of one dataset through {@code submit} on the real on-disk store, one of them pinned
 * after a chosen read inside its write transaction until the other has committed. The counterpart
 * of the core's {@code *RealStoreConcurrencyTest} interleavings: the same invariant, held by the
 * engine's commit race and second run instead of a typed repository's compare-and-set.
 */
final class SubmitRace implements AutoCloseable {

    private final DatasetLifecycle lifecycle;
    private final ResourceRepository repository;
    private final StoreReader reader;
    private final ExecutorService executor = Executors.newFixedThreadPool(2);

    SubmitRace(final Path storageRoot) {
        lifecycle = new DatasetLifecycleRdf4j(DatasetStoreConfig.persistentDefault(), storageRoot);
        repository = RESOURCES.over(lifecycle, DisplayLocale.DEFAULT);
        reader = new StoreReader(lifecycle, ExampleIris.STORE);
    }

    /**
     * Submits a document without any pause, as the given state and the concurrent writer do.
     *
     * @param document the document
     * @return the result
     */
    SubmitResult submit(final Document document) {
        return service(repository).submit(SubmitRealStoreTest.DATASET, document.turtle());
    }

    /**
     * Submits a document, as {@link #submit}, and returns the IRI of the one resource it created.
     *
     * @param document a document with one create
     * @return the IRI of the created resource
     */
    String created(final Document document) {
        return submit(document).changes().stream().filter(change -> change.code() != null)
                .findFirst().orElseThrow().iri();
    }

    /**
     * Runs the racer until it has done the pinned read, then the concurrent writer to its commit, then
     * lets the racer go on.
     *
     * @param pauseAfter the read the racer pauses after
     * @param pauseOn    the resource IRI or code prefix of that read
     * @param racer      the paused writer's document
     * @param concurrent the concurrent writer's document
     * @return the racer's outcome
     */
    Outcome race(final PausingBatch.Read pauseAfter, final String pauseOn, final Document racer,
            final Document concurrent) {
        CountDownLatch read = new CountDownLatch(1);
        CountDownLatch resume = new CountDownLatch(1);
        AtomicBoolean firstRead = new AtomicBoolean(true);
        AtomicInteger attempts = new AtomicInteger();
        ResourceRepository pausing = (datasetKey, authorship, writes) -> {
            attempts.incrementAndGet();
            repository.writeAll(datasetKey, authorship, batch -> writes.accept(
                    new PausingBatch(batch, pauseAfter, pauseOn, firstRead, read, resume)));
        };
        Future<SubmitResult> racing = executor.submit(
                () -> service(pausing).submit(SubmitRealStoreTest.DATASET, racer.turtle()));
        try {
            assertTrue(read.await(PausingBatch.WAIT_SECONDS, TimeUnit.SECONDS),
                    "the racer never did the read it pauses after");
            SubmitResult winner = executor.submit(() -> submit(concurrent))
                    .get(PausingBatch.WAIT_SECONDS, TimeUnit.SECONDS);
            resume.countDown();
            return new Outcome(winner, racing, attempts);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(e);
        } catch (ExecutionException | TimeoutException e) {
            throw new IllegalStateException("the concurrent writer failed", e);
        }
    }

    /**
     * The values a resource holds in one field: a literal as {@code lexicalForm@language}, a
     * reference as its IRI.
     *
     * @param resource the resource IRI
     * @param field    the property IRI
     * @return the values
     */
    Set<String> values(final String resource, final String field) {
        Set<String> values = new TreeSet<>();
        for (Triple triple : StoreReads.outgoing(reader, SubmitRealStoreTest.DATASET, resource)) {
            if (!triple.predicate().equals(field)) {
                continue;
            }
            if (triple.object() instanceof RdfNode.Literal literal) {
                values.add(literal.lexicalForm() + "@" + literal.languageTag());
            } else if (triple.object() instanceof RdfNode.Resource target) {
                values.add(target.iri());
            }
        }
        return values;
    }

    StoreReader reader() {
        return reader;
    }

    @Override
    public void close() {
        executor.shutdownNow();
        lifecycle.shutDownAll();
    }

    private SubmitService service(final ResourceRepository store) {
        return new SubmitService(RESOURCES.schema(), store,
                TURTLE, new UuidResourceIdFactory(ExampleIris.STORE.resourceBase()),
                new ResourceIriBase(ExampleIris.STORE.resourceBase()),
                RESOURCES.prefixes(), KognioRdfResourceRepositoryFactory.handles(lifecycle, ExampleIris.STORE),
                Clock.systemDefaultZone());
    }

    /**
     * What a race left behind.
     *
     * @param winner   the concurrent writer's result
     * @param racer    the paused writer, finished or failed
     * @param attempts how often the paused writer ran its document
     */
    record Outcome(SubmitResult winner, Future<SubmitResult> racer, AtomicInteger attempts) {

        /**
         * The racer's result, once it committed.
         *
         * @return the result
         * @throws Exception when the racer failed
         */
        SubmitResult racerResult() throws Exception {
            return racer.get(PausingBatch.WAIT_SECONDS, TimeUnit.SECONDS);
        }

        int runs() {
            return attempts.get();
        }
    }
}
