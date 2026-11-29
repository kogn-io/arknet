// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package de.hauschel.arknet.uc.adapter.kogniordf.migration;

/**
 * The IRIs the migration steps of this adapter heal, frozen as release v0.12.0 stored them. A step
 * never reads an IRI from the live vocabulary: a later rename must not change what an old step
 * matches.
 */
final class V0_12_0Iris {

    private static final String ARKREQ = "https://w3id.org/arknet/requirements#";

    static final String USE_CASE = ARKREQ + "UseCase";
    static final String STEP = ARKREQ + "Step";

    static final String PRIMARY_ROLE = ARKREQ + "primaryRole";
    static final String SUPPORTING_ROLE = ARKREQ + "supportingRole";
    static final String EXTENSION_STEP = ARKREQ + "extensionStep";
    static final String IDENTIFIER = "http://purl.org/dc/terms/identifier";

    static final String TITLE = "http://purl.org/dc/terms/title";
    static final String USE_CASE_GOAL = ARKREQ + "useCaseGoal";
    static final String DESIGN_SCOPE = ARKREQ + "designScope";
    static final String TRIGGER = ARKREQ + "trigger";
    static final String USE_CASE_PRECONDITION = ARKREQ + "useCasePrecondition";
    static final String USE_CASE_POSTCONDITION = ARKREQ + "useCasePostcondition";
    static final String STEP_TEXT = ARKREQ + "stepText";

    private V0_12_0Iris() {
    }
}
