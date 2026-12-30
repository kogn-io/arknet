// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package io.kogn.resourceengine.dataset.application;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import io.kogn.resourceengine.dataset.application.port.in.DeleteDataset.Deletion;
import io.kogn.resourceengine.dataset.domain.Anchor;
import io.kogn.resourceengine.dataset.domain.AnchorType;
import io.kogn.resourceengine.dataset.domain.Dataset;
import io.kogn.resourceengine.dataset.domain.DatasetRetainedException;
import io.kogn.resourceengine.dataset.domain.OwnDatasetDeletionException;
import io.kogn.resourceengine.dataset.domain.UnconfirmedDatasetDeletionException;
import io.kogn.resourceengine.dataset.domain.UnknownAnchorException;
import io.kogn.resourceengine.dataset.domain.UnknownDatasetException;
import io.kogn.resourceengine.dataset.domain.UnknownDatasetReferenceException;
import io.kogn.resourceengine.kernel.DatasetKey;

/**
 * Policy tests for {@link DatasetService#delete}: how the dataset to delete is named, the two
 * guardrails (own dataset, unconfirmed loss of model resources) and the order in which registry
 * entry and dataset go away.
 */
class DatasetServiceDeleteTest {

    private static final Anchor ELSEWHERE = pathAnchor("/home/fred/DEV/somewhere-else");

    private InMemoryDatasetRegistry registry;
    private InMemoryDatasetContents datasetContents;
    private DatasetService service;

    @BeforeEach
    void setUp() {
        registry = new InMemoryDatasetRegistry();
        datasetContents = new InMemoryDatasetContents();
        service = new DatasetService(registry, new InMemoryDatasetSelfDescription(), new InMemoryDatasetInventory(),
                datasetContents);
    }

    @Test
    void deletingAnEmptyDatasetByLabelRemovesItsRegistryEntryAndItsDataset() {
        Dataset dataset = service.register("arknet-plugin", pathAnchor("/home/fred/DEV/arknet-plugin"), null, null,
                null, null);

        Deletion deletion = service.delete("arknet-plugin", List.of(ELSEWHERE), false);

        assertEquals(dataset, deletion.registration());
        assertEquals(Map.of(), deletion.removedResources());
        assertEquals(Optional.empty(), service.findById(dataset.id()));
        assertTrue(datasetContents.wasDeleted(dataset.id()));
    }

    @Test
    void aDatasetCanBeNamedByItsIdAsWellAsByItsLabel() {
        Dataset dataset = service.register("arknet-plugin", pathAnchor("/home/fred/DEV/arknet-plugin"), null, null,
                null, null);

        service.delete(dataset.id().value(), List.of(ELSEWHERE), false);

        assertEquals(List.of(), service.list());
    }

    @Test
    void afterDeletionTheDatasetsAnchorNoLongerResolves() {
        Anchor anchor = pathAnchor("/home/fred/DEV/arknet-plugin");
        service.register("arknet-plugin", anchor, null, null, null, null);

        service.delete("arknet-plugin", List.of(ELSEWHERE), false);

        assertThrows(UnknownAnchorException.class, () -> service.resolve(anchor));
    }

    @Test
    void otherDatasetsAreLeftUntouched() {
        Dataset kept = service.register("arknet", pathAnchor("/home/fred/DEV/arknet"), null, null, null, null);
        service.register("arknet-plugin", pathAnchor("/home/fred/DEV/arknet-plugin"), null, null, null, null);

        service.delete("arknet-plugin", List.of(ELSEWHERE), false);

        assertEquals(List.of(kept), service.list());
        assertFalse(datasetContents.wasDeleted(kept.id()));
    }

    /**
     * A call without any anchor of its own has no dataset it works in, so there is nothing for the
     * own-dataset guard to protect - it is never a reason to pick the dataset to delete either.
     */
    @Test
    void aCallWithoutAnAnchorOfItsOwnCanDelete() {
        Dataset dataset = service.register("arknet-plugin", pathAnchor("/home/fred/DEV/arknet-plugin"), null, null,
                null, null);

        service.delete("arknet-plugin", List.of(), false);

        assertEquals(Optional.empty(), service.findById(dataset.id()));
    }

    @Test
    void anUnknownReferenceIsRejectedAndNamesDatasetList() {
        UnknownDatasetReferenceException ex = assertThrows(UnknownDatasetReferenceException.class,
                () -> service.delete("no-such-project", List.of(ELSEWHERE), false));

        assertTrue(ex.getMessage().contains("dataset_list"), ex.getMessage());
    }

    @Test
    void aBlankReferenceIsRejected() {
        assertThrows(IllegalArgumentException.class, () -> service.delete("  ", List.of(ELSEWHERE), false));
    }

    /**
     * Ids are opaque and labels free-form, so one dataset's label can spell another dataset's id.
     * Picking either would delete a dataset the caller may not have meant.
     */
    @Test
    void aReferenceThatIsOneDatasetsIdAndAnotherDatasetsLabelIsRejectedAsAmbiguous() {
        Dataset first = service.register("first", pathAnchor("/home/fred/DEV/first"), null, null, null, null);
        Dataset second = service.register(first.id().value(), pathAnchor("/home/fred/DEV/second"), null, null, null,
                null);

        IllegalArgumentException ex = assertThrows(IllegalArgumentException.class,
                () -> service.delete(first.id().value(), List.of(ELSEWHERE), false));

        assertTrue(ex.getMessage().contains("ambiguous"), ex.getMessage());
        assertEquals(List.of(first, second), service.list());
    }

    @Test
    void theCallersOwnDatasetIsNeverDeleted() {
        Anchor own = pathAnchor("/home/fred/DEV/arknet-plugin");
        Dataset dataset = service.register("arknet-plugin", own, null, null, null, null);

        OwnDatasetDeletionException ex = assertThrows(OwnDatasetDeletionException.class,
                () -> service.delete("arknet-plugin", List.of(own), true));

        assertEquals(dataset, ex.dataset());
        assertEquals(Optional.of(dataset), service.findById(dataset.id()));
        assertFalse(datasetContents.wasDeleted(dataset.id()));
    }

    /** Any anchor of the caller's dataset counts, not only the first one it was registered with. */
    @Test
    void theOwnDatasetGuardHoldsForEveryAnchorOfTheDataset() {
        Dataset dataset = service.register("arknet", pathAnchor("/home/fred/DEV/arknet"), null, null, null, null);
        Anchor worktree = pathAnchor("/home/fred/DEV/arknet-576");
        service.attach(dataset.id(), worktree);

        assertThrows(OwnDatasetDeletionException.class, () -> service.delete("arknet", List.of(worktree), true));
    }

    @Test
    void aDatasetHoldingModelResourcesIsNotDeletedWithoutConfirmationAndTheRefusalCountsThem() {
        Dataset dataset = service.register("arknet", pathAnchor("/home/fred/DEV/arknet"), null, null, null, null);
        datasetContents.holding(dataset.id(), "arkreq:FunctionalRequirement", 3)
                .holding(dataset.id(), "skos:Concept", 2);

        UnconfirmedDatasetDeletionException ex = assertThrows(UnconfirmedDatasetDeletionException.class,
                () -> service.delete("arknet", List.of(ELSEWHERE), false));

        assertEquals(Map.of("arkreq:FunctionalRequirement", 3L, "skos:Concept", 2L), ex.resourceCounts());
        assertTrue(ex.getMessage().contains("3 arkreq:FunctionalRequirement"), ex.getMessage());
        assertTrue(ex.getMessage().contains("2 skos:Concept"), ex.getMessage());
        assertTrue(ex.getMessage().contains("confirm=true"), ex.getMessage());
        assertEquals(Optional.of(dataset), service.findById(dataset.id()));
        assertFalse(datasetContents.wasDeleted(dataset.id()));
    }

    @Test
    void aConfirmedDeletionRemovesADatasetHoldingModelResourcesAndReportsWhatWentWithIt() {
        Dataset dataset = service.register("arknet", pathAnchor("/home/fred/DEV/arknet"), null, null, null, null);
        datasetContents.holding(dataset.id(), "arkreq:FunctionalRequirement", 3);

        Deletion deletion = service.delete("arknet", List.of(ELSEWHERE), true);

        assertEquals(Map.of("arkreq:FunctionalRequirement", 3L), deletion.removedResources());
        assertEquals(Optional.empty(), service.findById(dataset.id()));
        assertTrue(datasetContents.wasDeleted(dataset.id()));
    }

    /**
     * Registry first, dataset second: a dataset that a concurrent call still holds open survives,
     * but is no longer registered - the caller learns both, and how to finish the job.
     */
    @Test
    void aDatasetStillInUseIsKeptAfterTheRegistryEntryIsGoneAndTheCallerIsToldHowToFinish() {
        Dataset dataset = service.register("arknet", pathAnchor("/home/fred/DEV/arknet"), null, null, null, null);
        datasetContents.inUse(dataset.id());

        DatasetRetainedException ex = assertThrows(DatasetRetainedException.class,
                () -> service.delete("arknet", List.of(ELSEWHERE), false));

        assertEquals(Optional.empty(), service.findById(dataset.id()));
        assertFalse(datasetContents.wasDeleted(dataset.id()));
        assertFalse(ex.getMessage().contains("dataset_adopt"), ex.getMessage());
        assertTrue(ex.getMessage().contains("call dataset_delete with the dataset id '"
                + dataset.id().value() + "' again"), ex.getMessage());
        assertTrue(ex.getMessage().contains("confirm=true"), ex.getMessage());
    }

    /**
     * A call can carry two anchors - the header and an explicit override - and either one may be
     * the dataset the session works in; neither may be deleted from it.
     */
    @Test
    void theOwnDatasetGuardHoldsWhenOnlyOneOfSeveralCallerAnchorsBelongsToTheTarget() {
        Anchor header = pathAnchor("/home/fred/DEV/arknet-plugin");
        service.register("arknet-plugin", header, null, null, null, null);
        Anchor override = pathAnchor("/home/fred/DEV/arknet");
        service.register("arknet", override, null, null, null, null);

        assertThrows(OwnDatasetDeletionException.class,
                () -> service.delete("arknet-plugin", List.of(header, override), true));
    }

    /**
     * A concurrent deletion of the same dataset that wins between this call's lookup and its own
     * removal leaves nothing to delete; the caller gets the same not-found answer the port
     * declares for an unknown reference, not an id-based exception it never named.
     */
    @Test
    void aDatasetDeletedConcurrentlyIsReportedAsUnknown() {
        Dataset dataset = service.register("arknet-plugin", pathAnchor("/home/fred/DEV/arknet-plugin"), null, null,
                null, null);
        datasetContents.beforeCounting(() -> registry.delete(dataset.id()));

        assertThrows(UnknownDatasetReferenceException.class,
                () -> service.delete("arknet-plugin", List.of(ELSEWHERE), false));
    }

    /**
     * Any failure of the dataset removal after the registry entry is gone leaves the same state as
     * an open lease - an orphaned dataset - and gets the same remedy.
     */
    @Test
    void anyDatasetRemovalFailureAfterTheRegistryEntryIsGoneIsReportedAsRetained() {
        Dataset dataset = service.register("arknet", pathAnchor("/home/fred/DEV/arknet"), null, null, null, null);
        datasetContents.failing(dataset.id(), new IllegalStateException("storage locked"));

        DatasetRetainedException ex = assertThrows(DatasetRetainedException.class,
                () -> service.delete("arknet", List.of(ELSEWHERE), false));

        assertEquals(Optional.empty(), service.findById(dataset.id()));
        assertTrue(ex.getMessage().contains("dataset_delete"), ex.getMessage());
        assertEquals("storage locked", ex.getSuppressed()[0].getMessage());
    }

    /** The retained dataset is exactly what the next call can remove: the advice has to work. */
    @Test
    void aDatasetRetainedAfterTheRegistryEntryWentCanBeRemovedByItsIdAlone() {
        Dataset dataset = service.register("arknet", pathAnchor("/home/fred/DEV/arknet"), null, null, null, null);
        datasetContents.inUse(dataset.id());
        assertThrows(DatasetRetainedException.class,
                () -> service.delete("arknet", List.of(ELSEWHERE), false));
        InMemoryDatasetContents retry = new InMemoryDatasetContents();
        DatasetService afterwards = new DatasetService(registry, new InMemoryDatasetSelfDescription(),
                new InMemoryDatasetInventory().with(dataset.id()), retry);

        Deletion deletion = afterwards.delete(dataset.id().value(), List.of(ELSEWHERE), false);

        assertFalse(deletion.registered());
        assertEquals(dataset.id(), deletion.datasetKey());
        assertTrue(retry.wasDeleted(dataset.id()));
    }

    @Test
    void anUnregisteredDatasetIsDeletedByItsIdAndTheAnswerSaysNoRegistryEntryExisted() {
        DatasetKey orphan = new DatasetKey("orphan-dataset");
        DatasetService withOrphan = serviceWithOrphan(orphan);

        Deletion deletion = withOrphan.delete("orphan-dataset", List.of(ELSEWHERE), false);

        assertFalse(deletion.registered());
        assertEquals(null, deletion.registration());
        assertEquals(orphan, deletion.datasetKey());
        assertTrue(datasetContents.wasDeleted(orphan));
    }

    @Test
    void anUnregisteredDatasetHoldingModelResourcesNeedsConfirmationToo() {
        DatasetKey orphan = new DatasetKey("orphan-dataset");
        DatasetService withOrphan = serviceWithOrphan(orphan);
        datasetContents.holding(orphan, "arkreq:FunctionalRequirement", 2);

        UnconfirmedDatasetDeletionException ex = assertThrows(UnconfirmedDatasetDeletionException.class,
                () -> withOrphan.delete("orphan-dataset", List.of(ELSEWHERE), false));

        assertTrue(ex.getMessage().contains("unregistered dataset 'orphan-dataset'"), ex.getMessage());
        assertTrue(ex.getMessage().contains("2 arkreq:FunctionalRequirement"), ex.getMessage());
        assertFalse(datasetContents.wasDeleted(orphan));

        Deletion deletion = withOrphan.delete("orphan-dataset", List.of(ELSEWHERE), true);

        assertEquals(Map.of("arkreq:FunctionalRequirement", 2L), deletion.removedResources());
        assertTrue(datasetContents.wasDeleted(orphan));
    }

    /** A registered dataset wins over an unregistered dataset of the same name; the guards stay. */
    @Test
    void aRegisteredDatasetIsResolvedBeforeAnUnregisteredDatasetAndKeepsItsOwnDatasetGuard() {
        Anchor own = pathAnchor("/home/fred/DEV/arknet");
        Dataset dataset = service.register("arknet", own, null, null, null, null);
        DatasetService withSameIdAsDataset = new DatasetService(registry, new InMemoryDatasetSelfDescription(),
                new InMemoryDatasetInventory().with(dataset.id()), datasetContents);

        assertThrows(OwnDatasetDeletionException.class,
                () -> withSameIdAsDataset.delete(dataset.id().value(), List.of(own), true));
        assertEquals(Optional.of(dataset), service.findById(dataset.id()));
    }

    @Test
    void anUnknownValueIsStillRejectedWhenOtherDatasetsAreAdoptable() {
        DatasetService withOrphan = serviceWithOrphan(new DatasetKey("orphan-dataset"));

        UnknownDatasetReferenceException ex = assertThrows(UnknownDatasetReferenceException.class,
                () -> withOrphan.delete("something-else", List.of(ELSEWHERE), true));

        assertTrue(ex.getMessage().contains("unregistered datasets"), ex.getMessage());
        assertFalse(datasetContents.wasDeleted(new DatasetKey("something-else")));
    }

    @Test
    void anUnregisteredDatasetRegisteredWhileItIsBeingDeletedIsLeftAlone() {
        DatasetKey orphan = new DatasetKey("orphan-dataset");
        // A concurrent adopter registers the dataset once, during the first inventory answer (the lookup
        // outside the lock); the dataset stays present, so only the registry guard in the lock can reject.
        AtomicBoolean registered = new AtomicBoolean(false);
        DatasetService withOrphan = new DatasetService(registry, new InMemoryDatasetSelfDescription(), () -> {
            if (!registered.getAndSet(true)) {
                registry.register(new Dataset(orphan, "late", List.of(pathAnchor("/home/fred/DEV/late"))), null,
                        null, null, List.of());
            }
            return java.util.Set.of(orphan);
        }, datasetContents);
        // The message pins that the registry guard in the lock fired, not an unrelated rejection.
        IllegalArgumentException ex = assertThrows(IllegalArgumentException.class,
                () -> withOrphan.delete("orphan-dataset", List.of(ELSEWHERE), true));
        assertTrue(ex.getMessage().contains("was registered while it was being deleted"),
                ex.getMessage());
        assertFalse(datasetContents.wasDeleted(orphan));
    }

    /** Two deletions of the same orphan: the second must not report a removal that never happened. */
    @Test
    void aSecondDeletionOfTheSameUnregisteredDatasetAnswersUnknownDatasetInsteadOfSuccess() throws Exception {
        DatasetKey orphan = new DatasetKey("orphan-dataset");
        InMemoryDatasetInventory inventory = new InMemoryDatasetInventory().with(orphan);
        CountDownLatch firstInsideLock = new CountDownLatch(1);
        CountDownLatch releaseFirst = new CountDownLatch(1);
        AtomicBoolean firstCall = new AtomicBoolean(true);
        datasetContents.beforeCounting(() -> {
            if (firstCall.getAndSet(false)) {
                firstInsideLock.countDown();
                await(releaseFirst);
                inventory.without(orphan);
            }
        });
        DatasetService racing = new DatasetService(registry, new InMemoryDatasetSelfDescription(), inventory,
                datasetContents);
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            Future<Deletion> first = pool.submit(() -> racing.delete("orphan-dataset", List.of(ELSEWHERE), true));
            await(firstInsideLock);
            AtomicReference<Thread> secondWorker = new AtomicReference<>();
            Future<Deletion> second = pool.submit(() -> {
                secondWorker.set(Thread.currentThread());
                return racing.delete("orphan-dataset", List.of(ELSEWHERE), true);
            });
            awaitBlocked(second, secondWorker);
            releaseFirst.countDown();

            first.get();
            ExecutionException ex = assertThrows(ExecutionException.class, second::get);
            assertEquals(UnknownDatasetReferenceException.class, ex.getCause().getClass());
            assertTrue(ex.getCause().getMessage().contains("No registered dataset has the id or label "
                    + "'orphan-dataset'"), ex.getCause().getMessage());
        } finally {
            releaseFirst.countDown();
            pool.shutdownNow();
        }
    }

    /** An adopt that passed its guards before an overlapping delete removed the dataset must not register. */
    @Test
    void anAdoptOverlappingADeletionOfTheSameDatasetDoesNotRegisterADatasetWithoutAModel() throws Exception {
        DatasetKey orphan = new DatasetKey("orphan-dataset");
        InMemoryDatasetInventory inventory = new InMemoryDatasetInventory().with(orphan);
        CountDownLatch firstInsideLock = new CountDownLatch(1);
        CountDownLatch releaseFirst = new CountDownLatch(1);
        AtomicBoolean firstCall = new AtomicBoolean(true);
        datasetContents.beforeCounting(() -> {
            if (firstCall.getAndSet(false)) {
                firstInsideLock.countDown();
                await(releaseFirst);
                inventory.without(orphan);
            }
        });
        DatasetService racing = new DatasetService(registry, new InMemoryDatasetSelfDescription(), inventory,
                datasetContents);
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            Future<Deletion> delete = pool.submit(() -> racing.delete("orphan-dataset", List.of(ELSEWHERE), true));
            await(firstInsideLock);
            AtomicReference<Thread> adoptWorker = new AtomicReference<>();
            Future<Dataset> adopt = pool.submit(() -> {
                adoptWorker.set(Thread.currentThread());
                return racing.adopt(orphan, "late", pathAnchor("/home/fred/DEV/late"));
            });
            awaitBlocked(adopt, adoptWorker);
            releaseFirst.countDown();

            delete.get();
            ExecutionException ex = assertThrows(ExecutionException.class, adopt::get);
            assertEquals(UnknownDatasetException.class, ex.getCause().getClass());
            assertEquals(Optional.empty(), registry.findById(orphan));
        } finally {
            releaseFirst.countDown();
            pool.shutdownNow();
        }
    }

    private static void await(CountDownLatch latch) {
        try {
            if (!latch.await(10, TimeUnit.SECONDS)) {
                throw new IllegalStateException("latch not released");
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(e);
        }
    }

    /** The overlapping call is parked on the dataset lock once its own worker thread is BLOCKED. */
    private static void awaitBlocked(Future<?> call, AtomicReference<Thread> worker) throws InterruptedException {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
        while (System.nanoTime() < deadline) {
            if (call.isDone()) {
                return;
            }
            Thread thread = worker.get();
            if (thread != null && thread.getState() == Thread.State.BLOCKED) {
                return;
            }
            Thread.sleep(5);
        }
        throw new IllegalStateException("overlapping call never reached the lock");
    }

    @Test
    void theRefusalUsesTheSingularForExactlyOneHistoryEntry() {
        Dataset dataset = service.register("arknet", pathAnchor("/home/fred/DEV/arknet"), null, null, null, null);
        datasetContents.withHistoryEntries(dataset.id(), 1);

        UnconfirmedDatasetDeletionException ex = assertThrows(UnconfirmedDatasetDeletionException.class,
                () -> service.delete("arknet", List.of(ELSEWHERE), false));

        assertTrue(ex.getMessage().contains("content that would be lost with it: 1 history entry."),
                ex.getMessage());
    }

    /** History alone is content: a dataset without a single resource but with history entries is not empty. */
    @Test
    void aDatasetHoldingOnlyHistoryEntriesNeedsConfirmationAndTheRefusalCountsThem() {
        Dataset dataset = service.register("arknet", pathAnchor("/home/fred/DEV/arknet"), null, null, null, null);
        datasetContents.withHistoryEntries(dataset.id(), 7);

        UnconfirmedDatasetDeletionException ex = assertThrows(UnconfirmedDatasetDeletionException.class,
                () -> service.delete("arknet", List.of(ELSEWHERE), false));

        assertEquals(7L, ex.historyEntries());
        assertEquals(Map.of(), ex.resourceCounts());
        assertTrue(ex.getMessage().contains("7 history entries"), ex.getMessage());
        assertEquals(Optional.of(dataset), service.findById(dataset.id()));
        assertFalse(datasetContents.wasDeleted(dataset.id()));
    }

    @Test
    void aConfirmedDeletionReportsTheHistoryEntriesThatWentWithIt() {
        Dataset dataset = service.register("arknet", pathAnchor("/home/fred/DEV/arknet"), null, null, null, null);
        datasetContents.withHistoryEntries(dataset.id(), 7);

        Deletion deletion = service.delete("arknet", List.of(ELSEWHERE), true);

        assertEquals(7L, deletion.removedHistoryEntries());
        assertTrue(datasetContents.wasDeleted(dataset.id()));
    }

    private DatasetService serviceWithOrphan(DatasetKey orphan) {
        return new DatasetService(registry, new InMemoryDatasetSelfDescription(),
                new InMemoryDatasetInventory().with(orphan), datasetContents);
    }

    private static Anchor pathAnchor(String value) {
        return new Anchor(value, AnchorType.PATH);
    }
}
