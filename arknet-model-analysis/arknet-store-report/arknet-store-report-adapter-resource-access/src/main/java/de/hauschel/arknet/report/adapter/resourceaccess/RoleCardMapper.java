// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package de.hauschel.arknet.report.adapter.resourceaccess;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.stream.Collectors;

import de.hauschel.arknet.report.domain.BusinessCodes;
import de.hauschel.arknet.report.domain.Block;
import de.hauschel.arknet.report.domain.CardLabels;
import de.hauschel.arknet.report.domain.ModelCard;
import de.hauschel.arknet.report.domain.ModelSection;
import de.hauschel.arknet.report.domain.ProseMarkdown;
import de.hauschel.arknet.report.domain.RichText;
import de.hauschel.arknet.report.domain.SectionTitles;
import de.hauschel.arknet.resource.application.port.in.RenderedResource;
import de.hauschel.arknet.resource.application.port.in.RenderedValue;

/**
 * The role cards, built from rendered {@code arkact:Role} resources.
 */
final class RoleCardMapper {

    static final String SECTION_TITLE = SectionTitles.ROLES;

    private RoleCardMapper() {
    }

    /**
     * @param roles the rendered roles, in any order
     * @return the section, its cards ordered by business code; a resource
     *         no card can be built of is left out, as the component cores skip it
     */
    static ModelSection section(final List<RenderedResource> roles) {
        final List<ModelCard> cards = Fields.readable(roles.stream()
                .sorted(Comparator.comparing(RenderedResource::handle, BusinessCodes.ORDER))
                .toList(), RoleCardMapper::card);
        return new ModelSection(SECTION_TITLE, "roles",
                "the named functions someone or something may act or hold an interest in, independent "
                        + "of who currently fills them", cards);
    }

    /**
     * @param role a rendered role
     * @return its card, with the actors that fill it by code and name
     */
    static ModelCard card(final RenderedResource role) {
        final List<Block> blocks = new ArrayList<>();
        final String description = Fields.optionalText(role.fields(), ModelFields.CORE_DESCRIPTION);
        if (description != null) {
            blocks.add(ProseMarkdown.prose(CardLabels.DESCRIPTION, description, RichText::plain));
        }
        blocks.add(ProseMarkdown.prose(CardLabels.FILLED_BY,
                filledByText(Fields.referencesByIri(role.fields(), ModelFields.FILLED_BY)), RichText::plain));
        return new ModelCard(role.handle(), Fields.requiredText(role, ModelFields.NAME), role.iri(), List.of(),
                blocks);
    }

    private static String filledByText(final List<RenderedValue.Reference> actors) {
        if (actors.isEmpty()) {
            return CardLabels.UNFILLED;
        }
        return actors.stream()
                .map(actor -> "%s (%s)".formatted(actor.handle(), actor.label()))
                .collect(Collectors.joining(", "));
    }
}
