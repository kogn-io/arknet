// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package io.kogn.resourceengine.dataset.application.port.in;

import java.io.OutputStream;

import io.kogn.resourceengine.kernel.DatasetKey;

/**
 * Driving port: write a complete backup of one dataset - its model, its version history
 * and its self-description - to a stream.
 *
 * <p>Backs the tool {@code dataset_export}, the counterpart of {@code dataset_delete} and
 * {@code dataset_adopt}: all three act on a dataset as a whole rather than on a resource
 * in it. The backup is TriG, the one serialisation that carries every named graph of the dataset;
 * it ends with an export-metadata graph of its own naming the server and ontology versions it was
 * written against. That graph is output only and never stored, so a reader who drops it holds
 * exactly the dataset.</p>
 *
 * <p>Which datasets to back up, and where the stream goes, is the caller's business: this port
 * neither enumerates datasets nor touches the filesystem.</p>
 */
public interface ExportDataset {

    /**
     * Writes the backup of {@code datasetKey}'s dataset to {@code out}.
     *
     * @param datasetKey the dataset to back up
     * @param out       the stream the TriG text is written to; not closed by this method
     * @throws RuntimeException if the dataset cannot be read - for instance because another
     *                          process holds its lock - or the stream refuses the text; a partial
     *                          write is possible, so the caller discards what it received
     */
    void export(DatasetKey datasetKey, OutputStream out);
}
