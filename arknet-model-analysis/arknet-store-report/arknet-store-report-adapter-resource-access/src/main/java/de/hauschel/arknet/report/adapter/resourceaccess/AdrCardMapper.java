// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package de.hauschel.arknet.report.adapter.resourceaccess;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import de.hauschel.arknet.modelanalysis.ArkarchVocabulary;
import de.hauschel.arknet.report.domain.Badge;
import de.hauschel.arknet.report.domain.Block;
import de.hauschel.arknet.report.domain.BulletItem;
import de.hauschel.arknet.report.domain.BusinessCodes;
import de.hauschel.arknet.report.domain.Glossary;
import de.hauschel.arknet.report.domain.ModelCard;
import de.hauschel.arknet.report.domain.ModelSection;
import de.hauschel.arknet.report.domain.ProseMarkdown;
import de.hauschel.arknet.report.domain.Ref;
import de.hauschel.arknet.report.domain.SectionTitles;
import de.hauschel.arknet.report.domain.UnmentionedTerms;
import io.kogn.resourceengine.kernel.ResourceId;
import io.kogn.resourceengine.resource.rendering.application.port.in.RenderedField;
import io.kogn.resourceengine.resource.rendering.application.port.in.RenderedResource;
import io.kogn.resourceengine.resource.rendering.application.port.in.RenderedValue;

/**
 * The decision-record cards, built from rendered {@code arkarch:ADR} resources.
 *
 * <p>A record no card can be built of is left out and named in the subtitle of the section with
 * its code and the reason, so a reader sees that the section is incomplete and why.</p>
 */
final class AdrCardMapper {

    static final String SECTION_TITLE = SectionTitles.ARCHITECTURE_DECISIONS;
    static final String CONSEQUENCES_LABEL = "Consequences";
    static final String CONSIDERED_OPTIONS_LABEL = "Considered options";

    private static final String NEUTRAL = "Neutral";

    private static final Set<String> STATUSES = Set.of(ArkarchVocabulary.PROPOSED, ArkarchVocabulary.ACCEPTED,
            ArkarchVocabulary.REJECTED, ArkarchVocabulary.DEPRECATED, ArkarchVocabulary.SUPERSEDED);

    private AdrCardMapper() {
    }

    /**
     * @param adrs     the rendered decision records, in any order
     * @param glossary the dataset's glossary
     * @return the section, its cards ordered by business code; a resource
     *         no card can be built of is left out
     */
    static ModelSection section(final List<RenderedResource> adrs, final Glossary glossary) {
        final Fields.Read<ModelCard> read = Fields.read(adrs.stream()
                .sorted(Comparator.comparing(RenderedResource::handle, BusinessCodes.ORDER))
                .toList(), adr -> card(adr, glossary));
        return new ModelSection(SECTION_TITLE, "architecture-decisions", subtitle(read.skipped()), read.cards());
    }

    /**
     * @param skipped the decisions the store holds that no card could be built of, ordered by code
     * @return the subtitle of the section, with a note on the skipped decisions if there are any
     */
    private static String subtitle(final List<Fields.UnreadableResource> skipped) {
        return skipped.isEmpty() ? "decisions made, their status, what they replace and what they relate to"
                : "decisions made, their status, what they replace and what they relate to. " + skippedNote(skipped);
    }

    /** The note on decisions no card could be built of: how many, then code and reason of each. */
    private static String skippedNote(final List<Fields.UnreadableResource> skipped) {
        return "(" + skipped.size() + (skipped.size() == 1 ? " decision" : " decisions") + " skipped - "
                + skipped.stream().map(decision -> decision.code() + ": " + decision.reason())
                        .collect(Collectors.joining("; "))
                + ")";
    }

    /**
     * @param adr      a rendered decision record
     * @param glossary the dataset's glossary
     * @return its card
     */
    static ModelCard card(final RenderedResource adr, final Glossary glossary) {
        final String status = adr.status().map(RenderedValue.Reference::iri).orElse("");
        if (!STATUSES.contains(status)) {
            throw unreadable(adr, "unrecognised or missing arkarch:status");
        }
        final String name = Fields.optionalText(adr.fields(), ModelFields.NAME);
        final String context = Fields.optionalText(adr.fields(), ModelFields.ADR_CONTEXT);
        final String decision = Fields.optionalText(adr.fields(), ModelFields.ADR_DECISION);
        if (name == null || context == null || decision == null) {
            throw unreadable(adr, "no non-blank name, context and decision in the language variant read");
        }
        final List<RenderedValue.Child> consequences = Fields.children(adr.fields(), ModelFields.ADR_CONSEQUENCE);
        final List<RenderedValue.Child> options = Fields.children(adr.fields(), ModelFields.ADR_CONSIDERED_OPTION);
        requireReadable(adr, status, consequences, options);

        final List<Badge> badges = new ArrayList<>();
        adr.status().ifPresent(value -> badges.add(new Badge(Badge.Kind.Known.STATUS, Fields.humanise(value))));
        final Set<ResourceId> linked = Fields.referencesByIri(adr.fields(), ModelFields.ADR_USES_TERM).stream()
                .map(term -> ResourceId.of(term.iri()))
                .collect(Collectors.toCollection(LinkedHashSet::new));

        final List<String> texts = new ArrayList<>();
        texts.add(context);
        texts.add(decision);
        consequences.forEach(consequence -> texts.add(statement(consequence)));
        options.forEach(option -> {
            texts.add(Fields.text(option.fields(), ModelFields.NAME).orElse(""));
            texts.add(Fields.text(option.fields(), ModelFields.OPTION_RATIONALE).orElse(""));
        });

        final List<Block> blocks = new ArrayList<>();
        blocks.add(ProseMarkdown.prose("Context", context, text -> glossary.markUp(text, linked)));
        blocks.add(ProseMarkdown.prose("Decision", decision, text -> glossary.markUp(text, linked)));
        addConsequences(blocks, consequences, glossary, linked);
        addConsideredOptions(blocks, options, glossary, linked);
        Fields.text(adr.fields(), ModelFields.ADR_DECISION_DATE)
                .ifPresent(date -> blocks.add(Block.Prose.plain("Decision date", date)));
        addRefs(blocks, "Addresses requirements",
                Fields.referencesByIri(adr.fields(), ModelFields.ADDRESSES_REQUIREMENT));
        addRefs(blocks, "Affects contexts", Fields.referencesByIri(adr.fields(), ModelFields.AFFECTS_CONTEXT));
        final List<RenderedField> relations = Stream.concat(adr.fields().stream(), adr.otherStatements().stream())
                .toList();
        addRefs(blocks, "Supersedes", byRunningNumber(Fields.inverseReferences(adr.fields(),
                ModelFields.SUPERSEDED_BY)));
        addRefs(blocks, "Superseded by", byRunningNumber(Fields.references(relations, ModelFields.SUPERSEDED_BY)));
        addRefs(blocks, "Related to", byRunningNumber(Fields.references(relations, ModelFields.RELATED_TO)));
        UnmentionedTerms.addTo(blocks, linked, glossary, texts, "Uses terms", "not named in the text");
        return new ModelCard(adr.handle(), name, adr.iri(), badges, blocks);
    }

    /**
     * Leaves out a decision no card can be built of, beyond an unknown status or a missing
     * text, which {@link #card} checks first: a gap in the positions of its consequences or options,
     * more than one chosen option, a relation to itself, or a status {@code Superseded} without
     * {@code supersededBy} (or the other way round). The reason names the first rule the record
     * breaks; for the rules both check, it uses the order and the words of {@code adr_check}.
     * {@code adr_check} has rules this method lacks (among them a position that is not an integer and
     * a considered option with a blank name or rationale) and drops a child without position, type or
     * text before it checks positions, where this method counts the missing position as a gap -- so
     * the two can leave out different records, or name a different reason for the same one.
     */
    private static void requireReadable(final RenderedResource adr, final String status,
            final List<RenderedValue.Child> consequences, final List<RenderedValue.Child> options) {
        final List<RenderedValue.Reference> supersededBy = Fields.references(adr.fields(), ModelFields.SUPERSEDED_BY);
        final long chosen = options.stream()
                .filter(option -> Fields.reference(option.fields(), ModelFields.OPTION_OUTCOME)
                        .filter(outcome -> outcome.iri().equals(ArkarchVocabulary.CHOSEN)).isPresent())
                .count();
        if (!Fields.consecutive(positions(consequences))) {
            throw unreadable(adr, "consequence positions do not run 1.." + consequences.size());
        }
        if (!Fields.consecutive(positions(options))) {
            throw unreadable(adr, "considered option positions do not run 1.." + options.size());
        }
        if (chosen > 1) {
            throw unreadable(adr, "more than one considered option is chosen");
        }
        if (namesItself(adr, supersededBy)) {
            throw unreadable(adr, "supersededBy names the record itself");
        }
        if (namesItself(adr, Fields.references(adr.fields(), ModelFields.RELATED_TO))) {
            throw unreadable(adr, "relatedTo names the record itself");
        }
        if (supersededBy.isEmpty() && status.equals(ArkarchVocabulary.SUPERSEDED)) {
            throw unreadable(adr, "status arkarch:Superseded without a supersededBy edge");
        }
        if (!supersededBy.isEmpty() && !status.equals(ArkarchVocabulary.SUPERSEDED)) {
            throw unreadable(adr, "supersededBy set on status arkarch:" + Fields.localName(status)
                    + " - only arkarch:Superseded carries it");
        }
    }

    private static boolean namesItself(final RenderedResource adr, final List<RenderedValue.Reference> references) {
        return references.stream().anyMatch(reference -> reference.iri().equals(adr.iri()));
    }

    private static Fields.UnreadableResource unreadable(final RenderedResource adr, final String reason) {
        return new Fields.UnreadableResource(adr.handle(), reason);
    }

    private static List<Integer> positions(final List<RenderedValue.Child> children) {
        return children.stream().map(child -> child.position().orElse(-1)).toList();
    }

    /**
     * The decisions a relation names, once each, by running number. {@code relatedTo} is symmetric: the
     * engine merges the edges pointing at the record into its field, and a record whose shapes lack the
     * field keeps them among the further statements, so the card reads both lists for the forward
     * relations. The decisions this one supersedes are the inverse field of {@code supersededBy}, the
     * edges the superseded decisions carry; a stored triple of the parked {@code arkarch:supersedes} is
     * no succession and is not read.
     */
    private static List<RenderedValue.Reference> byRunningNumber(final List<RenderedValue.Reference> references) {
        return references.stream()
                .collect(Collectors.toMap(RenderedValue.Reference::iri, reference -> reference, (first, second) -> first,
                        LinkedHashMap::new))
                .values().stream()
                .sorted(Comparator.comparing(RenderedValue.Reference::handle, BusinessCodes.ORDER))
                .toList();
    }

    private static void addRefs(final List<Block> blocks, final String label,
            final List<RenderedValue.Reference> references) {
        if (!references.isEmpty()) {
            blocks.add(new Block.Refs(label, references.stream()
                    .map(reference -> Ref.of(reference.handle(), reference.iri()))
                    .toList()));
        }
    }

    private static String statement(final RenderedValue.Child consequence) {
        return Fields.text(consequence.fields(), ModelFields.CONSEQUENCE_STATEMENT).orElse("");
    }

    private static void addConsequences(final List<Block> blocks, final List<RenderedValue.Child> consequences,
            final Glossary glossary, final Set<ResourceId> linked) {
        if (consequences.isEmpty()) {
            return;
        }
        final List<BulletItem> items = new ArrayList<>();
        for (int index = 0; index < consequences.size(); index++) {
            final RenderedValue.Child consequence = consequences.get(index);
            final String type = Fields.reference(consequence.fields(), ModelFields.CONSEQUENCE_TYPE)
                    .map(Fields::humanise)
                    .orElse(NEUTRAL);
            items.add(new BulletItem(Fields.position(consequence, index),
                    ProseMarkdown.inline(statement(consequence), text -> glossary.markUp(text, linked)),
                    new Badge(Badge.Kind.Known.CONSEQUENCE, type), null));
        }
        blocks.add(new Block.Bullets(CONSEQUENCES_LABEL, items));
    }

    private static void addConsideredOptions(final List<Block> blocks, final List<RenderedValue.Child> options,
            final Glossary glossary, final Set<ResourceId> linked) {
        if (options.isEmpty()) {
            return;
        }
        final List<BulletItem> items = new ArrayList<>();
        for (int index = 0; index < options.size(); index++) {
            final RenderedValue.Child option = options.get(index);
            final Badge outcome = Fields.reference(option.fields(), ModelFields.OPTION_OUTCOME)
                    .map(value -> new Badge(Badge.Kind.Known.OUTCOME, Fields.humaniseOutcome(value)))
                    .orElseGet(() -> new Badge(new Badge.Kind.Custom("outcome"), "Unclassified"));
            items.add(new BulletItem(Fields.position(option, index),
                    ProseMarkdown.inline(Fields.text(option.fields(), ModelFields.OPTION_RATIONALE).orElse(""),
                            text -> glossary.markUp(text, linked)),
                    outcome, Fields.text(option.fields(), ModelFields.NAME).orElse(null)));
        }
        blocks.add(new Block.Bullets(CONSIDERED_OPTIONS_LABEL, items));
    }
}
