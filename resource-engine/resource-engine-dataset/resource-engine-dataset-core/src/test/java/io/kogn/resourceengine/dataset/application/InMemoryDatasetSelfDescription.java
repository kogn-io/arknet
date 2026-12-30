// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package io.kogn.resourceengine.dataset.application;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import io.kogn.resourceengine.dataset.application.port.out.DatasetSelfDescription;
import io.kogn.resourceengine.dataset.domain.Dataset;
import io.kogn.resourceengine.kernel.DatasetKey;

/**
 * In-memory test double for {@link DatasetSelfDescription}.
 *
 * <p>A hand-rolled fake (not a mock): it records the latest description written per dataset, so
 * a test can assert that every successful registry write was followed by a matching
 * self-description write, and {@link #writeCount()} lets a test assert that an idempotent no-op
 * skipped this port entirely, exactly as {@link DatasetService} promises.</p>
 */
final class InMemoryDatasetSelfDescription implements DatasetSelfDescription {

    private final Map<DatasetKey, Dataset> described = new LinkedHashMap<>();
    private final AtomicInteger writeCount = new AtomicInteger();

    @Override
    public void describe(Dataset dataset) {
        described.put(dataset.id(), dataset);
        writeCount.incrementAndGet();
    }

    /** @return the last description written for {@code id}, or {@code null} if none was */
    Dataset lastDescribed(DatasetKey id) {
        return described.get(id);
    }

    /** @return how many times {@link #describe} was called */
    int writeCount() {
        return writeCount.get();
    }
}
