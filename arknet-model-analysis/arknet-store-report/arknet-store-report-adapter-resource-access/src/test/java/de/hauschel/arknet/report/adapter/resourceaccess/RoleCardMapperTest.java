// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package de.hauschel.arknet.report.adapter.resourceaccess;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import org.junit.jupiter.api.Test;

import de.hauschel.arknet.modelanalysis.ArkactVocabulary;
import de.hauschel.arknet.report.domain.Block;
import de.hauschel.arknet.report.domain.ModelCard;
import io.kogn.resourceengine.resource.rendering.application.port.in.RenderedResource;

class RoleCardMapperTest {

    private static final String NAME = ModelFields.NAME;
    private static final String DESCRIPTION = ModelFields.CORE_DESCRIPTION;
    private static final String FILLED_BY = ModelFields.FILLED_BY;
    private static final String ROLE = ArkactVocabulary.ROLE_TYPE;

    @Test
    void showsDescriptionAndTheActorsFillingTheRoleByCodeAndName() {
        final RenderedResource role = Rendered.resource("ROLE-1", ROLE, Rendered.text(NAME, "Reviewer"),
                Rendered.text(DESCRIPTION, "Reviews."),
                Rendered.refs(FILLED_BY, Rendered.ref("ACTOR-1", "Clerk"), Rendered.ref("ACTOR-2", "Auditor")));

        final ModelCard card = RoleCardMapper.card(role);

        assertThat(card.code()).isEqualTo("ROLE-1");
        assertThat(card.title()).isEqualTo("Reviewer");
        assertThat(card.badges()).isEmpty();
        assertThat(card.blocks()).extracting(Block::label).containsExactly("Description", "Filled by");
        assertThat(((Block.Prose) card.blocks().get(1)).source()).isEqualTo("ACTOR-1 (Clerk), ACTOR-2 (Auditor)");
    }

    @Test
    void aRoleNobodyFillsSaysSo() {
        final RenderedResource role = Rendered.resource("ROLE-2", ROLE, Rendered.text(NAME, "Idle"));

        final ModelCard card = RoleCardMapper.card(role);

        assertThat(card.blocks()).extracting(Block::label).containsExactly("Filled by");
        assertThat(((Block.Prose) card.blocks().getFirst()).source()).isEqualTo("(unfilled)");
    }

    @Test
    void theSectionOrdersTheCardsByRunningNumber() {
        final RenderedResource ten = Rendered.resource("ROLE-10", ROLE, Rendered.text(NAME, "x"));
        final RenderedResource two = Rendered.resource("ROLE-2", ROLE, Rendered.text(NAME, "y"));

        assertThat(RoleCardMapper.section(List.of(ten, two)).cards()).extracting(ModelCard::code)
                .containsExactly("ROLE-2", "ROLE-10");
    }
}
