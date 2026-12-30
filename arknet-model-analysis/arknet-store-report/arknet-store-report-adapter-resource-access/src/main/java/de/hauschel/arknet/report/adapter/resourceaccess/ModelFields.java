// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package de.hauschel.arknet.report.adapter.resourceaccess;

import de.hauschel.arknet.modelanalysis.ArkarchVocabulary;
import de.hauschel.arknet.modelanalysis.ArkdddVocabulary;
import de.hauschel.arknet.modelanalysis.ArknetVocabulary;
import de.hauschel.arknet.modelanalysis.ArkactVocabulary;
import de.hauschel.arknet.modelanalysis.ArkreqVocabulary;

/**
 * The fields and classes of the architecture model the mappers read - the one place where the
 * mapping names the ontology, under the names the cards use for them.
 *
 * <p>Every field is the constant of its {@code Ark*Vocabulary} class, never a copy of the IRI: the
 * {@code *VocabularyMatchesOntologyTest} of {@code arknet-architecture-tests} check those constants
 * against the shipped ontologies, so a field renamed there fails a test instead of dropping out of
 * the report unnoticed.</p>
 */
final class ModelFields {

    static final String TITLE = ArkreqVocabulary.TITLE;
    static final String DESCRIPTION = ArkreqVocabulary.DESCRIPTION;
    static final String NAME = ArknetVocabulary.NAME;
    static final String CORE_DESCRIPTION = ArknetVocabulary.DESCRIPTION;

    static final String PREF_LABEL = ArkreqVocabulary.PREF_LABEL;
    static final String DEFINITION = ArkreqVocabulary.DEFINITION;

    static final String RATIONALE = ArkreqVocabulary.RATIONALE;
    static final String PRIORITY = ArkreqVocabulary.PRIORITY;
    static final String QUALITY_CATEGORY = ArkreqVocabulary.QUALITY_CATEGORY;
    static final String REQUIREMENT_USES_TERM = ArkreqVocabulary.USES_TERM;
    static final String ACCEPTANCE_CRITERION = ArkreqVocabulary.ACCEPTANCE_CRITERION;
    static final String CRITERION_TEXT = ArkreqVocabulary.CRITERION_TEXT;
    static final String CONSTRAINT_STATEMENT = ArkreqVocabulary.CONSTRAINT_STATEMENT;

    static final String GOAL = ArkreqVocabulary.USE_CASE_GOAL;
    static final String DESIGN_SCOPE = ArkreqVocabulary.DESIGN_SCOPE;
    static final String TRIGGER = ArkreqVocabulary.TRIGGER;
    static final String PRECONDITION = ArkreqVocabulary.USE_CASE_PRECONDITION;
    static final String POSTCONDITION = ArkreqVocabulary.USE_CASE_POSTCONDITION;
    static final String PRIMARY_ROLE = ArkreqVocabulary.PRIMARY_ROLE;
    static final String SUPPORTING_ROLE = ArkreqVocabulary.SUPPORTING_ROLE;
    static final String MAIN_STEP = ArkreqVocabulary.MAIN_STEP;
    static final String EXTENSION_STEP = ArkreqVocabulary.EXTENSION_STEP;
    static final String STEP_TEXT = ArkreqVocabulary.STEP_TEXT;
    static final String STEP_REALISES = ArkreqVocabulary.STEP_REALISES;
    static final String USE_CASE_USES_TERM = ArkreqVocabulary.USES_TERM;

    static final String FILLED_BY = ArkactVocabulary.FILLED_BY;

    static final String DOMAIN_VISION = ArkdddVocabulary.DOMAIN_VISION;
    static final String OWNED_BY = ArkdddVocabulary.OWNED_BY_PROPERTY;
    static final String SUBDOMAIN_TYPE = ArkdddVocabulary.SUBDOMAIN_TYPE_PROPERTY;
    static final String UBIQUITOUS_LANGUAGE_TERM = ArkdddVocabulary.UBIQUITOUS_LANGUAGE_TERM;
    static final String DELIMITS_TERM = ArkdddVocabulary.DELIMITS_TERM;
    static final String UPSTREAM = ArkdddVocabulary.UPSTREAM;
    static final String DOWNSTREAM = ArkdddVocabulary.DOWNSTREAM;
    static final String RELATIONSHIP_TYPE = ArkdddVocabulary.RELATIONSHIP_TYPE_PROPERTY;

    static final String ADR_CONTEXT = ArkarchVocabulary.ADR_CONTEXT;
    static final String ADR_DECISION = ArkarchVocabulary.ADR_DECISION;
    static final String ADR_DECISION_DATE = ArkarchVocabulary.DECISION_DATE;
    static final String ADR_CONSEQUENCE = ArkarchVocabulary.CONSEQUENCE;
    static final String CONSEQUENCE_STATEMENT = ArkarchVocabulary.CONSEQUENCE_STATEMENT;
    static final String CONSEQUENCE_TYPE = ArkarchVocabulary.CONSEQUENCE_TYPE_PROPERTY;
    static final String ADR_CONSIDERED_OPTION = ArkarchVocabulary.CONSIDERED_OPTION;
    static final String OPTION_RATIONALE = ArkarchVocabulary.OPTION_RATIONALE;
    static final String OPTION_OUTCOME = ArkarchVocabulary.OPTION_OUTCOME_PROPERTY;
    static final String ADDRESSES_REQUIREMENT = ArkarchVocabulary.ADDRESSES_REQUIREMENT;
    static final String AFFECTS_CONTEXT = ArkarchVocabulary.AFFECTS_CONTEXT;
    static final String ADR_USES_TERM = ArkarchVocabulary.USES_TERM;
    static final String SUPERSEDED_BY = ArkarchVocabulary.SUPERSEDED_BY;
    static final String RELATED_TO = ArkarchVocabulary.RELATED_TO;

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
