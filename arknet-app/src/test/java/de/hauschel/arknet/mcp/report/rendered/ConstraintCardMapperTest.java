// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package de.hauschel.arknet.mcp.report.rendered;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import org.junit.jupiter.api.Test;

import de.hauschel.arknet.mcp.report.Badge;
import de.hauschel.arknet.mcp.report.Block;
import de.hauschel.arknet.mcp.report.ModelCard;
import de.hauschel.arknet.resource.application.port.in.RenderedResource;

class ConstraintCardMapperTest {

    private static final String TITLE = "http://purl.org/dc/terms/title";
    private static final String STATEMENT = Rendered.REQ + "statement";

    @Test
    void showsTheTypeAsABadgeTheTitleAsHeadlineAndTheStatementAsProse() {
        final RenderedResource constraint = Rendered.resource("TCON-1", Rendered.REQ + "TechnicalConstraint",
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
        final RenderedResource business = Rendered.resource("BCON-1", Rendered.REQ + "BusinessConstraint",
                Rendered.text(TITLE, "b"), Rendered.text(STATEMENT, "s"));
        final RenderedResource technical = Rendered.resource("TCON-1", Rendered.REQ + "TechnicalConstraint",
                Rendered.text(TITLE, "t"), Rendered.text(STATEMENT, "s"));

        assertThat(ConstraintCardMapper.section(List.of(technical, business)).cards()).extracting(ModelCard::code)
                .containsExactly("BCON-1", "TCON-1");
    }
}
