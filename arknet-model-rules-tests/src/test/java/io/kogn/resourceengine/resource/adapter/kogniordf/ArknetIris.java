// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package io.kogn.resourceengine.resource.adapter.kogniordf;

import io.kogn.resourceengine.persistence.StoreIris;

/** The IRIs arknet configures: its shipped shapes name the resource base as a pattern. */
final class ArknetIris {

    static final StoreIris STORE = new StoreIris("https://w3id.org/arknet/id/", "https://w3id.org/arknet/model/");

    private ArknetIris() {
    }
}
