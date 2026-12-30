// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package io.kogn.resourceengine.dataset.application;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import io.kogn.resourceengine.dataset.application.port.in.RenameDataset;
import io.kogn.resourceengine.dataset.application.port.out.DatasetRegistry;
import io.kogn.resourceengine.dataset.application.port.out.RevisionToken;
import io.kogn.resourceengine.dataset.domain.Anchor;
import io.kogn.resourceengine.dataset.domain.DatasetAlreadyAdoptedException;
import io.kogn.resourceengine.dataset.domain.DefaultLanguageNotMaintainedException;
import io.kogn.resourceengine.dataset.domain.AnchorAlreadyRegisteredException;
import io.kogn.resourceengine.dataset.domain.AnchorType;
import io.kogn.resourceengine.dataset.domain.DuplicateDatasetLabelException;
import io.kogn.resourceengine.dataset.domain.Dataset;
import io.kogn.resourceengine.kernel.DatasetKey;
import io.kogn.resourceengine.dataset.domain.DatasetNotRegisteredException;
import io.kogn.resourceengine.dataset.domain.ResourceAlreadyExistsException;
import io.kogn.resourceengine.dataset.domain.StaleDatasetException;
import io.kogn.resourceengine.dataset.domain.UnattributedRegistrationConflictException;
import io.kogn.resourceengine.dataset.domain.UnknownAnchorException;
import io.kogn.resourceengine.dataset.domain.UnknownDatasetException;

/**
 * Policy tests for {@link DatasetService}: registration, anchor attachment, renaming and
 * resolution rules, exercised against in-memory fakes for both driven ports.
 */
class DatasetServiceTest {

    private InMemoryDatasetRegistry registry;
    private InMemoryDatasetSelfDescription selfDescription;
    private InMemoryDatasetInventory datasets;
    private InMemoryDatasetContents datasetContents;
    private DatasetService service;

    @BeforeEach
    void setUp() {
        registry = new InMemoryDatasetRegistry();
        selfDescription = new InMemoryDatasetSelfDescription();
        datasets = new InMemoryDatasetInventory();
        datasetContents = new InMemoryDatasetContents();
        service = new DatasetService(registry, selfDescription, datasets, datasetContents);
    }

    @Test
    void registerCreatesADatasetWithExactlyOneAnchorAndTheGivenLabel() {
        Anchor anchor = pathAnchor("/home/fred/arknet");

        Dataset dataset = service.register("arknet", anchor, null, null, null, null);

        assertNotNull(dataset.id());
        assertEquals("arknet", dataset.label());
        assertEquals(List.of(anchor), dataset.anchors());
    }

    @Test
    void registerWithAnAlreadyRegisteredAnchorThrowsAndNamesTheOwningDataset() {
        Anchor anchor = pathAnchor("/home/fred/arknet");
        Dataset owner = service.register("arknet", anchor, null, null, null, null);

        AnchorAlreadyRegisteredException ex = assertThrows(AnchorAlreadyRegisteredException.class,
                () -> service.register("arknet-copy", anchor, null, null, null, null));

        assertEquals(owner.id(), ex.owner());
        assertEquals(anchor, ex.anchor());
    }

    /**
     * The label counterpart of the anchor collision above: {@link DatasetService#register} runs no
     * client-side label pre-check (unlike the anchor, whose {@code findByAnchor} guard runs before
     * an identity is minted), so this exercises the registry's own {@link DuplicateDatasetLabelException}
     * surfacing through unchanged.
     */
    @Test
    void registerWithADuplicateLabelThrowsAndPropagatesTheDuplicateDatasetLabelException() {
        service.register("arknet", pathAnchor("/home/fred/arknet"), null, null, null, null);

        DuplicateDatasetLabelException ex = assertThrows(DuplicateDatasetLabelException.class,
                () -> service.register("arknet", pathAnchor("/home/fred/arknet-copy"), null, null, null, null));

        assertEquals("arknet", ex.label());
    }

    @Test
    void resolveOnUnknownAnchorThrowsAndTheMessagePointsToDatasetAdd() {
        UnknownAnchorException ex = assertThrows(UnknownAnchorException.class,
                () -> service.resolve(pathAnchor("/does/not/exist")));

        assertTrue(ex.getMessage().contains("dataset_add"));
    }

    /**
     * {@code store_overview} looks a resolved {@link DatasetKey} back up to show the registered
     * label instead of the raw id - this is that lookup's driving-port surface.
     */
    @Test
    void findByIdReturnsTheRegisteredDataset() {
        Dataset dataset = service.register("arknet", pathAnchor("/home/fred/arknet"), null, null, null, null);

        assertEquals(Optional.of(dataset), service.findById(dataset.id()));
    }

    @Test
    void findByIdOnAnUnregisteredIdReturnsEmpty() {
        assertEquals(Optional.empty(), service.findById(new DatasetKey("never-registered")));
    }

    @Test
    void attachAddsASecondAnchorAndBothAnchorsThenResolveToTheSameDataset() {
        Dataset dataset = service.register("arknet", pathAnchor("/home/fred/arknet"), null, null, null, null);

        Dataset attached = service.attach(dataset.id(), pathAnchor("/home/fred/arknet-worktree"));

        assertEquals(2, attached.anchors().size());
        assertEquals(dataset.id(), service.resolve(pathAnchor("/home/fred/arknet")).id());
        assertEquals(dataset.id(), service.resolve(pathAnchor("/home/fred/arknet-worktree")).id());
    }

    @Test
    void attachingTheSameAnchorTwiceIsIdempotentAndPerformsNoSecondWrite() {
        Dataset dataset = service.register("arknet", pathAnchor("/home/fred/arknet"), null, null, null, null);
        int writesAfterRegister = registry.writeCount();

        Dataset attached = service.attach(dataset.id(), pathAnchor("/home/fred/arknet"));

        assertEquals(dataset, attached);
        assertEquals(writesAfterRegister, registry.writeCount());
    }

    /**
     * Anchor identity is the value alone, not the (value, type) pair (see {@link Anchor}'s
     * javadoc): attaching the same value under a different type must therefore be recognised as
     * the same anchor already on file, not as a new one.
     */
    @Test
    void attachingTheSameAnchorValueUnderADifferentTypeIsIdempotentAndPerformsNoSecondWrite() {
        Dataset dataset = service.register("arknet", pathAnchor("/home/fred/arknet"), null, null, null, null);
        int writesAfterRegister = registry.writeCount();

        Dataset attached = service.attach(dataset.id(), new Anchor("/home/fred/arknet", AnchorType.URL));

        assertEquals(dataset, attached);
        assertEquals(writesAfterRegister, registry.writeCount());
    }

    @Test
    void attachingAnAnchorAlreadyOwnedByAnotherDatasetThrows() {
        Dataset a = service.register("project-a", pathAnchor("/home/fred/a"), null, null, null, null);
        Dataset b = service.register("project-b", pathAnchor("/home/fred/b"), null, null, null, null);

        AnchorAlreadyRegisteredException ex = assertThrows(AnchorAlreadyRegisteredException.class,
                () -> service.attach(b.id(), pathAnchor("/home/fred/a")));

        assertEquals(a.id(), ex.owner());
    }

    @Test
    void attachOnAnUnregisteredDatasetThrows() {
        assertThrows(DatasetNotRegisteredException.class,
                () -> service.attach(new DatasetKey(UUID.randomUUID().toString()), pathAnchor("/home/fred/ghost")));
    }

    @Test
    void renameChangesTheLabelKeepsTheAnchorsAndKeepsTheIdentityStable() {
        Dataset dataset = service.register("arknet", pathAnchor("/home/fred/arknet"), null, null, null, null);

        Dataset renamed = service.rename(dataset.id(), "arknet-renamed");

        assertEquals("arknet-renamed", renamed.label());
        assertEquals(dataset.id(), renamed.id());
        assertEquals(dataset.anchors(), renamed.anchors());
    }

    @Test
    void renameOnAnUnregisteredDatasetThrows() {
        assertThrows(DatasetNotRegisteredException.class,
                () -> service.rename(new DatasetKey(UUID.randomUUID().toString()), "ghost"));
    }

    @Test
    void renameToADuplicateLabelThrows() {
        Dataset a = service.register("project-a", pathAnchor("/home/fred/a"), null, null, null, null);
        service.register("project-b", pathAnchor("/home/fred/b"), null, null, null, null);

        DuplicateDatasetLabelException ex = assertThrows(DuplicateDatasetLabelException.class,
                () -> service.rename(a.id(), "project-b"));

        assertEquals("project-b", ex.label());
    }

    /**
     * Mirrors {@link #attachingTheSameAnchorTwiceIsIdempotentAndPerformsNoSecondWrite}: renaming to
     * the label the dataset already carries is documented as a no-op on {@link RenameDataset}
     * itself, but nothing exercised it.
     */
    @Test
    void renamingToTheCurrentLabelIsIdempotentAndPerformsNoSecondWrite() {
        Dataset dataset = service.register("arknet", pathAnchor("/home/fred/arknet"), null, null, null, null);
        int writesAfterRegister = registry.writeCount();

        Dataset renamed = service.rename(dataset.id(), "arknet");

        assertEquals(dataset, renamed);
        assertEquals(writesAfterRegister, registry.writeCount());
    }

    @Test
    void everySuccessfulWriteAlsoWritesTheSelfDescription() {
        Dataset registered = service.register("arknet", pathAnchor("/home/fred/arknet"), null, null, null, null);
        assertEquals(registered, selfDescription.lastDescribed(registered.id()));

        Dataset attached = service.attach(registered.id(), pathAnchor("/home/fred/arknet-worktree"));
        assertEquals(attached, selfDescription.lastDescribed(registered.id()));

        Dataset renamed = service.rename(registered.id(), "arknet-renamed");
        assertEquals(renamed, selfDescription.lastDescribed(registered.id()));

        assertEquals(3, selfDescription.writeCount());
    }

    // --- adoption of datasets written before the registered-anchor model -----

    @Test
    void adoptRegistersTheExistingDatasetUnderItsOwnIdentity() {
        DatasetKey existing = new DatasetKey("arknet");
        datasets.with(existing);
        Anchor anchor = pathAnchor("/home/fred/DEV/arknet");

        Dataset adopted = service.adopt(existing, "arknet", anchor);

        assertEquals(existing, adopted.id(), "the dataset keeps its identity - nothing is migrated");
        assertEquals("arknet", adopted.label());
        assertEquals(List.of(anchor), adopted.anchors());
        assertEquals(adopted, service.resolve(anchor));
        assertEquals(adopted, selfDescription.lastDescribed(existing));
    }

    @Test
    void adoptRejectsADatasetThatDoesNotExist() {
        assertThrows(UnknownDatasetException.class,
                () -> service.adopt(new DatasetKey("never-written"), "ghost", pathAnchor("/home/fred/ghost")));
        assertEquals(0, registry.writeCount(), "a rejected adoption writes nothing");
    }

    @Test
    void adoptRejectsADatasetSomeDatasetAlreadyHolds() {
        DatasetKey existing = new DatasetKey("arknet");
        datasets.with(existing);
        service.adopt(existing, "arknet", pathAnchor("/home/fred/DEV/arknet"));

        assertThrows(DatasetAlreadyAdoptedException.class,
                () -> service.adopt(existing, "arknet-again", pathAnchor("/home/other/arknet")));
    }

    @Test
    void adoptRejectsAnAnchorThatAlreadyBelongsToAnotherDataset() {
        Anchor taken = pathAnchor("/home/fred/DEV/arknet");
        service.register("arknet", taken, null, null, null, null);
        DatasetKey existing = new DatasetKey("other-dataset");
        datasets.with(existing);

        assertThrows(AnchorAlreadyRegisteredException.class,
                () -> service.adopt(existing, "other", taken));
    }

    /**
     * The list is what keeps a caller from having to guess a dataset id, so it must shrink as
     * adoption proceeds - otherwise it would keep offering datasets that are already claimed.
     */
    @Test
    void adoptableListsOnlyDatasetsNoDatasetClaims() {
        datasets.with(new DatasetKey("arknet")).with(new DatasetKey("second-project"));

        assertEquals(List.of(new DatasetKey("arknet"), new DatasetKey("second-project")), service.adoptable());

        service.adopt(new DatasetKey("arknet"), "arknet", pathAnchor("/home/fred/DEV/arknet"));

        assertEquals(List.of(new DatasetKey("second-project")), service.adoptable());
    }

    /**
     * A dataset registered the ordinary way mints a fresh identity, which by construction names no
     * existing dataset - so it never appears as adoptable, and the two paths cannot collide.
     */
    @Test
    void aFreshlyRegisteredDatasetIsNotAdoptable() {
        datasets.with(new DatasetKey("arknet"));
        service.register("something-new", pathAnchor("/home/fred/new"), null, null, null, null);

        assertEquals(List.of(new DatasetKey("arknet")), service.adoptable());
    }

    @Test
    void datasetRejectsAnEmptyAnchorList() {
        DatasetKey id = new DatasetKey(UUID.randomUUID().toString());

        assertThrows(IllegalArgumentException.class, () -> new Dataset(id, "arknet", List.of()));
    }

    /**
     * The retry loop in {@link DatasetService#updateWithOptimisticRetry} must stay invisible to a
     * well-formed caller: a repository whose first {@code compareAndUpdate} reports a stale
     * concurrency token (as if a concurrent writer had committed in between) still lets the call
     * succeed once the service re-reads and retries.
     */
    @Test
    void aStaleCompareAndUpdateOnTheFirstAttemptIsRetriedTransparently() {
        Dataset dataset = service.register("arknet", pathAnchor("/home/fred/arknet"), null, null, null, null);
        DatasetService retryingService =
                new DatasetService(new ConflictsOnCompareAndUpdateRegistry(registry, 1), selfDescription, datasets, datasetContents);

        Dataset attached = retryingService.attach(dataset.id(), pathAnchor("/home/fred/arknet-worktree"));

        assertEquals(2, attached.anchors().size());
        assertEquals(2, registry.findById(dataset.id()).orElseThrow().anchors().size());
    }

    /**
     * The {@code attach} counterpart of {@link #anUnattributedRegistrationConflictThatNeverClearsIsRethrownAfterTheRetryBudgetIsSpent}:
     * {@link DatasetService#updateWithOptimisticRetry}'s bound must eventually give up and surface
     * {@link StaleDatasetException} rather than looping forever - {@code register}'s exhaustion
     * path was tested, this read-modify-write path was not.
     */
    @Test
    void aStaleCompareAndUpdateThatNeverClearsOnAttachIsRethrownAfterTheRetryBudgetIsSpent() {
        Dataset dataset = service.register("arknet", pathAnchor("/home/fred/arknet"), null, null, null, null);
        int writesAfterRegister = registry.writeCount();
        DatasetService retryingService = new DatasetService(
                new ConflictsOnCompareAndUpdateRegistry(registry, Integer.MAX_VALUE), selfDescription, datasets, datasetContents);

        assertThrows(StaleDatasetException.class,
                () -> retryingService.attach(dataset.id(), pathAnchor("/home/fred/arknet-worktree")));
        assertEquals(writesAfterRegister, registry.writeCount(), "an exhausted retry must not have written anything");
    }

    /** The {@code rename} counterpart of {@link #aStaleCompareAndUpdateThatNeverClearsOnAttachIsRethrownAfterTheRetryBudgetIsSpent}. */
    @Test
    void aStaleCompareAndUpdateThatNeverClearsOnRenameIsRethrownAfterTheRetryBudgetIsSpent() {
        Dataset dataset = service.register("arknet", pathAnchor("/home/fred/arknet"), null, null, null, null);
        int writesAfterRegister = registry.writeCount();
        DatasetService retryingService = new DatasetService(
                new ConflictsOnCompareAndUpdateRegistry(registry, Integer.MAX_VALUE), selfDescription, datasets, datasetContents);

        assertThrows(StaleDatasetException.class, () -> retryingService.rename(dataset.id(), "arknet-renamed"));
        assertEquals(writesAfterRegister, registry.writeCount(), "an exhausted retry must not have written anything");
        assertEquals("arknet", registry.findById(dataset.id()).orElseThrow().label(),
                "the loser's label must not have applied");
    }

    // --- DatasetService#update (targeted description/defaultLanguage patch) --

    /**
     * {@link DatasetService#update}'s no-op guard, documented on the method itself but never
     * exercised: a call with both {@code description} and {@code defaultLanguage} {@code null}
     * must return the dataset's current state without consulting the registry's write path at
     * all - no revision, no moved head, so an empty patch never hands a concurrent writer a
     * spurious conflict.
     */
    @Test
    void updateWithNoFieldsIsANoOpAndPerformsNoWrite() {
        Dataset dataset = service.register("arknet", pathAnchor("/home/fred/arknet"), null, null, null, null);
        int writesAfterRegister = registry.writeCount();

        Dataset unchanged = service.update(dataset.id(), null, null, null, null);

        assertEquals(dataset, unchanged);
        assertEquals(writesAfterRegister, registry.writeCount());
    }

    // --- the maintained language set (kogn-io/arknet#412) -------------------

    @Test
    void registerStoresTheMaintainedLanguageSetCanonicalizedAndInTheStatedOrder() {
        Dataset dataset = service.register("arknet", pathAnchor("/home/fred/arknet"), null, null, "de",
                List.of("DE", "en"));

        assertEquals(List.of("de", "en"), dataset.maintainedLanguages());
        assertEquals(List.of("de", "en"), registry.findById(dataset.id()).orElseThrow().maintainedLanguages(),
                "what the caller reads back and what the registry holds must be the same set");
    }

    @Test
    void registerRefusesADefaultLanguageOutsideTheMaintainedSetAndWritesNothing() {
        int writesBefore = registry.writeCount();

        assertThrows(DefaultLanguageNotMaintainedException.class,
                () -> service.register("arknet", pathAnchor("/home/fred/arknet"), null, null, "fr",
                        List.of("de", "en")));

        assertEquals(writesBefore, registry.writeCount(),
                "the pair is checked before an identity is minted, so a refused registration leaves "
                        + "neither a dataset nor a spent identity behind");
        assertTrue(registry.findAll().isEmpty());
    }

    @Test
    void updateReplacesTheMaintainedSetWholesaleRatherThanMergingIntoIt() {
        Dataset dataset = service.register("arknet", pathAnchor("/home/fred/arknet"), null, null, "de",
                List.of("de", "en"));

        Dataset updated = service.update(dataset.id(), null, null, null, List.of("de"));

        assertEquals(List.of("de"), updated.maintainedLanguages(),
                "a set is corrected by stating it, not by amending one member of it");
    }

    @Test
    void updateWithAnEmptyListRemovesTheSetWhileOmittingItLeavesItAlone() {
        Dataset dataset = service.register("arknet", pathAnchor("/home/fred/arknet"), null, null, "de",
                List.of("de", "en"));

        Dataset untouched = service.update(dataset.id(), "a description", "en", null, null);
        assertEquals(List.of("de", "en"), untouched.maintainedLanguages(),
                "omission means 'leave alone' for this argument as for every other one");

        Dataset cleared = service.update(dataset.id(), null, null, null, List.of());
        assertEquals(List.of(), cleared.maintainedLanguages(),
                "an empty list is the only way back to 'no commitment', since omitting already "
                        + "means something else");
    }

    /**
     * The half of the pair invariant that a per-argument check would miss: nothing about this call
     * touches the maintained set, yet it is the set the new default language has to fit into.
     */
    @Test
    void updateRefusesADefaultLanguageThatWouldLeaveTheUntouchedMaintainedSet() {
        Dataset dataset = service.register("arknet", pathAnchor("/home/fred/arknet"), null, null, "de",
                List.of("de", "en"));
        int writesAfterRegister = registry.writeCount();

        assertThrows(DefaultLanguageNotMaintainedException.class,
                () -> service.update(dataset.id(), null, null, "fr", null));

        assertEquals(writesAfterRegister, registry.writeCount(), "a refused update must write nothing");
        assertEquals("de", registry.findById(dataset.id()).orElseThrow().defaultLanguage());
    }

    /** The mirror image of the test above: the set moves out from under an untouched default language. */
    @Test
    void updateRefusesAMaintainedSetThatWouldNoLongerHoldTheUntouchedDefaultLanguage() {
        Dataset dataset = service.register("arknet", pathAnchor("/home/fred/arknet"), null, null, "de",
                List.of("de", "en"));
        int writesAfterRegister = registry.writeCount();

        assertThrows(DefaultLanguageNotMaintainedException.class,
                () -> service.update(dataset.id(), null, null, null, List.of("en", "fr")));

        assertEquals(writesAfterRegister, registry.writeCount());
        assertEquals(List.of("de", "en"), registry.findById(dataset.id()).orElseThrow().maintainedLanguages());
    }

    @Test
    void updateAcceptsBothHalvesMovingTogetherInOneCall() {
        Dataset dataset = service.register("arknet", pathAnchor("/home/fred/arknet"), null, null, "de",
                List.of("de", "en"));

        Dataset updated = service.update(dataset.id(), null, null, "fr", List.of("fr", "en"));

        assertEquals("fr", updated.defaultLanguage());
        assertEquals(List.of("fr", "en"), updated.maintainedLanguages(),
                "the invariant is about the state the call leaves behind, so a pair that moves "
                        + "together never has to pass through an inconsistent intermediate step");
    }

    @Test
    void attachAndRenameCarryTheMaintainedSetForwardUntouched() {
        Dataset dataset = service.register("arknet", pathAnchor("/home/fred/arknet"), null, null, "de",
                List.of("de", "en"));

        service.attach(dataset.id(), pathAnchor("/home/fred/arknet-worktree"));
        Dataset renamed = service.rename(dataset.id(), "arknet-renamed");

        assertEquals(List.of("de", "en"), renamed.maintainedLanguages(),
                "neither writes the set, and the replace-by-identity write must not drop it either");
    }

    /**
     * The {@code update} counterpart of {@link #aStaleCompareAndUpdateOnTheFirstAttemptIsRetriedTransparently}:
     * {@link DatasetService#update} keeps its own retry loop around {@link
     * DatasetRegistry#updateAttributes} rather than reusing {@link
     * DatasetService#updateWithOptimisticRetry} (see {@code resource-engine-dataset/CLAUDE.md}), and
     * nothing exercised that loop.
     */
    @Test
    void aStaleUpdateAttributesOnTheFirstAttemptIsRetriedTransparently() {
        Dataset dataset = service.register("arknet", pathAnchor("/home/fred/arknet"), null, null, null, null);
        DatasetService retryingService =
                new DatasetService(new ConflictsOnUpdateAttributesRegistry(registry, 1), selfDescription, datasets, datasetContents);

        Dataset updated = retryingService.update(dataset.id(), "Architecture + Knowledge Net", "en", null, null);

        assertEquals("Architecture + Knowledge Net", updated.description());
        assertEquals("Architecture + Knowledge Net",
                registry.findById(dataset.id()).orElseThrow().description());
    }

    /** The {@code update} counterpart of {@link #aStaleCompareAndUpdateThatNeverClearsOnAttachIsRethrownAfterTheRetryBudgetIsSpent}. */
    @Test
    void aStaleUpdateAttributesThatNeverClearsIsRethrownAfterTheRetryBudgetIsSpent() {
        Dataset dataset = service.register("arknet", pathAnchor("/home/fred/arknet"), null, null, null, null);
        int writesAfterRegister = registry.writeCount();
        DatasetService retryingService = new DatasetService(
                new ConflictsOnUpdateAttributesRegistry(registry, Integer.MAX_VALUE), selfDescription, datasets, datasetContents);

        assertThrows(StaleDatasetException.class,
                () -> retryingService.update(dataset.id(), "Architecture + Knowledge Net", "en", null, null));
        assertEquals(writesAfterRegister, registry.writeCount(), "an exhausted retry must not have written anything");
    }

    /**
     * Issue #67: {@link DatasetService#register}'s retry loop must stay invisible to a
     * well-formed caller too - mirroring the test above for the create path. A registry whose
     * first {@code register} call loses a real store commit conflict that neither uniqueness
     * guard could explain (see {@link UnattributedRegistrationConflictException}) still lets the
     * call succeed once the service retries the very same, already-minted candidate.
     */
    @Test
    void anUnattributedRegistrationConflictOnTheFirstAttemptIsRetriedTransparently() {
        DatasetService retryingService =
                new DatasetService(new ConflictsOnRegisterRegistry(registry, 1), selfDescription, datasets, datasetContents);

        Dataset dataset = retryingService.register("arknet", pathAnchor("/home/fred/arknet"), null, null, null, null);

        assertEquals("arknet", dataset.label());
        assertEquals(1, registry.writeCount(), "the retry must apply the same candidate exactly once");
    }

    /**
     * The retry bound must eventually give up and surface the store's own signal rather than
     * looping forever - the same contract {@link StaleDatasetException} gives
     * {@link DatasetService#updateWithOptimisticRetry}.
     */
    @Test
    void anUnattributedRegistrationConflictThatNeverClearsIsRethrownAfterTheRetryBudgetIsSpent() {
        DatasetService retryingService = new DatasetService(
                new ConflictsOnRegisterRegistry(registry, Integer.MAX_VALUE), selfDescription, datasets, datasetContents);

        assertThrows(UnattributedRegistrationConflictException.class,
                () -> retryingService.register("arknet", pathAnchor("/home/fred/arknet"), null, null, null, null));
        assertEquals(0, registry.writeCount(), "an exhausted retry must not have written anything");
    }

    /**
     * Issue #174: {@link DatasetService#adopt} must retry an unattributed registration conflict
     * the same way {@link DatasetService#register} does (see
     * {@link #anUnattributedRegistrationConflictOnTheFirstAttemptIsRetriedTransparently} for the
     * register-path counterpart) - the registry write can still lose a store commit conflict to a
     * writer that does not take the dataset lock (an entry for the same dataset written outside
     * the service, or, depending on the store, a registry write for another dataset), and that
     * first attempt surfaces this residual signal even though no uniqueness guard was violated.
     */
    @Test
    void anUnattributedRegistrationConflictOnTheFirstAdoptAttemptIsRetriedTransparently() {
        DatasetKey existing = new DatasetKey("arknet");
        datasets.with(existing);
        DatasetService retryingService =
                new DatasetService(new ConflictsOnRegisterRegistry(registry, 1), selfDescription, datasets, datasetContents);

        Dataset adopted = retryingService.adopt(existing, "arknet", pathAnchor("/home/fred/DEV/arknet"));

        assertEquals(existing, adopted.id());
        assertEquals(1, registry.writeCount(), "the retry must apply the same candidate exactly once");
    }

    /** The adopt-path counterpart of {@link #anUnattributedRegistrationConflictThatNeverClearsIsRethrownAfterTheRetryBudgetIsSpent}. */
    @Test
    void anUnattributedRegistrationConflictThatNeverClearsOnAdoptIsRethrownAfterTheRetryBudgetIsSpent() {
        DatasetKey existing = new DatasetKey("arknet");
        datasets.with(existing);
        DatasetService retryingService = new DatasetService(
                new ConflictsOnRegisterRegistry(registry, Integer.MAX_VALUE), selfDescription, datasets, datasetContents);

        assertThrows(UnattributedRegistrationConflictException.class,
                () -> retryingService.adopt(existing, "arknet", pathAnchor("/home/fred/DEV/arknet")));
        assertEquals(0, registry.writeCount(), "an exhausted retry must not have written anything");
    }

    /**
     * Unlike {@code register}'s freshly minted identity, an adopt candidate's {@code datasetKey}
     * is caller-chosen and can already be claimed by a registry entry written outside the dataset
     * lock (another service instance or a direct registry caller; two {@code adopt} calls through
     * one service are serialised and the second gets {@code DatasetAlreadyAdoptedException}) by the
     * time a retried write observes it - the retry above must not swallow that real,
     * well-attributed collision as if it were the residual, unattributed case.
     */
    @Test
    void aGenuineIdentityCollisionOnAdoptIsNotRetriedAndPropagatesTheAttributedException() {
        DatasetKey existing = new DatasetKey("arknet");
        datasets.with(existing);
        DatasetService retryingService = new DatasetService(
                new ClaimedOutsideTheLockRegistry(registry), selfDescription, datasets, datasetContents);

        assertThrows(ResourceAlreadyExistsException.class,
                () -> retryingService.adopt(existing, "arknet", pathAnchor("/home/fred/DEV/arknet")));
    }

    /** The backup is the dataset port's: the service hands the stream through for the named dataset. */
    @Test
    void exportWritesTheNamedDatasetsDatasetThroughTheDatasetPort() {
        ByteArrayOutputStream out = new ByteArrayOutputStream();

        service.export(new DatasetKey("export-me"), out);

        assertEquals("# backup of export-me\n", out.toString(StandardCharsets.UTF_8));
    }

    @Test
    void exportRejectsAMissingDatasetOrStream() {
        assertThrows(NullPointerException.class, () -> service.export(null, new ByteArrayOutputStream()));
        assertThrows(NullPointerException.class, () -> service.export(new DatasetKey("export-me"), null));
    }

    private static Anchor pathAnchor(String value) {
        return new Anchor(value, AnchorType.PATH);
    }

    /**
     * Decorator that reports a stale concurrency token on the first {@code failuresBeforeSuccess}
     * {@link #compareAndUpdate} calls, then delegates every subsequent call unchanged -
     * deterministically reproducing a concurrent writer's commit landing between a caller's read
     * and its own write, without relying on real threads or timing. Mirrors
     * {@link ConflictsOnRegisterRegistry}'s parameterisation: {@code 1} reproduces a single
     * transient conflict that {@link DatasetService#updateWithOptimisticRetry} absorbs,
     * {@link Integer#MAX_VALUE} reproduces sustained contention that exhausts the retry budget.
     */
    private static final class ConflictsOnCompareAndUpdateRegistry implements DatasetRegistry {

        private final DatasetRegistry delegate;
        private final int failuresBeforeSuccess;
        private int attempts;

        ConflictsOnCompareAndUpdateRegistry(DatasetRegistry delegate, int failuresBeforeSuccess) {
            this.delegate = delegate;
            this.failuresBeforeSuccess = failuresBeforeSuccess;
        }

        @Override
        public void register(Dataset dataset, String description, String descriptionLanguage,
                String defaultLanguage, List<String> maintainedLanguages) {
            delegate.register(dataset, description, descriptionLanguage, defaultLanguage, maintainedLanguages);
        }

        @Override
        public Optional<Dataset> findByAnchor(Anchor anchor) {
            return delegate.findByAnchor(anchor);
        }

        @Override
        public Optional<Dataset> findById(DatasetKey id) {
            return delegate.findById(id);
        }

        @Override
        public List<Dataset> findAll() {
            return delegate.findAll();
        }

        @Override
        public Optional<CurrentDataset> findCurrentById(DatasetKey id) {
            return delegate.findCurrentById(id);
        }

        @Override
        public void compareAndUpdate(RevisionToken expectedHead, Dataset dataset) {
            attempts++;
            if (attempts <= failuresBeforeSuccess) {
                throw new StaleDatasetException(dataset.id());
            }
            delegate.compareAndUpdate(expectedHead, dataset);
        }

        @Override
        public Dataset updateAttributes(DatasetKey datasetKey, RevisionToken expectedHead, String description,
                String descriptionLanguage, String defaultLanguage, List<String> maintainedLanguages) {
            return delegate.updateAttributes(datasetKey, expectedHead, description, descriptionLanguage,
                    defaultLanguage, maintainedLanguages);
        }

        @Override
        public void delete(DatasetKey datasetKey) {
            delegate.delete(datasetKey);
        }
    }

    /**
     * Decorator that reports a stale concurrency token on the first {@code failuresBeforeSuccess}
     * {@link #updateAttributes} calls, then delegates every subsequent call unchanged - the
     * {@code update} counterpart of {@link ConflictsOnCompareAndUpdateRegistry}, reproducing a
     * concurrent writer's commit landing between {@link DatasetService#update}'s read and its own
     * write to {@link DatasetRegistry#updateAttributes}, without relying on real threads or timing.
     */
    private static final class ConflictsOnUpdateAttributesRegistry implements DatasetRegistry {

        private final DatasetRegistry delegate;
        private final int failuresBeforeSuccess;
        private int attempts;

        ConflictsOnUpdateAttributesRegistry(DatasetRegistry delegate, int failuresBeforeSuccess) {
            this.delegate = delegate;
            this.failuresBeforeSuccess = failuresBeforeSuccess;
        }

        @Override
        public void register(Dataset dataset, String description, String descriptionLanguage,
                String defaultLanguage, List<String> maintainedLanguages) {
            delegate.register(dataset, description, descriptionLanguage, defaultLanguage, maintainedLanguages);
        }

        @Override
        public Optional<Dataset> findByAnchor(Anchor anchor) {
            return delegate.findByAnchor(anchor);
        }

        @Override
        public Optional<Dataset> findById(DatasetKey id) {
            return delegate.findById(id);
        }

        @Override
        public List<Dataset> findAll() {
            return delegate.findAll();
        }

        @Override
        public Optional<CurrentDataset> findCurrentById(DatasetKey id) {
            return delegate.findCurrentById(id);
        }

        @Override
        public void compareAndUpdate(RevisionToken expectedHead, Dataset dataset) {
            delegate.compareAndUpdate(expectedHead, dataset);
        }

        @Override
        public Dataset updateAttributes(DatasetKey datasetKey, RevisionToken expectedHead, String description,
                String descriptionLanguage, String defaultLanguage, List<String> maintainedLanguages) {
            attempts++;
            if (attempts <= failuresBeforeSuccess) {
                throw new StaleDatasetException(datasetKey);
            }
            return delegate.updateAttributes(datasetKey, expectedHead, description, descriptionLanguage,
                    defaultLanguage, maintainedLanguages);
        }

        @Override
        public void delete(DatasetKey datasetKey) {
            delegate.delete(datasetKey);
        }
    }

    /**
     * Decorator that reports an {@link UnattributedRegistrationConflictException} on the first
     * {@code failuresBeforeSuccess} {@link #register} calls, then delegates every subsequent call
     * unchanged - deterministically reproducing a lost store commit conflict that neither
     * uniqueness guard could explain (issue #67), without relying on a real store's
     * {@code SERIALIZABLE} detection or real threads.
     */
    private static final class ConflictsOnRegisterRegistry implements DatasetRegistry {

        private final DatasetRegistry delegate;
        private final int failuresBeforeSuccess;
        private int attempts;

        ConflictsOnRegisterRegistry(DatasetRegistry delegate, int failuresBeforeSuccess) {
            this.delegate = delegate;
            this.failuresBeforeSuccess = failuresBeforeSuccess;
        }

        @Override
        public void register(Dataset dataset, String description, String descriptionLanguage,
                String defaultLanguage, List<String> maintainedLanguages) {
            attempts++;
            if (attempts <= failuresBeforeSuccess) {
                throw new UnattributedRegistrationConflictException(new RuntimeException("lost the commit"));
            }
            delegate.register(dataset, description, descriptionLanguage, defaultLanguage, maintainedLanguages);
        }

        @Override
        public Optional<Dataset> findByAnchor(Anchor anchor) {
            return delegate.findByAnchor(anchor);
        }

        @Override
        public Optional<Dataset> findById(DatasetKey id) {
            return delegate.findById(id);
        }

        @Override
        public List<Dataset> findAll() {
            return delegate.findAll();
        }

        @Override
        public Optional<CurrentDataset> findCurrentById(DatasetKey id) {
            return delegate.findCurrentById(id);
        }

        @Override
        public void compareAndUpdate(RevisionToken expectedHead, Dataset dataset) {
            delegate.compareAndUpdate(expectedHead, dataset);
        }

        @Override
        public Dataset updateAttributes(DatasetKey datasetKey, RevisionToken expectedHead, String description,
                String descriptionLanguage, String defaultLanguage, List<String> maintainedLanguages) {
            return delegate.updateAttributes(datasetKey, expectedHead, description, descriptionLanguage,
                    defaultLanguage, maintainedLanguages);
        }

        @Override
        public void delete(DatasetKey datasetKey) {
            delegate.delete(datasetKey);
        }
    }

    /**
     * Decorator that reports {@link ResourceAlreadyExistsException} on every {@link #register}
     * call, as the funnel's own synchronous identity guard would once a writer outside the dataset
     * lock has already committed an entry for the same dataset - unlike {@link ConflictsOnRegisterRegistry}, this is a
     * genuine, well-attributed collision that {@link DatasetService#registerRetryingOnUnattributedConflict}
     * must not catch and retry past.
     */
    private static final class ClaimedOutsideTheLockRegistry implements DatasetRegistry {

        private final DatasetRegistry delegate;

        ClaimedOutsideTheLockRegistry(DatasetRegistry delegate) {
            this.delegate = delegate;
        }

        @Override
        public void register(Dataset dataset, String description, String descriptionLanguage,
                String defaultLanguage, List<String> maintainedLanguages) {
            throw new ResourceAlreadyExistsException(dataset.id());
        }

        @Override
        public Optional<Dataset> findByAnchor(Anchor anchor) {
            return delegate.findByAnchor(anchor);
        }

        @Override
        public Optional<Dataset> findById(DatasetKey id) {
            return delegate.findById(id);
        }

        @Override
        public List<Dataset> findAll() {
            return delegate.findAll();
        }

        @Override
        public Optional<CurrentDataset> findCurrentById(DatasetKey id) {
            return delegate.findCurrentById(id);
        }

        @Override
        public void compareAndUpdate(RevisionToken expectedHead, Dataset dataset) {
            delegate.compareAndUpdate(expectedHead, dataset);
        }

        @Override
        public Dataset updateAttributes(DatasetKey datasetKey, RevisionToken expectedHead, String description,
                String descriptionLanguage, String defaultLanguage, List<String> maintainedLanguages) {
            return delegate.updateAttributes(datasetKey, expectedHead, description, descriptionLanguage,
                    defaultLanguage, maintainedLanguages);
        }

        @Override
        public void delete(DatasetKey datasetKey) {
            delegate.delete(datasetKey);
        }
    }
}
