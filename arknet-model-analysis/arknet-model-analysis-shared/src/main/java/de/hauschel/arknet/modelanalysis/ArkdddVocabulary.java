// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package de.hauschel.arknet.modelanalysis;

/**
 * The absolute IRIs of the {@code arkddd:} strategic-DDD vocabulary as Java {@code String}
 * constants - the single source of truth for the code that <em>reads</em> them: the traceability
 * read path in {@code arknet-model-evaluation-core}
 * ({@code de.hauschel.arknet.analysis.domain.TraceabilityGraph}, which scans {@link #DOMAIN_VISION}
 * for unlinked glossary mentions, traverses {@link #UPSTREAM}/{@link #DOWNSTREAM} for
 * {@code impact_analysis}, lists {@link #BOUNDED_CONTEXT_TYPE} and reads
 * {@link #UBIQUITOUS_LANGUAGE_TERM} for {@code isReferencedTerm}/{@code linkedTerms} and
 * {@link #DELIMITS_TERM} for {@code isReferencedTerm}/{@code delimitedTerms}), the store
 * report and the architecture tests. Bounded contexts and their relationships are written through
 * {@code submit} in {@code arknet-resource-access}, which reads its rules from the shapes and names
 * none of these constants.
 *
 * <p>Same rationale as {@link ArkreqVocabulary}: the literal IRI form of the ontology predicates,
 * classes and individuals the domain-modelling context publishes, as model analysis reads them.</p>
 *
 * <p><strong>Scope: the whole active module.</strong> Like {@code ArkprjVocabulary} and
 * {@link ArkarchVocabulary}, this class mirrors the whole active {@code arknet-ddd.ttl} module
 * (BoundedContext plus the strategic classification of its subdomain, plus the ContextRelationship
 * mapping layer), held against that ontology by a bidirectional architecture test
 * ({@code arknet-architecture-tests}). Domain and Subdomain as classes with their edges
 * ({@code partOf}, {@code hasContext}, {@code hasSubdomain}) and the tactical-DDD block (Aggregate,
 * Entity, ValueObject, ...) have no active consumer and stay parked in
 * {@code parked/arknet-ddd_parked.ttl}, sharing the namespace but out of this class's scope -
 * {@link #HAS_AGGREGATE_PROPERTY}'s range, {@code arkddd:Aggregate}, is one such parked class.</p>
 */
public final class ArkdddVocabulary {

    /** The namespace itself - the prefix every term below is built on, not a term of its own. */
    public static final String NAMESPACE = "https://w3id.org/arknet/ddd#";

    // ------------------------------------------------------------------
    // Subdomain classification
    // ------------------------------------------------------------------

    /**
     * {@code arkddd:SubdomainType} - the class of the three strategic-classification individuals
     * below ({@link #CORE_DOMAIN}/{@link #SUPPORTING_DOMAIN}/{@link #GENERIC_DOMAIN}). Named here
     * for the same completeness reason {@code arkarch:ADRStatus}/{@code ConsequenceType} are named
     * in {@link ArkarchVocabulary}: no adapter writes this class IRI as a triple component itself,
     * only the individuals it classifies and the {@link #SUBDOMAIN_TYPE_PROPERTY} edge that points
     * at them.
     */
    public static final String SUBDOMAIN_TYPE_CLASS = NAMESPACE + "SubdomainType";

    /** {@code arkddd:CoreDomain} - the differentiating heart of the business. */
    public static final String CORE_DOMAIN = NAMESPACE + "CoreDomain";

    /** {@code arkddd:SupportingDomain} - necessary but not differentiating. */
    public static final String SUPPORTING_DOMAIN = NAMESPACE + "SupportingDomain";

    /** {@code arkddd:GenericDomain} - a solved problem, often off-the-shelf software. */
    public static final String GENERIC_DOMAIN = NAMESPACE + "GenericDomain";

    /**
     * {@code arkddd:subdomainType} - BoundedContext -&gt; one of {@link #CORE_DOMAIN}/
     * {@link #SUPPORTING_DOMAIN}/{@link #GENERIC_DOMAIN}, the strategic classification of the
     * subdomain the context sits in, written as a flat field of the context.
     */
    public static final String SUBDOMAIN_TYPE_PROPERTY = NAMESPACE + "subdomainType";

    // ------------------------------------------------------------------
    // Bounded Context
    // ------------------------------------------------------------------

    /**
     * {@code arkddd:BoundedContext} - an explicit semantic boundary within which a domain model
     * holds consistently. Read by the traceability graph of the model analysis for its own
     * type-listing. Writing a bounded context, and resolving a {@code BC-N} reference from an ADR
     * or a context relationship, is {@code submit}'s job in {@code arknet-resource-access}.
     */
    public static final String BOUNDED_CONTEXT_TYPE = NAMESPACE + "BoundedContext";

    /**
     * {@code arkddd:domainVision} - BoundedContext -&gt; its vision text, one sentence describing
     * what it delivers and why it exists.
     */
    public static final String DOMAIN_VISION = NAMESPACE + "domainVision";

    /** {@code arkddd:ownedBy} - the team name or person URI responsible for this concept. */
    public static final String OWNED_BY_PROPERTY = NAMESPACE + "ownedBy";

    /**
     * {@code arkddd:ubiquitousLanguageTerm} - BoundedContext -&gt; a glossary term it uses
     * (read by {@code TraceabilityGraph}; the delete guard of {@code submit} derives the same edge
     * from the shapes).
     */
    public static final String UBIQUITOUS_LANGUAGE_TERM = NAMESPACE + "ubiquitousLanguageTerm";

    /**
     * {@code arkddd:delimitsTerm} - BoundedContext -&gt; a glossary term it names in its prose to
     * draw its boundary against it; deliberately not part of its language.
     */
    public static final String DELIMITS_TERM = NAMESPACE + "delimitsTerm";

    /**
     * {@code arkddd:hasAggregate} - BoundedContext -&gt; an aggregate that belongs to it. Its
     * range, {@code arkddd:Aggregate}, lives in the not-yet-published, parked tactical-DDD block
     * and is out of this class's scope (see the class javadoc).
     */
    public static final String HAS_AGGREGATE_PROPERTY = NAMESPACE + "hasAggregate";

    // ------------------------------------------------------------------
    // Context Mapping (relationship layer)
    // ------------------------------------------------------------------

    /**
     * {@code arkddd:ContextRelationship} - a directed relationship between two bounded contexts
     * with an explicit integration type. Written through {@code submit} in
     * {@code arknet-resource-access}, typed by the {@code /arknet-shapes.ttl} shape.
     */
    public static final String CONTEXT_RELATIONSHIP_TYPE = NAMESPACE + "ContextRelationship";

    /**
     * {@code arkddd:RelationshipType} - the class of the eight relationship-type individuals below.
     * Named here for the same completeness reason {@link #SUBDOMAIN_TYPE_CLASS} is: no adapter
     * writes this class IRI as a triple component itself, only the individuals it classifies and
     * the {@link #RELATIONSHIP_TYPE_PROPERTY} edge that points at them.
     */
    public static final String RELATIONSHIP_TYPE_CLASS = NAMESPACE + "RelationshipType";

    /** {@code arkddd:Partnership} - both teams coordinate closely as equals. */
    public static final String PARTNERSHIP = NAMESPACE + "Partnership";

    /** {@code arkddd:SharedKernel} - a shared subset of code/model requiring close coordination. */
    public static final String SHARED_KERNEL = NAMESPACE + "SharedKernel";

    /** {@code arkddd:CustomerSupplier} - downstream is customer, upstream is supplier. */
    public static final String CUSTOMER_SUPPLIER = NAMESPACE + "CustomerSupplier";

    /** {@code arkddd:Conformist} - downstream adopts upstream's model with no translation layer. */
    public static final String CONFORMIST = NAMESPACE + "Conformist";

    /** {@code arkddd:AnticorruptionLayer} - downstream protects its model behind a translation layer. */
    public static final String ANTICORRUPTION_LAYER = NAMESPACE + "AnticorruptionLayer";

    /** {@code arkddd:OpenHostService} - upstream offers a defined, stable protocol to several consumers. */
    public static final String OPEN_HOST_SERVICE = NAMESPACE + "OpenHostService";

    /** {@code arkddd:PublishedLanguage} - upstream publishes a formal exchange format. */
    public static final String PUBLISHED_LANGUAGE = NAMESPACE + "PublishedLanguage";

    /** {@code arkddd:SeparateWays} - no integration at all, a deliberate decoupling. */
    public static final String SEPARATE_WAYS = NAMESPACE + "SeparateWays";

    /**
     * {@code arkddd:upstream} - ContextRelationship -&gt; the BoundedContext whose model/protocol
     * prevails (issue #293).
     */
    public static final String UPSTREAM = NAMESPACE + "upstream";

    /**
     * {@code arkddd:downstream} - ContextRelationship -&gt; the BoundedContext that consumes
     * {@link #UPSTREAM}'s model/protocol (issue #293).
     */
    public static final String DOWNSTREAM = NAMESPACE + "downstream";

    /** {@code arkddd:relationshipType} - ContextRelationship -&gt; one of the eight individuals above. */
    public static final String RELATIONSHIP_TYPE_PROPERTY = NAMESPACE + "relationshipType";

    private ArkdddVocabulary() {
    }
}
