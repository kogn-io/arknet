// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package de.hauschel.arknet.report.adapter.resourceaccess;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Set;

import org.junit.jupiter.api.Test;

import de.hauschel.arknet.modelanalysis.ArkreqVocabulary;
import de.hauschel.arknet.report.domain.Badge;
import de.hauschel.arknet.report.domain.Block;
import de.hauschel.arknet.report.domain.BulletItem;
import de.hauschel.arknet.report.domain.Glossary;
import de.hauschel.arknet.report.domain.ModelCard;
import io.kogn.resourceengine.kernel.ResourceId;
import io.kogn.resourceengine.resource.rendering.application.port.in.RenderedResource;

class RequirementCardMapperTest {

    private static final String FR = ArkreqVocabulary.FUNCTIONAL_REQUIREMENT_TYPE;
    private static final String TITLE = ModelFields.TITLE;
    private static final String DESCRIPTION = ModelFields.DESCRIPTION;
    private static final String RATIONALE = ModelFields.RATIONALE;
    private static final String PRIORITY = ModelFields.PRIORITY;
    private static final String QUALITY = ModelFields.QUALITY_CATEGORY;
    private static final String USES_TERM = ModelFields.REQUIREMENT_USES_TERM;
    private static final String CRITERION = ModelFields.ACCEPTANCE_CRITERION;
    private static final String CRITERION_TEXT = ModelFields.CRITERION_TEXT;

    @Test
    void showsTypeStatusAndPriorityAsBadgesAndTheTitleAsHeadline() {
        final ModelCard card = RequirementCardMapper.card(requirement(), Glossary.empty());

        assertThat(card.code()).isEqualTo("FR-1");
        assertThat(card.title()).isEqualTo("Customer can order");
        assertThat(card.iri()).isEqualTo(Rendered.iri("FR-1"));
        assertThat(card.badges()).containsExactly(new Badge(Badge.Kind.Known.TYPE, "FR"),
                new Badge(Badge.Kind.Known.STATUS, "Proposed"), new Badge(Badge.Kind.Known.PRIORITY, "Must have"));
    }

    @Test
    void showsDescriptionRationaleAndTheCriteriaInOrder() {
        final ModelCard card = RequirementCardMapper.card(requirement(), Glossary.empty());

        assertThat(card.blocks()).extracting(Block::label)
                .containsExactly("Description", "Rationale", "Acceptance criteria");
        final Block.Bullets criteria = (Block.Bullets) card.blocks().get(2);
        assertThat(criteria.items()).extracting(BulletItem::position).containsExactly(1, 2);
        assertThat(criteria.items()).extracting(item -> item.text().text()).containsExactly("First.", "Second.");
    }

    @Test
    void leavesOutWhatTheRequirementDoesNotCarryAndShowsTheQualityCategoryOfAnNfr() {
        final RenderedResource nfr = Rendered.withStatus("NFR-1", ArkreqVocabulary.NON_FUNCTIONAL_REQUIREMENT_TYPE,
                Rendered.REQ + "Accepted", Rendered.text(TITLE, "Fast"), Rendered.text(DESCRIPTION, "Quickly."),
                Rendered.text(QUALITY, "Performance"));

        final ModelCard card = RequirementCardMapper.card(nfr, Glossary.empty());

        assertThat(card.badges()).containsExactly(new Badge(Badge.Kind.Known.TYPE, "NFR"),
                new Badge(Badge.Kind.Known.STATUS, "Accepted"));
        assertThat(card.blocks()).extracting(Block::label)
                .containsExactly("Description", "Acceptance criteria", "Quality category");
    }

    @Test
    void marksTermsUpAndListsTheLinkedOnesTheTextDoesNotName() {
        final Glossary glossary = Glossary.ofEntries(List.of(
                new Glossary.Entry(ResourceId.of(Rendered.iri("TERM-1")), "TERM-1", "Order", "x"),
                new Glossary.Entry(ResourceId.of(Rendered.iri("TERM-2")), "TERM-2", "Basket", "x")), "en");
        final RenderedResource requirement = Rendered.withStatus("FR-2", FR, Rendered.REQ + "Proposed",
                Rendered.text(TITLE, "t"), Rendered.text(DESCRIPTION, "Place an Order."),
                Rendered.refs(USES_TERM, Rendered.ref("TERM-2", "Basket"), Rendered.ref("TERM-1", "Order")));

        final ModelCard card = RequirementCardMapper.card(requirement, glossary);

        final Block.Refs uses = (Block.Refs) card.blocks().getLast();
        assertThat(uses.label()).isEqualTo("Uses terms (not named in the text)");
        assertThat(uses.refs()).extracting(ref -> ref.code()).containsExactly("TERM-2");
    }

    @Test
    void theSectionOrdersTheCardsByRunningNumber() {
        final RenderedResource ten = Rendered.resource("FR-10", FR, Rendered.text(TITLE, "t"),
                Rendered.text(DESCRIPTION, "d"));
        final RenderedResource two = Rendered.resource("FR-2", FR, Rendered.text(TITLE, "t"),
                Rendered.text(DESCRIPTION, "d"));

        assertThat(RequirementCardMapper.section(List.of(ten, two), Glossary.empty()).cards())
                .extracting(ModelCard::code).containsExactly("FR-2", "FR-10");
    }

    private static RenderedResource requirement() {
        return Rendered.withStatus("FR-1", FR, Rendered.REQ + "Proposed", Rendered.text(TITLE, "Customer can order"),
                Rendered.text(DESCRIPTION, "The system shall let a customer order."),
                Rendered.text(RATIONALE, "Revenue."), Rendered.individuals(PRIORITY, Rendered.REQ + "MustHave"),
                Rendered.children(CRITERION,
                        Rendered.child(2, Rendered.text(CRITERION_TEXT, "Second.")),
                        Rendered.child(1, Rendered.text(CRITERION_TEXT, "First."))));
    }
}
