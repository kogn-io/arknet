// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package de.hauschel.arknet.analysis.domain;

import java.util.List;

/**
 * Every decision of one project that could be read, and every recorded one that could not.
 *
 * <p>A record lands in {@link #skipped()} when it carries data no reader can make sense of - an
 * unrecognised status, no title in the language variant read, a supersession edge on a decision
 * whose status does not say superseded. Such a record is left out of {@link #records()} rather than
 * guessed at, and {@link #skipped()}, with the reason for each, is what keeps the omission from
 * passing as a clean corpus.</p>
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
