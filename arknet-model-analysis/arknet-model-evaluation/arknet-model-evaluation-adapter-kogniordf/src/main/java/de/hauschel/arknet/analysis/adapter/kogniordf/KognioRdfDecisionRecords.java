// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package de.hauschel.arknet.analysis.adapter.kogniordf;

import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.Predicate;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import de.hauschel.arknet.analysis.application.port.out.DecisionRecords;
import de.hauschel.arknet.analysis.domain.DecisionCorpus;
import de.hauschel.arknet.analysis.domain.DecisionRecord;
import de.hauschel.arknet.kernel.DisplayLocale;
import de.hauschel.arknet.kernel.LocalizedLiteral;
import de.hauschel.arknet.kernel.ProjectId;
import de.hauschel.arknet.persistence.ArkarchVocabulary;
import de.hauschel.arknet.persistence.ArknetVocabulary;
import de.hauschel.arknet.persistence.RdfNode;
import de.hauschel.arknet.persistence.StoreReader;
import de.hauschel.arknet.persistence.StoreResource;
import de.hauschel.arknet.persistence.Triple;

/**
 * Serves {@link DecisionRecords} out of the project's dataset: one snapshot read through the shared
 * store read path, assembled into decisions from the {@code arkarch:} vocabulary the decision
 * context publishes.
 *
 * <p><strong>What makes a record readable.</strong> An {@code arkarch:ADR} with an IRI and a
 * {@code dcterms:identifier}, a recognised {@code arkarch:status}, and a non-blank name, context
 * and decision in the chosen language variant. A record that also breaks one of the decision
 * context's own invariants - consequence or option positions not running 1..n, more than one chosen
 * option, a supersession edge without the status Superseded or the other way round, an edge to
 * itself - is left out as well rather than half-read. Every left-out record still counts in
 * {@link DecisionCorpus#recordedCount()}, so the check can say that the corpus was not fully
 * visible, and is named with its code and reason in a {@code WARN} log line, where that note
 * sends the reader.</p>
 *
 * <p><strong>Child resources.</strong> A consequence counts with a position, a recognised
 * {@code arkarch:consequenceType} and a non-blank statement in the chosen language variant; a
 * considered option with a position, a recognised {@code arkarch:outcome}, and a name and a
 * rationale in the chosen language variant. A record without structured consequences or options
 * falls back to the flat {@code arkarch:adrConsequences}/{@code arkarch:adrAlternatives} literal
 * of the releases before kogn-io/arknet#357, read as one entry.</p>
 *
 * <p><strong>Peer edges in both directions.</strong> {@code arkarch:relatedTo} is symmetric and
 * {@code arkarch:supersededBy} the inverse of {@code arkarch:supersedes}, but each is written on one
 * side only. {@link DecisionRecord#linkedDecisions()} therefore merges both directions over the
 * whole corpus: a {@code supersededBy} edge (resolved to the successor's code even when the
 * successor itself is unreadable), a {@code relatedTo} edge between two readable records, and a
 * {@code supersedes} edge left over from before kogn-io/arknet#357.</p>
 *
 * <p>Like {@link KognioRdfModelSnapshots} this names no module of the decision context, only the
 * predicates it publishes ({@link ArkarchVocabulary}). The coupling is to the ontology, and no
 * compiler sees it (ADR-49, ADR-54).</p>
 */
public final class KognioRdfDecisionRecords implements DecisionRecords {

    /**
     * Where every left-out record is named with its code and reason: the skip note of
     * {@code adr_check} points a reader to the server log, and this is what they find there.
     */
    private static final Logger LOG = LoggerFactory.getLogger(KognioRdfDecisionRecords.class);

    private static final String IDENTIFIER = "http://purl.org/dc/terms/identifier";

    /** The name a pre-#357 flat alternatives literal reads under; the literal carries no name. */
    private static final String LEGACY_OPTION_NAME = "(Altdatensatz - kein Name hinterlegt)";

    /** How {@code StoreReader} renders a blank node; a blank subject or target is not an IRI. */
    private static final String BLANK_NODE_PREFIX = "_:";

    private static final Set<String> CONSEQUENCE_TYPES =
            Set.of(ArkarchVocabulary.POSITIVE, ArkarchVocabulary.NEGATIVE, ArkarchVocabulary.NEUTRAL);

    private static final Set<String> OPTION_OUTCOMES =
            Set.of(ArkarchVocabulary.CHOSEN, ArkarchVocabulary.OPTION_REJECTED);

    private static final Map<String, DecisionRecord.Status> STATUSES = Map.of(
            ArkarchVocabulary.PROPOSED, DecisionRecord.Status.PROPOSED,
            ArkarchVocabulary.ACCEPTED, DecisionRecord.Status.ACCEPTED,
            ArkarchVocabulary.REJECTED, DecisionRecord.Status.REJECTED,
            ArkarchVocabulary.DEPRECATED, DecisionRecord.Status.DEPRECATED,
            ArkarchVocabulary.SUPERSEDED, DecisionRecord.Status.SUPERSEDED);

    private final StoreReader storeReader;

    /**
     * @param storeReader the shared read path over the project's dataset; the same one
     *                    {@link KognioRdfModelSnapshots} reads, so both see one model
     */
    public KognioRdfDecisionRecords(final StoreReader storeReader) {
        this.storeReader = Objects.requireNonNull(storeReader, "storeReader");
    }

    @Override
    public DecisionCorpus read(final ProjectId projectId, final DisplayLocale displayLocale) {
        Objects.requireNonNull(projectId, "projectId");
        Objects.requireNonNull(displayLocale, "displayLocale");
        final Map<String, StoreResource> byIri = new LinkedHashMap<>();
        storeReader.readSnapshot(projectId).resources().forEach(resource -> byIri.put(resource.iri(), resource));

        final Set<String> recordedCodes = new LinkedHashSet<>();
        final Map<String, String> decisionCodes = new LinkedHashMap<>();
        final Map<String, Draft> readable = new LinkedHashMap<>();
        for (final StoreResource resource : byIri.values()) {
            if (!resource.types().contains(ArkarchVocabulary.ADR_TYPE)) {
                continue;
            }
            final List<String> identifiers = literalValues(resource, IDENTIFIER);
            recordedCodes.addAll(identifiers);
            if (identifiers.isEmpty()) {
                continue;
            }
            if (isBlankNode(resource.iri())) {
                skip(identifiers.get(0), "recorded on a blank node, not on an IRI");
                continue;
            }
            decisionCodes.put(resource.iri(), identifiers.get(0));
            final Draft draft = assemble(resource, identifiers.get(0), displayLocale, byIri);
            if (draft != null) {
                readable.put(resource.iri(), draft);
            }
        }
        final Map<String, Set<String>> linked = linkedDecisions(readable, decisionCodes, byIri);
        final List<DecisionRecord> records = readable.values().stream()
                .map(draft -> draft.toRecord(linked.getOrDefault(draft.code(), Set.of())))
                .toList();
        return new DecisionCorpus(records, recordedCodes.size());
    }

    /**
     * One decision read on its own, before the peer edges of the whole corpus are merged into it.
     */
    private record Draft(String code, String name, DecisionRecord.Status status, LocalDate decisionDate,
            String context, String decision, List<DecisionRecord.Consequence> consequences,
            List<DecisionRecord.ConsideredOption> consideredOptions, List<String> addressedRequirements,
            List<String> affectedContexts, String supersededBy, List<String> relatedTo) {

        DecisionRecord toRecord(final Set<String> linkedDecisions) {
            return new DecisionRecord(code, name, status, decisionDate, context, decision, consequences,
                    consideredOptions, addressedRequirements, affectedContexts, linkedDecisions);
        }
    }

    /** Reads one decision, or {@code null} when it is unreadable (see the class Javadoc). */
    private static Draft assemble(final StoreResource resource, final String code, final DisplayLocale locale,
            final Map<String, StoreResource> byIri) {
        final DecisionRecord.Status status = objectIris(resource, ArkarchVocabulary.ADR_STATUS).stream()
                .map(STATUSES::get)
                .filter(Objects::nonNull)
                .findFirst()
                .orElse(null);
        if (status == null) {
            return skip(code, "unrecognised or missing arkarch:status");
        }
        final Optional<String> name = selected(resource, ArkarchVocabulary.NAME, locale);
        final Optional<String> context = selected(resource, ArkarchVocabulary.ADR_CONTEXT, locale);
        final Optional<String> decision = selected(resource, ArkarchVocabulary.ADR_DECISION, locale);
        if (name.isEmpty() || context.isEmpty() || decision.isEmpty()
                || name.get().isBlank() || context.get().isBlank() || decision.get().isBlank()) {
            return skip(code, "no non-blank name, context and decision in the language variant read");
        }
        final List<DecisionRecord.Consequence> consequences;
        final List<DecisionRecord.ConsideredOption> options;
        try {
            consequences = consequencesOf(resource, locale, byIri);
            options = consideredOptionsOf(resource, locale, byIri);
        } catch (final NumberFormatException unreadablePosition) {
            return skip(code, "unreadable position of a consequence or considered option: "
                    + unreadablePosition.getMessage());
        }
        if (!consecutive(consequences.stream().map(DecisionRecord.Consequence::position).toList())) {
            return skip(code, "consequence positions do not run 1.." + consequences.size());
        }
        if (!consecutive(options.stream().map(DecisionRecord.ConsideredOption::position).toList())) {
            return skip(code, "considered option positions do not run 1.." + options.size());
        }
        if (options.stream().filter(DecisionRecord.ConsideredOption::chosen).count() > 1) {
            return skip(code, "more than one considered option is chosen");
        }
        if (options.stream().anyMatch(option -> option.name().isBlank() || option.rationale().isBlank())) {
            return skip(code, "a considered option with a blank name or rationale");
        }
        final List<String> successors = targetIris(resource, ArkarchVocabulary.SUPERSEDED_BY);
        final String supersededBy = successors.isEmpty() ? null : successors.get(0);
        final List<String> relatedTo = targetIris(resource, ArkarchVocabulary.RELATED_TO);
        if (resource.iri().equals(supersededBy)) {
            return skip(code, "supersededBy names the record itself");
        }
        if (relatedTo.contains(resource.iri())) {
            return skip(code, "relatedTo names the record itself");
        }
        if ((status == DecisionRecord.Status.SUPERSEDED) != (supersededBy != null)) {
            return skip(code, "status " + status + " and supersededBy " + (supersededBy == null ? "absent" : "set")
                    + " disagree - SUPERSEDED and supersededBy go together");
        }
        return new Draft(code, name.get(), status, decisionDateOf(resource), context.get(), decision.get(),
                consequences, options, targetIris(resource, ArkarchVocabulary.ADDRESSES_REQUIREMENT),
                targetIris(resource, ArkarchVocabulary.AFFECTS_CONTEXT), supersededBy, relatedTo);
    }

    /** Names a left-out record in the log; returns {@code null} so a caller can return it directly. */
    private static Draft skip(final String code, final String reason) {
        LOG.warn("ADR {}: {}, skipping this decision", code, reason);
        return null;
    }

    private static List<DecisionRecord.Consequence> consequencesOf(final StoreResource resource,
            final DisplayLocale locale, final Map<String, StoreResource> byIri) {
        final List<DecisionRecord.Consequence> consequences = new ArrayList<>();
        for (final StoreResource child : children(resource, ArkarchVocabulary.CONSEQUENCE, byIri)) {
            final List<String> positions = literalValues(child, ArknetVocabulary.POSITION);
            final boolean typed = objectIris(child, ArkarchVocabulary.CONSEQUENCE_TYPE_PROPERTY).stream()
                    .anyMatch(CONSEQUENCE_TYPES::contains);
            if (positions.isEmpty() || !typed) {
                continue;
            }
            final int position = Integer.parseInt(positions.get(0));
            selected(child, ArkarchVocabulary.CONSEQUENCE_STATEMENT, locale)
                    .filter(Predicate.not(String::isBlank))
                    .ifPresent(text -> consequences.add(new DecisionRecord.Consequence(position, text)));
        }
        consequences.sort(Comparator.comparingInt(DecisionRecord.Consequence::position));
        if (consequences.isEmpty()) {
            firstLiteral(resource, ArkarchVocabulary.ADR_CONSEQUENCES)
                    .filter(Predicate.not(String::isBlank))
                    .ifPresent(text -> consequences.add(new DecisionRecord.Consequence(1, text)));
        }
        return consequences;
    }

    private static List<DecisionRecord.ConsideredOption> consideredOptionsOf(final StoreResource resource,
            final DisplayLocale locale, final Map<String, StoreResource> byIri) {
        final List<DecisionRecord.ConsideredOption> options = new ArrayList<>();
        for (final StoreResource child : children(resource, ArkarchVocabulary.CONSIDERED_OPTION, byIri)) {
            final List<String> positions = literalValues(child, ArknetVocabulary.POSITION);
            final Optional<String> outcome = objectIris(child, ArkarchVocabulary.OPTION_OUTCOME_PROPERTY).stream()
                    .filter(OPTION_OUTCOMES::contains)
                    .findFirst();
            if (positions.isEmpty() || outcome.isEmpty()) {
                continue;
            }
            final int position = Integer.parseInt(positions.get(0));
            final Optional<String> name = selected(child, ArkarchVocabulary.NAME, locale);
            final Optional<String> rationale = selected(child, ArkarchVocabulary.OPTION_RATIONALE, locale);
            if (name.isPresent() && rationale.isPresent()) {
                options.add(new DecisionRecord.ConsideredOption(position, name.get(), rationale.get(),
                        ArkarchVocabulary.CHOSEN.equals(outcome.get())));
            }
        }
        options.sort(Comparator.comparingInt(DecisionRecord.ConsideredOption::position));
        if (options.isEmpty()) {
            firstLiteral(resource, ArkarchVocabulary.ADR_ALTERNATIVES)
                    .filter(Predicate.not(String::isBlank))
                    .ifPresent(text -> options.add(
                            new DecisionRecord.ConsideredOption(1, LEGACY_OPTION_NAME, text, false)));
        }
        return options;
    }

    /**
     * Every peer each readable decision is connected to, keyed by its code: both directions of
     * {@code supersededBy}, of {@code relatedTo} between readable decisions, and of the pre-#357
     * {@code supersedes}.
     */
    private static Map<String, Set<String>> linkedDecisions(final Map<String, Draft> readable,
            final Map<String, String> decisionCodes, final Map<String, StoreResource> byIri) {
        final Map<String, Set<String>> linked = new LinkedHashMap<>();
        for (final Map.Entry<String, Draft> entry : readable.entrySet()) {
            final Draft draft = entry.getValue();
            if (draft.supersededBy() != null) {
                final String successor = decisionCodes.get(draft.supersededBy());
                if (successor != null) {
                    link(linked, draft.code(), successor);
                }
            }
            for (final String peer : draft.relatedTo()) {
                final Draft related = readable.get(peer);
                if (related != null) {
                    link(linked, draft.code(), related.code());
                }
            }
        }
        for (final StoreResource resource : byIri.values()) {
            final List<String> supersedingCodes = literalValues(resource, IDENTIFIER);
            for (final Triple triple : resource.outgoing()) {
                if (!ArkarchVocabulary.SUPERSEDES.equals(triple.predicate())
                        || !(triple.object() instanceof RdfNode.Resource target)) {
                    continue;
                }
                final StoreResource superseded = byIri.get(target.iri());
                final List<String> supersededCodes =
                        superseded == null ? List.of() : literalValues(superseded, IDENTIFIER);
                for (final String supersedingCode : supersedingCodes) {
                    for (final String supersededCode : supersededCodes) {
                        link(linked, supersedingCode, supersededCode);
                    }
                }
            }
        }
        return linked;
    }

    private static void link(final Map<String, Set<String>> linked, final String one, final String other) {
        linked.computeIfAbsent(one, key -> new LinkedHashSet<>()).add(other);
        linked.computeIfAbsent(other, key -> new LinkedHashSet<>()).add(one);
    }

    private static LocalDate decisionDateOf(final StoreResource resource) {
        return firstLiteral(resource, ArkarchVocabulary.DECISION_DATE).map(lexical -> {
            try {
                return LocalDate.parse(lexical);
            } catch (final DateTimeParseException unparseable) {
                return null;
            }
        }).orElse(null);
    }

    /** The child resources an edge of {@code resource} points to, IRIs only. */
    private static List<StoreResource> children(final StoreResource resource, final String predicate,
            final Map<String, StoreResource> byIri) {
        return targetIris(resource, predicate).stream()
                .map(byIri::get)
                .filter(Objects::nonNull)
                .toList();
    }

    /** The IRI targets of {@code predicate}, blank nodes left out, distinct and sorted. */
    private static List<String> targetIris(final StoreResource resource, final String predicate) {
        return objectIris(resource, predicate).stream()
                .filter(iri -> !isBlankNode(iri))
                .distinct()
                .sorted()
                .toList();
    }

    private static List<String> objectIris(final StoreResource resource, final String predicate) {
        return resource.outgoing().stream()
                .filter(triple -> predicate.equals(triple.predicate()))
                .map(Triple::object)
                .filter(RdfNode.Resource.class::isInstance)
                .map(node -> ((RdfNode.Resource) node).iri())
                .toList();
    }

    private static Optional<String> selected(final StoreResource resource, final String predicate,
            final DisplayLocale locale) {
        final List<LocalizedLiteral> candidates = resource.outgoing().stream()
                .filter(triple -> predicate.equals(triple.predicate()))
                .map(Triple::object)
                .filter(RdfNode.Literal.class::isInstance)
                .map(node -> (RdfNode.Literal) node)
                .map(literal -> new LocalizedLiteral(literal.lexicalForm(), literal.languageTag()))
                .toList();
        return locale.select(candidates).map(LocalizedLiteral::value);
    }

    private static Optional<String> firstLiteral(final StoreResource resource, final String predicate) {
        final List<String> values = literalValues(resource, predicate);
        return values.isEmpty() ? Optional.empty() : Optional.of(values.get(0));
    }

    private static List<String> literalValues(final StoreResource resource, final String predicate) {
        return resource.outgoing().stream()
                .filter(triple -> predicate.equals(triple.predicate()))
                .map(Triple::object)
                .filter(RdfNode.Literal.class::isInstance)
                .map(node -> ((RdfNode.Literal) node).lexicalForm())
                .distinct()
                .toList();
    }

    private static boolean consecutive(final List<Integer> positions) {
        for (int index = 0; index < positions.size(); index++) {
            if (positions.get(index) != index + 1) {
                return false;
            }
        }
        return true;
    }

    private static boolean isBlankNode(final String iri) {
        return iri.startsWith(BLANK_NODE_PREFIX);
    }
}
