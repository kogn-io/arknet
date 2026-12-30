// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package de.hauschel.arknet.analysis.application.port.in;

import de.hauschel.arknet.analysis.domain.DecisionRecordCheck;
import io.kogn.resourceengine.kernel.DatasetKey;
import io.kogn.resourceengine.kernel.DisplayLocale;

/**
 * Reads every recorded decision of a dataset and reports what is mechanically decidable about it:
 * the in-port behind {@code adr_check} (kogn-io/arknet#387). Reads only, never a gate - see
 * {@link DecisionRecordCheck}.
 */
public interface CheckDecisionRecords {

    /**
     * @param datasetKey    the dataset (architecture model) to check
     * @param displayLocale chooses which language variant of a multilingual field is checked; a
     *                      pattern present only in a variant this run did not select is not seen
     * @return the report, never {@code null}; it names how many recorded decisions could not be
     *         read, so a clean result over a partly invisible corpus does not pass as clean
     */
    DecisionRecordCheck.Report check(DatasetKey datasetKey, DisplayLocale displayLocale);
}
