// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package de.hauschel.arknet.req.adapter.kogniordf.migration;

/**
 * The IRIs the migration steps of this adapter heal, frozen as release v0.12.0 stored them. A step
 * never reads an IRI from the live vocabulary: a later rename must not change what an old step
 * matches.
 */
final class V0_12_0Iris {

    private static final String ARKREQ = "https://w3id.org/arknet/requirements#";

    static final String CONSTRAINT = ARKREQ + "Constraint";
    static final String TECHNICAL_CONSTRAINT = ARKREQ + "TechnicalConstraint";
    static final String BUSINESS_CONSTRAINT = ARKREQ + "BusinessConstraint";
    static final String REGULATORY_CONSTRAINT = ARKREQ + "RegulatoryConstraint";
    static final String REQUIREMENT = ARKREQ + "Requirement";
    static final String FUNCTIONAL_REQUIREMENT = ARKREQ + "FunctionalRequirement";
    static final String NON_FUNCTIONAL_REQUIREMENT = ARKREQ + "NonFunctionalRequirement";
    static final String ACCEPTANCE_CRITERION = ARKREQ + "AcceptanceCriterion";

    static final String TITLE = "http://purl.org/dc/terms/title";
    static final String CONSTRAINT_STATEMENT = ARKREQ + "constraintStatement";
    static final String DESCRIPTION = "http://purl.org/dc/terms/description";
    static final String RATIONALE = ARKREQ + "rationale";
    static final String CRITERION_TEXT = ARKREQ + "criterionText";

    private V0_12_0Iris() {
    }
}
