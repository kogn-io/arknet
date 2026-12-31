// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package de.hauschel.arknet.report.adapter.resourceaccess;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import java.util.Set;

import org.junit.jupiter.api.Test;

import de.hauschel.arknet.modelanalysis.ArkreqVocabulary;
import de.hauschel.arknet.report.domain.Glossary;
import de.hauschel.arknet.report.domain.Span;
import io.kogn.resourceengine.kernel.ResourceId;
import io.kogn.resourceengine.resource.rendering.application.port.in.RenderedResource;

class GlossaryMapperTest {

    private static final String CONCEPT = ArkreqVocabulary.CONCEPT_TYPE;
    private static final String PREF_LABEL = ModelFields.PREF_LABEL;
    private static final String DEFINITION = ModelFields.DEFINITION;

    @Test
    void mapsIdentityCodeLabelAndDefinitionOfATerm() {
        final RenderedResource term = term("TERM-1", "Order", "A request to buy.");

        final Glossary.Entry entry = GlossaryMapper.entry(term);

        assertThat(entry).isEqualTo(new Glossary.Entry(ResourceId.of(Rendered.iri("TERM-1")), "TERM-1", "Order",
                "A request to buy."));
    }

    @Test
    void aTermWithoutADefinitionCannotBeMapped() {
        final RenderedResource term = Rendered.resource("TERM-2", CONCEPT, Rendered.text(PREF_LABEL, "Order"));

        assertThatThrownBy(() -> GlossaryMapper.entry(term)).isInstanceOf(Fields.UnreadableResource.class)
                .hasMessageContaining("TERM-2");
    }

    @Test
    void aTermWithoutALabelCannotBeMapped() {
        final RenderedResource term = Rendered.resource("TERM-3", CONCEPT, Rendered.text(DEFINITION, "Only that."));

        assertThatThrownBy(() -> GlossaryMapper.entry(term)).isInstanceOf(Fields.UnreadableResource.class)
                .hasMessageContaining("TERM-3");
    }

    @Test
    void theGlossaryMarksUpTheLabelsOfItsTermsInProse() {
        final Glossary glossary = Glossary.ofEntries(
                GlossaryMapper.entries(List.of(term("TERM-1", "Order", "A request to buy."))), "en");

        assertThat(glossary.markUp("An Order arrives.", Set.of(ResourceId.of(Rendered.iri("TERM-1")))).spans())
                .anySatisfy(span -> assertThat(span).isInstanceOf(Span.TermLink.class));
    }

    @Test
    void anEntryCarriesIdentityCodeLabelAndDefinition() {
        final List<Glossary.Entry> entries = GlossaryMapper.entries(List.of(term("TERM-2", "Zebra", "Striped."),
                term("TERM-1", "apple", "Fruit.")));

        assertThat(entries).extracting(Glossary.Entry::prefLabel).containsExactly("Zebra", "apple");
        assertThat(entries.get(1).code()).isEqualTo("TERM-1");
        assertThat(entries.get(1).id().value()).isEqualTo(Rendered.iri("TERM-1"));
        assertThat(entries.get(1).definition()).isEqualTo("Fruit.");
    }

    private static RenderedResource term(final String handle, final String label, final String definition) {
        return Rendered.resource(handle, CONCEPT, Rendered.text(PREF_LABEL, label),
                Rendered.text(DEFINITION, definition));
    }
}
