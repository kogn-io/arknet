// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package de.hauschel.arknet.report.adapter.resourceaccess;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import org.junit.jupiter.api.Test;

import de.hauschel.arknet.modelanalysis.ArkreqVocabulary;
import de.hauschel.arknet.report.domain.Block;
import de.hauschel.arknet.report.domain.Glossary;
import de.hauschel.arknet.report.domain.ModelCard;
import de.hauschel.arknet.report.domain.Ref;
import io.kogn.resourceengine.resource.rendering.application.port.in.RenderedField;
import io.kogn.resourceengine.resource.rendering.application.port.in.RenderedResource;

class UseCaseCardMapperTest {

    private static final String UC = ArkreqVocabulary.USE_CASE_TYPE;
    private static final String TITLE = ModelFields.TITLE;
    private static final String GOAL = ModelFields.GOAL;
    private static final String SCOPE = ModelFields.DESIGN_SCOPE;
    private static final String TRIGGER = ModelFields.TRIGGER;
    private static final String PRECONDITION = ModelFields.PRECONDITION;
    private static final String POSTCONDITION = ModelFields.POSTCONDITION;
    private static final String PRIMARY = ModelFields.PRIMARY_ROLE;
    private static final String SUPPORTING = ModelFields.SUPPORTING_ROLE;
    private static final String MAIN_STEP = ModelFields.MAIN_STEP;
    private static final String EXTENSION = ModelFields.EXTENSION_STEP;
    private static final String STEP_TEXT = ModelFields.STEP_TEXT;
    private static final String REALISES = ModelFields.STEP_REALISES;

    @Test
    void showsGoalScopeTriggerRolesAndConditionsInReadingOrder() {
        final ModelCard card = UseCaseCardMapper.card(useCase(), Glossary.empty());

        assertThat(card.code()).isEqualTo("UC1");
        assertThat(card.title()).isEqualTo("Place order");
        assertThat(card.iri()).isEqualTo(Rendered.iri("UC1"));
        assertThat(card.badges()).isEmpty();
        assertThat(card.blocks()).extracting(Block::label).containsExactly("Goal", "Scope", "Trigger",
                "Primary role", "Supporting roles", "Precondition", "Postcondition", "Main flow", "Extensions");
    }

    @Test
    void namesTheRolesByNameAndCodeAndTheSupportingOnesByIdentity() {
        final ModelCard card = UseCaseCardMapper.card(useCase(), Glossary.empty());

        assertThat(((Block.Refs) card.blocks().get(3)).refs())
                .containsExactly(new Ref("Reviewer", "ROLE-1", Rendered.iri("ROLE-1")));
        assertThat(((Block.Refs) card.blocks().get(4)).refs())
                .containsExactly(new Ref("Boss", "ROLE-2", Rendered.iri("ROLE-2")));
    }

    @Test
    void theMainFlowKeepsThePositionsOfItsStepsAndTheRequirementsTheyRealise() {
        final ModelCard card = UseCaseCardMapper.card(useCase(), Glossary.empty());

        final Block.Flow flow = (Block.Flow) card.blocks().get(7);
        assertThat(flow.steps()).hasSize(2);
        assertThat(flow.steps().get(0).position()).isEqualTo(1);
        assertThat(flow.steps().get(0).text().text()).isEqualTo("Open the form.");
        assertThat(flow.steps().get(0).realises()).containsExactly(Ref.of("FR-1", Rendered.iri("FR-1")));
        assertThat(flow.steps().get(1).realises()).isEmpty();
    }

    @Test
    void theExtensionsAreNumberedInTheOrderOfTheirPosition() {
        final ModelCard card = UseCaseCardMapper.card(useCase(), Glossary.empty());

        final Block.Bullets extensions = (Block.Bullets) card.blocks().get(8);
        assertThat(extensions.items()).extracting(item -> item.position()).containsExactly(1, 2);
        assertThat(extensions.items()).extracting(item -> item.text().text())
                .containsExactly("The form is invalid.", "The shop is closed.");
    }

    @Test
    void aUseCaseWithOnlyAGoalARoleAndOneStepHasNoOptionalBlocks() {
        final RenderedResource bare = Rendered.resource("UC2", UC, Rendered.text(TITLE, "Bare"),
                Rendered.text(GOAL, "Just a goal."), Rendered.refs(PRIMARY, Rendered.ref("ROLE-1", "Reviewer")),
                oneStep());

        final ModelCard card = UseCaseCardMapper.card(bare, Glossary.empty());

        assertThat(card.blocks()).extracting(Block::label).containsExactly("Goal", "Primary role", "Main flow");
    }

    @Test
    void theSectionOrdersTheCardsByRunningNumber() {
        final RenderedResource ten = Rendered.resource("UC10", UC, Rendered.text(TITLE, "x"),
                Rendered.text(GOAL, "g"), Rendered.refs(PRIMARY, Rendered.ref("ROLE-1", "R")), oneStep());
        final RenderedResource two = Rendered.resource("UC2", UC, Rendered.text(TITLE, "y"),
                Rendered.text(GOAL, "g"), Rendered.refs(PRIMARY, Rendered.ref("ROLE-1", "R")), oneStep());

        assertThat(UseCaseCardMapper.section(List.of(ten, two), Glossary.empty()).cards())
                .extracting(ModelCard::code).containsExactly("UC2", "UC10");
    }

    private static RenderedField oneStep() {
        return Rendered.children(MAIN_STEP, Rendered.child(1, Rendered.text(STEP_TEXT, "Do it.")));
    }

    private static RenderedResource useCase() {
        final RenderedField steps = Rendered.children(MAIN_STEP,
                Rendered.child(2, Rendered.text(STEP_TEXT, "Send the form.")),
                Rendered.child(1, Rendered.text(STEP_TEXT, "Open the form."),
                        Rendered.refs(REALISES, Rendered.ref("FR-1", "Customer can order"))));
        final RenderedField extensions = Rendered.children(EXTENSION,
                Rendered.child(1, Rendered.text(STEP_TEXT, "The form is invalid.")),
                Rendered.child(2, Rendered.text(STEP_TEXT, "The shop is closed.")));
        return Rendered.resource("UC1", UC, Rendered.text(TITLE, "Place order"), Rendered.text(GOAL, "Buy."),
                Rendered.text(SCOPE, "Shop"), Rendered.text(TRIGGER, "A customer arrives."),
                Rendered.refs(PRIMARY, Rendered.ref("ROLE-1", "Reviewer")),
                Rendered.refs(SUPPORTING, Rendered.ref("ROLE-2", "Boss")),
                Rendered.text(PRECONDITION, "Open."), Rendered.text(POSTCONDITION, "Ordered."), steps, extensions);
    }
}
