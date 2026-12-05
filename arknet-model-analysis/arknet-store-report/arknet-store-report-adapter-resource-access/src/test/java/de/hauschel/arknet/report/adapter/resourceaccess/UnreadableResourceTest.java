// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package de.hauschel.arknet.report.adapter.resourceaccess;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;

import de.hauschel.arknet.report.domain.Glossary;
import de.hauschel.arknet.persistence.ArkarchVocabulary;
import de.hauschel.arknet.persistence.ArkdddVocabulary;
import de.hauschel.arknet.persistence.ArkactVocabulary;
import de.hauschel.arknet.persistence.ArkreqVocabulary;
import de.hauschel.arknet.report.domain.Block;
import de.hauschel.arknet.report.domain.CardLabels;
import de.hauschel.arknet.report.domain.FlowStep;
import de.hauschel.arknet.report.domain.ModelCard;
import de.hauschel.arknet.report.domain.ModelSection;
import de.hauschel.arknet.report.domain.Ref;
import de.hauschel.arknet.resource.application.port.in.RenderedField;
import de.hauschel.arknet.resource.application.port.in.RenderedResource;
import de.hauschel.arknet.resource.application.port.in.RenderedValue;

/**
 * A resource the store holds but the component cores cannot read costs its own card, never the
 * section: the cores skip it or read it with a placeholder, and so does the mapper.
 */
class UnreadableResourceTest {

    @Test
    void aRequirementWithoutDescriptionIsLeftOutAndTheOthersStay() {
        final ModelSection section = RequirementCardMapper.section(List.of(
                requirement("FR-1", Rendered.text(ModelFields.DESCRIPTION, "Does it."),
                        criterion(1, "Done.")),
                requirement("FR-2", criterion(1, "Done."))), Glossary.empty());

        assertThat(section.cards()).extracting(ModelCard::code).containsExactly("FR-1");
    }

    @Test
    void aRequirementWithoutCriteriaShowsThePlaceholderTheCoreReadsItWith() {
        final ModelCard card = RequirementCardMapper.card(
                requirement("FR-1", Rendered.text(ModelFields.DESCRIPTION, "Does it.")), Glossary.empty());

        assertThat(criteria(card)).containsExactly("1:" + RequirementCardMapper.LEGACY_CRITERION_PLACEHOLDER);
    }

    @Test
    void criteriaWithAGapOrWithoutTextShowThePlaceholder() {
        final ModelCard gap = RequirementCardMapper.card(requirement("FR-1",
                Rendered.text(ModelFields.DESCRIPTION, "Does it."), criterion(1, "One."), criterion(3, "Three.")),
                Glossary.empty());
        final ModelCard blank = RequirementCardMapper.card(requirement("FR-2",
                Rendered.text(ModelFields.DESCRIPTION, "Does it."), criterion(1, "One."), criterion(2, " ")),
                Glossary.empty());
        final ModelCard trailingBlank = RequirementCardMapper.card(requirement("FR-3",
                Rendered.text(ModelFields.DESCRIPTION, "Does it."), criterion(1, " "), criterion(2, "Two.")),
                Glossary.empty());

        assertThat(criteria(gap)).containsExactly("1:" + RequirementCardMapper.LEGACY_CRITERION_PLACEHOLDER);
        assertThat(criteria(blank)).containsExactly("1:One.");
        assertThat(criteria(trailingBlank))
                .containsExactly("1:" + RequirementCardMapper.LEGACY_CRITERION_PLACEHOLDER);
    }

    @Test
    void aUseCaseWithoutGoalOrWithoutAMainFlowOfConsecutiveStepsIsLeftOut() {
        final ModelSection section = UseCaseCardMapper.section(List.of(
                useCase("UC1", step(1, "Open."), step(2, "Send.")),
                Rendered.resource("UC2", ArkreqVocabulary.USE_CASE_TYPE, Rendered.text(ModelFields.TITLE, "t"),
                        Rendered.refs(ModelFields.PRIMARY_ROLE, Rendered.ref("ROLE-1", "Clerk")),
                        Rendered.children(ModelFields.MAIN_STEP, step(1, "Open."))),
                useCase("UC3"),
                useCase("UC4", step(1, "Open."), step(3, "Send.")),
                useCase("UC5", step(1, "Open."), Rendered.child(2), step(3, "Send.")),
                useCase("UC6", step(1, "Open."), Rendered.child(2))), Glossary.empty());

        // UC6: a step without text drops out of the flow, as the core's required join drops it
        assertThat(section.cards()).extracting(ModelCard::code).containsExactly("UC1", "UC6");
    }

    @Test
    void aUseCaseWithoutPrimaryRoleShowsTheIdentityTheCoreReadsItWith() {
        final RenderedResource useCase = Rendered.resource("UC1", ArkreqVocabulary.USE_CASE_TYPE,
                Rendered.text(ModelFields.TITLE, "t"), Rendered.text(ModelFields.GOAL, "g"),
                Rendered.children(ModelFields.MAIN_STEP, step(1, "Open.")),
                Rendered.children(ModelFields.EXTENSION_STEP, Rendered.child(1), step(2, "Closed.")));

        final ModelCard card = UseCaseCardMapper.card(useCase, Glossary.empty());

        final String placeholder = UseCaseCardMapper.LEGACY_PRIMARY_ROLE;
        assertThat(card.blocks()).filteredOn(Block.Refs.class::isInstance).first()
                .isEqualTo(new Block.Refs(CardLabels.PRIMARY_ROLE, List.of(Ref.of(placeholder, placeholder))));
        assertThat(card.blocks()).filteredOn(Block.Flow.class::isInstance).singleElement()
                .satisfies(flow -> assertThat(((Block.Flow) flow).steps()).extracting(FlowStep::position)
                        .containsExactly(1));
        assertThat(card.blocks()).filteredOn(Block.Bullets.class::isInstance).singleElement()
                .satisfies(bullets -> assertThat(((Block.Bullets) bullets).items())
                        .extracting(item -> item.text().text()).containsExactly("Closed."));
    }

    @Test
    void aTermWithoutDefinitionIsNotInTheGlossary() {
        final List<Glossary.Entry> entries = GlossaryMapper.entries(List.of(
                term("TERM-1", Rendered.text(ModelFields.PREF_LABEL, "Order"),
                        Rendered.text(ModelFields.DEFINITION, "A request.")),
                term("TERM-2", Rendered.text(ModelFields.PREF_LABEL, "Basket")),
                term("TERM-3", Rendered.text(ModelFields.DEFINITION, "Nameless."))));

        assertThat(entries).extracting(Glossary.Entry::code).containsExactly("TERM-1");
    }

    @Test
    void anUnreadableDecisionIsLeftOutAndNamedWithItsReasonInTheSubtitle() {
        final ModelSection section = AdrCardMapper.section(List.of(
                adr("ADR-1", ArkarchVocabulary.ACCEPTED),
                adr("ADR-2", null),
                adr("ADR-3", ArkarchVocabulary.SUPERSEDED),
                adr("ADR-4", ArkarchVocabulary.ACCEPTED,
                        Rendered.refs(ModelFields.SUPERSEDED_BY, Rendered.ref("ADR-1", "a"))),
                adr("ADR-5", ArkarchVocabulary.PROPOSED, Rendered.children(ModelFields.ADR_CONSIDERED_OPTION,
                        option(1, ArkarchVocabulary.CHOSEN), option(2, ArkarchVocabulary.CHOSEN))),
                adr("ADR-6", ArkarchVocabulary.PROPOSED, Rendered.children(ModelFields.ADR_CONSEQUENCE,
                        consequence(1), consequence(3))),
                adr("ADR-7", ArkarchVocabulary.PROPOSED,
                        Rendered.refs(ModelFields.RELATED_TO, Rendered.ref("ADR-7", "self"))),
                Rendered.withStatus("ADR-8", ArkarchVocabulary.ADR_TYPE, ArkarchVocabulary.ACCEPTED,
                        Rendered.text(ModelFields.NAME, "n"), Rendered.text(ModelFields.ADR_CONTEXT, "c")),
                adr("ADR-9", ArkarchVocabulary.PROPOSED, Rendered.children(ModelFields.ADR_CONSIDERED_OPTION,
                        option(1, ArkarchVocabulary.CHOSEN), option(3, ArkarchVocabulary.OPTION_REJECTED))),
                Rendered.withStatus("ADR-10", ArkarchVocabulary.ADR_TYPE, null,
                        Rendered.text(ModelFields.NAME, "n"))),
                Glossary.empty());

        assertThat(section.cards()).extracting(ModelCard::code).containsExactly("ADR-1");
        assertThat(section.subtitle()).isEqualTo("decisions made, their status, what they replace and what they"
                + " relate to. (9 decisions skipped - ADR-2: unrecognised or missing arkarch:status;"
                + " ADR-3: status arkarch:Superseded without a supersededBy edge;"
                + " ADR-4: supersededBy set on status arkarch:Accepted - only arkarch:Superseded carries it;"
                + " ADR-5: more than one considered option is chosen;"
                + " ADR-6: consequence positions do not run 1..2;"
                + " ADR-7: relatedTo names the record itself;"
                + " ADR-8: no non-blank name, context and decision in the language variant read;"
                + " ADR-9: considered option positions do not run 1..2;"
                + " ADR-10: unrecognised or missing arkarch:status)");
    }

    @Test
    void aSingleUnreadableDecisionIsNamedInTheSingular() {
        final ModelSection section = AdrCardMapper.section(List.of(adr("ADR-1", ArkarchVocabulary.PROPOSED,
                Rendered.refs(ModelFields.SUPERSEDED_BY, Rendered.ref("ADR-1", "self")))), Glossary.empty());

        assertThat(section.subtitle()).endsWith(". (1 decision skipped - ADR-1: supersededBy names the record itself)");
    }

    @Test
    void aSectionLosesOnlyTheResourcesWithoutTheirMandatoryText() {
        assertThat(ConstraintCardMapper.section(List.of(
                Rendered.resource("TCON-1", ArkreqVocabulary.TECHNICAL_CONSTRAINT_TYPE,
                        Rendered.text(ModelFields.TITLE, "t"), Rendered.text(ModelFields.CONSTRAINT_STATEMENT, "s")),
                Rendered.resource("TCON-2", ArkreqVocabulary.TECHNICAL_CONSTRAINT_TYPE,
                        Rendered.text(ModelFields.TITLE, "t")))).cards())
                .extracting(ModelCard::code).containsExactly("TCON-1");
        assertThat(BoundedContextCardMapper.section(List.of(
                Rendered.resource("BC-1", ArkdddVocabulary.BOUNDED_CONTEXT_TYPE, Rendered.text(ModelFields.NAME, "n"),
                        Rendered.text(ModelFields.DOMAIN_VISION, "v")),
                Rendered.resource("BC-2", ArkdddVocabulary.BOUNDED_CONTEXT_TYPE,
                        Rendered.text(ModelFields.NAME, "n"))), List.of(), Glossary.empty()).cards())
                .extracting(ModelCard::code).containsExactly("BC-1");
        assertThat(ActorCardMapper.section(List.of(
                Rendered.resource("ACTOR-1", ArkactVocabulary.HUMAN_ACTOR_TYPE, Rendered.text(ModelFields.NAME, "n")),
                Rendered.resource("ACTOR-2", ArkactVocabulary.HUMAN_ACTOR_TYPE,
                        Rendered.text(ModelFields.NAME, " ")))).cards())
                .extracting(ModelCard::code).containsExactly("ACTOR-1");
        assertThat(RoleCardMapper.section(List.of(
                Rendered.resource("ROLE-1", ArkactVocabulary.ROLE_TYPE, Rendered.text(ModelFields.NAME, "n")),
                Rendered.resource("ROLE-2", ArkactVocabulary.ROLE_TYPE))).cards())
                .extracting(ModelCard::code).containsExactly("ROLE-1");
    }

    private static List<String> criteria(final ModelCard card) {
        return card.blocks().stream()
                .filter(Block.Bullets.class::isInstance)
                .map(Block.Bullets.class::cast)
                .filter(bullets -> bullets.label().equals(RequirementCardMapper.ACCEPTANCE_CRITERIA_LABEL))
                .flatMap(bullets -> bullets.items().stream())
                .map(item -> item.position() + ":" + item.text().text())
                .toList();
    }

    private static RenderedResource requirement(final String handle, final RenderedField description,
            final RenderedValue.Child... criteria) {
        return requirement(handle, List.of(description), criteria);
    }

    private static RenderedResource requirement(final String handle, final RenderedValue.Child... criteria) {
        return requirement(handle, List.of(), criteria);
    }

    private static RenderedResource requirement(final String handle, final List<RenderedField> fields,
            final RenderedValue.Child... criteria) {
        final List<RenderedField> all = new ArrayList<>();
        all.add(Rendered.text(ModelFields.TITLE, "t"));
        all.addAll(fields);
        if (criteria.length > 0) {
            all.add(Rendered.children(ModelFields.ACCEPTANCE_CRITERION, criteria));
        }
        return Rendered.resource(handle, ArkreqVocabulary.FUNCTIONAL_REQUIREMENT_TYPE,
                all.toArray(RenderedField[]::new));
    }

    private static RenderedValue.Child criterion(final int position, final String text) {
        return Rendered.child(position, Rendered.text(ModelFields.CRITERION_TEXT, text));
    }

    private static RenderedResource useCase(final String handle,
            final RenderedValue.Child... steps) {
        return Rendered.resource(handle, ArkreqVocabulary.USE_CASE_TYPE, Rendered.text(ModelFields.TITLE, "t"),
                Rendered.text(ModelFields.GOAL, "g"),
                Rendered.refs(ModelFields.PRIMARY_ROLE, Rendered.ref("ROLE-1", "Clerk")),
                Rendered.children(ModelFields.MAIN_STEP, steps));
    }

    private static RenderedValue.Child step(final int position,
            final String text) {
        return Rendered.child(position, Rendered.text(ModelFields.STEP_TEXT, text));
    }

    private static RenderedResource term(final String handle, final RenderedField... fields) {
        return Rendered.resource(handle, ArkreqVocabulary.CONCEPT_TYPE, fields);
    }

    private static RenderedResource adr(final String handle, final String status, final RenderedField... more) {
        final List<RenderedField> fields = new ArrayList<>(List.of(Rendered.text(ModelFields.NAME, "n"),
                Rendered.text(ModelFields.ADR_CONTEXT, "c"), Rendered.text(ModelFields.ADR_DECISION, "d")));
        fields.addAll(List.of(more));
        return Rendered.withStatus(handle, ArkarchVocabulary.ADR_TYPE, status, fields.toArray(RenderedField[]::new));
    }

    private static RenderedValue.Child option(final int position,
            final String outcome) {
        return Rendered.child(position, Rendered.text(ModelFields.NAME, "o"),
                Rendered.individuals(ModelFields.OPTION_OUTCOME, outcome));
    }

    private static RenderedValue.Child consequence(
            final int position) {
        return Rendered.child(position, Rendered.text(ModelFields.CONSEQUENCE_STATEMENT, "s"),
                Rendered.individuals(ModelFields.CONSEQUENCE_TYPE, ArkarchVocabulary.POSITIVE));
    }
}
