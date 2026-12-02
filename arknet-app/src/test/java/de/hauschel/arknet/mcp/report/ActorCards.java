// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package de.hauschel.arknet.mcp.report;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;

import de.hauschel.arknet.actor.application.port.in.ListActors;
import de.hauschel.arknet.actor.domain.Actor;
import de.hauschel.arknet.kernel.ProjectId;
import de.hauschel.arknet.report.domain.Badge;
import de.hauschel.arknet.report.domain.Block;
import de.hauschel.arknet.report.domain.CardLabels;
import de.hauschel.arknet.report.domain.ModelCard;
import de.hauschel.arknet.report.domain.ModelSection;
import de.hauschel.arknet.report.domain.ProseMarkdown;
import de.hauschel.arknet.report.domain.RichText;
import de.hauschel.arknet.report.domain.SectionTitles;
import de.hauschel.arknet.report.domain.Glossary;
import de.hauschel.arknet.report.domain.BusinessCodes;

/**
 * Builds the report's actor cards from the actor context's {@link ListActors} in-port.
 *
 * <p>Since issue #336 an actor is its own resource type in {@code arknet-actor}'s register, no
 * longer a facet on a glossary term - the glossary section therefore no longer carries an actor
 * badge, and this class is the actor's own card builder instead, mirroring
 * {@link BoundedContextCards}. The kind ({@code HUMAN}/{@code SYSTEM}/{@code LEGAL}/
 * {@code GROUP}) becomes a badge, reusing {@link Badge.Kind.Known#ACTOR} - the same pill style
 * the old term-facet badge rendered with - and the optional description becomes a prose
 * block.</p>
 *
 * <p><strong>No glossary mark-up, no borrowed port.</strong> An actor carries no reference to a
 * term, a requirement or a bounded context in this scope - so unlike {@link BoundedContextCards} or
 * {@link RequirementCards} there is no prose to mark up against the {@link Glossary} and no
 * neighbour hexagon's read in-port to borrow. {@code displayLocale} IS a real parameter since
 * kogn-io/arknet#520 - an actor's {@code name}/{@code description} are language-tagged, mirroring
 * {@link RoleCards}.</p>
 */
public final class ActorCards {

    /** The section title, as {@link CoreModelSections} reads it. */
    public static final String SECTION_TITLE = SectionTitles.ACTORS;

    private final ListActors actors;

    /**
     * @param actors the actor context's list in-port
     */
    public ActorCards(final ListActors actors) {
        this.actors = Objects.requireNonNull(actors, "actors");
    }

    /**
     * @param projectId     the project to read
     * @param displayLocale the resolved project's own configured default display language (BCP-47
     *                      tag), or {@code null} if it has none - passed straight through to
     *                      {@code actor_list}'s own port, mirroring {@link RoleCards}
     * @return the actor section, ordered by business code
     */
    public ModelSection section(final ProjectId projectId, final String displayLocale) {
        final List<ModelCard> cards = actors.list(projectId, displayLocale).stream()
                .sorted(Comparator.comparing(actor -> actor.code().value(), BusinessCodes.ORDER))
                .map(ActorCards::card)
                .toList();
        return new ModelSection(SECTION_TITLE, "actors",
                "who or what acts on the system, or holds an interest in it", cards);
    }

    private static ModelCard card(final Actor actor) {
        final List<Badge> badges = List.of(new Badge(Badge.Kind.Known.ACTOR, Labels.humanise(actor.type().name())));
        final List<Block> blocks = new ArrayList<>();
        if (actor.description() != null) {
            blocks.add(ProseMarkdown.prose(CardLabels.DESCRIPTION, actor.description(), RichText::plain));
        }
        return new ModelCard(actor.code().value(), actor.name(), actor.id().value().value(), badges, blocks);
    }
}
