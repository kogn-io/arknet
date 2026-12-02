// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package de.hauschel.arknet.report.application;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;

import de.hauschel.arknet.report.domain.Block;
import de.hauschel.arknet.report.domain.CardLabels;
import de.hauschel.arknet.report.domain.Glossary;
import de.hauschel.arknet.report.domain.ModelCard;
import de.hauschel.arknet.report.domain.ModelSection;
import de.hauschel.arknet.report.domain.ProseMarkdown;
import de.hauschel.arknet.report.domain.RichText;
import de.hauschel.arknet.report.domain.SectionTitles;

/**
 * Builds the report's glossary cards from the {@link Glossary} the report read once.
 *
 * <p>A term is a plain SKOS concept - since issue #336 it carries no actor facet any more; an
 * actor is its own resource type in {@code arknet-actor}'s register, with a section of its own.</p>
 *
 * <p>Unlike the other sections this one is not read through {@link
 * de.hauschel.arknet.report.application.port.out.ModelSections}: every term it renders is already
 * in the glossary the report needs anyway for labelling chips and finding mentions in prose.
 * Reading the list a second time would only risk showing a different glossary than the one the
 * rest of the report was built against.</p>
 */
final class TermCards {

    /** The section title, shared with {@link ModelViews}' failure message for this section. */
    static final String SECTION_TITLE = SectionTitles.GLOSSARY;

    private TermCards() {
    }

    /**
     * @param glossary the project's glossary
     * @return the glossary section, ordered by preferred label
     */
    static ModelSection section(final Glossary glossary) {
        Objects.requireNonNull(glossary, "glossary");
        final List<ModelCard> cards = glossary.terms().stream()
                .sorted(Comparator.comparing(Glossary.Entry::prefLabel, String.CASE_INSENSITIVE_ORDER))
                .map(TermCards::card)
                .toList();
        return new ModelSection(SECTION_TITLE, "glossary",
                "the ubiquitous language - one agreed meaning per term", cards);
    }

    private static ModelCard card(final Glossary.Entry term) {
        final List<Block> blocks = new ArrayList<>();
        blocks.add(ProseMarkdown.prose(CardLabels.DEFINITION, term.definition(), RichText::plain));
        return new ModelCard(term.code(), term.prefLabel(), term.id().value(), List.of(), blocks);
    }
}
