// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package io.kogn.resourceengine.dataset.adapter.kogniordf;

import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

import io.kogn.rdf.dataset.hosting.DatasetId;
import io.kogn.rdf.dataset.hosting.DatasetLifecycle;

import io.kogn.resourceengine.dataset.application.port.out.DatasetInventory;
import io.kogn.resourceengine.kernel.DatasetKey;

/**
 * kognio-rdf-backed {@link DatasetInventory}: lists the datasets the store physically holds.
 *
 * <p>The whole implementation is {@link DatasetLifecycle#list()} plus a filter, and that is the
 * point - the port exists to answer one question about existence, not to become a second way into
 * other datasets' data. No dataset is acquired, opened or read here.</p>
 *
 * <p>The reserved registry dataset is filtered out before any {@link DatasetKey} is constructed, not
 * after. It has to be that way round: {@link DatasetKey} rejects that value in its constructor,
 * so mapping first and filtering second would throw on every single call
 * rather than skip one entry.</p>
 */
public final class KognioRdfDatasetInventory implements DatasetInventory {

    private final DatasetLifecycle lifecycle;

    /**
     * @param lifecycle the shared dataset lifecycle whose store is inventoried
     */
    public KognioRdfDatasetInventory(final DatasetLifecycle lifecycle) {
        this.lifecycle = Objects.requireNonNull(lifecycle, "lifecycle");
    }

    @Override
    public Set<DatasetKey> existingDatasets() {
        return lifecycle.list().stream()
                .map(DatasetId::value)
                .filter(value -> !DatasetKey.RESERVED_REGISTRY_DATASET.equals(value))
                .map(DatasetKey::new)
                .collect(Collectors.toUnmodifiableSet());
    }
}
