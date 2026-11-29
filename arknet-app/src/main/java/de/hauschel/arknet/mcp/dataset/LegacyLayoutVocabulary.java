// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package de.hauschel.arknet.mcp.dataset;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * The frozen vocabulary {@link LegacyLayoutMigration} reads the storage layout up to v0.12.0 with:
 * every graph, class and property it recognises a stored resource, child or position by, and the
 * fragment names it gives the children, spelled out as that layout stored them.
 *
 * <p>Nothing here is taken from the live {@code Ark*Vocabulary} constants or from a repository of a
 * bounded context. Those follow the current model; were one renamed, the step would stop
 * recognising what a v0.12.0 store holds, and a store migrated by a later daemon would lose its
 * data. A later rename is a later migration step, never a change of this table.</p>
 */
final class LegacyLayoutVocabulary {

    /** The named graphs of the earlier layout, one per component plus the revision trail. */
    static final List<String> GRAPHS = List.of(
            "https://w3id.org/arknet/model/requirements",
            "https://w3id.org/arknet/model/constraints",
            "https://w3id.org/arknet/model/use-cases",
            "https://w3id.org/arknet/model/ubiquitous-language",
            "https://w3id.org/arknet/model/bounded-context",
            "https://w3id.org/arknet/model/adr",
            "https://w3id.org/arknet/model/actors",
            "https://w3id.org/arknet/model/roles",
            "https://w3id.org/arknet/model/provenance");

    /** The revision trail of the earlier layout; read for retained codes only, never moved. */
    static final String PROVENANCE_GRAPH = "https://w3id.org/arknet/model/provenance";

    /** The property a deletion hung on the last revision of a resource. */
    static final String INVALIDATED_AT_TIME = "http://www.w3.org/ns/prov#invalidatedAtTime";

    private static final String ARKREQ = "https://w3id.org/arknet/requirements#";
    private static final String ARKARCH = "https://w3id.org/arknet/architecture#";
    private static final String ARKDDD = "https://w3id.org/arknet/ddd#";
    private static final String ARKPROC = "https://w3id.org/arknet/process#";
    private static final String ARKNET = "https://w3id.org/arknet/core#";
    private static final String SKOS = "http://www.w3.org/2004/02/skos/core#";
    private static final String OSLC_RM = "http://open-services.net/ns/rm#";

    static final String ACCEPTANCE_CRITERION_TYPE = ARKREQ + "AcceptanceCriterion";
    static final String ACCEPTANCE_CRITERION = ARKREQ + "acceptanceCriterion";
    static final String CRITERION_TEXT = ARKREQ + "criterionText";
    static final String MAIN_STEP = ARKREQ + "mainStep";
    static final String EXTENSION_STEP = ARKREQ + "extensionStep";
    static final String REQUIREMENTS_POSITION = ARKREQ + "position";
    static final String CORE_POSITION = ARKNET + "position";
    static final String PART_OF = ARKDDD + "partOf";
    static final String CONSEQUENCE = ARKARCH + "consequence";
    static final String CONSIDERED_OPTION = ARKARCH + "consideredOption";

    /** The fixed fragment name of the one subdomain node of a bounded context. */
    static final String SUBDOMAIN_FRAGMENT = "Subdomain";

    /**
     * The edges from a resource to its children, with the local-name prefix of the child fragment
     * the write paths named them with when this step was frozen.
     */
    static final Map<String, String> CHILD_KINDS = Map.of(
            ACCEPTANCE_CRITERION, "AC",
            MAIN_STEP, "Step",
            EXTENSION_STEP, "Extension",
            CONSEQUENCE, "Consequence",
            CONSIDERED_OPTION, "Option");

    /**
     * Properties an earlier version wrote that the current model no longer has: a use case named
     * its actors through them until v0.8.0 renamed both to {@code arkreq:primaryRole}/
     * {@code arkreq:supportingRole} without a data migration. No tool reads them and the next
     * update of the use case would rewrite them away, so the migration drops them and lists the
     * actor each named; it does not map an actor to a role, there is no rule to derive one from.
     */
    static final Set<String> RETIRED_PROPERTIES = Set.of(
            ARKREQ + "primaryActor",
            ARKREQ + "supportingActor");

    /**
     * The properties whose object must be another resource, where a stored literal is dropped
     * rather than carried over: the set the shapes declared (an {@code sh:nodeKind sh:IRI} or an
     * {@code sh:class} on the property shape) when this step was frozen.
     */
    static final Set<String> OBJECT_PROPERTIES = Set.of(
            OSLC_RM + "constrainedBy",
            OSLC_RM + "satisfies",
            SKOS + "broader",
            SKOS + "inScheme",
            SKOS + "related",
            ARKARCH + "addressesRequirement",
            ARKARCH + "affectsContext",
            CONSEQUENCE,
            CONSIDERED_OPTION,
            ARKARCH + "relatedTo",
            ARKARCH + "supersededBy",
            ARKARCH + "usesTerm",
            ARKDDD + "delimitsTerm",
            ARKDDD + "downstream",
            ARKDDD + "hasAggregate",
            ARKDDD + "ubiquitousLanguageTerm",
            ARKDDD + "upstream",
            ARKPROC + "filledBy",
            ACCEPTANCE_CRITERION,
            ARKREQ + "extendsUseCase",
            EXTENSION_STEP,
            ARKREQ + "includesUseCase",
            MAIN_STEP,
            ARKREQ + "primaryRole",
            ARKREQ + "stepRealises",
            ARKREQ + "supportingRole",
            ARKREQ + "usesTerm");

    /**
     * The resource types by their report label, each with the classes a resource of it is typed
     * as; a subject typed with classes of two types counts as the earlier one.
     */
    static final Map<String, List<String>> RESOURCE_TYPES = orderedTypes();

    private LegacyLayoutVocabulary() {
    }

    private static Map<String, List<String>> orderedTypes() {
        Map<String, List<String>> types = new LinkedHashMap<>();
        types.put("requirement", List.of(ARKREQ + "FunctionalRequirement", ARKREQ + "NonFunctionalRequirement",
                ARKREQ + "Requirement"));
        types.put("constraint", List.of(ARKREQ + "TechnicalConstraint", ARKREQ + "BusinessConstraint",
                ARKREQ + "RegulatoryConstraint", ARKREQ + "Constraint"));
        types.put("use case", List.of(ARKREQ + "UseCase"));
        types.put("glossary term", List.of(SKOS + "Concept"));
        types.put("bounded context", List.of(ARKDDD + "BoundedContext"));
        types.put("context relationship", List.of(ARKDDD + "ContextRelationship"));
        types.put("architecture decision", List.of(ARKARCH + "ArchitectureDecisionRecord"));
        types.put("actor", List.of(ARKPROC + "HumanActor", ARKPROC + "SystemActor", ARKPROC + "LegalActor",
                ARKPROC + "GroupActor", ARKPROC + "Actor"));
        types.put("role", List.of(ARKPROC + "Role"));
        return Collections.unmodifiableMap(types);
    }
}
