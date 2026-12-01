// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package de.hauschel.arknet.persistence;

/**
 * The absolute IRIs of the {@code arkreq:} object properties that carry cross-resource edges in
 * the store, plus the literal-valued properties reached one hop past such an edge
 * ({@code arkreq:criterionText}, {@code arkreq:stepText}, {@code arknet:position}) that the same
 * readers scan on the resource at its far end, plus the type IRIs the traceability traversal
 * tests those edges' endpoints against, as Java {@code String} constants - the single source of
 * truth shared by the code that <em>writes</em> them (the {@code *-adapter-kogniordf}
 * out-adapters) and the code that <em>reads</em> them ({@code arknet-app}'s traceability read
 * path, {@code de.hauschel.arknet.analysis.domain.TraceabilityGraph}, and its report renderer,
 * {@code de.hauschel.arknet.mcp.report.HtmlReportRenderer}).
 *
 * <p><strong>Why here, and why this is technology, not domain vocabulary.</strong> These are RDF
 * serialization constants: the literal IRI form of ontology predicates and classes. The
 * bounded-context cores deliberately never see them - opaque identity keeps IRIs out of the
 * domain - so they are <em>not</em> domain vocabulary in the sense that keeps
 * {@code arknet-shared-kernel} free of such concerns; putting them in the kernel would leak RDF
 * serialization into the domain the cores consume. They belong with the other RDF-serialization
 * support in this module (alongside {@link SparqlTerms}, which serializes arbitrary IRIs), and
 * they are consumed by exactly the three modules that already depend on
 * {@code arknet-persistence-support}: the two out-adapters (for the SHACL write gate) and
 * {@code arknet-app} (for {@code SparqlTerms}). Being plain {@code String}s, they keep this
 * module RDF4J-free untouched.</p>
 *
 * <p>Before this class each of those places declared its own private copy of the same IRI
 * literals. That compiled and tested green even when they drifted: rename a predicate or type in
 * the ontology and one out-adapter, and the traceability traversal would keep compiling but
 * silently stop finding the edge or classifying the resource (emptier traversals, more false
 * "orphans"). Naming each IRI once here removes that failure mode - a rename now touches one Java
 * constant (plus the {@code .ttl}).</p>
 *
 * <p>Scope is deliberately narrow: only the predicates and type IRIs an {@code arknet-app} read
 * path or an {@code arknet-architecture-tests} check traverses, reads or tests - whether
 * traversed as an edge or merely read as a literal - live here. Single-adapter predicates ({@code arkreq:status}, {@code arkreq:priority}, ...) are not
 * cross-module-duplicated in the same way and stay with their one owner.</p>
 */
public final class ArkreqVocabulary {

    private static final String NAMESPACE = "https://w3id.org/arknet/requirements#";
    private static final String SKOS_NAMESPACE = "http://www.w3.org/2004/02/skos/core#";
    private static final String OSLC_RM_NAMESPACE = "http://open-services.net/ns/rm#";
    private static final String DCTERMS_NAMESPACE = "http://purl.org/dc/terms/";

    /** {@code arkreq:usesTerm} - Requirement/UseCase -&gt; glossary Term (issue #329). */
    public static final String USES_TERM = NAMESPACE + "usesTerm";

    /**
     * {@code arkreq:primaryRole} - UseCase -&gt; the role whose goal it fulfils (an
     * {@code arkact:Role}; ADR-37/kogn-io/arknet#405 Part C - formerly {@code arkreq:primaryActor}
     * targeting an {@code arkact:Actor}; renamed without a compatibility read path).
     */
    public static final String PRIMARY_ROLE = NAMESPACE + "primaryRole";

    /**
     * {@code arkreq:supportingRole} - UseCase -&gt; a supporting role the system calls upon (an
     * {@code arkact:Role}; ADR-37/kogn-io/arknet#405 Part C - formerly {@code arkreq:supportingActor}
     * targeting an {@code arkact:Actor}; renamed without a compatibility read path).
     */
    public static final String SUPPORTING_ROLE = NAMESPACE + "supportingRole";

    /** {@code arkreq:mainStep} - UseCase -&gt; a main-flow Step. */
    public static final String MAIN_STEP = NAMESPACE + "mainStep";

    /** {@code arkreq:extensionStep} - UseCase -&gt; an extension (alternative/exception) Step. */
    public static final String EXTENSION_STEP = NAMESPACE + "extensionStep";

    /** {@code arkreq:realises} - Step -&gt; the Requirement it realises. */
    public static final String STEP_REALISES = NAMESPACE + "realises";

    /**
     * {@code arkreq:scopedTo} - Requirement -&gt; the BoundedContext it is realised in. Declared in
     * the requirements ontology, but read by the bounded-context out-adapter: it is one of the
     * edges that hold a context against {@code bc_delete} (kogn-io/arknet#566), which is why the
     * IRI is named here rather than privately in either adapter.
     */
    public static final String SCOPED_TO = NAMESPACE + "scopedTo";

    /**
     * {@code arkreq:dependsOn} - Requirement -&gt; another Requirement it presupposes. An edge the
     * ontology declares and no tool writes yet; the requirements out-adapter reads it as one of
     * the edges that hold a requirement against {@code req_delete} (kogn-io/arknet#566), so a
     * later tool that starts writing it finds the guard already in place.
     */
    public static final String DEPENDS_ON = NAMESPACE + "dependsOn";

    /**
     * {@code oslc_rm:satisfies} - UseCase -&gt; the Requirement it satisfies. Reused from OSLC RM
     * like {@link #CONSTRAINED_BY}, and named here for the same reason as {@link #SCOPED_TO}: the
     * use-cases out-adapter writes it, the requirements out-adapter reads it as an edge that holds
     * a requirement against {@code req_delete} (kogn-io/arknet#566).
     */
    public static final String SATISFIES = OSLC_RM_NAMESPACE + "satisfies";

    /**
     * {@code arkreq:includesUseCase} - UseCase -&gt; a UseCase it binds in (UML include). Declared
     * in the ontology and not written by any tool yet; read as an edge that holds a use case
     * against {@code uc_delete} (kogn-io/arknet#566).
     */
    public static final String INCLUDES_USE_CASE = NAMESPACE + "includesUseCase";

    /**
     * {@code arkreq:extendsUseCase} - UseCase -&gt; a UseCase it optionally extends (UML extend).
     * Declared in the ontology and not written by any tool yet; read as an edge that holds a use
     * case against {@code uc_delete} (kogn-io/arknet#566).
     */
    public static final String EXTENDS_USE_CASE = NAMESPACE + "extendsUseCase";

    /**
     * {@code arkreq:stepText} - the text of a main-flow Step or of an extension, reached one hop
     * past {@link #MAIN_STEP} or {@link #EXTENSION_STEP}. Shared here since issue #319, when the
     * HTML report became a reader of it: it builds a step's language switch from the literals
     * under this predicate, the same way it does for {@link #CRITERION_TEXT}.
     */
    public static final String STEP_TEXT = NAMESPACE + "stepText";

    /**
     * {@code arkreq:acceptanceCriterion} - Requirement -&gt; one positioned, testable
     * {@code arkreq:AcceptanceCriterion} resource (issue #266; formerly a literal-valued
     * {@code xsd:string} property, now an object property mirroring {@code arkreq:mainStep}).
     */
    public static final String ACCEPTANCE_CRITERION = NAMESPACE + "acceptanceCriterion";

    /**
     * {@code arkreq:AcceptanceCriterion} - the class of a requirement's positioned criterion
     * resource. Shared here because the startup migration in {@code arknet-app} turns a criterion
     * stored as a literal into such a resource.
     */
    public static final String ACCEPTANCE_CRITERION_TYPE = NAMESPACE + "AcceptanceCriterion";

    /**
     * {@code arkreq:criterionText} - AcceptanceCriterion -&gt; its testable "Done when ..." text
     * (issue #266). Shared here because {@code arknet-app}'s traceability read path needs it too,
     * to scan a requirement's acceptance-criteria prose for unlinked glossary mentions - the same
     * reason {@link #ACCEPTANCE_CRITERION} itself is already shared.
     */
    public static final String CRITERION_TEXT = NAMESPACE + "criterionText";


    /**
     * {@code oslc_rm:constrainedBy} - Requirement/UseCase -&gt; Constraint (issue #329). Reused
     * from OSLC RM (not an {@code arkreq:}-namespaced predicate), same as
     * {@code oslc_rm:satisfies}/{@code decomposedBy} the requirements ontology reuses without a
     * local declaration - see {@code arknet-requirements.ttl}'s own comment on that convention.
     */
    public static final String CONSTRAINED_BY = OSLC_RM_NAMESPACE + "constrainedBy";

    /**
     * {@code arkreq:goal} - the goal a use case's primary actor pursues; the closest thing
     * a use case has to a description, so this is one of the fields the term-co-occurrence read
     * path (issue #108) and the unlinked-mention scan (issue #333) treat as use-case prose text.
     */
    public static final String USE_CASE_GOAL = NAMESPACE + "goal";

    /**
     * {@code arkreq:designScope} - the system/boundary under design a use case is scoped to;
     * optional. Shared here since issue #333, when {@code TraceabilityGraph#useCaseFieldTexts}
     * became a second reader beyond the use-cases out-adapter.
     */
    public static final String DESIGN_SCOPE = NAMESPACE + "designScope";

    /**
     * {@code arkreq:trigger} - the event that starts a use case; optional. Shared here since
     * issue #333, for the same reason as {@link #DESIGN_SCOPE}.
     */
    public static final String TRIGGER = NAMESPACE + "trigger";

    /**
     * {@code arkreq:precondition} - what must hold before a use case runs; optional.
     * Shared here since issue #333, for the same reason as {@link #DESIGN_SCOPE}.
     */
    public static final String USE_CASE_PRECONDITION = NAMESPACE + "precondition";

    /**
     * {@code arkreq:postcondition} - what holds after a successful use-case run;
     * optional. Shared here since issue #333, for the same reason as {@link #DESIGN_SCOPE}.
     */
    public static final String USE_CASE_POSTCONDITION = NAMESPACE + "postcondition";

    /** {@code arkreq:FunctionalRequirement} - the type of a functional requirement. */
    public static final String FUNCTIONAL_REQUIREMENT_TYPE = NAMESPACE + "FunctionalRequirement";

    /** {@code arkreq:NonFunctionalRequirement} - the type of a non-functional requirement. */
    public static final String NON_FUNCTIONAL_REQUIREMENT_TYPE = NAMESPACE + "NonFunctionalRequirement";

    /**
     * {@code arkreq:Requirement} - the abstract superclass both requirement subtypes specialize;
     * the {@code rdfs:range}/{@code sh:class} every edge into a requirement names, read by the
     * delete-guard architecture test the same way it already reads {@link #CONSTRAINT_TYPE}
     * (kogn-io/arknet#566).
     */
    public static final String REQUIREMENT_TYPE = NAMESPACE + "Requirement";

    /** {@code arkreq:UseCase} - the type of a flow-oriented use case. */
    public static final String USE_CASE_TYPE = NAMESPACE + "UseCase";

    /** {@code arkreq:Step} - the type of a use case's main-flow/extension step. */
    public static final String STEP_TYPE = NAMESPACE + "Step";

    /** {@code skos:Concept} - the type of a glossary term. */
    public static final String CONCEPT_TYPE = SKOS_NAMESPACE + "Concept";

    /**
     * {@code skos:broader} - Term -&gt; the broader (superordinate) Term it specializes
     * (issue #252). Only this forward direction is ever asserted as a triple - {@code
     * skos:narrower} is left to a reader, never written a second time by hand.
     */
    public static final String BROADER = SKOS_NAMESPACE + "broader";

    /**
     * {@code skos:related} - Term -&gt; an associatively (non-hierarchically) related Term
     * (kogn-io/arknet#420). The property is symmetric, and only one direction is ever asserted as
     * a triple: the reverse direction is read backwards and merged into one list on the way out,
     * exactly the way the ADR bounded context handles {@code arkarch:relatedTo}.
     */
    public static final String RELATED = SKOS_NAMESPACE + "related";

    /**
     * {@code skos:definition} - the meaning of a glossary term; scanned as its prose text by the
     * term-mention sweep of {@code orphan_check}'s unlinked-mention check (issue #252).
     */
    public static final String DEFINITION = SKOS_NAMESPACE + "definition";

    /**
     * {@code arkreq:Constraint} - the abstract superclass every constraint subtype specializes;
     * the {@code sh:class} the {@code oslc_rm:constrainedBy} property shapes constrain their
     * target to (kogn-io/arknet#481), read by the delete-guard architecture test the same way it
     * already reads {@link #CONCEPT_TYPE}/{@link ArkprocVocabulary#ACTOR_TYPE} - only
     * {@code arknet-architecture-tests} reads it, no {@code arknet-app} path does.
     */
    public static final String CONSTRAINT_TYPE = NAMESPACE + "Constraint";

    /** {@code arkreq:TechnicalConstraint} - the type of a technical constraint. */
    public static final String TECHNICAL_CONSTRAINT_TYPE = NAMESPACE + "TechnicalConstraint";

    /** {@code arkreq:BusinessConstraint} - the type of a business constraint. */
    public static final String BUSINESS_CONSTRAINT_TYPE = NAMESPACE + "BusinessConstraint";

    /** {@code arkreq:RegulatoryConstraint} - the type of a regulatory constraint. */
    public static final String REGULATORY_CONSTRAINT_TYPE = NAMESPACE + "RegulatoryConstraint";

    /** {@code arkreq:statement} - the statement of a constraint, multilingual. */
    public static final String CONSTRAINT_STATEMENT = NAMESPACE + "statement";

    /** {@code dcterms:title} - the title of a requirement, a constraint or a use case, multilingual. */
    public static final String TITLE = DCTERMS_NAMESPACE + "title";

    /** {@code dcterms:description} - the description of a requirement, multilingual. */
    public static final String DESCRIPTION = DCTERMS_NAMESPACE + "description";

    /** {@code arkreq:rationale} - why a requirement exists; optional, multilingual. */
    public static final String RATIONALE = NAMESPACE + "rationale";

    /** {@code arkreq:priority} - the MoSCoW priority of a requirement, an individual of {@code arkreq:Priority}. */
    public static final String PRIORITY = NAMESPACE + "priority";

    /** {@code arkreq:status} - the lifecycle status of a requirement, an individual of {@code arkreq:RequirementStatus}. */
    public static final String STATUS = NAMESPACE + "status";

    /** {@code arkreq:qualityCategory} - the quality category of a non-functional requirement; optional. */
    public static final String QUALITY_CATEGORY = NAMESPACE + "qualityCategory";

    /**
     * {@code skos:prefLabel} - the one word of a glossary term, the same under every language tag; the
     * label a reference to the term is shown by.
     */
    public static final String PREF_LABEL = SKOS_NAMESPACE + "prefLabel";

    private ArkreqVocabulary() {
    }
}
