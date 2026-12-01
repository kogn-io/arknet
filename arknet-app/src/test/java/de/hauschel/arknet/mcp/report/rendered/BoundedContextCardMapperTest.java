// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package de.hauschel.arknet.mcp.report.rendered;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import org.junit.jupiter.api.Test;

import de.hauschel.arknet.kernel.ResourceId;
import de.hauschel.arknet.mcp.report.Badge;
import de.hauschel.arknet.mcp.report.Block;
import de.hauschel.arknet.mcp.report.Glossary;
import de.hauschel.arknet.mcp.report.ModelCard;
import de.hauschel.arknet.mcp.report.Ref;
import de.hauschel.arknet.resource.application.port.in.RenderedResource;

class BoundedContextCardMapperTest {

    private static final String BC = Rendered.DDD + "BoundedContext";
    private static final String NAME = "https://w3id.org/arknet/core#name";
    private static final String VISION = Rendered.DDD + "domainVision";
    private static final String OWNED_BY = Rendered.DDD + "ownedBy";
    private static final String SUBDOMAIN = Rendered.DDD + "subdomainType";
    private static final String TERM = Rendered.DDD + "ubiquitousLanguageTerm";
    private static final String UPSTREAM = Rendered.DDD + "upstream";
    private static final String DOWNSTREAM = Rendered.DDD + "downstream";
    private static final String TYPE = Rendered.DDD + "relationshipType";

    @Test
    void showsTheSubdomainAsABadgeAndVisionAndOwnerAsProse() {
        final RenderedResource context = Rendered.resource("BC-1", BC, Rendered.text(NAME, "Sales"),
                Rendered.text(VISION, "Sells."), Rendered.text(OWNED_BY, "Team A"),
                Rendered.individuals(SUBDOMAIN, Rendered.DDD + "CoreDomain"));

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
        return Rendered.resource(handle, Rendered.DDD + "ContextRelationship",
                Rendered.refs(UPSTREAM, Rendered.ref(upstream, "u")),
                Rendered.refs(DOWNSTREAM, Rendered.ref(downstream, "d")),
                Rendered.individuals(TYPE, Rendered.DDD + type));
    }
}
