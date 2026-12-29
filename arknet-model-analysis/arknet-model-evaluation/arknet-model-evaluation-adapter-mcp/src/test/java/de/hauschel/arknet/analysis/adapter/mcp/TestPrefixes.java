// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package de.hauschel.arknet.analysis.adapter.mcp;

import java.util.List;

import de.hauschel.arknet.modelanalysis.ArkactVocabulary;
import de.hauschel.arknet.modelanalysis.ArkarchVocabulary;
import de.hauschel.arknet.modelanalysis.ArkdddVocabulary;
import de.hauschel.arknet.modelanalysis.ArkreqVocabulary;
import de.hauschel.arknet.modelanalysis.ArknetVocabulary;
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
                new Prefix("arknet", ArknetVocabulary.NAMESPACE),
                new Prefix("arkreq", ArkreqVocabulary.NAMESPACE),
                new Prefix("arkact", ArkactVocabulary.NAMESPACE),
                new Prefix("arkarch", ArkarchVocabulary.NAMESPACE),
                new Prefix("arkddd", ArkdddVocabulary.NAMESPACE)));
    }
}
