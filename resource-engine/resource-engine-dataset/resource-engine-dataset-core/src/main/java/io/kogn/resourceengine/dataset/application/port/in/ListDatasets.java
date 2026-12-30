// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package io.kogn.resourceengine.dataset.application.port.in;

import java.util.List;

import io.kogn.resourceengine.dataset.domain.Dataset;

/**
 * Driving port: list every registered dataset.
 *
 * <p>Backs the tool {@code dataset_list}. This is also the query a surface without a client
 * working directory of its own - a web UI - falls back to when it has no anchor context to
 * resolve against.</p>
 */
public interface ListDatasets {

    /**
     * Returns all registered datasets.
     *
     * @return all datasets, never {@code null}
     */
    List<Dataset> list();
}
