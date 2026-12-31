// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package de.hauschel.arknet.report.adapter.resourceaccess;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import org.junit.jupiter.api.Test;

import de.hauschel.arknet.modelanalysis.ArkdddVocabulary;
import de.hauschel.arknet.report.domain.Badge;
import de.hauschel.arknet.report.domain.Block;
import de.hauschel.arknet.report.domain.Glossary;
import de.hauschel.arknet.report.domain.ModelCard;
import de.hauschel.arknet.report.domain.ProsePart;
import de.hauschel.arknet.report.domain.Ref;
import de.hauschel.arknet.report.domain.Span;
import io.kogn.resourceengine.kernel.ResourceId;
import io.kogn.resourceengine.resource.rendering.application.port.in.RenderedResource;

class BoundedContextCardMapperTest {

    private static final String BC = ArkdddVocabulary.BOUNDED_CONTEXT_TYPE;
    private static final String NAME = ModelFields.NAME;
    private static final String VISION = ModelFields.DOMAIN_VISION;
    private static final String OWNED_BY = ModelFields.OWNED_BY;
    private static final String SUBDOMAIN = ModelFields.SUBDOMAIN_TYPE;
    private static final String TERM = ModelFields.UBIQUITOUS_LANGUAGE_TERM;
    private static final String DELIMITED = ModelFields.DELIMITS_TERM;
    private static final String UPSTREAM = ModelFields.UPSTREAM;
    private static final String DOWNSTREAM = ModelFields.DOWNSTREAM;
    private static final String TYPE = ModelFields.RELATIONSHIP_TYPE;

    @Test
    void showsTheSubdomainAsABadgeAndVisionAndOwnerAsProse() {
        final RenderedResource context = Rendered.resource("BC-1", BC, Rendered.text(NAME, "Sales"),
                Rendered.text(VISION, "Sells."), Rendered.text(OWNED_BY, "Team A"),
                Rendered.individuals(SUBDOMAIN, ArkdddVocabulary.CORE_DOMAIN));

        final ModelCard card = BoundedContextCardMapper.card(context, List.of(), Glossary.empty());

        assertThat(card.code()).isEqualTo("BC-1");
        assertThat(card.title()).isEqualTo("Sales");
        assertThat(card.badges()).containsExactly(new Badge(Badge.Kind.Known.SUBDOMAIN, "Core domain"));
        assertThat(card.blocks()).extracting(Block::label).containsExactly("Domain vision", "Owned by");
    }

    @Test
    void theContextMapNamesTheDirectionThePeerAndTheTypeOfEachRelationship() {
        final RenderedResource sales = Rendered.resource("BC-1", BC, Rendered.text(NAME, "Sales"),
                Rendered.text(VISION, "Sells."));
        final RenderedResource asUpstream = relationship("REL-1", "BC-1", "BC-2", "CustomerSupplier");
        final RenderedResource asDownstream = relationship("REL-2", "BC-10", "BC-1", "AnticorruptionLayer");
        final RenderedResource unrelated = relationship("REL-3", "BC-5", "BC-6", "Partnership");

        final ModelCard card = BoundedContextCardMapper.card(sales, List.of(asDownstream, unrelated, asUpstream),
                Glossary.empty());

        final Block.Refs map = (Block.Refs) card.blocks().get(1);
        assertThat(map.label()).isEqualTo("Context map");
        assertThat(map.refs()).containsExactly(
                Ref.of("upstream of BC-2 (Customer supplier)", Rendered.iri("BC-2")),
                Ref.of("downstream of BC-10 (Anticorruption layer)", Rendered.iri("BC-10")));
    }

    @Test
    void listsTheLanguageTermsTheVisionDoesNotName() {
        final Glossary glossary = Glossary.ofEntries(List.of(
                new Glossary.Entry(ResourceId.of(Rendered.iri("TERM-1")), "TERM-1", "Order", "x"),
                new Glossary.Entry(ResourceId.of(Rendered.iri("TERM-2")), "TERM-2", "Basket", "x")), "en");
        final RenderedResource context = Rendered.resource("BC-1", BC, Rendered.text(NAME, "Sales"),
                Rendered.text(VISION, "Sells an Order."),
                Rendered.refs(TERM, Rendered.ref("TERM-1", "Order"), Rendered.ref("TERM-2", "Basket")));

        final ModelCard card = BoundedContextCardMapper.card(context, List.of(), glossary);

        final Block.Refs language = (Block.Refs) card.blocks().getLast();
        assertThat(language.label()).isEqualTo("Ubiquitous language (not named in the vision)");
        assertThat(language.refs()).extracting(Ref::code).containsExactly("TERM-2");
    }

    /** A term the context draws its boundary against is linked where the vision names it, never listed as its language. */
    @Test
    void linksADelimitedTermInTheVisionWithoutListingItAsLanguage() {
        final Glossary glossary = Glossary.ofEntries(List.of(
                new Glossary.Entry(ResourceId.of(Rendered.iri("TERM-1")), "TERM-1", "Order", "x"),
                new Glossary.Entry(ResourceId.of(Rendered.iri("TERM-2")), "TERM-2", "Invoice", "x"),
                new Glossary.Entry(ResourceId.of(Rendered.iri("TERM-3")), "TERM-3", "Parcel", "x"),
                new Glossary.Entry(ResourceId.of(Rendered.iri("TERM-4")), "TERM-4", "Payment", "x")), "en");
        final RenderedResource context = Rendered.resource("BC-1", BC, Rendered.text(NAME, "Sales"),
                Rendered.text(VISION, "Takes an Order, but writes no Invoice and takes no Payment."),
                Rendered.refs(TERM, Rendered.ref("TERM-1", "Order")),
                Rendered.refs(DELIMITED, Rendered.ref("TERM-2", "Invoice"), Rendered.ref("TERM-3", "Parcel")));

        final ModelCard card = BoundedContextCardMapper.card(context, List.of(), glossary);

        final Block.Prose vision = (Block.Prose) card.blocks().getFirst();
        final List<Span> spans = ((ProsePart.Paragraph) vision.parts().getFirst()).text().spans();
        assertThat(spans).filteredOn(Span.TermLink.class::isInstance)
                .extracting(span -> ((Span.TermLink) span).code()).containsExactly("TERM-1", "TERM-2");
        assertThat(spans).filteredOn(Span.TermGap.class::isInstance)
                .extracting(span -> ((Span.TermGap) span).code()).containsExactly("TERM-4");
        assertThat(card.blocks()).extracting(Block::label).containsExactly("Domain vision");
    }

    @Test
    void theSectionOrdersTheCardsByRunningNumber() {
        final RenderedResource ten = Rendered.resource("BC-10", BC, Rendered.text(NAME, "x"),
                Rendered.text(VISION, "v"));
        final RenderedResource two = Rendered.resource("BC-2", BC, Rendered.text(NAME, "y"),
                Rendered.text(VISION, "v"));

        assertThat(BoundedContextCardMapper.section(List.of(ten, two), List.of(), Glossary.empty()).cards())
                .extracting(ModelCard::code).containsExactly("BC-2", "BC-10");
    }

    private static RenderedResource relationship(final String handle, final String upstream,
            final String downstream, final String type) {
        return Rendered.resource(handle, ArkdddVocabulary.CONTEXT_RELATIONSHIP_TYPE,
                Rendered.refs(UPSTREAM, Rendered.ref(upstream, "u")),
                Rendered.refs(DOWNSTREAM, Rendered.ref(downstream, "d")),
                Rendered.individuals(TYPE, Rendered.DDD + type));
    }
}
