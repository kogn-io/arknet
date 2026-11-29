// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package de.hauschel.arknet.adr.adapter.kogniordf.migration;

/**
 * The architecture-decision IRIs as release 0.12.0 wrote them, spelled out for the migration steps
 * of this adapter. A step reads the form the data was stored in, so it never takes an IRI from the
 * live {@code ArkarchVocabulary}: that names whatever the current ontology says and moves when the
 * vocabulary is renamed, while stored data written by 0.12.0 does not.
 */
final class V0_12_0Iris {

    static final String ADR_TYPE = "https://w3id.org/arknet/architecture#ArchitectureDecisionRecord";
    static final String CONSEQUENCE_TYPE = "https://w3id.org/arknet/architecture#Consequence";
    static final String CONSIDERED_OPTION_TYPE = "https://w3id.org/arknet/architecture#ConsideredOption";
    static final String NAME = "https://w3id.org/arknet/core#name";
    static final String ADR_CONTEXT = "https://w3id.org/arknet/architecture#adrContext";
    static final String ADR_DECISION = "https://w3id.org/arknet/architecture#adrDecision";
    static final String CONSEQUENCE_STATEMENT = "https://w3id.org/arknet/architecture#consequenceStatement";
    static final String OPTION_RATIONALE = "https://w3id.org/arknet/architecture#optionRationale";
    static final String ADR_STATUS = "https://w3id.org/arknet/architecture#adrStatus";
    static final String DECISION_DATE = "https://w3id.org/arknet/architecture#decisionDate";
    static final String ADR_CONSEQUENCES = "https://w3id.org/arknet/architecture#adrConsequences";
    static final String ADR_ALTERNATIVES = "https://w3id.org/arknet/architecture#adrAlternatives";
    static final String SUPERSEDES = "https://w3id.org/arknet/architecture#supersedes";
    static final String SUPERSEDED_BY = "https://w3id.org/arknet/architecture#supersededBy";
    static final String PROPOSED = "https://w3id.org/arknet/architecture#Proposed";
    static final String ACCEPTED = "https://w3id.org/arknet/architecture#Accepted";
    static final String SUPERSEDED = "https://w3id.org/arknet/architecture#Superseded";
    static final String IDENTIFIER = "http://purl.org/dc/terms/identifier";

    private V0_12_0Iris() {
    }
}
