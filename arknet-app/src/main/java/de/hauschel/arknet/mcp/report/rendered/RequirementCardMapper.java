// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package de.hauschel.arknet.mcp.report.rendered;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

import de.hauschel.arknet.kernel.ResourceId;
import de.hauschel.arknet.mcp.report.Badge;
import de.hauschel.arknet.mcp.report.Block;
import de.hauschel.arknet.mcp.report.BulletItem;
import de.hauschel.arknet.mcp.report.BusinessCodes;
import de.hauschel.arknet.mcp.report.CardLabels;
import de.hauschel.arknet.mcp.report.Glossary;
import de.hauschel.arknet.mcp.report.ModelCard;
import de.hauschel.arknet.mcp.report.ModelSection;
import de.hauschel.arknet.mcp.report.ProseMarkdown;
import de.hauschel.arknet.mcp.report.UnmentionedTerms;
import de.hauschel.arknet.resource.application.port.in.RenderedResource;
import de.hauschel.arknet.resource.application.port.in.RenderedValue;

/**
 * The requirement cards, built from rendered {@code arkreq:Requirement} resources.
 */
public final class RequirementCardMapper {

    static final String SECTION_TITLE = "Requirements";
    static final String ACCEPTANCE_CRITERIA_LABEL = "Acceptance criteria";

    private RequirementCardMapper() {
    }

    /**
     * @param requirements the rendered requirements, in any order
     * @param glossary     the project's glossary
     * @return the section, its cards ordered by business code
     */
    public static ModelSection section(final List<RenderedResource> requirements, final Glossary glossary) {
        final List<ModelCard> cards = requirements.stream()
                .sorted(Comparator.comparing(RenderedResource::handle, BusinessCodes.ORDER))
                .map(requirement -> card(requirement, glossary))
                .toList();
        return new ModelSection(SECTION_TITLE, "requirements",
                "what the system shall do, and what counts as done", cards);
    }

    /**
     * @param requirement a rendered requirement
     * @param glossary    the project's glossary
     * @return its card
     */
    public static ModelCard card(final RenderedResource requirement, final Glossary glossary) {
        final String description = Fields.requiredText(requirement, ModelFields.DESCRIPTION);
        final String rationale = Fields.optionalText(requirement.fields(), ModelFields.RATIONALE);
        final String qualityCategory = Fields.optionalText(requirement.fields(), ModelFields.QUALITY_CATEGORY);
        final List<RenderedValue.Child> criteria = Fields.children(requirement.fields(),
                ModelFields.ACCEPTANCE_CRITERION);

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
        final List<String> criterionTexts = new ArrayList<>();
        for (final RenderedValue.Child criterion : criteria) {
            criterionTexts.add(Fields.text(criterion.fields(), ModelFields.CRITERION_TEXT).orElse(""));
        }
        final List<String> texts = new ArrayList<>();
        texts.add(description);
        if (rationale != null) {
            texts.add(rationale);
        }
        texts.addAll(criterionTexts);

        final List<Block> blocks = new ArrayList<>();
        blocks.add(ProseMarkdown.prose(CardLabels.DESCRIPTION, description, text -> glossary.markUp(text, linked)));
        if (rationale != null) {
            blocks.add(ProseMarkdown.prose(CardLabels.RATIONALE, rationale, text -> glossary.markUp(text, linked)));
        }
        final List<BulletItem> items = new ArrayList<>();
        for (int index = 0; index < criteria.size(); index++) {
            items.add(new BulletItem(Fields.position(criteria.get(index), index),
                    ProseMarkdown.inline(criterionTexts.get(index), text -> glossary.markUp(text, linked))));
        }
        blocks.add(new Block.Bullets(ACCEPTANCE_CRITERIA_LABEL, items));
        if (qualityCategory != null) {
            blocks.add(Block.Prose.plain(CardLabels.QUALITY_CATEGORY, qualityCategory));
        }
        UnmentionedTerms.addTo(blocks, linked, glossary, texts, "Uses terms", "not named in the text");
        return new ModelCard(requirement.handle(), Fields.requiredText(requirement, ModelFields.TITLE),
                requirement.iri(), badges, blocks);
    }
}
