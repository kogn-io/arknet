// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package de.hauschel.arknet.report.adapter.kogniordf;

import java.util.Objects;

import de.hauschel.arknet.kernel.ProjectId;
import de.hauschel.arknet.persistence.StoreReader;
import de.hauschel.arknet.persistence.StoreSnapshot;
import de.hauschel.arknet.report.application.port.out.StoreSnapshots;

/**
 * Serves {@link StoreSnapshots} with the one generic {@code SELECT ?s ?p ?o} of the shared store
 * read path over the project dataset. No resource type is named here: whatever a project holds
 * reaches the digest and the raw view of the report.
 */
public final class KognioRdfStoreSnapshots implements StoreSnapshots {

    private final StoreReader reader;

    /**
     * @param reader the shared, type-independent read path over the project datasets
     */
    public KognioRdfStoreSnapshots(final StoreReader reader) {
        this.reader = Objects.requireNonNull(reader, "reader");
    }

    @Override
    public StoreSnapshot read(final ProjectId projectId) {
        return reader.readSnapshot(projectId);
    }
}
