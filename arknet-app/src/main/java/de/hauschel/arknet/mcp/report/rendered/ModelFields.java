// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package de.hauschel.arknet.mcp.report.rendered;

/**
 * The fields and classes of the architecture model the mappers read, by full IRI - the one place
 * where the mapping names the ontology. A field renamed in the ontology fails the mapper test of
 * the card that reads it, instead of dropping out of the report unnoticed.
 *
 * <p>Spelled out here because the {@code Ark*Vocabulary} constants do not cover them all.</p>
 */
final class ModelFields {

    private static final String DCTERMS = "http://purl.org/dc/terms/";
    private static final String SKOS = "http://www.w3.org/2004/02/skos/core#";
    private static final String OSLC_RM = "http://open-services.net/ns/rm#";
    private static final String CORE = "https://w3id.org/arknet/core#";
    private static final String REQ = "https://w3id.org/arknet/requirements#";
    private static final String ARCH = "https://w3id.org/arknet/architecture#";
    private static final String DDD = "https://w3id.org/arknet/ddd#";
    private static final String ACTOR = "https://w3id.org/arknet/actor#";

    static final String TITLE = DCTERMS + "title";
    static final String DESCRIPTION = DCTERMS + "description";
    static final String NAME = CORE + "name";
    static final String CORE_DESCRIPTION = CORE + "description";

    static final String PREF_LABEL = SKOS + "prefLabel";
    static final String DEFINITION = SKOS + "definition";

    static final String RATIONALE = REQ + "rationale";
    static final String PRIORITY = REQ + "priority";
    static final String STATUS = REQ + "status";
    static final String QUALITY_CATEGORY = REQ + "qualityCategory";
    static final String REQUIREMENT_USES_TERM = REQ + "usesTerm";
    static final String ACCEPTANCE_CRITERION = REQ + "acceptanceCriterion";
    static final String CRITERION_TEXT = REQ + "criterionText";
    static final String CONSTRAINT_STATEMENT = REQ + "statement";

    static final String GOAL = REQ + "goal";
    static final String DESIGN_SCOPE = REQ + "designScope";
    static final String TRIGGER = REQ + "trigger";
    static final String PRECONDITION = REQ + "precondition";
    static final String POSTCONDITION = REQ + "postcondition";
    static final String PRIMARY_ROLE = REQ + "primaryRole";
    static final String SUPPORTING_ROLE = REQ + "supportingRole";
    static final String MAIN_STEP = REQ + "mainStep";
    static final String EXTENSION_STEP = REQ + "extensionStep";
    static final String STEP_TEXT = REQ + "stepText";
    static final String STEP_REALISES = REQ + "realises";
    static final String USE_CASE_USES_TERM = REQ + "usesTerm";

    static final String FILLED_BY = ACTOR + "filledBy";

    static final String DOMAIN_VISION = DDD + "domainVision";
    static final String OWNED_BY = DDD + "ownedBy";
    static final String SUBDOMAIN_TYPE = DDD + "subdomainType";
    static final String UBIQUITOUS_LANGUAGE_TERM = DDD + "ubiquitousLanguageTerm";
    static final String UPSTREAM = DDD + "upstream";
    static final String DOWNSTREAM = DDD + "downstream";
    static final String RELATIONSHIP_TYPE = DDD + "relationshipType";

    static final String ADR_STATUS = ARCH + "status";
    static final String ADR_CONTEXT = ARCH + "context";
    static final String ADR_DECISION = ARCH + "decision";
    static final String ADR_DECISION_DATE = ARCH + "decisionDate";
    static final String ADR_CONSEQUENCE = ARCH + "consequence";
    static final String CONSEQUENCE_STATEMENT = ARCH + "statement";
    static final String CONSEQUENCE_TYPE = ARCH + "consequenceType";
    static final String ADR_CONSIDERED_OPTION = ARCH + "consideredOption";
    static final String OPTION_RATIONALE = ARCH + "rationale";
    static final String OPTION_OUTCOME = ARCH + "outcome";
    static final String ADDRESSES_REQUIREMENT = ARCH + "addressesRequirement";
    static final String AFFECTS_CONTEXT = ARCH + "affectsContext";
    static final String ADR_USES_TERM = ARCH + "usesTerm";
    static final String SUPERSEDES = ARCH + "supersedes";
    static final String SUPERSEDED_BY = ARCH + "supersededBy";
    static final String RELATED_TO = ARCH + "relatedTo";

    /** Prefixed class names a listing is asked for; the engine expands the prefixes. */
    static final String TERM_CLASS = "skos:Concept";
    static final String REQUIREMENT_CLASS = "arkreq:Requirement";
    static final String CONSTRAINT_CLASS = "arkreq:Constraint";
    static final String USE_CASE_CLASS = "arkreq:UseCase";
    static final String ADR_CLASS = "arkarch:ADR";
    static final String ACTOR_CLASS = "arkact:Actor";
    static final String ROLE_CLASS = "arkact:Role";
    static final String BOUNDED_CONTEXT_CLASS = "arkddd:BoundedContext";
    static final String CONTEXT_RELATIONSHIP_CLASS = "arkddd:ContextRelationship";

    private ModelFields() {
    }
}
