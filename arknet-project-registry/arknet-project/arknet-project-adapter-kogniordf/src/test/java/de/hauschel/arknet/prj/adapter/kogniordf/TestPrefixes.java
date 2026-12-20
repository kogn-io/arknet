// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package de.hauschel.arknet.prj.adapter.kogniordf;

import java.util.List;

import de.hauschel.arknet.persistence.Prefixes;
import de.hauschel.arknet.persistence.Prefixes.Prefix;

/** The generic bindings plus the domain bindings the app registers, for tests that render arknet IRIs. */
final class TestPrefixes {

    private TestPrefixes() {
    }

    static Prefixes domain() {
        return Prefixes.generic().with(List.of(
                new Prefix("req", Prefixes.MODEL_INSTANCE_BASE + "requirement/"),
                new Prefix("term", Prefixes.MODEL_INSTANCE_BASE + "term/"),
                new Prefix("act", Prefixes.MODEL_INSTANCE_BASE + "actor/"),
                new Prefix("arknet", "https://w3id.org/arknet/core#"),
                new Prefix("arkreq", "https://w3id.org/arknet/requirements#"),
                new Prefix("arkact", "https://w3id.org/arknet/actor#"),
                new Prefix("arkarch", "https://w3id.org/arknet/architecture#"),
                new Prefix("arkddd", "https://w3id.org/arknet/ddd#")));
    }
}
