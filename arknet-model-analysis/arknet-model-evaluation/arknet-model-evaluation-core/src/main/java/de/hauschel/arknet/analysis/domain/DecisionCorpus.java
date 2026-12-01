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
 * and {@link #skippedCount()} is what keeps the omission from passing as a clean corpus.</p>
 *
 * @param records       the decisions that could be read, in no particular order
 * @param recordedCount how many decisions the project records, readable or not
 */
public record DecisionCorpus(List<DecisionRecord> records, int recordedCount) {

    public DecisionCorpus {
        records = records == null ? List.of() : List.copyOf(records);
        if (recordedCount < 0) {
            throw new IllegalArgumentException("recordedCount must not be negative: " + recordedCount);
        }
    }

    /**
     * @return how many recorded decisions could not be read; never negative
     */
    public int skippedCount() {
        return Math.max(0, recordedCount - records.size());
    }
}
