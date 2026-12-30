// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package io.kogn.resourceengine.dataset.application;

import java.io.IOException;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

import io.kogn.resourceengine.kernel.DatasetKey;
import io.kogn.resourceengine.dataset.application.port.out.DatasetContents;
import io.kogn.resourceengine.dataset.domain.DatasetInUseException;

/**
 * In-memory test double for {@link DatasetContents}: per dataset, the model resources its dataset
 * holds, plus a switch that makes the removal fail the way a dataset held open by a concurrent call
 * does.
 *
 * <p>Independent of {@link InMemoryDatasetRegistry} for the same reason {@link
 * InMemoryDatasetInventory} is: the registry entry and the dataset are two stores, and the tests
 * of deletion have to be able to tell which of the two went away.</p>
 */
final class InMemoryDatasetContents implements DatasetContents {

    private final Map<DatasetKey, Map<String, Long>> resources = new LinkedHashMap<>();
    private final Map<DatasetKey, Long> historyEntries = new LinkedHashMap<>();
    private final Set<DatasetKey> deleted = new LinkedHashSet<>();
    private final Set<DatasetKey> inUse = new LinkedHashSet<>();
    private final Map<DatasetKey, RuntimeException> failures = new LinkedHashMap<>();
    private Runnable beforeCounting = () -> { };

    /**
     * Declares that a dataset holds {@code count} model resources of {@code type}.
     *
     * @return this fake, for chaining in a test's arrange step
     */
    InMemoryDatasetContents holding(DatasetKey datasetKey, String type, long count) {
        resources.computeIfAbsent(datasetKey, id -> new TreeMap<>()).put(type, count);
        return this;
    }

    /** Declares that a dataset holds {@code count} entries in its version history. */
    InMemoryDatasetContents withHistoryEntries(DatasetKey datasetKey, long count) {
        historyEntries.put(datasetKey, count);
        return this;
    }

    /** Makes every later {@link #delete} of this dataset fail as held open. */
    InMemoryDatasetContents inUse(DatasetKey datasetKey) {
        inUse.add(datasetKey);
        return this;
    }

    /** Makes every later {@link #delete} of this dataset fail with {@code failure}. */
    InMemoryDatasetContents failing(DatasetKey datasetKey, RuntimeException failure) {
        failures.put(datasetKey, failure);
        return this;
    }

    /** Runs {@code action} before every count - a stand-in for a concurrent caller. */
    InMemoryDatasetContents beforeCounting(Runnable action) {
        beforeCounting = action;
        return this;
    }

    /** @return whether {@link #delete} removed this dataset */
    boolean wasDeleted(DatasetKey datasetKey) {
        return deleted.contains(datasetKey);
    }

    @Override
    public synchronized Map<String, Long> modelResourceCounts(DatasetKey datasetKey) {
        beforeCounting.run();
        return Map.copyOf(resources.getOrDefault(datasetKey, Map.of()));
    }

    @Override
    public synchronized long historyEntryCount(DatasetKey datasetKey) {
        return historyEntries.getOrDefault(datasetKey, 0L);
    }

    @Override
    public synchronized void delete(DatasetKey datasetKey) {
        if (inUse.contains(datasetKey)) {
            throw new DatasetInUseException(datasetKey, new IllegalStateException("open lease"));
        }
        if (failures.containsKey(datasetKey)) {
            throw failures.get(datasetKey);
        }
        resources.remove(datasetKey);
        historyEntries.remove(datasetKey);
        deleted.add(datasetKey);
    }

    /** Writes a one-line marker naming the dataset, so a test can tell which dataset was backed up. */
    @Override
    public synchronized void export(DatasetKey datasetKey, OutputStream out) {
        try {
            out.write(("# backup of " + datasetKey.value() + "\n").getBytes(StandardCharsets.UTF_8));
        } catch (IOException failure) {
            throw new UncheckedIOException(failure);
        }
    }
}
