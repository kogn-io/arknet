// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package de.hauschel.arknet.report.adapter.resourceaccess;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import org.junit.jupiter.api.Test;

import de.hauschel.arknet.modelanalysis.ArkreqVocabulary;
import de.hauschel.arknet.report.domain.Badge;
import de.hauschel.arknet.report.domain.Block;
import de.hauschel.arknet.report.domain.ModelCard;
import io.kogn.resourceengine.resource.rendering.application.port.in.RenderedResource;

class ConstraintCardMapperTest {

    private static final String TITLE = ModelFields.TITLE;
    private static final String STATEMENT = ModelFields.CONSTRAINT_STATEMENT;

    @Test
    void showsTheTypeAsABadgeTheTitleAsHeadlineAndTheStatementAsProse() {
        final RenderedResource constraint = Rendered.resource("TCON-1", ArkreqVocabulary.TECHNICAL_CONSTRAINT_TYPE,
                Rendered.text(TITLE, "JVM only"), Rendered.text(STATEMENT, "Must run on the JVM."));

        final ModelCard card = ConstraintCardMapper.card(constraint);

        assertThat(card.code()).isEqualTo("TCON-1");
        assertThat(card.title()).isEqualTo("JVM only");
        assertThat(card.iri()).isEqualTo(Rendered.iri("TCON-1"));
        assertThat(card.badges()).containsExactly(new Badge(Badge.Kind.Known.TYPE, "TCON"));
        assertThat(card.blocks()).hasSize(1);
        final Block.Prose statement = (Block.Prose) card.blocks().getFirst();
        assertThat(statement.label()).isEqualTo("Statement");
        assertThat(statement.source()).isEqualTo("Must run on the JVM.");
    }

    @Test
    void theSectionOrdersTheCardsByCode() {
        final RenderedResource business = Rendered.resource("BCON-1", ArkreqVocabulary.BUSINESS_CONSTRAINT_TYPE,
                Rendered.text(TITLE, "b"), Rendered.text(STATEMENT, "s"));
        final RenderedResource technical = Rendered.resource("TCON-1", ArkreqVocabulary.TECHNICAL_CONSTRAINT_TYPE,
                Rendered.text(TITLE, "t"), Rendered.text(STATEMENT, "s"));

        assertThat(ConstraintCardMapper.section(List.of(technical, business)).cards()).extracting(ModelCard::code)
                .containsExactly("BCON-1", "TCON-1");
    }
}
