// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package de.hauschel.arknet.analysis.adapter.mcp;

import java.util.List;

import de.hauschel.arknet.modelanalysis.ArkactVocabulary;
import de.hauschel.arknet.modelanalysis.ArkarchVocabulary;
import de.hauschel.arknet.modelanalysis.ArkdddVocabulary;
import de.hauschel.arknet.modelanalysis.ArkreqVocabulary;
import de.hauschel.arknet.persistence.ArknetVocabulary;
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
                new Prefix("arknet", ArknetVocabulary.NAMESPACE),
                new Prefix("arkreq", ArkreqVocabulary.NAMESPACE),
                new Prefix("arkact", ArkactVocabulary.NAMESPACE),
                new Prefix("arkarch", ArkarchVocabulary.NAMESPACE),
                new Prefix("arkddd", ArkdddVocabulary.NAMESPACE)));
    }
}
