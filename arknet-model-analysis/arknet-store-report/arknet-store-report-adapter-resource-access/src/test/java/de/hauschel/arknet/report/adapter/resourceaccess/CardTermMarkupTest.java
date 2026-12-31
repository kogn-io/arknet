// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package de.hauschel.arknet.report.adapter.resourceaccess;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import org.junit.jupiter.api.Test;

import de.hauschel.arknet.modelanalysis.ArkarchVocabulary;
import de.hauschel.arknet.modelanalysis.ArkdddVocabulary;
import de.hauschel.arknet.modelanalysis.ArkreqVocabulary;
import de.hauschel.arknet.report.domain.Block;
import de.hauschel.arknet.report.domain.Glossary;
import de.hauschel.arknet.report.domain.ModelCard;
import de.hauschel.arknet.report.domain.ProsePart;
import de.hauschel.arknet.report.domain.RichText;
import de.hauschel.arknet.report.domain.Span;
import io.kogn.resourceengine.kernel.ResourceId;
import io.kogn.resourceengine.resource.rendering.application.port.in.RenderedField;
import io.kogn.resourceengine.resource.rendering.application.port.in.RenderedResource;

/**
 * What the cards do with the glossary: link a mentioned term the resource records, mark a
 * glossary word it does not record as a gap, and list the recorded terms the text does not name.
 */
class CardTermMarkupTest {

    private static final ResourceId ORDER = ResourceId.of(Rendered.iri("TERM-1"));
    private static final ResourceId BASKET = ResourceId.of(Rendered.iri("TERM-2"));
    private static final ResourceId SHIPPING = ResourceId.of(Rendered.iri("TERM-3"));

    private static final Span.TermLink ORDER_LINK = new Span.TermLink("Order", ORDER.value(), "TERM-1");
    private static final Span.TermGap BASKET_GAP = new Span.TermGap("Basket", BASKET.value(), "TERM-2");

    private static final Glossary GLOSSARY = Glossary.ofEntries(List.of(
            new Glossary.Entry(ORDER, "TERM-1", "Order", "x"),
            new Glossary.Entry(BASKET, "TERM-2", "Basket", "x"),
            new Glossary.Entry(SHIPPING, "TERM-3", "Shipping", "x")), "en");

    private static final String FR = ArkreqVocabulary.FUNCTIONAL_REQUIREMENT_TYPE;
    private static final String UC = ArkreqVocabulary.USE_CASE_TYPE;

    // requirement

    @Test
    void aRequirementMarksTermsInDescriptionRationaleAndCriteria() {
        final ModelCard card = RequirementCardMapper.card(requirement(
                Rendered.text(ModelFields.DESCRIPTION, "Place an Order."),
                Rendered.text(ModelFields.RATIONALE, "An Order pays."),
                Rendered.children(ModelFields.ACCEPTANCE_CRITERION,
                        Rendered.child(1, Rendered.text(ModelFields.CRITERION_TEXT, "The Basket empties."))),
                Rendered.refs(ModelFields.REQUIREMENT_USES_TERM, Rendered.ref("TERM-1", "Order"))), GLOSSARY);

        assertThat(spans(card, "Description")).contains(ORDER_LINK);
        assertThat(spans(card, "Rationale")).contains(ORDER_LINK);
        assertThat(((Block.Bullets) block(card, "Acceptance criteria")).items().getFirst().text().spans())
                .contains(BASKET_GAP);
    }

    @Test
    void aRequirementWithoutRationaleHasNoRationaleBlock() {
        final ModelCard card = RequirementCardMapper.card(
                requirement(Rendered.text(ModelFields.DESCRIPTION, "Place an Order.")), GLOSSARY);

        assertThat(card.blocks()).extracting(Block::label).doesNotContain("Rationale");
    }

    @Test
    void aRequirementCountsATermNamedOnlyInTheRationaleAsNamed() {
        final ModelCard card = RequirementCardMapper.card(requirement(
                Rendered.text(ModelFields.DESCRIPTION, "Plain text."),
                Rendered.text(ModelFields.RATIONALE, "An Order pays."),
                Rendered.refs(ModelFields.REQUIREMENT_USES_TERM, Rendered.ref("TERM-1", "Order"),
                        Rendered.ref("TERM-2", "Basket"))), GLOSSARY);

        final Block.Refs uses = (Block.Refs) card.blocks().getLast();
        assertThat(uses.label()).isEqualTo("Uses terms (not named in the text)");
        assertThat(uses.refs()).extracting(ref -> ref.code()).containsExactly("TERM-2");
    }

    @Test
    void aRequirementKeepsThePlainHeadingWhenTheTextNamesNoLinkedTerm() {
        final ModelCard card = RequirementCardMapper.card(requirement(
                Rendered.text(ModelFields.DESCRIPTION, "Plain text."),
                Rendered.refs(ModelFields.REQUIREMENT_USES_TERM, Rendered.ref("TERM-1", "Order"))), GLOSSARY);

        assertThat(card.blocks().getLast().label()).isEqualTo("Uses terms");
    }

    @Test
    void aRequirementDropsTheListWhenTheTextNamesEveryLinkedTerm() {
        final ModelCard card = RequirementCardMapper.card(requirement(
                Rendered.text(ModelFields.DESCRIPTION, "Place an Order."),
                Rendered.refs(ModelFields.REQUIREMENT_USES_TERM, Rendered.ref("TERM-1", "Order"))), GLOSSARY);

        assertThat(card.blocks()).extracting(Block::label).doesNotContain("Uses terms",
                "Uses terms (not named in the text)");
    }

    @Test
    void aRequirementKeepsALinkInsideAnEmphasisedRunAndStructuresABulletList() {
        final ModelCard card = RequirementCardMapper.card(requirement(
                Rendered.text(ModelFields.DESCRIPTION, "Place an *Order* now.\n\n- first\n- second"),
                Rendered.refs(ModelFields.REQUIREMENT_USES_TERM, Rendered.ref("TERM-1", "Order"))), GLOSSARY);

        final List<ProsePart> parts = ((Block.Prose) block(card, "Description")).parts();
        assertThat(parts).hasSize(2);
        final RichText paragraph = ((ProsePart.Paragraph) parts.getFirst()).text();
        final Span.Emphasis emphasis = (Span.Emphasis) paragraph.spans().stream()
                .filter(Span.Emphasis.class::isInstance).findFirst().orElseThrow();
        assertThat(emphasis.content().spans()).contains(ORDER_LINK);
        assertThat(((ProsePart.Bullets) parts.get(1)).items()).extracting(RichText::text)
                .containsExactly("first", "second");
    }

    // use case

    @Test
    void aUseCaseMarksTermsInEveryTextField() {
        final ModelCard card = UseCaseCardMapper.card(useCaseWithStep("An Order step.",
                Rendered.refs(ModelFields.USE_CASE_USES_TERM, Rendered.ref("TERM-1", "Order")),
                Rendered.text(ModelFields.GOAL, "Place an Order."),
                Rendered.text(ModelFields.DESIGN_SCOPE, "The Order shop."),
                Rendered.text(ModelFields.TRIGGER, "An Order arrives."),
                Rendered.text(ModelFields.PRECONDITION, "No Order yet."),
                Rendered.text(ModelFields.POSTCONDITION, "An Order exists."),
                Rendered.children(ModelFields.EXTENSION_STEP,
                        Rendered.child(1, Rendered.text(ModelFields.STEP_TEXT, "The Order fails.")))), GLOSSARY);

        for (final String label : List.of("Goal", "Scope", "Trigger", "Precondition", "Postcondition")) {
            assertThat(spans(card, label)).as(label).contains(ORDER_LINK);
        }
        final Block.Flow flow = (Block.Flow) block(card, "Main flow");
        assertThat(flow.steps().getFirst().text().spans()).contains(ORDER_LINK);
        final Block.Bullets extensions = (Block.Bullets) block(card, "Extensions");
        assertThat(extensions.items().getFirst().text().spans()).contains(ORDER_LINK);
    }

    @Test
    void aUseCaseMarksAnUnrecordedGlossaryWordAsAGapAndAMentionOfItsOwnRolesAsALink() {
        final ResourceId role = ResourceId.of(Rendered.iri("ROLE-1"));
        final ResourceId supporting = ResourceId.of(Rendered.iri("ROLE-2"));
        final Glossary withRole = Glossary.ofEntries(List.of(new Glossary.Entry(ORDER, "TERM-1", "Order", "x"),
                new Glossary.Entry(BASKET, "TERM-2", "Basket", "x"),
                new Glossary.Entry(role, "ROLE-1", "Reviewer", "x"),
                new Glossary.Entry(supporting, "ROLE-2", "Approver", "x")), "en");

        final ModelCard card = UseCaseCardMapper.card(useCase(
                Rendered.refs(ModelFields.SUPPORTING_ROLE, Rendered.ref("ROLE-2", "Approver")),
                Rendered.text(ModelFields.GOAL, "The Reviewer fills the Basket for the Approver.")), withRole);

        assertThat(spans(card, "Goal")).contains(BASKET_GAP,
                new Span.TermLink("Reviewer", role.value(), "ROLE-1"),
                new Span.TermLink("Approver", supporting.value(), "ROLE-2"));
    }

    @Test
    void aUseCaseListsOnlyTheRecordedTermsTheTextDoesNotName() {
        final ModelCard card = UseCaseCardMapper.card(useCase(
                Rendered.text(ModelFields.GOAL, "Place an Order."),
                Rendered.refs(ModelFields.USE_CASE_USES_TERM, Rendered.ref("TERM-1", "Order"),
                        Rendered.ref("TERM-3", "Shipping"))), GLOSSARY);

        final Block.Refs uses = (Block.Refs) card.blocks().getLast();
        assertThat(uses.label()).isEqualTo("Uses terms (not named in the text)");
        assertThat(uses.refs()).extracting(ref -> ref.code()).containsExactly("TERM-3");
    }

    @Test
    void aUseCaseKeepsThePlainHeadingOrDropsTheListByWhatTheTextNames() {
        final ModelCard none = UseCaseCardMapper.card(useCase(Rendered.text(ModelFields.GOAL, "Plain."),
                Rendered.refs(ModelFields.USE_CASE_USES_TERM, Rendered.ref("TERM-1", "Order"))), GLOSSARY);
        final ModelCard all = UseCaseCardMapper.card(useCase(Rendered.text(ModelFields.GOAL, "An Order."),
                Rendered.refs(ModelFields.USE_CASE_USES_TERM, Rendered.ref("TERM-1", "Order"))), GLOSSARY);

        assertThat(none.blocks().getLast().label()).isEqualTo("Uses terms");
        assertThat(all.blocks()).extracting(Block::label).doesNotContain("Uses terms",
                "Uses terms (not named in the text)");
    }

    @Test
    void aSectionOfNoUseCasesHasNoCards() {
        assertThat(UseCaseCardMapper.section(List.of(), GLOSSARY).cards()).isEmpty();
    }

    // architecture decision

    @Test
    void anAdrMarksTermsInContextDecisionConsequencesAndOptions() {
        final ModelCard card = AdrCardMapper.card(adr(
                Rendered.text(ModelFields.ADR_CONTEXT, "Every Order needs one."),
                Rendered.text(ModelFields.ADR_DECISION, "Key the Order."),
                Rendered.children(ModelFields.ADR_CONSEQUENCE,
                        Rendered.child(1, Rendered.text(ModelFields.CONSEQUENCE_STATEMENT, "An Order is stable."))),
                Rendered.children(ModelFields.ADR_CONSIDERED_OPTION,
                        Rendered.child(1, Rendered.text(ModelFields.NAME, "Hash"),
                                Rendered.text(ModelFields.OPTION_RATIONALE, "An Order is opaque."))),
                Rendered.refs(ModelFields.ADR_USES_TERM, Rendered.ref("TERM-1", "Order"))), GLOSSARY);

        assertThat(spans(card, "Context")).contains(ORDER_LINK);
        assertThat(spans(card, "Decision")).contains(ORDER_LINK);
        assertThat(((Block.Bullets) block(card, "Consequences")).items().getFirst().text().spans())
                .contains(ORDER_LINK);
        assertThat(((Block.Bullets) block(card, "Considered options")).items().getFirst().text().spans())
                .contains(ORDER_LINK);
    }

    @Test
    void anAdrCountsATermNamedOnlyInAConsequenceAsNamedAndListsTheRest() {
        final ModelCard card = AdrCardMapper.card(adr(
                Rendered.text(ModelFields.ADR_CONTEXT, "Plain."), Rendered.text(ModelFields.ADR_DECISION, "Plain."),
                Rendered.children(ModelFields.ADR_CONSEQUENCE,
                        Rendered.child(1, Rendered.text(ModelFields.CONSEQUENCE_STATEMENT, "An Order is stable."))),
                Rendered.refs(ModelFields.ADR_USES_TERM, Rendered.ref("TERM-1", "Order"),
                        Rendered.ref("TERM-3", "Shipping"))), GLOSSARY);

        final Block.Refs uses = (Block.Refs) card.blocks().getLast();
        assertThat(uses.label()).isEqualTo("Uses terms (not named in the text)");
        assertThat(uses.refs()).extracting(ref -> ref.code()).containsExactly("TERM-3");
    }

    @Test
    void anAdrDropsTheListWhenTheTextNamesEveryLinkedTerm() {
        final ModelCard card = AdrCardMapper.card(adr(
                Rendered.text(ModelFields.ADR_CONTEXT, "An Order."), Rendered.text(ModelFields.ADR_DECISION, "Plain."),
                Rendered.refs(ModelFields.ADR_USES_TERM, Rendered.ref("TERM-1", "Order"))), GLOSSARY);

        assertThat(card.blocks()).extracting(Block::label).doesNotContain("Uses terms",
                "Uses terms (not named in the text)");
    }

    // bounded context

    @Test
    void aBoundedContextMarksALinkedTermAndAGlossaryGapInTheVision() {
        final ModelCard card = BoundedContextCardMapper.card(context(
                Rendered.text(ModelFields.DOMAIN_VISION, "An Order fills a Basket."),
                Rendered.refs(ModelFields.UBIQUITOUS_LANGUAGE_TERM, Rendered.ref("TERM-1", "Order"))),
                List.of(), GLOSSARY);

        assertThat(spans(card, "Domain vision")).contains(ORDER_LINK, BASKET_GAP);
    }

    @Test
    void aBoundedContextDropsTheLanguageListWhenTheVisionNamesEveryTermAndTheContextMapWhenThereIsNone() {
        final ModelCard card = BoundedContextCardMapper.card(context(
                Rendered.text(ModelFields.DOMAIN_VISION, "An Order."),
                Rendered.refs(ModelFields.UBIQUITOUS_LANGUAGE_TERM, Rendered.ref("TERM-1", "Order"))),
                List.of(), GLOSSARY);

        assertThat(card.blocks()).extracting(Block::label).containsExactly("Domain vision");
    }

    // constraint

    @Test
    void aConstraintStatementIsNotMarkedUpAgainstTheGlossary() {
        final ModelCard card = ConstraintCardMapper.card(Rendered.resource("TCON-1",
                ArkreqVocabulary.TECHNICAL_CONSTRAINT_TYPE, Rendered.text(ModelFields.TITLE, "t"),
                Rendered.text(ModelFields.CONSTRAINT_STATEMENT, "Every Order stays.")));

        assertThat(spans(card, "Statement")).containsExactly(new Span.Plain("Every Order stays."));
    }

    @Test
    void aConstraintStatementIsStructuredByTheMarkdownSubset() {
        final ModelCard card = ConstraintCardMapper.card(Rendered.resource("TCON-1",
                ArkreqVocabulary.TECHNICAL_CONSTRAINT_TYPE, Rendered.text(ModelFields.TITLE, "t"),
                Rendered.text(ModelFields.CONSTRAINT_STATEMENT, "Intro.\n\n- one\n- two")));

        final List<ProsePart> parts = ((Block.Prose) block(card, "Statement")).parts();
        assertThat(parts).hasSize(2);
        assertThat(((ProsePart.Bullets) parts.get(1)).items()).extracting(RichText::text)
                .containsExactly("one", "two");
    }

    private static Block block(final ModelCard card, final String label) {
        return card.blocks().stream().filter(block -> block.label().equals(label)).findFirst().orElseThrow();
    }

    /** The spans of the first paragraph of the prose block {@code label}. */
    private static List<Span> spans(final ModelCard card, final String label) {
        final Block.Prose prose = (Block.Prose) block(card, label);
        return ((ProsePart.Paragraph) prose.parts().getFirst()).text().spans();
    }

    private static RenderedResource requirement(final RenderedField... fields) {
        return Rendered.withStatus("FR-1", FR, Rendered.REQ + "Proposed", withFirst(
                Rendered.text(ModelFields.TITLE, "t"), fields));
    }

    private static RenderedResource useCase(final RenderedField... fields) {
        return useCaseWithStep("A step.", fields);
    }

    private static RenderedResource useCaseWithStep(final String step, final RenderedField... fields) {
        final RenderedField[] base = {Rendered.text(ModelFields.TITLE, "t"),
            Rendered.refs(ModelFields.PRIMARY_ROLE, Rendered.ref("ROLE-1", "Reviewer")),
            Rendered.children(ModelFields.MAIN_STEP,
                    Rendered.child(1, Rendered.text(ModelFields.STEP_TEXT, step)))};
        return Rendered.resource("UC1", UC, concat(base, fields));
    }

    private static RenderedResource adr(final RenderedField... fields) {
        return Rendered.withStatus("ADR-1", ArkarchVocabulary.ADR_TYPE, ArkarchVocabulary.ACCEPTED,
                withFirst(Rendered.text(ModelFields.NAME, "n"), fields));
    }

    private static RenderedResource context(final RenderedField... fields) {
        return Rendered.resource("BC-1", ArkdddVocabulary.BOUNDED_CONTEXT_TYPE,
                withFirst(Rendered.text(ModelFields.NAME, "n"), fields));
    }

    private static RenderedField[] withFirst(final RenderedField first, final RenderedField... rest) {
        return concat(new RenderedField[] {first}, rest);
    }

    private static RenderedField[] concat(final RenderedField[] first, final RenderedField[] second) {
        final RenderedField[] all = java.util.Arrays.copyOf(first, first.length + second.length);
        System.arraycopy(second, 0, all, first.length, second.length);
        return all;
    }
}
