// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package de.hauschel.arknet.modelanalysis;

/**
 * The absolute IRIs of the {@code arkact:} actor vocabulary as Java {@code String} constants - the
 * single source of truth for the code that <em>reads</em> them: the traceability read path in
 * {@code arknet-model-evaluation-core} ({@code de.hauschel.arknet.analysis.domain.TraceabilityGraph}),
 * the store report and the architecture tests that hold the Actor taxonomy against the shipped
 * ontology ({@code ActorVocabularyMatchesOntologyTest}).
 *
 * <p>Same rationale as {@link ArkreqVocabulary}: the literal IRI form of the ontology classes and
 * properties the actor context publishes, as model analysis reads them.</p>
 *
 * <p><strong>Scope: the whole active module.</strong> This class mirrors the whole active
 * {@code arknet-actor.ttl} module (the Actor taxonomy plus the Role resource and its occupancy
 * edge), like {@code ArkprjVocabulary}, {@link ArkarchVocabulary} and {@link ArkdddVocabulary} -
 * held against that ontology by a bidirectional architecture test ({@code arknet-architecture-tests}).</p>
 */
public final class ArkactVocabulary {

    /** The namespace itself - the prefix every term below is built on, not a term of its own. */
    public static final String NAMESPACE = "https://w3id.org/arknet/actor#";

    /**
     * {@code arkact:Actor} - someone or something that can act on the system under description,
     * or hold an interest in it, or both; {@code rdfs:subClassOf prov:Agent}. The abstract
     * superclass of the four concrete types below - no adapter ever asserts this type itself, only
     * one of its subclasses. Read by the actor out-adapter's SHACL gate, which reasons over the
     * {@code rdfs:subClassOf} chain so {@code actshapes:ActorShape} fires against a
     * concretely-typed actor, and by the architecture tests that hold the taxonomy and its
     * {@code arkact:filledBy} delete-guard against the shipped ontology. Since ADR-37/
     * kogn-io/arknet#405 Part C, {@code arkreq:primaryRole}/{@code supportingRole}'s
     * {@code sh:class} constraint targets {@link #ROLE_TYPE} instead - this class is no longer a
     * validation-only context asserted for a use case's referenced actor.
     */
    public static final String ACTOR_TYPE = NAMESPACE + "Actor";

    /** {@code arkact:HumanActor} - a natural person who participates in the process. */
    public static final String HUMAN_ACTOR_TYPE = NAMESPACE + "HumanActor";

    /** {@code arkact:SystemActor} - an external system or service that participates in the process. */
    public static final String SYSTEM_ACTOR_TYPE = NAMESPACE + "SystemActor";

    /**
     * {@code arkact:LegalActor} - a legal person (organization, company, association) that
     * participates in the process, as opposed to a natural person acting on its behalf.
     */
    public static final String LEGAL_ACTOR_TYPE = NAMESPACE + "LegalActor";

    /**
     * {@code arkact:GroupActor} - a group without a legal form of its own, acting or holding an
     * interest collectively rather than through one identifiable natural or legal person.
     */
    public static final String GROUP_ACTOR_TYPE = NAMESPACE + "GroupActor";

    /**
     * {@code arkact:Role} - a named function in which someone or something acts or holds an
     * interest, named independently of who fills it (ADR-37). A second, independent resource type
     * in this module, not a subclass of {@link #ACTOR_TYPE}: an actor is rigid, a role is
     * anti-rigid, and an anti-rigid type may not subclass a rigid one. Since ADR-37/
     * kogn-io/arknet#405 Part C, this is also the {@code sh:class} target of
     * {@code arkreq:primaryRole}/{@code supportingRole} - the use case's edges to the role whose
     * (respectively a supporting) goal it fulfils, formerly targeting {@link #ACTOR_TYPE}.
     */
    public static final String ROLE_TYPE = NAMESPACE + "Role";

    /**
     * {@code arkact:filledBy} - the optional, multivalued edge from a {@link #ROLE_TYPE} to the
     * {@link #ACTOR_TYPE}(s) that currently occupy it (ADR-37). The specification never reads this
     * edge; only evaluating views display the occupancy.
     */
    public static final String FILLED_BY = NAMESPACE + "filledBy";

    private ArkactVocabulary() {
    }
}
