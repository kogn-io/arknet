// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package de.hauschel.arknet.mcp.report.rendered;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import java.util.Set;

import org.junit.jupiter.api.Test;

import de.hauschel.arknet.kernel.ResourceId;
import de.hauschel.arknet.mcp.report.Glossary;
import de.hauschel.arknet.mcp.report.ModelSection;
import de.hauschel.arknet.mcp.report.Span;
import de.hauschel.arknet.resource.application.port.in.RenderedResource;

class GlossaryMapperTest {

    private static final String CONCEPT = "http://www.w3.org/2004/02/skos/core#Concept";
    private static final String PREF_LABEL = "http://www.w3.org/2004/02/skos/core#prefLabel";
    private static final String DEFINITION = "http://www.w3.org/2004/02/skos/core#definition";

    @Test
    void mapsIdentityCodeLabelAndDefinitionOfATerm() {
        final RenderedResource term = term("TERM-1", "Order", "A request to buy.");

        final Glossary.Entry entry = GlossaryMapper.entry(term);

        assertThat(entry).isEqualTo(new Glossary.Entry(ResourceId.of(Rendered.iri("TERM-1")), "TERM-1", "Order",
                "A request to buy."));
    }

    @Test
    void readsAnAbsentDefinitionAsEmpty() {
        final RenderedResource term = Rendered.resource("TERM-2", CONCEPT, Rendered.text(PREF_LABEL, "Order"));

        assertThat(GlossaryMapper.entry(term).definition()).isEmpty();
    }

    @Test
    void aTermWithoutALabelCannotBeMapped() {
        final RenderedResource term = Rendered.resource("TERM-3", CONCEPT, Rendered.text(DEFINITION, "Only that."));

        assertThatThrownBy(() -> GlossaryMapper.entry(term)).isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("TERM-3");
    }

    @Test
    void theGlossaryMarksUpTheLabelsOfItsTermsInProse() {
        final Glossary glossary = GlossaryMapper.glossary(List.of(term("TERM-1", "Order", "A request to buy.")), "en");

        assertThat(glossary.markUp("An Order arrives.", Set.of(ResourceId.of(Rendered.iri("TERM-1")))).spans())
                .anySatisfy(span -> assertThat(span).isInstanceOf(Span.TermLink.class));
    }

    @Test
    void theSectionListsTheTermsByLabelWithTheirDefinition() {
        final Glossary glossary = GlossaryMapper.glossary(List.of(term("TERM-2", "Zebra", "Striped."),
                term("TERM-1", "apple", "Fruit.")), "en");

        final ModelSection section = GlossaryMapper.section(glossary);

        assertThat(section.cards()).extracting(card -> card.title()).containsExactly("apple", "Zebra");
        assertThat(section.cards().getFirst().code()).isEqualTo("TERM-1");
        assertThat(section.cards().getFirst().iri()).isEqualTo(Rendered.iri("TERM-1"));
    }

    private static RenderedResource term(final String handle, final String label, final String definition) {
        return Rendered.resource(handle, CONCEPT, Rendered.text(PREF_LABEL, label),
                Rendered.text(DEFINITION, definition));
    }
}
