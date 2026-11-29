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

    static final String TITLE = "http://purl.org/dc/terms/title";
    static final String CONSTRAINT_STATEMENT = ARKREQ + "constraintStatement";

    private V0_12_0Iris() {
    }
}
