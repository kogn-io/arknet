// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package de.hauschel.arknet.report.adapter.resourceaccess;

import java.util.ArrayList;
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
 * The actor cards, built from rendered {@code arkact:Actor} resources.
 */
final class ActorCardMapper {

    static final String SECTION_TITLE = SectionTitles.ACTORS;

    private static final String ACTOR_SUFFIX = "Actor";

    private ActorCardMapper() {
    }

    /**
     * @param actors the rendered actors, in any order
     * @return the section, its cards ordered by business code; a resource
     *         no card can be built of is left out, as the component cores skip it
     */
    static ModelSection section(final List<RenderedResource> actors) {
        final List<ModelCard> cards = Fields.readable(actors.stream()
                .sorted(Comparator.comparing(RenderedResource::handle, BusinessCodes.ORDER))
                .toList(), ActorCardMapper::card);
        return new ModelSection(SECTION_TITLE, "actors",
                "who or what acts on the system, or holds an interest in it", cards);
    }

    /**
     * @param actor a rendered actor
     * @return its card; the actor's kind is the most specific class below {@code arkact:Actor} it has
     */
    static ModelCard card(final RenderedResource actor) {
        final List<Badge> badges = new ArrayList<>();
        actor.types().stream()
                .map(type -> Fields.localName(type.iri()))
                .filter(name -> name.endsWith(ACTOR_SUFFIX) && !name.equals(ACTOR_SUFFIX))
                .map(name -> name.substring(0, name.length() - ACTOR_SUFFIX.length()))
                .findFirst()
                .ifPresent(kind -> badges.add(new Badge(Badge.Kind.Known.ACTOR, Fields.humanise(kind))));
        final List<Block> blocks = new ArrayList<>();
        final String description = Fields.optionalText(actor.fields(), ModelFields.CORE_DESCRIPTION);
        if (description != null) {
            blocks.add(ProseMarkdown.prose(CardLabels.DESCRIPTION, description, RichText::plain));
        }
        return new ModelCard(actor.handle(), Fields.requiredText(actor, ModelFields.NAME), actor.iri(), badges,
                blocks);
    }
}
