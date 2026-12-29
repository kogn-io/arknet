// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package de.hauschel.arknet.report.domain;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

import org.junit.jupiter.api.Test;

import io.kogn.resourceengine.kernel.ResourceId;

class UnmentionedTermsTest {

    private static final String ID = "https://w3id.org/arknet/id/";
    private static final ResourceId ORDER = ResourceId.of(ID + "term-1");
    private static final ResourceId BASKET = ResourceId.of(ID + "term-2");

    private static final Glossary GLOSSARY = Glossary.ofEntries(List.of(
            new Glossary.Entry(ORDER, "TERM-1", "Order", "x"),
            new Glossary.Entry(BASKET, "TERM-2", "Basket", "x")), "en");

    @Test
    void listsOnlyTheLinkedTermsNoTextNamesUnderTheSuffixedHeading() {
        final List<Block> blocks = run(Set.of(ORDER, BASKET), List.of("Place an Order."));

        final Block.Refs refs = (Block.Refs) blocks.getFirst();
        assertThat(refs.label()).isEqualTo("Uses terms (not named in the text)");
        assertThat(refs.refs()).extracting(Ref::code).containsExactly("TERM-2");
    }

    @Test
    void suffixesTheHeadingWhenTheTextNamesOnlyAGlossaryTermThatIsNotLinked() {
        final List<Block> blocks = run(Set.of(BASKET), List.of("An Order."));

        final Block.Refs refs = (Block.Refs) blocks.getFirst();
        assertThat(refs.label()).isEqualTo("Uses terms (not named in the text)");
        assertThat(refs.refs()).extracting(Ref::code).containsExactly("TERM-2");
    }

    @Test
    void keepsThePlainHeadingWhenNoTextNamesAnyTerm() {
        final List<Block> blocks = run(Set.of(ORDER), List.of("Nothing."));

        assertThat(blocks.getFirst().label()).isEqualTo("Uses terms");
    }

    @Test
    void addsNothingWhenEveryLinkedTermIsNamedOrNoneIsLinked() {
        assertThat(run(Set.of(ORDER), List.of("An Order."))).isEmpty();
        assertThat(run(Set.of(), List.of("An Order."))).isEmpty();
    }

    @Test
    void countsATermNamedInAnyOfTheTexts() {
        assertThat(run(Set.of(ORDER), List.of("Nothing.", "An Order here."))).isEmpty();
    }

    private static List<Block> run(final Set<ResourceId> linked, final List<String> texts) {
        final List<Block> blocks = new ArrayList<>();
        UnmentionedTerms.addTo(blocks, new LinkedHashSet<>(linked), GLOSSARY, texts, "Uses terms",
                "not named in the text");
        return blocks;
    }
}
