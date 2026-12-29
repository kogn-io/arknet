// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package io.kogn.resourceengine.persistence;

/** The IRIs these tests configure: an application that is not arknet. */
final class ExampleIris {

    static final StoreIris STORE = new StoreIris("https://example.org/id/", "https://example.org/graph/");

    static final ExportIris EXPORT = new ExportIris(STORE.exportMetadataGraph(), "https://example.org/registry/export/",
            "https://example.org/agent/example");

    private ExampleIris() {
    }
}
