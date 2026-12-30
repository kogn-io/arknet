// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package io.kogn.resourceengine.dataset.adapter.kogniordf;

import java.util.List;

import io.kogn.resourceengine.persistence.Prefixes;
import io.kogn.resourceengine.persistence.Prefixes.Prefix;

/** The generic bindings plus the domain bindings the app registers, for tests that render arknet IRIs. */
final class TestPrefixes {

    private TestPrefixes() {
    }

    static Prefixes domain() {
        return Prefixes.generic().with(List.of(
                new Prefix("req", "https://w3id.org/arknet/model/requirement/"),
                new Prefix("term", "https://w3id.org/arknet/model/term/"),
                new Prefix("act", "https://w3id.org/arknet/model/actor/"),
                new Prefix("arknet", "https://w3id.org/arknet/core#"),
                new Prefix("arkreq", "https://w3id.org/arknet/requirements#"),
                new Prefix("arkact", "https://w3id.org/arknet/actor#"),
                new Prefix("arkarch", "https://w3id.org/arknet/architecture#"),
                new Prefix("arkddd", "https://w3id.org/arknet/ddd#")));
    }
}
