// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package de.hauschel.arknet.persistence;

/**
 * The absolute IRIs of the {@code arkarch:} architecture-decision vocabulary as Java
 * {@code String} constants - the single source of truth for the code that <em>reads</em> them: the
 * traceability read path in {@code arknet-model-evaluation-core}
 * ({@code de.hauschel.arknet.analysis.domain.TraceabilityGraph}, which traverses
 * {@code addressesRequirement}/{@code affectsContext}/{@code usesTerm} and a leftover
 * {@code supersedes} backwards and {@code supersededBy} forwards for {@code impact_analysis}), the
 * decision-record reader of {@code adr_check}, the store report and the architecture tests.
 *
 * <p>Same rationale as {@link ArkreqVocabulary} and {@link ArkdddVocabulary}: these are RDF
 * serialization constants, the literal IRI form of ontology predicates, classes and individuals.
 * Being plain {@code String}s they leave this module's RDF4J-freedom untouched.</p>
 *
 * <p><strong>Scope: the whole active module.</strong> Like {@link ArkprjVocabulary} and
 * {@link ArkdddVocabulary}, this class mirrors its whole ontology module and is held against it by
 * a bidirectional architecture test ({@code arknet-architecture-tests}). The active
 * {@code arknet-architecture.ttl} is ADR-only (the remaining ISO-42010 concepts stay parked), so
 * "the whole module" and "what the ADR context writes" coincide here. The one exception is
 * {@link #ADR_CONSEQUENCES} and {@link #ADR_ALTERNATIVES}: parked, read only, held against the
 * parked ontology instead.</p>
 *
 * <p><strong>Supersession.</strong> {@link #SUPERSEDED_BY} is written on the <em>superseded</em>
 * decision, together with its status {@link #SUPERSEDED}, in one {@code submit} document - the two
 * are coupled by a bi-implication that {@code architecture-shapes.ttl} enforces at the write gate.
 * {@link #SUPERSEDES} is never written: it names the inverse direction, under which the generic
 * read merges the incoming {@code supersededBy} edges. A stored {@code supersedes} triple is a
 * leftover of an earlier release that the schema migration kept because the superseded decision
 * records no such successor. {@code resource_get} and the store report show such a leftover like the
 * merged inverse direction; {@code impact_analysis} follows it backwards because the delete guard of
 * {@code submit} blocks on it; {@code adr_check} does not read it. {@link #RELATED_TO} is written in
 * one direction only, although the ontology declares it an {@code owl:SymmetricProperty}: a
 * {@code submit} document writes only the forward triple, and a reader sees both directions via a
 * reverse read.</p>
 */
public final class ArkarchVocabulary {

    private static final String NAMESPACE = "https://w3id.org/arknet/architecture#";

    /**
     * {@code https://w3id.org/arknet/core#} - the generic core namespace {@link #NAME} below borrows
     * from (the position of a consequence or considered option is the shared
     * {@link ArknetVocabulary#POSITION}), the same cross-namespace-constant precedent
     * {@link ArkreqVocabulary#CONSTRAINED_BY} already sets for a single predicate this module's
     * write/read pair both need named once.
     */
    private static final String CORE_NAMESPACE = "https://w3id.org/arknet/core#";

    /** {@code arkarch:ADR} - the type of an architecture decision record. */
    public static final String ADR_TYPE = NAMESPACE + "ADR";

    /**
     * {@code arknet:name} - an ADR's own decision name, and (kogn-io/arknet#357) a
     * {@link #CONSIDERED_OPTION_TYPE_CLASS}'s short option name.
     */
    public static final String NAME = CORE_NAMESPACE + "name";


    /** {@code arkarch:context} - ADR -&gt; why the decision was necessary. */
    public static final String ADR_CONTEXT = NAMESPACE + "context";

    /** {@code arkarch:decision} - ADR -&gt; what was decided. */
    public static final String ADR_DECISION = NAMESPACE + "decision";

    /**
     * {@code arkarch:adrConsequences} - ADR -&gt; the decision's positive and negative consequences,
     * as a single flat string. No write path produces this predicate (see {@link #CONSEQUENCE}),
     * but the decision-record reader of the model analysis falls back to it for a record that
     * carries one and no {@code arkarch:Consequence} child, synthesising a single neutral
     * consequence from it (never persisted). Parked ({@code parked/arknet-architecture_parked.ttl}).
     */
    public static final String ADR_CONSEQUENCES = NAMESPACE + "adrConsequences";

    /**
     * {@code arkarch:adrAlternatives} - ADR -&gt; the considered but rejected options (MADR), as a
     * single flat string. No write path produces this predicate (see {@link #CONSIDERED_OPTION}),
     * but the decision-record reader falls back to it like to {@link #ADR_CONSEQUENCES},
     * synthesising a single outcome-less {@code arkarch:ConsideredOption} from it. Parked like
     * {@link #ADR_CONSEQUENCES}.
     */
    public static final String ADR_ALTERNATIVES = NAMESPACE + "adrAlternatives";

    /**
     * {@code arkarch:Consequence} - a single positive, negative or neutral consequence of a decision,
     * its own resource in place of the flat {@link #ADR_CONSEQUENCES} string - mirrors
     * {@code arkreq:AcceptanceCriterion}.
     */
    public static final String CONSEQUENCE_TYPE_CLASS = NAMESPACE + "Consequence";

    /** {@code arkarch:consequence} - ADR -&gt; one of its {@link #CONSEQUENCE_TYPE_CLASS} resources. */
    public static final String CONSEQUENCE = NAMESPACE + "consequence";

    /** {@code arkarch:statement} - Consequence -&gt; its multilingual text. */
    public static final String CONSEQUENCE_STATEMENT = NAMESPACE + "statement";

    /** {@code arkarch:consequenceType} - Consequence -&gt; one of the three {@link #CONSEQUENCE_TYPE} individuals. */
    public static final String CONSEQUENCE_TYPE_PROPERTY = NAMESPACE + "consequenceType";

    /** {@code arkarch:ConsequenceType} - the class of the three consequence-type individuals below. */
    public static final String CONSEQUENCE_TYPE = NAMESPACE + "ConsequenceType";

    /** {@code arkarch:Positive} - a beneficial consequence. */
    public static final String POSITIVE = NAMESPACE + "Positive";

    /** {@code arkarch:Negative} - a detrimental consequence. */
    public static final String NEGATIVE = NAMESPACE + "Negative";

    /**
     * {@code arkarch:Neutral} - neither clearly beneficial nor detrimental; also the type the
     * decision-record reader assigns a consequence it synthesises from {@link #ADR_CONSEQUENCES}.
     */
    public static final String NEUTRAL = NAMESPACE + "Neutral";

    /**
     * {@code arkarch:ConsideredOption} - a single option considered while making a decision, its own
     * resource in place of the flat {@link #ADR_ALTERNATIVES} string - mirrors
     * {@link #CONSEQUENCE_TYPE_CLASS} in shape.
     */
    public static final String CONSIDERED_OPTION_TYPE_CLASS = NAMESPACE + "ConsideredOption";

    /** {@code arkarch:consideredOption} - ADR -&gt; one of its {@link #CONSIDERED_OPTION_TYPE_CLASS} resources. */
    public static final String CONSIDERED_OPTION = NAMESPACE + "consideredOption";

    /** {@code arkarch:rationale} - ConsideredOption -&gt; its multilingual reasoning text. */
    public static final String OPTION_RATIONALE = NAMESPACE + "rationale";

    /** {@code arkarch:outcome} - ConsideredOption -&gt; one of the two {@link #OPTION_OUTCOME} individuals. */
    public static final String OPTION_OUTCOME_PROPERTY = NAMESPACE + "outcome";

    /** {@code arkarch:OptionOutcome} - the class of the two option-outcome individuals below. */
    public static final String OPTION_OUTCOME = NAMESPACE + "OptionOutcome";

    /** {@code arkarch:Chosen} - the option that was actually picked; at most one per decision. */
    public static final String CHOSEN = NAMESPACE + "Chosen";

    /**
     * {@code arkarch:OptionRejected} - an option that was considered and turned down. Deliberately
     * not named {@code arkarch:Rejected}: that IRI already denotes the unrelated
     * {@link #REJECTED} {@code ADRStatus} individual ("the decision itself was rejected while
     * still proposed") - the issue's literal wording ("Chosen/Rejected") would have collided one
     * individual across two different {@code owl:NamedIndividual} classes, so this name was chosen
     * instead (kogn-io/arknet#357, deviation noted in the PR description).
     */
    public static final String OPTION_REJECTED = NAMESPACE + "OptionRejected";

    /** {@code arkarch:decisionDate} - ADR -&gt; the date the decision was made ({@code xsd:date}). */
    public static final String DECISION_DATE = NAMESPACE + "decisionDate";

    /**
     * {@code arkarch:supersedes} - ADR -&gt; an older ADR this one replaces, the inverse of
     * {@link #SUPERSEDED_BY}. Never written: the written edge is {@link #SUPERSEDED_BY}, on the
     * <em>superseded</em> decision. The term names the merged inverse direction a reader shows on the
     * successor; the schema migration removes a stored triple of an earlier release wherever
     * {@link #SUPERSEDED_BY} records the same succession.
     */
    public static final String SUPERSEDES = NAMESPACE + "supersedes";

    /**
     * {@code arkarch:supersededBy} - ADR -&gt; the newer ADR replacing it ({@code owl:inverseOf}
     * {@link #SUPERSEDES}). Written on the <em>superseded</em> decision, together with its
     * {@link #ADR_STATUS} transitioning to {@link #SUPERSEDED}, in one {@code submit} document
     * (kogn-io/arknet#357) - the two are coupled by a bi-implication;
     * {@code architecture-shapes.ttl}'s {@code ashapes:ADR-supersededByRequiresSupersededStatus}
     * and {@code ashapes:ADR-supersededNeedsSuccessor} enforce it at the write gate as two shapes
     * (kogn-io/arknet#359).
     */
    public static final String SUPERSEDED_BY = NAMESPACE + "supersededBy";

    /**
     * {@code arkarch:relatedTo} - ADR &lt;-&gt; ADR, a loose symmetric cross-reference. Written by
     * {@code submit} in the forward direction only, even though the ontology
     * declares it an {@code owl:SymmetricProperty}: a reader sees both directions because it
     * unions the forward edges with a reverse read, not because a second
     * triple was maintained by hand.
     */
    public static final String RELATED_TO = NAMESPACE + "relatedTo";

    /** {@code arkarch:addressesRequirement} - ADR -&gt; the {@code arkreq:Requirement} it addresses. */
    public static final String ADDRESSES_REQUIREMENT = NAMESPACE + "addressesRequirement";

    /** {@code arkarch:affectsContext} - ADR -&gt; the {@code arkddd:BoundedContext} it affects. */
    public static final String AFFECTS_CONTEXT = NAMESPACE + "affectsContext";

    /**
     * {@code arkarch:usesTerm} - ADR -&gt; a {@code skos:Concept} glossary term it uses
     * (kogn-io/arknet#393). An own property rather than an extension of the shared
     * {@code arkreq:usesTerm} domain: that domain is widened to a union of
     * {@code arkreq:Requirement}/{@code arkreq:UseCase} only because both live in the same
     * {@code arkreq} namespace/bounded context, a justification that does not carry over to an ADR,
     * which lives in its own {@code arkarch} namespace/bounded context - the same choice
     * {@link #AFFECTS_CONTEXT}'s sibling {@code arkddd:ubiquitousLanguageTerm} already made.
     */
    public static final String USES_TERM = NAMESPACE + "usesTerm";

    /** {@code arkarch:ADRStatus} - the class of the lifecycle status individuals below. */
    public static final String ADR_STATUS_TYPE = NAMESPACE + "ADRStatus";

    /** {@code arkarch:status} - ADR -&gt; its current lifecycle status individual. */
    public static final String ADR_STATUS = NAMESPACE + "status";

    /** {@code arkarch:Proposed} - proposed, not yet accepted. */
    public static final String PROPOSED = NAMESPACE + "Proposed";

    /** {@code arkarch:Accepted} - accepted and in force. */
    public static final String ACCEPTED = NAMESPACE + "Accepted";

    /** {@code arkarch:Rejected} - rejected while still proposed. */
    public static final String REJECTED = NAMESPACE + "Rejected";

    /** {@code arkarch:Deprecated} - obsolete without a successor. */
    public static final String DEPRECATED = NAMESPACE + "Deprecated";

    /**
     * {@code arkarch:Superseded} - replaced by a newer decision; a real {@code AdrStatus} value
     * (kogn-io/arknet#357), set together with {@link #SUPERSEDED_BY} in one write.
     */
    public static final String SUPERSEDED = NAMESPACE + "Superseded";

    private ArkarchVocabulary() {
    }
}
