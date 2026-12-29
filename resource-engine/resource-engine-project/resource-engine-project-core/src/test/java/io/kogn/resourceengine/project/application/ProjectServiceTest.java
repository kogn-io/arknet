// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package io.kogn.resourceengine.project.application;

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

import io.kogn.resourceengine.project.application.port.in.RenameProject;
import io.kogn.resourceengine.project.application.port.out.ProjectRegistry;
import io.kogn.resourceengine.project.application.port.out.RevisionToken;
import io.kogn.resourceengine.project.domain.Anchor;
import io.kogn.resourceengine.project.domain.DatasetAlreadyAdoptedException;
import io.kogn.resourceengine.project.domain.DefaultLanguageNotMaintainedException;
import io.kogn.resourceengine.project.domain.AnchorAlreadyRegisteredException;
import io.kogn.resourceengine.project.domain.AnchorType;
import io.kogn.resourceengine.project.domain.DuplicateProjectLabelException;
import io.kogn.resourceengine.project.domain.Project;
import io.kogn.resourceengine.kernel.ProjectId;
import io.kogn.resourceengine.project.domain.ProjectNotFoundException;
import io.kogn.resourceengine.project.domain.ResourceAlreadyExistsException;
import io.kogn.resourceengine.project.domain.StaleProjectException;
import io.kogn.resourceengine.project.domain.UnattributedRegistrationConflictException;
import io.kogn.resourceengine.project.domain.UnknownAnchorException;
import io.kogn.resourceengine.project.domain.UnknownDatasetException;

/**
 * Policy tests for {@link ProjectService}: registration, anchor attachment, renaming and
 * resolution rules, exercised against in-memory fakes for both driven ports.
 */
class ProjectServiceTest {

    private InMemoryProjectRegistry registry;
    private InMemoryProjectSelfDescription selfDescription;
    private InMemoryDatasetInventory datasets;
    private InMemoryProjectDatasets projectDatasets;
    private ProjectService service;

    @BeforeEach
    void setUp() {
        registry = new InMemoryProjectRegistry();
        selfDescription = new InMemoryProjectSelfDescription();
        datasets = new InMemoryDatasetInventory();
        projectDatasets = new InMemoryProjectDatasets();
        service = new ProjectService(registry, selfDescription, datasets, projectDatasets);
    }

    @Test
    void registerCreatesAProjectWithExactlyOneAnchorAndTheGivenLabel() {
        Anchor anchor = pathAnchor("/home/fred/arknet");

        Project project = service.register("arknet", anchor, null, null, null, null);

        assertNotNull(project.id());
        assertEquals("arknet", project.label());
        assertEquals(List.of(anchor), project.anchors());
    }

    @Test
    void registerWithAnAlreadyRegisteredAnchorThrowsAndNamesTheOwningProject() {
        Anchor anchor = pathAnchor("/home/fred/arknet");
        Project owner = service.register("arknet", anchor, null, null, null, null);

        AnchorAlreadyRegisteredException ex = assertThrows(AnchorAlreadyRegisteredException.class,
                () -> service.register("arknet-copy", anchor, null, null, null, null));

        assertEquals(owner.id(), ex.owner());
        assertEquals(anchor, ex.anchor());
    }

    /**
     * The label counterpart of the anchor collision above: {@link ProjectService#register} runs no
     * client-side label pre-check (unlike the anchor, whose {@code findByAnchor} guard runs before
     * an identity is minted), so this exercises the registry's own {@link DuplicateProjectLabelException}
     * surfacing through unchanged.
     */
    @Test
    void registerWithADuplicateLabelThrowsAndPropagatesTheDuplicateProjectLabelException() {
        service.register("arknet", pathAnchor("/home/fred/arknet"), null, null, null, null);

        DuplicateProjectLabelException ex = assertThrows(DuplicateProjectLabelException.class,
                () -> service.register("arknet", pathAnchor("/home/fred/arknet-copy"), null, null, null, null));

        assertEquals("arknet", ex.label());
    }

    @Test
    void resolveOnUnknownAnchorThrowsAndTheMessagePointsToProjectAdd() {
        UnknownAnchorException ex = assertThrows(UnknownAnchorException.class,
                () -> service.resolve(pathAnchor("/does/not/exist")));

        assertTrue(ex.getMessage().contains("project_add"));
    }

    /**
     * {@code store_overview} looks a resolved {@link ProjectId} back up to show the registered
     * label instead of the raw id - this is that lookup's driving-port surface.
     */
    @Test
    void findByIdReturnsTheRegisteredProject() {
        Project project = service.register("arknet", pathAnchor("/home/fred/arknet"), null, null, null, null);

        assertEquals(Optional.of(project), service.findById(project.id()));
    }

    @Test
    void findByIdOnAnUnregisteredIdReturnsEmpty() {
        assertEquals(Optional.empty(), service.findById(new ProjectId("never-registered")));
    }

    @Test
    void attachAddsASecondAnchorAndBothAnchorsThenResolveToTheSameProject() {
        Project project = service.register("arknet", pathAnchor("/home/fred/arknet"), null, null, null, null);

        Project attached = service.attach(project.id(), pathAnchor("/home/fred/arknet-worktree"));

        assertEquals(2, attached.anchors().size());
        assertEquals(project.id(), service.resolve(pathAnchor("/home/fred/arknet")).id());
        assertEquals(project.id(), service.resolve(pathAnchor("/home/fred/arknet-worktree")).id());
    }

    @Test
    void attachingTheSameAnchorTwiceIsIdempotentAndPerformsNoSecondWrite() {
        Project project = service.register("arknet", pathAnchor("/home/fred/arknet"), null, null, null, null);
        int writesAfterRegister = registry.writeCount();

        Project attached = service.attach(project.id(), pathAnchor("/home/fred/arknet"));

        assertEquals(project, attached);
        assertEquals(writesAfterRegister, registry.writeCount());
    }

    /**
     * Anchor identity is the value alone, not the (value, type) pair (see {@link Anchor}'s
     * javadoc): attaching the same value under a different type must therefore be recognised as
     * the same anchor already on file, not as a new one.
     */
    @Test
    void attachingTheSameAnchorValueUnderADifferentTypeIsIdempotentAndPerformsNoSecondWrite() {
        Project project = service.register("arknet", pathAnchor("/home/fred/arknet"), null, null, null, null);
        int writesAfterRegister = registry.writeCount();

        Project attached = service.attach(project.id(), new Anchor("/home/fred/arknet", AnchorType.URL));

        assertEquals(project, attached);
        assertEquals(writesAfterRegister, registry.writeCount());
    }

    @Test
    void attachingAnAnchorAlreadyOwnedByAnotherProjectThrows() {
        Project a = service.register("project-a", pathAnchor("/home/fred/a"), null, null, null, null);
        Project b = service.register("project-b", pathAnchor("/home/fred/b"), null, null, null, null);

        AnchorAlreadyRegisteredException ex = assertThrows(AnchorAlreadyRegisteredException.class,
                () -> service.attach(b.id(), pathAnchor("/home/fred/a")));

        assertEquals(a.id(), ex.owner());
    }

    @Test
    void attachOnAnUnregisteredProjectThrows() {
        assertThrows(ProjectNotFoundException.class,
                () -> service.attach(new ProjectId(UUID.randomUUID().toString()), pathAnchor("/home/fred/ghost")));
    }

    @Test
    void renameChangesTheLabelKeepsTheAnchorsAndKeepsTheIdentityStable() {
        Project project = service.register("arknet", pathAnchor("/home/fred/arknet"), null, null, null, null);

        Project renamed = service.rename(project.id(), "arknet-renamed");

        assertEquals("arknet-renamed", renamed.label());
        assertEquals(project.id(), renamed.id());
        assertEquals(project.anchors(), renamed.anchors());
    }

    @Test
    void renameOnAnUnregisteredProjectThrows() {
        assertThrows(ProjectNotFoundException.class,
                () -> service.rename(new ProjectId(UUID.randomUUID().toString()), "ghost"));
    }

    @Test
    void renameToADuplicateLabelThrows() {
        Project a = service.register("project-a", pathAnchor("/home/fred/a"), null, null, null, null);
        service.register("project-b", pathAnchor("/home/fred/b"), null, null, null, null);

        DuplicateProjectLabelException ex = assertThrows(DuplicateProjectLabelException.class,
                () -> service.rename(a.id(), "project-b"));

        assertEquals("project-b", ex.label());
    }

    /**
     * Mirrors {@link #attachingTheSameAnchorTwiceIsIdempotentAndPerformsNoSecondWrite}: renaming to
     * the label the project already carries is documented as a no-op on {@link RenameProject}
     * itself, but nothing exercised it.
     */
    @Test
    void renamingToTheCurrentLabelIsIdempotentAndPerformsNoSecondWrite() {
        Project project = service.register("arknet", pathAnchor("/home/fred/arknet"), null, null, null, null);
        int writesAfterRegister = registry.writeCount();

        Project renamed = service.rename(project.id(), "arknet");

        assertEquals(project, renamed);
        assertEquals(writesAfterRegister, registry.writeCount());
    }

    @Test
    void everySuccessfulWriteAlsoWritesTheSelfDescription() {
        Project registered = service.register("arknet", pathAnchor("/home/fred/arknet"), null, null, null, null);
        assertEquals(registered, selfDescription.lastDescribed(registered.id()));

        Project attached = service.attach(registered.id(), pathAnchor("/home/fred/arknet-worktree"));
        assertEquals(attached, selfDescription.lastDescribed(registered.id()));

        Project renamed = service.rename(registered.id(), "arknet-renamed");
        assertEquals(renamed, selfDescription.lastDescribed(registered.id()));

        assertEquals(3, selfDescription.writeCount());
    }

    // --- adoption of datasets written before the registered-anchor model -----

    @Test
    void adoptRegistersTheExistingDatasetUnderItsOwnIdentity() {
        ProjectId existing = new ProjectId("arknet");
        datasets.with(existing);
        Anchor anchor = pathAnchor("/home/fred/DEV/arknet");

        Project adopted = service.adopt(existing, "arknet", anchor);

        assertEquals(existing, adopted.id(), "the dataset keeps its identity - nothing is migrated");
        assertEquals("arknet", adopted.label());
        assertEquals(List.of(anchor), adopted.anchors());
        assertEquals(adopted, service.resolve(anchor));
        assertEquals(adopted, selfDescription.lastDescribed(existing));
    }

    @Test
    void adoptRejectsADatasetThatDoesNotExist() {
        assertThrows(UnknownDatasetException.class,
                () -> service.adopt(new ProjectId("never-written"), "ghost", pathAnchor("/home/fred/ghost")));
        assertEquals(0, registry.writeCount(), "a rejected adoption writes nothing");
    }

    @Test
    void adoptRejectsADatasetSomeProjectAlreadyHolds() {
        ProjectId existing = new ProjectId("arknet");
        datasets.with(existing);
        service.adopt(existing, "arknet", pathAnchor("/home/fred/DEV/arknet"));

        assertThrows(DatasetAlreadyAdoptedException.class,
                () -> service.adopt(existing, "arknet-again", pathAnchor("/home/other/arknet")));
    }

    @Test
    void adoptRejectsAnAnchorThatAlreadyBelongsToAnotherProject() {
        Anchor taken = pathAnchor("/home/fred/DEV/arknet");
        service.register("arknet", taken, null, null, null, null);
        ProjectId existing = new ProjectId("other-dataset");
        datasets.with(existing);

        assertThrows(AnchorAlreadyRegisteredException.class,
                () -> service.adopt(existing, "other", taken));
    }

    /**
     * The list is what keeps a caller from having to guess a dataset id, so it must shrink as
     * adoption proceeds - otherwise it would keep offering datasets that are already claimed.
     */
    @Test
    void adoptableListsOnlyDatasetsNoProjectClaims() {
        datasets.with(new ProjectId("arknet")).with(new ProjectId("second-project"));

        assertEquals(List.of(new ProjectId("arknet"), new ProjectId("second-project")), service.adoptable());

        service.adopt(new ProjectId("arknet"), "arknet", pathAnchor("/home/fred/DEV/arknet"));

        assertEquals(List.of(new ProjectId("second-project")), service.adoptable());
    }

    /**
     * A project registered the ordinary way mints a fresh identity, which by construction names no
     * existing dataset - so it never appears as adoptable, and the two paths cannot collide.
     */
    @Test
    void aFreshlyRegisteredProjectIsNotAdoptable() {
        datasets.with(new ProjectId("arknet"));
        service.register("something-new", pathAnchor("/home/fred/new"), null, null, null, null);

        assertEquals(List.of(new ProjectId("arknet")), service.adoptable());
    }

    @Test
    void projectRejectsAnEmptyAnchorList() {
        ProjectId id = new ProjectId(UUID.randomUUID().toString());

        assertThrows(IllegalArgumentException.class, () -> new Project(id, "arknet", List.of()));
    }

    /**
     * The retry loop in {@link ProjectService#updateWithOptimisticRetry} must stay invisible to a
     * well-formed caller: a repository whose first {@code compareAndUpdate} reports a stale
     * concurrency token (as if a concurrent writer had committed in between) still lets the call
     * succeed once the service re-reads and retries.
     */
    @Test
    void aStaleCompareAndUpdateOnTheFirstAttemptIsRetriedTransparently() {
        Project project = service.register("arknet", pathAnchor("/home/fred/arknet"), null, null, null, null);
        ProjectService retryingService =
                new ProjectService(new ConflictsOnCompareAndUpdateRegistry(registry, 1), selfDescription, datasets, projectDatasets);

        Project attached = retryingService.attach(project.id(), pathAnchor("/home/fred/arknet-worktree"));

        assertEquals(2, attached.anchors().size());
        assertEquals(2, registry.findById(project.id()).orElseThrow().anchors().size());
    }

    /**
     * The {@code attach} counterpart of {@link #anUnattributedRegistrationConflictThatNeverClearsIsRethrownAfterTheRetryBudgetIsSpent}:
     * {@link ProjectService#updateWithOptimisticRetry}'s bound must eventually give up and surface
     * {@link StaleProjectException} rather than looping forever - {@code register}'s exhaustion
     * path was tested, this read-modify-write path was not.
     */
    @Test
    void aStaleCompareAndUpdateThatNeverClearsOnAttachIsRethrownAfterTheRetryBudgetIsSpent() {
        Project project = service.register("arknet", pathAnchor("/home/fred/arknet"), null, null, null, null);
        int writesAfterRegister = registry.writeCount();
        ProjectService retryingService = new ProjectService(
                new ConflictsOnCompareAndUpdateRegistry(registry, Integer.MAX_VALUE), selfDescription, datasets, projectDatasets);

        assertThrows(StaleProjectException.class,
                () -> retryingService.attach(project.id(), pathAnchor("/home/fred/arknet-worktree")));
        assertEquals(writesAfterRegister, registry.writeCount(), "an exhausted retry must not have written anything");
    }

    /** The {@code rename} counterpart of {@link #aStaleCompareAndUpdateThatNeverClearsOnAttachIsRethrownAfterTheRetryBudgetIsSpent}. */
    @Test
    void aStaleCompareAndUpdateThatNeverClearsOnRenameIsRethrownAfterTheRetryBudgetIsSpent() {
        Project project = service.register("arknet", pathAnchor("/home/fred/arknet"), null, null, null, null);
        int writesAfterRegister = registry.writeCount();
        ProjectService retryingService = new ProjectService(
                new ConflictsOnCompareAndUpdateRegistry(registry, Integer.MAX_VALUE), selfDescription, datasets, projectDatasets);

        assertThrows(StaleProjectException.class, () -> retryingService.rename(project.id(), "arknet-renamed"));
        assertEquals(writesAfterRegister, registry.writeCount(), "an exhausted retry must not have written anything");
        assertEquals("arknet", registry.findById(project.id()).orElseThrow().label(),
                "the loser's label must not have applied");
    }

    // --- ProjectService#update (targeted description/defaultLanguage patch) --

    /**
     * {@link ProjectService#update}'s no-op guard, documented on the method itself but never
     * exercised: a call with both {@code description} and {@code defaultLanguage} {@code null}
     * must return the project's current state without consulting the registry's write path at
     * all - no revision, no moved head, so an empty patch never hands a concurrent writer a
     * spurious conflict.
     */
    @Test
    void updateWithNoFieldsIsANoOpAndPerformsNoWrite() {
        Project project = service.register("arknet", pathAnchor("/home/fred/arknet"), null, null, null, null);
        int writesAfterRegister = registry.writeCount();

        Project unchanged = service.update(project.id(), null, null, null, null);

        assertEquals(project, unchanged);
        assertEquals(writesAfterRegister, registry.writeCount());
    }

    // --- the maintained language set (kogn-io/arknet#412) -------------------

    @Test
    void registerStoresTheMaintainedLanguageSetCanonicalizedAndInTheStatedOrder() {
        Project project = service.register("arknet", pathAnchor("/home/fred/arknet"), null, null, "de",
                List.of("DE", "en"));

        assertEquals(List.of("de", "en"), project.maintainedLanguages());
        assertEquals(List.of("de", "en"), registry.findById(project.id()).orElseThrow().maintainedLanguages(),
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
                        + "neither a project nor a spent identity behind");
        assertTrue(registry.findAll().isEmpty());
    }

    @Test
    void updateReplacesTheMaintainedSetWholesaleRatherThanMergingIntoIt() {
        Project project = service.register("arknet", pathAnchor("/home/fred/arknet"), null, null, "de",
                List.of("de", "en"));

        Project updated = service.update(project.id(), null, null, null, List.of("de"));

        assertEquals(List.of("de"), updated.maintainedLanguages(),
                "a set is corrected by stating it, not by amending one member of it");
    }

    @Test
    void updateWithAnEmptyListRemovesTheSetWhileOmittingItLeavesItAlone() {
        Project project = service.register("arknet", pathAnchor("/home/fred/arknet"), null, null, "de",
                List.of("de", "en"));

        Project untouched = service.update(project.id(), "a description", "en", null, null);
        assertEquals(List.of("de", "en"), untouched.maintainedLanguages(),
                "omission means 'leave alone' for this argument as for every other one");

        Project cleared = service.update(project.id(), null, null, null, List.of());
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
        Project project = service.register("arknet", pathAnchor("/home/fred/arknet"), null, null, "de",
                List.of("de", "en"));
        int writesAfterRegister = registry.writeCount();

        assertThrows(DefaultLanguageNotMaintainedException.class,
                () -> service.update(project.id(), null, null, "fr", null));

        assertEquals(writesAfterRegister, registry.writeCount(), "a refused update must write nothing");
        assertEquals("de", registry.findById(project.id()).orElseThrow().defaultLanguage());
    }

    /** The mirror image of the test above: the set moves out from under an untouched default language. */
    @Test
    void updateRefusesAMaintainedSetThatWouldNoLongerHoldTheUntouchedDefaultLanguage() {
        Project project = service.register("arknet", pathAnchor("/home/fred/arknet"), null, null, "de",
                List.of("de", "en"));
        int writesAfterRegister = registry.writeCount();

        assertThrows(DefaultLanguageNotMaintainedException.class,
                () -> service.update(project.id(), null, null, null, List.of("en", "fr")));

        assertEquals(writesAfterRegister, registry.writeCount());
        assertEquals(List.of("de", "en"), registry.findById(project.id()).orElseThrow().maintainedLanguages());
    }

    @Test
    void updateAcceptsBothHalvesMovingTogetherInOneCall() {
        Project project = service.register("arknet", pathAnchor("/home/fred/arknet"), null, null, "de",
                List.of("de", "en"));

        Project updated = service.update(project.id(), null, null, "fr", List.of("fr", "en"));

        assertEquals("fr", updated.defaultLanguage());
        assertEquals(List.of("fr", "en"), updated.maintainedLanguages(),
                "the invariant is about the state the call leaves behind, so a pair that moves "
                        + "together never has to pass through an inconsistent intermediate step");
    }

    @Test
    void attachAndRenameCarryTheMaintainedSetForwardUntouched() {
        Project project = service.register("arknet", pathAnchor("/home/fred/arknet"), null, null, "de",
                List.of("de", "en"));

        service.attach(project.id(), pathAnchor("/home/fred/arknet-worktree"));
        Project renamed = service.rename(project.id(), "arknet-renamed");

        assertEquals(List.of("de", "en"), renamed.maintainedLanguages(),
                "neither writes the set, and the replace-by-identity write must not drop it either");
    }

    /**
     * The {@code update} counterpart of {@link #aStaleCompareAndUpdateOnTheFirstAttemptIsRetriedTransparently}:
     * {@link ProjectService#update} keeps its own retry loop around {@link
     * ProjectRegistry#updateAttributes} rather than reusing {@link
     * ProjectService#updateWithOptimisticRetry} (see {@code resource-engine-project/resource-engine-project/CLAUDE.md}), and
     * nothing exercised that loop.
     */
    @Test
    void aStaleUpdateAttributesOnTheFirstAttemptIsRetriedTransparently() {
        Project project = service.register("arknet", pathAnchor("/home/fred/arknet"), null, null, null, null);
        ProjectService retryingService =
                new ProjectService(new ConflictsOnUpdateAttributesRegistry(registry, 1), selfDescription, datasets, projectDatasets);

        Project updated = retryingService.update(project.id(), "Architecture + Knowledge Net", "en", null, null);

        assertEquals("Architecture + Knowledge Net", updated.description());
        assertEquals("Architecture + Knowledge Net",
                registry.findById(project.id()).orElseThrow().description());
    }

    /** The {@code update} counterpart of {@link #aStaleCompareAndUpdateThatNeverClearsOnAttachIsRethrownAfterTheRetryBudgetIsSpent}. */
    @Test
    void aStaleUpdateAttributesThatNeverClearsIsRethrownAfterTheRetryBudgetIsSpent() {
        Project project = service.register("arknet", pathAnchor("/home/fred/arknet"), null, null, null, null);
        int writesAfterRegister = registry.writeCount();
        ProjectService retryingService = new ProjectService(
                new ConflictsOnUpdateAttributesRegistry(registry, Integer.MAX_VALUE), selfDescription, datasets, projectDatasets);

        assertThrows(StaleProjectException.class,
                () -> retryingService.update(project.id(), "Architecture + Knowledge Net", "en", null, null));
        assertEquals(writesAfterRegister, registry.writeCount(), "an exhausted retry must not have written anything");
    }

    /**
     * Issue #67: {@link ProjectService#register}'s retry loop must stay invisible to a
     * well-formed caller too - mirroring the test above for the create path. A registry whose
     * first {@code register} call loses a real store commit conflict that neither uniqueness
     * guard could explain (see {@link UnattributedRegistrationConflictException}) still lets the
     * call succeed once the service retries the very same, already-minted candidate.
     */
    @Test
    void anUnattributedRegistrationConflictOnTheFirstAttemptIsRetriedTransparently() {
        ProjectService retryingService =
                new ProjectService(new ConflictsOnRegisterRegistry(registry, 1), selfDescription, datasets, projectDatasets);

        Project project = retryingService.register("arknet", pathAnchor("/home/fred/arknet"), null, null, null, null);

        assertEquals("arknet", project.label());
        assertEquals(1, registry.writeCount(), "the retry must apply the same candidate exactly once");
    }

    /**
     * The retry bound must eventually give up and surface the store's own signal rather than
     * looping forever - the same contract {@link StaleProjectException} gives
     * {@link ProjectService#updateWithOptimisticRetry}.
     */
    @Test
    void anUnattributedRegistrationConflictThatNeverClearsIsRethrownAfterTheRetryBudgetIsSpent() {
        ProjectService retryingService = new ProjectService(
                new ConflictsOnRegisterRegistry(registry, Integer.MAX_VALUE), selfDescription, datasets, projectDatasets);

        assertThrows(UnattributedRegistrationConflictException.class,
                () -> retryingService.register("arknet", pathAnchor("/home/fred/arknet"), null, null, null, null));
        assertEquals(0, registry.writeCount(), "an exhausted retry must not have written anything");
    }

    /**
     * Issue #174: {@link ProjectService#adopt} must retry an unattributed registration conflict
     * the same way {@link ProjectService#register} does (see
     * {@link #anUnattributedRegistrationConflictOnTheFirstAttemptIsRetriedTransparently} for the
     * register-path counterpart) - the registry write can still lose a store commit conflict to a
     * writer that does not take the project lock (an entry for the same dataset written outside
     * the service, or, depending on the store, a registry write for another project), and that
     * first attempt surfaces this residual signal even though no uniqueness guard was violated.
     */
    @Test
    void anUnattributedRegistrationConflictOnTheFirstAdoptAttemptIsRetriedTransparently() {
        ProjectId existing = new ProjectId("arknet");
        datasets.with(existing);
        ProjectService retryingService =
                new ProjectService(new ConflictsOnRegisterRegistry(registry, 1), selfDescription, datasets, projectDatasets);

        Project adopted = retryingService.adopt(existing, "arknet", pathAnchor("/home/fred/DEV/arknet"));

        assertEquals(existing, adopted.id());
        assertEquals(1, registry.writeCount(), "the retry must apply the same candidate exactly once");
    }

    /** The adopt-path counterpart of {@link #anUnattributedRegistrationConflictThatNeverClearsIsRethrownAfterTheRetryBudgetIsSpent}. */
    @Test
    void anUnattributedRegistrationConflictThatNeverClearsOnAdoptIsRethrownAfterTheRetryBudgetIsSpent() {
        ProjectId existing = new ProjectId("arknet");
        datasets.with(existing);
        ProjectService retryingService = new ProjectService(
                new ConflictsOnRegisterRegistry(registry, Integer.MAX_VALUE), selfDescription, datasets, projectDatasets);

        assertThrows(UnattributedRegistrationConflictException.class,
                () -> retryingService.adopt(existing, "arknet", pathAnchor("/home/fred/DEV/arknet")));
        assertEquals(0, registry.writeCount(), "an exhausted retry must not have written anything");
    }

    /**
     * Unlike {@code register}'s freshly minted identity, an adopt candidate's {@code datasetId}
     * is caller-chosen and can already be claimed by a registry entry written outside the project
     * lock (another service instance or a direct registry caller; two {@code adopt} calls through
     * one service are serialised and the second gets {@code DatasetAlreadyAdoptedException}) by the
     * time a retried write observes it - the retry above must not swallow that real,
     * well-attributed collision as if it were the residual, unattributed case.
     */
    @Test
    void aGenuineIdentityCollisionOnAdoptIsNotRetriedAndPropagatesTheAttributedException() {
        ProjectId existing = new ProjectId("arknet");
        datasets.with(existing);
        ProjectService retryingService = new ProjectService(
                new ClaimedOutsideTheLockRegistry(registry), selfDescription, datasets, projectDatasets);

        assertThrows(ResourceAlreadyExistsException.class,
                () -> retryingService.adopt(existing, "arknet", pathAnchor("/home/fred/DEV/arknet")));
    }

    /** The backup is the dataset port's: the service hands the stream through for the named project. */
    @Test
    void exportWritesTheNamedProjectsDatasetThroughTheDatasetPort() {
        ByteArrayOutputStream out = new ByteArrayOutputStream();

        service.export(new ProjectId("export-me"), out);

        assertEquals("# backup of export-me\n", out.toString(StandardCharsets.UTF_8));
    }

    @Test
    void exportRejectsAMissingProjectOrStream() {
        assertThrows(NullPointerException.class, () -> service.export(null, new ByteArrayOutputStream()));
        assertThrows(NullPointerException.class, () -> service.export(new ProjectId("export-me"), null));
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
     * transient conflict that {@link ProjectService#updateWithOptimisticRetry} absorbs,
     * {@link Integer#MAX_VALUE} reproduces sustained contention that exhausts the retry budget.
     */
    private static final class ConflictsOnCompareAndUpdateRegistry implements ProjectRegistry {

        private final ProjectRegistry delegate;
        private final int failuresBeforeSuccess;
        private int attempts;

        ConflictsOnCompareAndUpdateRegistry(ProjectRegistry delegate, int failuresBeforeSuccess) {
            this.delegate = delegate;
            this.failuresBeforeSuccess = failuresBeforeSuccess;
        }

        @Override
        public void register(Project project, String description, String descriptionLanguage,
                String defaultLanguage, List<String> maintainedLanguages) {
            delegate.register(project, description, descriptionLanguage, defaultLanguage, maintainedLanguages);
        }

        @Override
        public Optional<Project> findByAnchor(Anchor anchor) {
            return delegate.findByAnchor(anchor);
        }

        @Override
        public Optional<Project> findById(ProjectId id) {
            return delegate.findById(id);
        }

        @Override
        public List<Project> findAll() {
            return delegate.findAll();
        }

        @Override
        public Optional<CurrentProject> findCurrentById(ProjectId id) {
            return delegate.findCurrentById(id);
        }

        @Override
        public void compareAndUpdate(RevisionToken expectedHead, Project project) {
            attempts++;
            if (attempts <= failuresBeforeSuccess) {
                throw new StaleProjectException(project.id());
            }
            delegate.compareAndUpdate(expectedHead, project);
        }

        @Override
        public Project updateAttributes(ProjectId projectId, RevisionToken expectedHead, String description,
                String descriptionLanguage, String defaultLanguage, List<String> maintainedLanguages) {
            return delegate.updateAttributes(projectId, expectedHead, description, descriptionLanguage,
                    defaultLanguage, maintainedLanguages);
        }

        @Override
        public void delete(ProjectId projectId) {
            delegate.delete(projectId);
        }
    }

    /**
     * Decorator that reports a stale concurrency token on the first {@code failuresBeforeSuccess}
     * {@link #updateAttributes} calls, then delegates every subsequent call unchanged - the
     * {@code update} counterpart of {@link ConflictsOnCompareAndUpdateRegistry}, reproducing a
     * concurrent writer's commit landing between {@link ProjectService#update}'s read and its own
     * write to {@link ProjectRegistry#updateAttributes}, without relying on real threads or timing.
     */
    private static final class ConflictsOnUpdateAttributesRegistry implements ProjectRegistry {

        private final ProjectRegistry delegate;
        private final int failuresBeforeSuccess;
        private int attempts;

        ConflictsOnUpdateAttributesRegistry(ProjectRegistry delegate, int failuresBeforeSuccess) {
            this.delegate = delegate;
            this.failuresBeforeSuccess = failuresBeforeSuccess;
        }

        @Override
        public void register(Project project, String description, String descriptionLanguage,
                String defaultLanguage, List<String> maintainedLanguages) {
            delegate.register(project, description, descriptionLanguage, defaultLanguage, maintainedLanguages);
        }

        @Override
        public Optional<Project> findByAnchor(Anchor anchor) {
            return delegate.findByAnchor(anchor);
        }

        @Override
        public Optional<Project> findById(ProjectId id) {
            return delegate.findById(id);
        }

        @Override
        public List<Project> findAll() {
            return delegate.findAll();
        }

        @Override
        public Optional<CurrentProject> findCurrentById(ProjectId id) {
            return delegate.findCurrentById(id);
        }

        @Override
        public void compareAndUpdate(RevisionToken expectedHead, Project project) {
            delegate.compareAndUpdate(expectedHead, project);
        }

        @Override
        public Project updateAttributes(ProjectId projectId, RevisionToken expectedHead, String description,
                String descriptionLanguage, String defaultLanguage, List<String> maintainedLanguages) {
            attempts++;
            if (attempts <= failuresBeforeSuccess) {
                throw new StaleProjectException(projectId);
            }
            return delegate.updateAttributes(projectId, expectedHead, description, descriptionLanguage,
                    defaultLanguage, maintainedLanguages);
        }

        @Override
        public void delete(ProjectId projectId) {
            delegate.delete(projectId);
        }
    }

    /**
     * Decorator that reports an {@link UnattributedRegistrationConflictException} on the first
     * {@code failuresBeforeSuccess} {@link #register} calls, then delegates every subsequent call
     * unchanged - deterministically reproducing a lost store commit conflict that neither
     * uniqueness guard could explain (issue #67), without relying on a real store's
     * {@code SERIALIZABLE} detection or real threads.
     */
    private static final class ConflictsOnRegisterRegistry implements ProjectRegistry {

        private final ProjectRegistry delegate;
        private final int failuresBeforeSuccess;
        private int attempts;

        ConflictsOnRegisterRegistry(ProjectRegistry delegate, int failuresBeforeSuccess) {
            this.delegate = delegate;
            this.failuresBeforeSuccess = failuresBeforeSuccess;
        }

        @Override
        public void register(Project project, String description, String descriptionLanguage,
                String defaultLanguage, List<String> maintainedLanguages) {
            attempts++;
            if (attempts <= failuresBeforeSuccess) {
                throw new UnattributedRegistrationConflictException(new RuntimeException("lost the commit"));
            }
            delegate.register(project, description, descriptionLanguage, defaultLanguage, maintainedLanguages);
        }

        @Override
        public Optional<Project> findByAnchor(Anchor anchor) {
            return delegate.findByAnchor(anchor);
        }

        @Override
        public Optional<Project> findById(ProjectId id) {
            return delegate.findById(id);
        }

        @Override
        public List<Project> findAll() {
            return delegate.findAll();
        }

        @Override
        public Optional<CurrentProject> findCurrentById(ProjectId id) {
            return delegate.findCurrentById(id);
        }

        @Override
        public void compareAndUpdate(RevisionToken expectedHead, Project project) {
            delegate.compareAndUpdate(expectedHead, project);
        }

        @Override
        public Project updateAttributes(ProjectId projectId, RevisionToken expectedHead, String description,
                String descriptionLanguage, String defaultLanguage, List<String> maintainedLanguages) {
            return delegate.updateAttributes(projectId, expectedHead, description, descriptionLanguage,
                    defaultLanguage, maintainedLanguages);
        }

        @Override
        public void delete(ProjectId projectId) {
            delegate.delete(projectId);
        }
    }

    /**
     * Decorator that reports {@link ResourceAlreadyExistsException} on every {@link #register}
     * call, as the funnel's own synchronous identity guard would once a writer outside the project
     * lock has already committed an entry for the same dataset - unlike {@link ConflictsOnRegisterRegistry}, this is a
     * genuine, well-attributed collision that {@link ProjectService#registerRetryingOnUnattributedConflict}
     * must not catch and retry past.
     */
    private static final class ClaimedOutsideTheLockRegistry implements ProjectRegistry {

        private final ProjectRegistry delegate;

        ClaimedOutsideTheLockRegistry(ProjectRegistry delegate) {
            this.delegate = delegate;
        }

        @Override
        public void register(Project project, String description, String descriptionLanguage,
                String defaultLanguage, List<String> maintainedLanguages) {
            throw new ResourceAlreadyExistsException(project.id());
        }

        @Override
        public Optional<Project> findByAnchor(Anchor anchor) {
            return delegate.findByAnchor(anchor);
        }

        @Override
        public Optional<Project> findById(ProjectId id) {
            return delegate.findById(id);
        }

        @Override
        public List<Project> findAll() {
            return delegate.findAll();
        }

        @Override
        public Optional<CurrentProject> findCurrentById(ProjectId id) {
            return delegate.findCurrentById(id);
        }

        @Override
        public void compareAndUpdate(RevisionToken expectedHead, Project project) {
            delegate.compareAndUpdate(expectedHead, project);
        }

        @Override
        public Project updateAttributes(ProjectId projectId, RevisionToken expectedHead, String description,
                String descriptionLanguage, String defaultLanguage, List<String> maintainedLanguages) {
            return delegate.updateAttributes(projectId, expectedHead, description, descriptionLanguage,
                    defaultLanguage, maintainedLanguages);
        }

        @Override
        public void delete(ProjectId projectId) {
            delegate.delete(projectId);
        }
    }
}
