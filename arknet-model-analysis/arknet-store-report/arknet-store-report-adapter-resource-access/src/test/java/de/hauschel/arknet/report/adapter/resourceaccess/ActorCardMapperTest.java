// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package de.hauschel.arknet.report.adapter.resourceaccess;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import org.junit.jupiter.api.Test;

import de.hauschel.arknet.modelanalysis.ArkactVocabulary;
import de.hauschel.arknet.report.domain.Badge;
import de.hauschel.arknet.report.domain.Block;
import de.hauschel.arknet.report.domain.ModelCard;
import io.kogn.resourceengine.resource.rendering.application.port.in.RenderedResource;

class ActorCardMapperTest {

    private static final String NAME = ModelFields.NAME;
    private static final String DESCRIPTION = ModelFields.CORE_DESCRIPTION;

    @Test
    void showsTheKindOfActorAsABadgeTheNameAsHeadlineAndTheDescription() {
        final RenderedResource actor = Rendered.resource("ACTOR-1", ArkactVocabulary.HUMAN_ACTOR_TYPE,
                Rendered.text(NAME, "Clerk"), Rendered.text(DESCRIPTION, "Files the orders."));

        final ModelCard card = ActorCardMapper.card(actor);

        assertThat(card.code()).isEqualTo("ACTOR-1");
        assertThat(card.title()).isEqualTo("Clerk");
        assertThat(card.badges()).containsExactly(new Badge(Badge.Kind.Known.ACTOR, "Human"));
        assertThat(((Block.Prose) card.blocks().getFirst()).source()).isEqualTo("Files the orders.");
    }

    @Test
    void anActorWithoutADescriptionHasNoBlock() {
        final RenderedResource actor = Rendered.resource("ACTOR-2", ArkactVocabulary.SYSTEM_ACTOR_TYPE,
                Rendered.text(NAME, "Shop"));

        final ModelCard card = ActorCardMapper.card(actor);

        assertThat(card.badges()).containsExactly(new Badge(Badge.Kind.Known.ACTOR, "System"));
        assertThat(card.blocks()).isEmpty();
    }

    @Test
    void theSectionOrdersTheCardsByRunningNumber() {
        final RenderedResource ten = Rendered.resource("ACTOR-10", ArkactVocabulary.GROUP_ACTOR_TYPE,
                Rendered.text(NAME, "x"));
        final RenderedResource two = Rendered.resource("ACTOR-2", ArkactVocabulary.LEGAL_ACTOR_TYPE,
                Rendered.text(NAME, "y"));

        assertThat(ActorCardMapper.section(List.of(ten, two)).cards()).extracting(ModelCard::code)
                .containsExactly("ACTOR-2", "ACTOR-10");
    }
}
