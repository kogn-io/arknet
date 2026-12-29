// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package io.kogn.resourceengine.project.adapter.kogniordf;

import io.kogn.resourceengine.persistence.ExportIris;
import io.kogn.resourceengine.persistence.StoreIris;

/** The IRIs these tests configure: an application that is not arknet. */
final class ExampleIris {

    static final StoreIris STORE = new StoreIris("https://example.org/id/", "https://example.org/graph/");

    static final RegistryIris REGISTRY = new RegistryIris("https://example.org/registry/", STORE.graphBase());

    static final ExportIris EXPORT = new ExportIris(STORE.exportMetadataGraph(), REGISTRY.exportBase(),
            "https://example.org/agent/example");

    private ExampleIris() {
    }
}
