// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package de.hauschel.arknet.analysis.application;

import java.util.Objects;

import de.hauschel.arknet.analysis.application.port.in.CheckDecisionRecords;
import de.hauschel.arknet.analysis.application.port.out.DecisionRecords;
import de.hauschel.arknet.analysis.domain.DecisionRecordCheck;
import io.kogn.resourceengine.kernel.DatasetKey;
import io.kogn.resourceengine.kernel.DisplayLocale;

/**
 * Application service behind {@code adr_check}: reads a dataset's decisions once through
 * {@link DecisionRecords} and runs {@link DecisionRecordCheck} over them.
 *
 * <p>Its own service rather than a method on {@link ModelAnalysisService}: that one turns the raw
 * snapshot into read models, this one judges a corpus the decision context publishes. Like it, it
 * carries no state - a check that cached would answer about a corpus that has since been
 * written.</p>
 */
public final class DecisionRecordCheckService implements CheckDecisionRecords {

    private final DecisionRecords decisionRecords;

    /**
     * @param decisionRecords the read of the decision context's published language
     */
    public DecisionRecordCheckService(final DecisionRecords decisionRecords) {
        this.decisionRecords = Objects.requireNonNull(decisionRecords, "decisionRecords");
    }

    @Override
    public DecisionRecordCheck.Report check(final DatasetKey datasetKey, final DisplayLocale displayLocale) {
        Objects.requireNonNull(datasetKey, "datasetKey");
        Objects.requireNonNull(displayLocale, "displayLocale");
        return DecisionRecordCheck.run(decisionRecords.read(datasetKey, displayLocale));
    }
}
