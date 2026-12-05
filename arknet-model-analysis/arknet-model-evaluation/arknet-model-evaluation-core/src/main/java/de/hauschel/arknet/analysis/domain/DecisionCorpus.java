// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package de.hauschel.arknet.analysis.domain;

import java.util.List;

/**
 * Every decision of one project that could be read, and how many are recorded at all.
 *
 * <p>The two numbers differ when a record carries data no reader can make sense of - an
 * unrecognised status, no title in any language, a supersession edge on a decision whose status
 * does not say superseded. Such a record is left out of {@link #records()} rather than guessed at,
 * and {@link #skipped()} is what keeps the omission from passing as a clean corpus.</p>
 *
 * @param records the decisions that could be read, in no particular order
 * @param skipped the recorded decisions that could not be read, each with its reason
 */
public record DecisionCorpus(List<DecisionRecord> records, List<SkippedDecision> skipped) {

    public DecisionCorpus {
        records = records == null ? List.of() : List.copyOf(records);
        skipped = skipped == null ? List.of() : List.copyOf(skipped);
    }

    /**
     * @return how many recorded decisions could not be read; never negative
     */
    public int skippedCount() {
        return skipped.size();
    }
}
