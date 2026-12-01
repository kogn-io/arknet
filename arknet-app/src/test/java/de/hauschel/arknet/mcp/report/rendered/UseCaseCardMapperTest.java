// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package de.hauschel.arknet.mcp.report.rendered;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import org.junit.jupiter.api.Test;

import de.hauschel.arknet.mcp.report.Block;
import de.hauschel.arknet.mcp.report.Glossary;
import de.hauschel.arknet.mcp.report.ModelCard;
import de.hauschel.arknet.mcp.report.Ref;
import de.hauschel.arknet.resource.application.port.in.RenderedField;
import de.hauschel.arknet.resource.application.port.in.RenderedResource;

class UseCaseCardMapperTest {

    private static final String UC = Rendered.REQ + "UseCase";
    private static final String TITLE = "http://purl.org/dc/terms/title";
    private static final String GOAL = Rendered.REQ + "goal";
    private static final String SCOPE = Rendered.REQ + "designScope";
    private static final String TRIGGER = Rendered.REQ + "trigger";
    private static final String PRECONDITION = Rendered.REQ + "precondition";
    private static final String POSTCONDITION = Rendered.REQ + "postcondition";
    private static final String PRIMARY = Rendered.REQ + "primaryRole";
    private static final String SUPPORTING = Rendered.REQ + "supportingRole";
    private static final String MAIN_STEP = Rendered.REQ + "mainStep";
    private static final String EXTENSION = Rendered.REQ + "extensionStep";
    private static final String STEP_TEXT = Rendered.REQ + "stepText";
    private static final String REALISES = Rendered.REQ + "realises";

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
    void aUseCaseWithOnlyAGoalAndARoleHasAnEmptyFlowAndNoOptionalBlocks() {
        final RenderedResource bare = Rendered.resource("UC2", UC, Rendered.text(TITLE, "Bare"),
                Rendered.text(GOAL, "Just a goal."), Rendered.refs(PRIMARY, Rendered.ref("ROLE-1", "Reviewer")));

        final ModelCard card = UseCaseCardMapper.card(bare, Glossary.empty());

        assertThat(card.blocks()).extracting(Block::label).containsExactly("Goal", "Primary role", "Main flow");
    }

    @Test
    void theSectionOrdersTheCardsByRunningNumber() {
        final RenderedResource ten = Rendered.resource("UC10", UC, Rendered.text(TITLE, "x"),
                Rendered.text(GOAL, "g"), Rendered.refs(PRIMARY, Rendered.ref("ROLE-1", "R")));
        final RenderedResource two = Rendered.resource("UC2", UC, Rendered.text(TITLE, "y"),
                Rendered.text(GOAL, "g"), Rendered.refs(PRIMARY, Rendered.ref("ROLE-1", "R")));

        assertThat(UseCaseCardMapper.section(List.of(ten, two), Glossary.empty()).cards())
                .extracting(ModelCard::code).containsExactly("UC2", "UC10");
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
