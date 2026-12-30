// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package de.hauschel.arknet.analysis.application.port.out;

import de.hauschel.arknet.analysis.domain.DecisionCorpus;
import io.kogn.resourceengine.kernel.DatasetKey;
import io.kogn.resourceengine.kernel.DisplayLocale;

/**
 * Out-port through which this context reads the recorded architecture decisions of one dataset
 * from the published language of the decision context.
 *
 * <p>Its own port next to {@link ModelSnapshots} rather than a check over the raw snapshot: a
 * decision is assembled from several resources (its consequences and considered options are child
 * resources), each multilingual field is resolved to one language variant, and a peer reference
 * written on the other side of a symmetric or inverse edge counts for both. That is reading the
 * published language, and it belongs to the adapter that knows the vocabulary, not to the rules
 * that judge the result.</p>
 */
public interface DecisionRecords {

    /**
     * @param datasetKey    the dataset whose decisions are read
     * @param displayLocale chooses which language variant of a multilingual field is read; a pattern
     *                      present only in a variant not chosen is not seen
     * @return every decision that could be read, and how many are recorded, never {@code null}
     */
    DecisionCorpus read(DatasetKey datasetKey, DisplayLocale displayLocale);
}
