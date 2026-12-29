// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package de.hauschel.arknet.mcp;

import io.kogn.rdf.dataset.hosting.DatasetLifecycle;
import io.kogn.resourceengine.persistence.StoreReader;

/** The {@link StoreReader} of the running application, for tests that read a seeded store. */
public final class StoreReaders {

    private StoreReaders() {
    }

    /**
     * @param lifecycle the store to read
     * @return a reader with the label predicates {@link ArknetMcpConfiguration} wires
     */
    public static StoreReader over(final DatasetLifecycle lifecycle) {
        return new StoreReader(lifecycle, ArknetIris.STORE, new ArknetMcpConfiguration().labelPredicates());
    }
}
