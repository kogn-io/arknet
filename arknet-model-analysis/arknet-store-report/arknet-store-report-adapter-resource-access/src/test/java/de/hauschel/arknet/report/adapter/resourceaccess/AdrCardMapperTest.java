// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package de.hauschel.arknet.report.adapter.resourceaccess;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import org.junit.jupiter.api.Test;

import de.hauschel.arknet.modelanalysis.ArkarchVocabulary;
import de.hauschel.arknet.report.domain.Badge;
import de.hauschel.arknet.report.domain.Block;
import de.hauschel.arknet.report.domain.BulletItem;
import de.hauschel.arknet.report.domain.Glossary;
import de.hauschel.arknet.report.domain.ModelCard;
import de.hauschel.arknet.report.domain.Ref;
import io.kogn.resourceengine.resource.rendering.application.port.in.RenderedField;
import io.kogn.resourceengine.resource.rendering.application.port.in.RenderedResource;

class AdrCardMapperTest {

    private static final String ADR = ArkarchVocabulary.ADR_TYPE;
    private static final String NAME = ModelFields.NAME;
    private static final String CONTEXT = ModelFields.ADR_CONTEXT;
    private static final String DECISION = ModelFields.ADR_DECISION;
    private static final String DATE = ModelFields.ADR_DECISION_DATE;
    private static final String PARKED_SUPERSEDES = "https://w3id.org/arknet/architecture#supersedes";
    private static final String CONSEQUENCE = ModelFields.ADR_CONSEQUENCE;
    private static final String STATEMENT = ModelFields.CONSEQUENCE_STATEMENT;
    private static final String CONSEQUENCE_TYPE = ModelFields.CONSEQUENCE_TYPE;
    private static final String OPTION = ModelFields.ADR_CONSIDERED_OPTION;
    private static final String RATIONALE = ModelFields.OPTION_RATIONALE;
    private static final String OUTCOME = ModelFields.OPTION_OUTCOME;

    @Test
    void showsTheStatusAsABadgeAndContextAndDecisionAsProse() {
        final ModelCard card = AdrCardMapper.card(adr("ADR-1"), Glossary.empty());

        assertThat(card.code()).isEqualTo("ADR-1");
        assertThat(card.title()).isEqualTo("Use RDF");
        assertThat(card.iri()).isEqualTo(Rendered.iri("ADR-1"));
        assertThat(card.badges()).containsExactly(new Badge(Badge.Kind.Known.STATUS, "Accepted"));
        assertThat(card.blocks()).extracting(Block::label).startsWith("Context", "Decision", "Consequences",
                "Considered options", "Decision date");
    }

    @Test
    void consequencesCarryTheirPositionAndTypeAndAnUntypedOneIsNeutral() {
        final Block.Bullets consequences = (Block.Bullets) AdrCardMapper.card(adr("ADR-1"), Glossary.empty())
                .blocks().get(2);

        assertThat(consequences.items()).extracting(BulletItem::position).containsExactly(1, 2);
        assertThat(consequences.items()).extracting(item -> item.badge().value())
                .containsExactly("Positive", "Neutral");
    }

    @Test
    void consideredOptionsCarryNameRationaleAndOutcome() {
        final Block.Bullets options = (Block.Bullets) AdrCardMapper.card(adr("ADR-1"), Glossary.empty())
                .blocks().get(3);

        assertThat(options.items()).extracting(BulletItem::caption).containsExactly("Opaque keys", "Natural keys",
                "Hashes");
        assertThat(options.items()).extracting(item -> item.badge().value())
                .containsExactly("Chosen", "Rejected", "Unclassified");
        assertThat(options.items().getFirst().text().text()).isEqualTo("No meaning.");
    }

    @Test
    void relationsListTheOtherDecisionsByRunningNumberAndSupersedesFromTheInverseField() {
        final RenderedResource adr = Rendered.resource("ADR-3", ADR, ARCH_PROPOSED, List.of(), List.of(
                        Rendered.refs(ModelFields.SUPERSEDED_BY, Rendered.ref("ADR-11", "c")),
                        Rendered.refs(PARKED_SUPERSEDES, Rendered.ref("ADR-7", "f"))),
                Rendered.text(NAME, "n"), Rendered.text(CONTEXT, "c"), Rendered.text(DECISION, "d"),
                Rendered.inverseRefs(ModelFields.SUPERSEDED_BY, Rendered.ref("ADR-10", "b"),
                        Rendered.ref("ADR-2", "a")),
                Rendered.refs(ModelFields.RELATED_TO, Rendered.ref("ADR-5", "e")));

        final List<Block> blocks = AdrCardMapper.card(adr, Glossary.empty()).blocks();

        assertThat(blocks).extracting(Block::label).containsExactly("Context", "Decision", "Supersedes",
                "Superseded by", "Related to");
        assertThat(((Block.Refs) blocks.get(2)).refs()).containsExactly(Ref.of("ADR-2", Rendered.iri("ADR-2")),
                Ref.of("ADR-10", Rendered.iri("ADR-10")));
        assertThat(((Block.Refs) blocks.get(3)).refs()).containsExactly(Ref.of("ADR-11", Rendered.iri("ADR-11")));
    }

    @Test
    void theEdgesToRequirementsAndContextsAreListed() {
        final RenderedResource adr = Rendered.withStatus("ADR-4", ADR, ArkarchVocabulary.PROPOSED,
                Rendered.text(NAME, "n"), Rendered.text(CONTEXT, "c"), Rendered.text(DECISION, "d"),
                Rendered.refs(ModelFields.ADDRESSES_REQUIREMENT, Rendered.ref("FR-1", "r")),
                Rendered.refs(ModelFields.AFFECTS_CONTEXT, Rendered.ref("BC-1", "b")));

        final List<Block> blocks = AdrCardMapper.card(adr, Glossary.empty()).blocks();

        assertThat(blocks).extracting(Block::label).containsExactly("Context", "Decision",
                "Addresses requirements", "Affects contexts");
    }

    @Test
    void theSectionOrdersTheCardsByRunningNumberAndNeverReportsSkippedRecords() {
        final var section = AdrCardMapper.section(List.of(adr("ADR-10"), adr("ADR-2")), Glossary.empty());

        assertThat(section.cards()).extracting(ModelCard::code).containsExactly("ADR-2", "ADR-10");
        assertThat(section.subtitle()).doesNotContain("skipped");
    }

    private static final String ARCH_PROPOSED = ArkarchVocabulary.PROPOSED;

    private static RenderedResource adr(final String handle) {
        final RenderedField consequences = Rendered.children(CONSEQUENCE,
                Rendered.child(1, Rendered.text(STATEMENT, "Linked."),
                        Rendered.individuals(CONSEQUENCE_TYPE, ArkarchVocabulary.POSITIVE)),
                Rendered.child(2, Rendered.text(STATEMENT, "Unsorted.")));
        final RenderedField options = Rendered.children(OPTION,
                Rendered.child(1, Rendered.text(NAME, "Opaque keys"), Rendered.text(RATIONALE, "No meaning."),
                        Rendered.individuals(OUTCOME, ArkarchVocabulary.CHOSEN)),
                Rendered.child(2, Rendered.text(NAME, "Natural keys"), Rendered.text(RATIONALE, "Names change."),
                        Rendered.individuals(OUTCOME, ArkarchVocabulary.OPTION_REJECTED)),
                Rendered.child(3, Rendered.text(NAME, "Hashes"), Rendered.text(RATIONALE, "Unreadable.")));
        return Rendered.withStatus(handle, ADR, ArkarchVocabulary.ACCEPTED, Rendered.text(NAME, "Use RDF"),
                Rendered.text(CONTEXT, "Needs identities."), Rendered.text(DECISION, "Use RDF."), consequences,
                options, Rendered.field(DATE, new io.kogn.resourceengine.resource.rendering.application.port.in.RenderedValue.Text(
                        "2026-01-02", java.util.Optional.empty(), java.util.Optional.of("xsd:date"), false)));
    }
}
