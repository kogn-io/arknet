// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package io.kogn.resourceengine.dataset.application;

import java.io.OutputStream;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Supplier;
import java.util.function.UnaryOperator;
import java.util.stream.Collectors;

import io.kogn.resourceengine.dataset.application.port.in.AdoptDataset;
import io.kogn.resourceengine.dataset.application.port.in.AttachAnchor;
import io.kogn.resourceengine.dataset.application.port.in.DeleteDataset;
import io.kogn.resourceengine.dataset.application.port.in.ExportDataset;
import io.kogn.resourceengine.dataset.application.port.in.FindDataset;
import io.kogn.resourceengine.dataset.application.port.in.ListAdoptableDatasets;
import io.kogn.resourceengine.dataset.application.port.in.ListDatasets;
import io.kogn.resourceengine.dataset.application.port.in.RegisterDataset;
import io.kogn.resourceengine.dataset.application.port.in.RenameDataset;
import io.kogn.resourceengine.dataset.application.port.in.ResolveDataset;
import io.kogn.resourceengine.dataset.application.port.in.UpdateDataset;
import io.kogn.resourceengine.dataset.application.port.out.DatasetInventory;
import io.kogn.resourceengine.dataset.application.port.out.DatasetContents;
import io.kogn.resourceengine.dataset.application.port.out.DatasetRegistry;
import io.kogn.resourceengine.dataset.application.port.out.DatasetSelfDescription;
import io.kogn.resourceengine.dataset.domain.Anchor;
import io.kogn.resourceengine.dataset.domain.AnchorAlreadyRegisteredException;
import io.kogn.resourceengine.dataset.domain.DatasetAlreadyAdoptedException;
import io.kogn.resourceengine.dataset.domain.OwnDatasetDeletionException;
import io.kogn.resourceengine.dataset.domain.Dataset;
import io.kogn.resourceengine.kernel.DatasetKey;
import io.kogn.resourceengine.dataset.domain.DatasetRetainedException;
import io.kogn.resourceengine.dataset.domain.DatasetNotRegisteredException;
import io.kogn.resourceengine.dataset.domain.ResourceAlreadyExistsException;
import io.kogn.resourceengine.dataset.domain.StaleDatasetException;
import io.kogn.resourceengine.dataset.domain.UnattributedRegistrationConflictException;
import io.kogn.resourceengine.dataset.domain.UnconfirmedDatasetDeletionException;
import io.kogn.resourceengine.dataset.domain.UnknownAnchorException;
import io.kogn.resourceengine.dataset.domain.UnknownDatasetException;
import io.kogn.resourceengine.dataset.domain.UnknownDatasetReferenceException;

/**
 * Application service implementing the dataset use cases.
 *
 * <p>This is the policy seat of the hexagon: it drives the {@link DatasetRegistry} and
 * {@link DatasetSelfDescription} driven ports. The component is wired as a plain object
 * (constructor injection) by the composition root; there are deliberately no framework
 * annotations here.</p>
 *
 * <p><strong>Identity is minted here, not via a {@code ResourceIdFactory}.</strong> Every other
 * bounded context's application service mints its aggregate's identity through the shared-kernel
 * {@code ResourceIdFactory}, which produces a subject IRI under the base the application names
 * (ADR-76) - an identity meant to live <em>inside</em> a dataset. A
 * {@link DatasetKey} instead becomes a dataset id; minting it via that
 * factory would tie a dataset's identity to the id scheme of resources that live inside
 * datasets, which is the wrong direction of dependency for something that has to exist before
 * the dataset it names does. This service therefore mints a plain {@link UUID} directly.</p>
 *
 * <p><strong>Policy.</strong> {@link #register} rejects an anchor that already belongs to a
 * dataset before minting anything, so a caller who mistakenly tries to register an already-known
 * anchor never wastes a fresh identity on a rejected write. {@link #attach} and {@link #rename}
 * are both idempotent no-ops when the requested change is already true (the anchor is already
 * attached; the label is already the requested one) - the usual "a change that is already true is a no-op" rule. Every
 * write that actually changes the registry - a fresh registration, an attached anchor, a rename -
 * is followed by writing the dataset's self-description into the dataset itself
 * ({@link DatasetSelfDescription#describe}), in that order: the registry is
 * where a duplicate anchor or label is caught, so it must run first.</p>
 *
 * <p><strong>The two language fields are a pair, and this service is where the pair is kept
 * consistent.</strong> {@code arkprj:defaultLanguage} (a fallback) and {@code
 * arkprj:maintainedLanguage} (a commitment) are written through two different out-port methods and
 * can each move on its own, so neither the domain record nor the out-adapter is in a position to
 * see both sides of the resulting state. {@link #register} and {@link #update} therefore evaluate
 * {@link Dataset#requireDefaultLanguageMaintained} against the state the call would leave behind -
 * for {@link #update} that means after merging the omitted arguments with what was just read, and
 * re-evaluated on every optimistic retry.</p>
 *
 * <p><strong>Concurrency.</strong> {@link #attach} and {@link #rename} both read-modify-write via
 * {@link DatasetRegistry#findCurrentById}/{@link DatasetRegistry#compareAndUpdate} and retry the
 * whole round trip against a fresh read whenever a concurrent writer commits in between - see
 * {@link #updateWithOptimisticRetry}, a compare-and-set retry loop.
 * Neither race is visible to a well-formed caller; only sustained, pathological
 * contention on the very same dataset surfaces as {@link StaleDatasetException}. {@link #register}
 * and {@link #adopt} are both creates, not a read-modify-write, so neither needs a fresh read to
 * retry: a real store commit conflict neither uniqueness guard can explain
 * ({@link UnattributedRegistrationConflictException}) is retried against the very same,
 * already-built candidate via {@link #registerRetryingOnUnattributedConflict} - see that
 * exception's javadoc for why repeating the identical write is honest here. Unlike
 * {@link #register}'s freshly minted identity, {@link #adopt}'s {@code datasetKey} is caller-chosen
 * and could already be claimed by a registry entry written outside this service's lock; a retry
 * does not paper over that, it only converts an ambiguous, unattributed conflict into a
 * definitive answer - either the retry succeeds because nothing really collided, or the registry's
 * own synchronous identity guard now sees the winner's committed write and rejects the retry with a
 * well-attributed {@link ResourceAlreadyExistsException} instead of leaving the caller with a raw
 * commit-conflict signal it cannot act on (issue #174). Only sustained, pathological contention
 * surfaces {@link UnattributedRegistrationConflictException} itself to the caller.</p>
 *
 * <p><strong>Registry write and self-description commit as one unit per dataset.</strong> A
 * {@link DatasetRegistry} write (a fresh registration, an attached anchor, a rename) and the
 * {@link DatasetSelfDescription#describe} call that follows it are not one transaction - the
 * registry lives in the registry dataset, the self-description in the dataset itself (issue
 * #173). Left unguarded, two overlapping calls against the <em>same</em> {@link DatasetKey} could
 * commit their registry writes in one order but their {@code describe} calls in the other, letting
 * a stale {@code describe} land after a fresher one and overwrite it - not mere staleness the next
 * write would heal, but an active regression the next write could just as easily hide again.
 * {@link #withDatasetLock} closes that window by serialising "read/compare-and-update plus
 * describe" into one atomic unit per {@link DatasetKey}; different datasets still run fully in
 * parallel.</p>
 */
public class DatasetService
        implements RegisterDataset, AdoptDataset, AttachAnchor, RenameDataset, ListDatasets,
        ListAdoptableDatasets, ResolveDataset, FindDataset, UpdateDataset, DeleteDataset, ExportDataset {

    /**
     * Bound shared by {@link #updateWithOptimisticRetry} and {@link #register}'s retry loop: the
     * races both guard against - two callers read-modify-writing the same dataset, or a fresh
     * registration losing an unattributable store commit conflict - are resolved by a single retry
     * in the overwhelming majority of cases; this bound only exists so pathological, sustained
     * contention fails loudly instead of looping forever.
     */
    private static final int MAX_RETRY_ATTEMPTS = 20;

    private final DatasetRegistry registry;
    private final DatasetSelfDescription selfDescription;
    private final DatasetInventory inventory;
    private final DatasetContents contents;

    /**
     * One monitor per {@link DatasetKey} that {@link #withDatasetLock} was ever called for in this
     * JVM. Grows for the lifetime of the process: by one fresh id per {@link #register} call that
     * gets past its language and anchor checks (a call rejected there never takes the lock), and
     * by every distinct id {@link #adopt}, {@link #update}, {@link #attach} and {@link #rename} are
     * called with - including one that names no dataset, since these calls take the lock before
     * they check that the id exists. {@link #delete} adds no such entry: it locks only an id it
     * has already resolved to a registered dataset or an existing unregistered dataset. Entries
     * are never pruned: removing one while another caller holds or waits on its monitor would let
     * a third caller obtain a fresh monitor through {@code computeIfAbsent} and run unserialised
     * alongside it; each entry is one small object, so the map is left to grow.
     */
    private final ConcurrentHashMap<DatasetKey, Object> datasetLocks = new ConcurrentHashMap<>();

    /**
     * Creates the service.
     *
     * @param registry        the driven registry port (must not be {@code null})
     * @param selfDescription the driven self-description port (must not be {@code null})
     * @param inventory       the driven inventory of datasets present in the store, consulted by
     *                        {@link #adopt}, {@link #adoptable} and {@link #delete} (must not be
     *                        {@code null})
     * @param contents        the driven port that inspects and removes a dataset itself,
     *                        consulted only by {@link #delete} (must not be {@code null})
     */
    public DatasetService(DatasetRegistry registry, DatasetSelfDescription selfDescription,
            DatasetInventory inventory, DatasetContents contents) {
        this.registry = Objects.requireNonNull(registry, "registry");
        this.selfDescription = Objects.requireNonNull(selfDescription, "selfDescription");
        this.inventory = Objects.requireNonNull(inventory, "inventory");
        this.contents = Objects.requireNonNull(contents, "contents");
    }

    @Override
    public Dataset register(String label, Anchor anchor, String description, String descriptionLanguage,
            String defaultLanguage, List<String> maintainedLanguages) {
        Objects.requireNonNull(label, "label");
        Objects.requireNonNull(anchor, "anchor");
        List<String> languages = Dataset.canonicalLanguages(maintainedLanguages);
        Dataset.requireDefaultLanguageMaintained(defaultLanguage, languages);
        // Checked before minting anything: an anchor that already belongs to a dataset must
        // reject the write without spending a fresh identity, and the registry - not this
        // client-side check - remains the final authority against a race with a concurrent
        // registration of the same anchor (the out-adapter re-checks under its own write gate).
        Optional<Dataset> existingOwner = registry.findByAnchor(anchor);
        if (existingOwner.isPresent()) {
            throw new AnchorAlreadyRegisteredException(anchor, existingOwner.get().id());
        }
        DatasetKey id = new DatasetKey(UUID.randomUUID().toString());
        Dataset dataset = new Dataset(id, label, List.of(anchor));
        // The registry write below carries description/descriptionLanguage/defaultLanguage/
        // maintainedLanguages as their own parameters (see
        // registerRetryingOnUnattributedConflict), not through `dataset` itself - but the
        // caller-visible result should reflect what was actually written, so it is built with
        // them included here.
        Dataset resultingDataset =
                new Dataset(id, label, List.of(anchor), description, defaultLanguage, languages);
        return withDatasetLock(id, () -> {
            registerRetryingOnUnattributedConflict(dataset, description, descriptionLanguage, defaultLanguage,
                    languages);
            selfDescription.describe(resultingDataset);
            return resultingDataset;
        });
    }

    /**
     * {@inheritDoc}
     *
     * <p>The three guards run in this order for a reason. The dataset must exist, or the caller
     * would end up with a registration pointing at nothing and would take the empty dataset it then
     * writes into for its recovered model. It must be unclaimed, or two datasets would share one
     * body of data. Only then is the anchor checked - the registry re-checks it under its own write
     * gate anyway, so this earlier check is for the message's sake, not for correctness.</p>
     *
     * <p>Note what is <em>not</em> checked: whether the dataset actually holds anything. An empty
     * one is adoptable, because the alternative is worse - a dataset whose data was legitimately
     * deleted, or a dataset created moments ago by a failed call, would otherwise be unreachable
     * with no way to say so.</p>
     *
     * <p><strong>The guards run under the dataset lock</strong>, so an overlapping {@link #delete}
     * of the same dataset cannot remove it between guard and registry write and leave a registered
     * dataset without a model. The same lock serialises two adopters of the same dataset: the
     * second one sees the first one's registration and gets {@link DatasetAlreadyAdoptedException}.
     * The registry write still goes through {@link #registerRetryingOnUnattributedConflict}
     * (issue #174), because the lock only orders writers that take it: a registry entry for the
     * same {@code datasetKey} written outside this service's lock still surfaces as an unattributed
     * commit conflict, and a registry write for another dataset lands in the same registry dataset
     * and may conflict with this one, depending on the store behind the port.</p>
     *
     * @throws io.kogn.resourceengine.dataset.domain.ResourceAlreadyExistsException only if a registry entry
     *                                        for {@code datasetKey} was written outside this
     *                                        service's lock between the guard and the write
     */
    @Override
    public Dataset adopt(DatasetKey datasetKey, String label, Anchor anchor) {
        Objects.requireNonNull(datasetKey, "datasetKey");
        Objects.requireNonNull(label, "label");
        Objects.requireNonNull(anchor, "anchor");
        Dataset dataset = new Dataset(datasetKey, label, List.of(anchor));
        return withDatasetLock(datasetKey, () -> {
            if (!inventory.existingDatasets().contains(datasetKey)) {
                throw new UnknownDatasetException(datasetKey);
            }
            Optional<Dataset> alreadyAdopted = registry.findById(datasetKey);
            if (alreadyAdopted.isPresent()) {
                throw new DatasetAlreadyAdoptedException(datasetKey, alreadyAdopted.get().label());
            }
            Optional<Dataset> anchorOwner = registry.findByAnchor(anchor);
            if (anchorOwner.isPresent()) {
                throw new AnchorAlreadyRegisteredException(anchor, anchorOwner.get().id());
            }
            registerRetryingOnUnattributedConflict(dataset, null, null, null, List.of());
            selfDescription.describe(dataset);
            return dataset;
        });
    }

    @Override
    public List<DatasetKey> adoptable() {
        Set<DatasetKey> registered = registry.findAll().stream().map(Dataset::id).collect(Collectors.toSet());
        return inventory.existingDatasets().stream()
                .filter(id -> !registered.contains(id))
                .sorted(Comparator.comparing(DatasetKey::value))
                .toList();
    }

    @Override
    public Dataset attach(DatasetKey datasetKey, Anchor anchor) {
        Objects.requireNonNull(datasetKey, "datasetKey");
        Objects.requireNonNull(anchor, "anchor");
        return updateWithOptimisticRetry(datasetKey, current -> {
            if (current.anchors().contains(anchor)) {
                return current;
            }
            Optional<Dataset> existingOwner = registry.findByAnchor(anchor);
            if (existingOwner.isPresent() && !existingOwner.get().id().equals(datasetKey)) {
                throw new AnchorAlreadyRegisteredException(anchor, existingOwner.get().id());
            }
            List<Anchor> extended = new ArrayList<>(current.anchors());
            extended.add(anchor);
            // description/defaultLanguage/maintainedLanguages carried forward unchanged: attach()
            // never touches them, and the registry's compareAndUpdate write never re-serialises
            // them either way (see KognioRdfDatasetRegistry) - explicit here so equals()-based
            // no-op detection and the returned Dataset both still reflect them faithfully.
            return new Dataset(current.id(), current.label(), extended, current.description(),
                    current.defaultLanguage(), current.maintainedLanguages());
        });
    }

    @Override
    public Dataset rename(DatasetKey datasetKey, String newLabel) {
        Objects.requireNonNull(datasetKey, "datasetKey");
        Objects.requireNonNull(newLabel, "newLabel");
        return updateWithOptimisticRetry(datasetKey,
                current -> current.label().equals(newLabel)
                        ? current
                        : new Dataset(current.id(), newLabel, current.anchors(), current.description(),
                                current.defaultLanguage(), current.maintainedLanguages()));
    }

    @Override
    public List<Dataset> list() {
        return registry.findAll();
    }

    @Override
    public Dataset resolve(Anchor anchor) {
        Objects.requireNonNull(anchor, "anchor");
        return registry.findByAnchor(anchor).orElseThrow(() -> new UnknownAnchorException(anchor));
    }

    @Override
    public Optional<Dataset> findById(DatasetKey id) {
        Objects.requireNonNull(id, "id");
        return registry.findById(id);
    }

    @Override
    public void export(DatasetKey datasetKey, OutputStream out) {
        Objects.requireNonNull(datasetKey, "datasetKey");
        Objects.requireNonNull(out, "out");
        contents.export(datasetKey, out);
    }

    /**
     * {@inheritDoc}
     *
     * <p>A no-op call ({@code description} and {@code defaultLanguage} both {@code null}) returns
     * the dataset's current state without consulting the registry's write path at all - no
     * revision, no moved head, so an empty patch never hands a concurrent writer a spurious
     * conflict.</p>
     *
     * <p>Retries via {@link DatasetRegistry#findCurrentById}/{@link
     * DatasetRegistry#updateAttributes} on a lost CAS race, the same pattern {@link
     * #updateWithOptimisticRetry} already establishes for {@link #attach}/{@link #rename} - kept
     * as its own loop rather than folded into that one, since {@link
     * DatasetRegistry#updateAttributes} is a targeted patch with its own out-port method, not a
     * {@link Dataset}-in/{@link Dataset}-out mutation {@link #updateWithOptimisticRetry}'s shape
     * expects.</p>
     */
    @Override
    public Dataset update(DatasetKey datasetKey, String description, String descriptionLanguage,
            String defaultLanguage, List<String> maintainedLanguages) {
        Objects.requireNonNull(datasetKey, "datasetKey");
        // null means "leave the set alone"; an empty list means "remove it" - the one argument
        // here whose empty value is a change rather than an omission (see UpdateDataset).
        List<String> languages =
                maintainedLanguages == null ? null : Dataset.canonicalLanguages(maintainedLanguages);
        return withDatasetLock(datasetKey, () -> {
            if (description == null && defaultLanguage == null && languages == null) {
                return registry.findById(datasetKey).orElseThrow(() -> new DatasetNotRegisteredException(datasetKey));
            }
            StaleDatasetException lastConflict = null;
            for (int attempt = 1; attempt <= MAX_RETRY_ATTEMPTS; attempt++) {
                DatasetRegistry.CurrentDataset current = registry.findCurrentById(datasetKey)
                        .orElseThrow(() -> new DatasetNotRegisteredException(datasetKey));
                // The invariant is checked against the state this call would LEAVE BEHIND, not
                // against either argument on its own: an omitted argument keeps the current value,
                // so a default language moving out of an untouched set and a set moving out from
                // under an untouched default language are the very same violation, and both have
                // to be caught here. Re-evaluated on every retry, because the state it is checked
                // against was just re-read.
                Dataset.requireDefaultLanguageMaintained(
                        defaultLanguage != null ? defaultLanguage : current.dataset().defaultLanguage(),
                        Dataset.maintainedLanguagesAfter(current.dataset().maintainedLanguages(), languages));
                try {
                    Dataset updated = registry.updateAttributes(datasetKey, current.head(), description,
                            descriptionLanguage, defaultLanguage, languages);
                    selfDescription.describe(updated);
                    return updated;
                } catch (StaleDatasetException e) {
                    // A concurrent writer advanced the head between our read and our write - retry
                    // against the now-current state instead of surfacing a transient race.
                    lastConflict = e;
                }
            }
            throw lastConflict;
        });
    }

    /**
     * {@inheritDoc}
     *
     * <p>The guards run before anything is removed, in this order: the reference must name exactly
     * one registered dataset - or, if it names none, an unregistered dataset -, that dataset must
     * not be the caller's own, and a dataset still holding model resources or version history needs
     * {@code confirmed}. Only then is the registry entry removed, and after it the dataset - see
     * {@link DeleteDataset} for why that order. An unregistered dataset has no registry entry, and
     * no anchor of the caller can resolve to it; only the dataset is removed.</p>
     *
     * <p>The count and the removals run under {@link #withDatasetLock}, so no attach, rename or
     * update of the same dataset through this service interleaves with them. A call already past
     * its anchor resolution when the registry entry goes can still touch the dataset afterwards.
     * The store refuses to remove a dataset such a call holds open, and any refusal of the dataset
     * removal is reported as {@link DatasetRetainedException}. A call that opens the dataset
     * only after the removal brings back a dataset without a registry entry - the same orphan, visible
     * in {@code dataset_list} and removable by its id.</p>
     *
     * <p>The store's short retry for an open lease runs inside the lock on purpose: it only blocks
     * calls on the dataset being deleted, and releasing the lock for the wait would let an attach,
     * rename or adopt of that dataset slip in between the registry removal and the dataset
     * removal.</p>
     *
     * <p><strong>The lock does not cover writers of other contexts.</strong> {@code submit} does not
     * take this service's per-dataset lock, so a resource written between the count and the
     * removal is deleted without the confirmation it would have needed, and the answer reports
     * only what the count found. The window is the time between two store calls; closing it would
     * need a lock shared by every context, which the dataset component does not own.</p>
     */
    @Override
    public Deletion delete(String dataset, List<Anchor> callerAnchors, boolean confirmed) {
        Objects.requireNonNull(callerAnchors, "callerAnchors");
        String wanted = requireReference(dataset);
        Optional<Dataset> registered = findRegisteredByReference(wanted);
        if (registered.isEmpty()) {
            return deleteUnregisteredDataset(wanted, confirmed);
        }
        Dataset target = registered.get();
        for (Anchor callerAnchor : callerAnchors) {
            registry.findByAnchor(callerAnchor)
                    .filter(own -> own.id().equals(target.id()))
                    .ifPresent(own -> {
                        throw new OwnDatasetDeletionException(own);
                    });
        }
        return withDatasetLock(target.id(), () -> {
            Map<String, Long> resources = contents.modelResourceCounts(target.id());
            long historyEntries = contents.historyEntryCount(target.id());
            if (needsConfirmation(resources, historyEntries) && !confirmed) {
                throw new UnconfirmedDatasetDeletionException(target, resources, historyEntries);
            }
            try {
                registry.delete(target.id());
            } catch (DatasetNotRegisteredException e) {
                // A concurrent call deleted it between the lookup above and this removal - the
                // same answer as a reference that never named a dataset, in the port's own terms.
                throw new UnknownDatasetReferenceException(wanted);
            }
            try {
                contents.delete(target.id());
            } catch (RuntimeException e) {
                // Whatever stopped the removal - an open lease or a storage failure - the registry
                // entry is already gone, so the state and its remedy are the same.
                throw new DatasetRetainedException(target, e);
            }
            return Deletion.ofRegisteredDataset(target, resources, historyEntries);
        });
    }

    /**
     * Removes the unregistered dataset whose id is {@code wanted}. The candidates come from
     * {@link #adoptable()}, never from probing the store with the value: opening a dataset by an
     * unknown id would create it.
     */
    private Deletion deleteUnregisteredDataset(String wanted, boolean confirmed) {
        DatasetKey dataset = adoptable().stream()
                .filter(candidate -> candidate.value().equals(wanted))
                .findFirst()
                .orElseThrow(() -> new UnknownDatasetReferenceException(wanted));
        return withDatasetLock(dataset, () -> {
            if (!inventory.existingDatasets().contains(dataset)) {
                // A concurrent call removed it between the lookup above and the lock - the same
                // answer as for a registered dataset that went away.
                throw new UnknownDatasetReferenceException(wanted);
            }
            if (registry.findById(dataset).isPresent()) {
                throw new IllegalArgumentException("The dataset '" + wanted + "' was registered "
                        + "while it was being deleted. Name it by its id or label again.");
            }
            Map<String, Long> resources = contents.modelResourceCounts(dataset);
            long historyEntries = contents.historyEntryCount(dataset);
            if (needsConfirmation(resources, historyEntries) && !confirmed) {
                throw new UnconfirmedDatasetDeletionException(dataset, resources, historyEntries);
            }
            try {
                contents.delete(dataset);
            } catch (RuntimeException e) {
                throw new DatasetRetainedException(dataset, e);
            }
            return Deletion.ofUnregisteredDataset(dataset, resources, historyEntries);
        });
    }

    /** A dataset is empty only if it holds neither model resources nor history. */
    private static boolean needsConfirmation(Map<String, Long> resources, long historyEntries) {
        return !resources.isEmpty() || historyEntries > 0;
    }

    private static String requireReference(String reference) {
        if (reference == null || reference.isBlank()) {
            throw new IllegalArgumentException("Name the dataset to delete by its id or its label, "
                    + "or an unregistered dataset by its id, as dataset_list shows them.");
        }
        return reference.strip();
    }

    /**
     * Finds the one registered dataset whose id or label is {@code wanted}, if any. Ids are opaque
     * and labels free-form, so one dataset's label can spell another dataset's id; such a reference
     * is refused rather than resolved to either, since a deletion must not guess.
     */
    private Optional<Dataset> findRegisteredByReference(String wanted) {
        List<Dataset> matches = registry.findAll().stream()
                .filter(candidate -> candidate.id().value().equals(wanted) || candidate.label().equals(wanted))
                .toList();
        if (matches.size() > 1) {
            throw new IllegalArgumentException("'" + wanted + "' is ambiguous: it is the id of one registered "
                    + "dataset and the label of another. Rename one of them with dataset_rename first.");
        }
        return matches.stream().findFirst();
    }

    /**
     * Retries a {@link DatasetRegistry#register} that lost a real store commit conflict neither
     * uniqueness guard could explain (see {@link UnattributedRegistrationConflictException}'s
     * javadoc), shared by {@link #register} and {@link #adopt} (issue #174) - the first attempt
     * was fully rolled back, so repeating the same write is the same write, not a new one, and
     * runs through every guard again: {@link AnchorAlreadyRegisteredException}/
     * {@link DuplicateDatasetLabelException}/{@link ResourceAlreadyExistsException} from a later
     * attempt are not caught here and propagate immediately, since a real, now-visible collision
     * must not be retried past.
     *
     * <p>The two callers reach that guarantee for different reasons. For {@link #register},
     * {@code dataset} carries a freshly minted, never-reused identity, so an identity collision
     * can never be genuine and any conflict must be a spurious commit-time artifact safe to
     * retry to success. For {@link #adopt}, {@code dataset}'s identity is the caller-chosen,
     * pre-existing {@code datasetKey}; a second adopter of that dataset is already turned away by
     * the guards {@link #adopt} runs under the dataset lock, so a conflict reaching this method
     * comes from a writer that does not take that lock: a registry entry for the same
     * {@code datasetKey} written outside this service, or - depending on the store behind the
     * port - a registry write for another dataset in the shared registry dataset. A retry is still
     * correct: it does not manufacture success where none is possible, it only
     * re-runs the registry's own guards against the now-committed state, turning an ambiguous,
     * unattributed conflict into either a real success (nothing actually collided) or a
     * well-attributed exception such as {@link AnchorAlreadyRegisteredException} instead of a raw,
     * unactionable signal.</p>
     *
     * @throws UnattributedRegistrationConflictException if the write keeps losing an
     *                                         unattributable conflict across every retry attempt
     */
    private void registerRetryingOnUnattributedConflict(Dataset dataset, String description,
            String descriptionLanguage, String defaultLanguage, List<String> maintainedLanguages) {
        UnattributedRegistrationConflictException lastConflict = null;
        for (int attempt = 1; attempt <= MAX_RETRY_ATTEMPTS; attempt++) {
            try {
                registry.register(dataset, description, descriptionLanguage, defaultLanguage,
                        maintainedLanguages);
                return;
            } catch (UnattributedRegistrationConflictException e) {
                lastConflict = e;
            }
        }
        throw lastConflict;
    }

    /**
     * Read-modify-write helper shared by {@link #attach} and {@link #rename}: reads the current
     * dataset and its concurrency token together via {@link DatasetRegistry#findCurrentById},
     * derives the next state via {@code mutation}, and writes it back via
     * {@link DatasetRegistry#compareAndUpdate} plus {@link DatasetSelfDescription#describe} -
     * retrying with a fresh read whenever a concurrent writer commits a change in between.
     *
     * <p>{@code mutation} returning its input unchanged (by {@link Object#equals}) is treated as
     * a no-op: the idempotency rules of {@link #attach} (anchor already present) and
     * {@link #rename} (label unchanged) skip both the registry write and the self-description
     * write entirely.</p>
     *
     * @throws DatasetNotRegisteredException if no dataset with {@code id} is registered
     * @throws StaleDatasetException    if the write keeps losing the race across every retry
     *                                  attempt
     */
    private Dataset updateWithOptimisticRetry(DatasetKey id, UnaryOperator<Dataset> mutation) {
        return withDatasetLock(id, () -> {
            StaleDatasetException lastConflict = null;
            for (int attempt = 1; attempt <= MAX_RETRY_ATTEMPTS; attempt++) {
                DatasetRegistry.CurrentDataset current = registry.findCurrentById(id)
                        .orElseThrow(() -> new DatasetNotRegisteredException(id));
                Dataset updated = mutation.apply(current.dataset());
                if (updated.equals(current.dataset())) {
                    return current.dataset();
                }
                try {
                    registry.compareAndUpdate(current.head(), updated);
                    selfDescription.describe(updated);
                    return updated;
                } catch (StaleDatasetException e) {
                    // A concurrent writer replaced the dataset between our read and our write -
                    // retry against the now-current state instead of silently discarding that
                    // change. In normal operation this can no longer be another DatasetService
                    // caller once withDatasetLock serialises every writer of this dataset id; kept
                    // for a write that reaches DatasetRegistry from outside this service.
                    lastConflict = e;
                }
            }
            throw lastConflict;
        });
    }

    /**
     * Runs {@code action} - a registry write immediately followed by
     * {@link DatasetSelfDescription#describe} - as one atomic unit against every other caller
     * writing the <em>same</em> {@code datasetKey} (issue #173): the two calls target different
     * datasets (the registry dataset vs. the dataset itself) and cannot commit as one transaction,
     * so without this lock two overlapping writers could commit their registry writes in one
     * order and their {@code describe} calls in the other, leaving the dataset's self-description
     * actively wrong rather than merely stale. Callers writing <em>different</em> datasets never
     * contend with each other.
     */
    private <T> T withDatasetLock(DatasetKey datasetKey, Supplier<T> action) {
        Object lock = datasetLocks.computeIfAbsent(datasetKey, id -> new Object());
        synchronized (lock) {
            return action.get();
        }
    }
}
