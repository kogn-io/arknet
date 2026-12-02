// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package de.hauschel.arknet.report.adapter.resourceaccess;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

import de.hauschel.arknet.kernel.ResourceId;
import de.hauschel.arknet.report.domain.BusinessCodes;
import de.hauschel.arknet.report.domain.Glossary;
import de.hauschel.arknet.report.domain.UnmentionedTerms;
import de.hauschel.arknet.report.domain.Badge;
import de.hauschel.arknet.report.domain.Block;
import de.hauschel.arknet.report.domain.BulletItem;
import de.hauschel.arknet.report.domain.CardLabels;
import de.hauschel.arknet.report.domain.ModelCard;
import de.hauschel.arknet.report.domain.ModelSection;
import de.hauschel.arknet.report.domain.ProseMarkdown;
import de.hauschel.arknet.report.domain.SectionTitles;
import de.hauschel.arknet.resource.application.port.in.RenderedResource;
import de.hauschel.arknet.resource.application.port.in.RenderedValue;

/**
 * The requirement cards, built from rendered {@code arkreq:Requirement} resources.
 */
final class RequirementCardMapper {

    static final String SECTION_TITLE = SectionTitles.REQUIREMENTS;
    static final String ACCEPTANCE_CRITERIA_LABEL = "Acceptance criteria";

    /**
     * Stands in for the acceptance criteria of a requirement that has none, or whose criteria
     * positions have a gap or a duplicate - a record older than the mandatory criterion. The same
     * text the requirements core reads such a record with.
     */
    static final String LEGACY_CRITERION_PLACEHOLDER = "(Altdatensatz - kein Akzeptanzkriterium hinterlegt)";

    private RequirementCardMapper() {
    }

    /**
     * @param requirements the rendered requirements, in any order
     * @param glossary     the project's glossary
     * @return the section, its cards ordered by business code; a resource
     *         no card can be built of is left out, as the component cores skip it
     */
    static ModelSection section(final List<RenderedResource> requirements, final Glossary glossary) {
        final List<ModelCard> cards = Fields.readable(requirements.stream()
                .sorted(Comparator.comparing(RenderedResource::handle, BusinessCodes.ORDER))
                .toList(), requirement -> card(requirement, glossary));
        return new ModelSection(SECTION_TITLE, "requirements",
                "what the system shall do, and what counts as done", cards);
    }

    /**
     * @param requirement a rendered requirement
     * @param glossary    the project's glossary
     * @return its card
     */
    static ModelCard card(final RenderedResource requirement, final Glossary glossary) {
        final String description = Fields.requiredText(requirement, ModelFields.DESCRIPTION);
        final String rationale = Fields.optionalText(requirement.fields(), ModelFields.RATIONALE);
        final String qualityCategory = Fields.optionalText(requirement.fields(), ModelFields.QUALITY_CATEGORY);
        final List<Criterion> criteria = criteria(requirement);

        final List<Badge> badges = new ArrayList<>();
        badges.add(new Badge(Badge.Kind.Known.TYPE, Fields.codePrefix(requirement.handle())));
        requirement.status().ifPresent(status -> badges.add(new Badge(Badge.Kind.Known.STATUS,
                Fields.humanise(status))));
        Fields.reference(requirement.fields(), ModelFields.PRIORITY).ifPresent(priority -> badges.add(
                new Badge(Badge.Kind.Known.PRIORITY, Fields.humanise(priority))));

        final Set<ResourceId> linked = Fields.referencesByIri(requirement.fields(), ModelFields.REQUIREMENT_USES_TERM)
                .stream()
                .map(term -> ResourceId.of(term.iri()))
                .collect(Collectors.toCollection(LinkedHashSet::new));
        final List<String> texts = new ArrayList<>();
        texts.add(description);
        if (rationale != null) {
            texts.add(rationale);
        }
        criteria.forEach(criterion -> texts.add(criterion.text()));

        final List<Block> blocks = new ArrayList<>();
        blocks.add(ProseMarkdown.prose(CardLabels.DESCRIPTION, description, text -> glossary.markUp(text, linked)));
        if (rationale != null) {
            blocks.add(ProseMarkdown.prose(CardLabels.RATIONALE, rationale, text -> glossary.markUp(text, linked)));
        }
        final List<BulletItem> items = new ArrayList<>();
        for (final Criterion criterion : criteria) {
            items.add(new BulletItem(criterion.position(),
                    ProseMarkdown.inline(criterion.text(), text -> glossary.markUp(text, linked))));
        }
        blocks.add(new Block.Bullets(ACCEPTANCE_CRITERIA_LABEL, items));
        if (qualityCategory != null) {
            blocks.add(Block.Prose.plain(CardLabels.QUALITY_CATEGORY, qualityCategory));
        }
        UnmentionedTerms.addTo(blocks, linked, glossary, texts, "Uses terms", "not named in the text");
        return new ModelCard(requirement.handle(), Fields.requiredText(requirement, ModelFields.TITLE),
                requirement.iri(), badges, blocks);
    }

    /**
     * The acceptance criteria of {@code requirement} by position, without those that carry no text;
     * the placeholder alone if none is left or their positions do not run 1, 2, 3 ...
     */
    private static List<Criterion> criteria(final RenderedResource requirement) {
        final List<Criterion> criteria = new ArrayList<>();
        for (final RenderedValue.Child child : Fields.children(requirement.fields(), ModelFields.ACCEPTANCE_CRITERION)) {
            Fields.text(child.fields(), ModelFields.CRITERION_TEXT)
                    .filter(text -> !text.isBlank())
                    .ifPresent(text -> criteria.add(new Criterion(child.position().orElse(-1), text)));
        }
        if (criteria.isEmpty() || !Fields.consecutive(criteria.stream().map(Criterion::position).toList())) {
            return List.of(new Criterion(1, LEGACY_CRITERION_PLACEHOLDER));
        }
        return criteria;
    }

    private record Criterion(int position, String text) {
    }
}
