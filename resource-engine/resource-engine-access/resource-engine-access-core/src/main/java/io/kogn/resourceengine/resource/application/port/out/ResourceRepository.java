// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package io.kogn.resourceengine.resource.application.port.out;

import java.util.function.Consumer;

import io.kogn.resourceengine.kernel.DatasetKey;

/**
 * Writes the resources of one dataset in one transaction. The core works on triples (ADR-69,
 * consequence 4), so the batch it is handed speaks the neutral RDF terms.
 */
public interface ResourceRepository {

    /**
     * Runs {@code writes} against one transaction of the dataset's store and commits what it names,
     * all or nothing: every write is checked against the shapes, every created or changed resource
     * gets one revision, and any exception rolls the transaction back.
     *
     * @param datasetKey the dataset to write into
     * @param authorship the creator and comment every history entry of this write records
     * @param writes     names the writes on the batch; must not keep the batch past its return
     * @throws io.kogn.resourceengine.resource.domain.SubmitRejectedException if a written slice violates
     *         its shapes
     * @throws io.kogn.resourceengine.resource.domain.SubmitConflictException if a concurrent write
     *         changed what the batch read, or took a code it assigned
     */
    void writeAll(DatasetKey datasetKey, Authorship authorship, Consumer<ResourceBatch> writes);
}
