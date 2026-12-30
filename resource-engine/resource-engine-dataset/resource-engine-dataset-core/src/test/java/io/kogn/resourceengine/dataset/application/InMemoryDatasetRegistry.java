// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package io.kogn.resourceengine.dataset.application;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

import io.kogn.resourceengine.dataset.application.port.out.DatasetRegistry;
import io.kogn.resourceengine.dataset.application.port.out.RevisionToken;
import io.kogn.resourceengine.dataset.domain.Anchor;
import io.kogn.resourceengine.dataset.domain.AnchorAlreadyRegisteredException;
import io.kogn.resourceengine.dataset.domain.DuplicateDatasetLabelException;
import io.kogn.resourceengine.dataset.domain.Dataset;
import io.kogn.resourceengine.kernel.DatasetKey;
import io.kogn.resourceengine.dataset.domain.DatasetNotRegisteredException;
import io.kogn.resourceengine.dataset.domain.ResourceAlreadyExistsException;
import io.kogn.resourceengine.dataset.domain.StaleDatasetException;

/**
 * In-memory test double for {@link DatasetRegistry}.
 *
 * <p>A hand-rolled fake (not a mock): it actually stores datasets, keyed by opaque identity, so
 * the service's policy can be exercised end-to-end. Insertion order is preserved to make
 * {@link #findAll()} assertions deterministic.</p>
 *
 * <p><strong>Concurrency token.</strong> Mirrors the real write funnel's head, minimally: a fresh
 * opaque marker minted on every {@link #register}/{@link #compareAndUpdate}, tracked per
 * identity - {@link #findCurrentById} hands it out alongside the dataset, {@link
 * #compareAndUpdate} rejects a stale one, exactly the CAS contract the real adapter would
 * enforce.</p>
 *
 * <p><strong>Why {@code synchronized}.</strong> The real adapter's {@code compareAndUpdate} is an
 * atomic compare-and-swap backed by an actual store transaction (issue #173 is explicitly not
 * about that guarantee - {@code DatasetRegistryRealStoreConcurrencyTest} covers it separately).
 * This hand-rolled fake's {@code LinkedHashMap}s are not thread-safe on their own, so a
 * read-then-write check like {@link #compareAndUpdate}'s would itself be racy under concurrent
 * callers without a lock, which would corrupt a concurrency test's assumption that only
 * {@link DatasetService}'s own describe-ordering is under test. {@code synchronized} on every
 * method restores the same atomicity the real store already guarantees.</p>
 *
 * <p>{@link #writeCount()} counts every mutating call ({@link #register} and a
 * {@link #compareAndUpdate} that actually applies), so a test can assert that an idempotent
 * no-op ({@code attach} of an already-present anchor, {@code rename} to the current label)
 * really performed no write.</p>
 */
final class InMemoryDatasetRegistry implements DatasetRegistry {

    private final Map<DatasetKey, Dataset> byId = new LinkedHashMap<>();
    private final Map<DatasetKey, RevisionToken> headById = new LinkedHashMap<>();
    private final AtomicInteger writeCount = new AtomicInteger();

    @Override
    public synchronized void register(Dataset dataset, String description, String descriptionLanguage,
            String defaultLanguage, List<String> maintainedLanguages) {
        if (byId.containsKey(dataset.id())) {
            throw new ResourceAlreadyExistsException(dataset.id());
        }
        boolean labelTaken = byId.values().stream().anyMatch(p -> p.label().equals(dataset.label()));
        if (labelTaken) {
            throw new DuplicateDatasetLabelException(dataset.label());
        }
        for (Anchor anchor : dataset.anchors()) {
            findByAnchor(anchor).ifPresent(owner -> {
                throw new AnchorAlreadyRegisteredException(anchor, owner.id());
            });
        }
        // This fake has nothing multi-valued/language-tagged to preserve for description (unlike
        // the real adapter's scoped delete, see KognioRdfDatasetRegistry) - a plain overwrite
        // suffices to exercise DatasetService's policy.
        byId.put(dataset.id(), new Dataset(dataset.id(), dataset.label(), dataset.anchors(), description,
                defaultLanguage, maintainedLanguages));
        headById.put(dataset.id(), new RevisionToken(UUID.randomUUID().toString()));
        writeCount.incrementAndGet();
    }

    @Override
    public synchronized Optional<Dataset> findByAnchor(Anchor anchor) {
        return byId.values().stream()
                .filter(p -> p.anchors().contains(anchor))
                .findFirst();
    }

    @Override
    public synchronized Optional<Dataset> findById(DatasetKey id) {
        return Optional.ofNullable(byId.get(id));
    }

    @Override
    public synchronized List<Dataset> findAll() {
        return List.copyOf(byId.values());
    }

    @Override
    public synchronized Optional<CurrentDataset> findCurrentById(DatasetKey id) {
        return findById(id).map(dataset -> new CurrentDataset(dataset, headById.get(id)));
    }

    @Override
    public synchronized void compareAndUpdate(RevisionToken expectedHead, Dataset dataset) {
        Dataset current = byId.get(dataset.id());
        if (current == null) {
            throw new DatasetNotRegisteredException(dataset.id());
        }
        if (!Objects.equals(headById.get(dataset.id()), expectedHead)) {
            throw new StaleDatasetException(dataset.id());
        }
        boolean labelTaken = byId.values().stream()
                .anyMatch(p -> !p.id().equals(dataset.id()) && p.label().equals(dataset.label()));
        if (labelTaken) {
            throw new DuplicateDatasetLabelException(dataset.label());
        }
        for (Anchor anchor : dataset.anchors()) {
            findByAnchor(anchor).ifPresent(owner -> {
                if (!owner.id().equals(dataset.id())) {
                    throw new AnchorAlreadyRegisteredException(anchor, owner.id());
                }
            });
        }
        byId.put(dataset.id(), dataset);
        headById.put(dataset.id(), new RevisionToken(UUID.randomUUID().toString()));
        writeCount.incrementAndGet();
    }

    @Override
    public synchronized Dataset updateAttributes(DatasetKey datasetKey, RevisionToken expectedHead,
            String description, String descriptionLanguage, String defaultLanguage,
            List<String> maintainedLanguages) {
        Dataset current = byId.get(datasetKey);
        if (current == null) {
            throw new DatasetNotRegisteredException(datasetKey);
        }
        if (!Objects.equals(headById.get(datasetKey), expectedHead)) {
            throw new StaleDatasetException(datasetKey);
        }
        Dataset updated = new Dataset(current.id(), current.label(), current.anchors(),
                description != null ? description : current.description(),
                defaultLanguage != null ? defaultLanguage : current.defaultLanguage(),
                maintainedLanguages != null ? maintainedLanguages : current.maintainedLanguages());
        byId.put(datasetKey, updated);
        headById.put(datasetKey, new RevisionToken(UUID.randomUUID().toString()));
        writeCount.incrementAndGet();
        return updated;
    }

    @Override
    public synchronized void delete(DatasetKey datasetKey) {
        if (byId.remove(datasetKey) == null) {
            throw new DatasetNotRegisteredException(datasetKey);
        }
        headById.remove(datasetKey);
        writeCount.incrementAndGet();
    }

    /** @return how many mutating calls ({@link #register}/{@link #compareAndUpdate}) applied */
    int writeCount() {
        return writeCount.get();
    }
}
