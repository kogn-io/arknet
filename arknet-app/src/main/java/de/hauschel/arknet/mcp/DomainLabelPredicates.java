// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package de.hauschel.arknet.mcp;

import java.util.List;

import de.hauschel.arknet.modelanalysis.ArknetVocabulary;
import io.kogn.resourceengine.persistence.LabelPredicates;

/**
 * The label predicates of arknet's own vocabulary, registered after {@link LabelPredicates#generic()}
 * when the application is composed - the counterpart of {@link DomainPrefixes} for labels.
 */
public final class DomainLabelPredicates {

    private DomainLabelPredicates() {
    }

    /**
     * @return {@code arknet:name}, by which decisions, considered options, bounded contexts, actors
     *         and roles are named
     */
    public static List<String> iris() {
        return List.of(ArknetVocabulary.NAME);
    }
}
