// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package de.hauschel.arknet.report.adapter.resourceaccess;

import java.util.Comparator;
import java.util.List;

import de.hauschel.arknet.report.domain.BusinessCodes;
import de.hauschel.arknet.report.domain.Badge;
import de.hauschel.arknet.report.domain.Block;
import de.hauschel.arknet.report.domain.CardLabels;
import de.hauschel.arknet.report.domain.ModelCard;
import de.hauschel.arknet.report.domain.ModelSection;
import de.hauschel.arknet.report.domain.ProseMarkdown;
import de.hauschel.arknet.report.domain.RichText;
import de.hauschel.arknet.report.domain.SectionTitles;
import de.hauschel.arknet.resource.application.port.in.RenderedResource;

/**
 * The constraint cards, built from rendered {@code arkreq:Constraint} resources.
 */
final class ConstraintCardMapper {

    static final String SECTION_TITLE = SectionTitles.CONSTRAINTS;

    private ConstraintCardMapper() {
    }

    /**
     * @param constraints the rendered constraints, in any order
     * @return the section, its cards ordered by business code; a resource
     *         no card can be built of is left out, as the component cores skip it
     */
    static ModelSection section(final List<RenderedResource> constraints) {
        final List<ModelCard> cards = Fields.readable(constraints.stream()
                .sorted(Comparator.comparing(RenderedResource::handle, BusinessCodes.ORDER))
                .toList(), ConstraintCardMapper::card);
        return new ModelSection(SECTION_TITLE, "constraints",
                "the non-negotiable boundaries the solution space must stay inside", cards);
    }

    /**
     * @param constraint a rendered constraint
     * @return its card
     */
    static ModelCard card(final RenderedResource constraint) {
        final List<Badge> badges = List.of(new Badge(Badge.Kind.Known.TYPE, Fields.codePrefix(constraint.handle())));
        final List<Block> blocks = List.of(ProseMarkdown.prose(CardLabels.STATEMENT,
                Fields.requiredText(constraint, ModelFields.CONSTRAINT_STATEMENT), RichText::plain));
        return new ModelCard(constraint.handle(), Fields.requiredText(constraint, ModelFields.TITLE),
                constraint.iri(), badges, blocks);
    }
}
