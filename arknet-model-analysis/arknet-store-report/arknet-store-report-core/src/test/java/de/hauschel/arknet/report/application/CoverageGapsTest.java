// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package de.hauschel.arknet.report.application;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;

import de.hauschel.arknet.modelanalysis.ArkarchVocabulary;
import de.hauschel.arknet.modelanalysis.ArkreqVocabulary;
import io.kogn.resourceengine.kernel.DisplayLocale;
import io.kogn.resourceengine.persistence.RdfNode;
import io.kogn.resourceengine.persistence.StoreSnapshot;
import io.kogn.resourceengine.persistence.Triple;

class CoverageGapsTest {

    private static final String ID = "https://w3id.org/arknet/id/";
    private static final String RDF_TYPE = "http://www.w3.org/1999/02/22-rdf-syntax-ns#type";
    private static final String IDENTIFIER = "http://purl.org/dc/terms/identifier";
    private static final String STRING = "http://www.w3.org/2001/XMLSchema#string";
    private static final String FR = ArkreqVocabulary.FUNCTIONAL_REQUIREMENT_TYPE;
    private static final String NFR = ArkreqVocabulary.NON_FUNCTIONAL_REQUIREMENT_TYPE;
    private static final String UC = ArkreqVocabulary.USE_CASE_TYPE;

    @Test
    void listsWhatNoEdgeConnectsWithKindAndPriority() {
        final CoverageGaps gaps = gaps(resource("NFR-1", NFR), edge("NFR-1", ArkreqVocabulary.PRIORITY,
                ArkreqVocabulary.NAMESPACE + "WontHave"), resource("FR-10", FR), resource("FR-2", FR),
                resource("UC-1", UC));

        assertThat(gaps.requirements()).extracting(CoverageGaps.Requirement::code)
                .containsExactly("FR-2", "FR-10", "NFR-1");
        assertThat(gaps.requirements()).extracting(CoverageGaps.Requirement::quality)
                .containsExactly(false, false, true);
        assertThat(gaps.requirements().getFirst().priority()).isEmpty();
        assertThat(gaps.requirements().getLast().priority()).contains("WontHave");
        assertThat(gaps.requirements().getFirst().title()).isEqualTo("Title of FR-2");
        assertThat(gaps.useCases()).extracting(CoverageGaps.UseCase::code).containsExactly("UC-1");
        assertThat(gaps.isEmpty()).isFalse();
    }

    @Test
    void theSatisfiesEdgeAloneCovers() {
        final CoverageGaps gaps = gaps(resource("FR-1", FR), resource("UC-1", UC),
                edge("UC-1", ArkreqVocabulary.SATISFIES, ID + "FR-1"));

        assertThat(gaps.isEmpty()).isTrue();
    }

    @Test
    void aStepOfTheMainFlowOrOfAnExtensionCovers() {
        final CoverageGaps gaps = gaps(resource("FR-1", FR), resource("FR-2", FR), resource("UC-1", UC),
                resource("UC-2", UC), edge("UC-1", ArkreqVocabulary.MAIN_STEP, ID + "step-1"),
                edge("step-1", ArkreqVocabulary.STEP_REALISES, ID + "FR-1"),
                edge("UC-2", ArkreqVocabulary.EXTENSION_STEP, ID + "step-2"),
                edge("step-2", ArkreqVocabulary.STEP_REALISES, ID + "FR-2"));

        assertThat(gaps.isEmpty()).isTrue();
    }

    /** Neither a decision, nor another requirement, nor a step no use case owns brings a requirement into a flow. */
    @Test
    void otherEdgesDoNotCover() {
        final CoverageGaps gaps = gaps(resource("FR-1", FR), resource("FR-2", FR), resource("FR-3", FR),
                resource("ADR-1", ArkarchVocabulary.NAMESPACE + "ADR"),
                edge("ADR-1", ArkarchVocabulary.ADDRESSES_REQUIREMENT, ID + "FR-1"),
                edge("FR-1", ArkreqVocabulary.DEPENDS_ON, ID + "FR-2"),
                edge("step-1", ArkreqVocabulary.STEP_REALISES, ID + "FR-3"));

        assertThat(gaps.requirements()).extracting(CoverageGaps.Requirement::code)
                .containsExactly("FR-1", "FR-2", "FR-3");
    }

    @SafeVarargs
    private static CoverageGaps gaps(final List<Triple>... statements) {
        return CoverageGaps.of(StoreSnapshot.of(ID, Stream.of(statements).flatMap(List::stream).toList()),
                DisplayLocale.DEFAULT);
    }

    private static List<Triple> resource(final String code, final String type) {
        return List.of(new Triple(ID + code, RDF_TYPE, new RdfNode.Resource(type)),
                new Triple(ID + code, IDENTIFIER, new RdfNode.Literal(code, STRING, null)),
                new Triple(ID + code, ArkreqVocabulary.TITLE, new RdfNode.Literal("Title of " + code, STRING, null)));
    }

    private static List<Triple> edge(final String subject, final String predicate, final String object) {
        return List.of(new Triple(ID + subject, predicate, new RdfNode.Resource(object)));
    }
}
