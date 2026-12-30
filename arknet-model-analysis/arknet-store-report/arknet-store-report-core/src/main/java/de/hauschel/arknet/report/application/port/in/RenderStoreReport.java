// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package de.hauschel.arknet.report.application.port.in;

import io.kogn.resourceengine.kernel.DatasetKey;

/**
 * Renders the store report of one dataset: the text digest an agent reads, the HTML report and
 * the specification page a human reads. Both driving adapters - the {@code store_overview} tool and
 * the HTTP endpoints {@code GET /report} and {@code GET /specification} - call this one in-port, so
 * the two show the same pages.
 */
public interface RenderStoreReport {

    /**
     * Reads the dataset once and renders its report.
     *
     * @param datasetKey      the dataset to report on
     * @param datasetLanguage the dataset's own default display language (BCP-47 tag), or
     *                        {@code null} if it has none; it takes precedence over the process-wide
     *                        display language for the labels and texts the report shows
     * @return the rendered report; never fails for a model section that cannot be read - such a
     *         section is left out with a warning in the HTML, and its resources stay visible in the
     *         raw view
     */
    StoreReport render(DatasetKey datasetKey, String datasetLanguage);
}
