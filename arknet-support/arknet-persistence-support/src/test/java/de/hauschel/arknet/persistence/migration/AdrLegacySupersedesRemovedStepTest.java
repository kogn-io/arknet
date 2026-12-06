// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package de.hauschel.arknet.persistence.migration;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;

import org.junit.jupiter.api.Test;

import io.kogn.rdf.dataset.DatasetTx;
import io.kogn.rdf.terms.Graph;
import io.kogn.rdf.terms.IRI;
import io.kogn.rdf.terms.Literal;
import io.kogn.rdf.terms.RDF;
import io.kogn.rdf.terms.SimpleRdf;
import io.kogn.rdf.terms.Triple;
import io.kogn.rdf.terms.vocab.VocabDct;
import io.kogn.rdf.terms.vocab.VocabRdf;

import de.hauschel.arknet.persistence.SchemaMigrationStep;

/**
 * The step as a transformation on a content graph in the state v0.13.0 left: a legacy
 * {@code A arkarch:supersedes B} goes in every case; where B is a stored decision and
 * {@code B arkarch:supersededBy A} does not yet record the same succession, the step adds it first and
 * lists the addition in the report. The IRIs are spelled out here, as the step spells out what it
 * changes.
 */
class AdrLegacySupersedesRemovedStepTest {

    private static final String ARKARCH = "https://w3id.org/arknet/architecture#";
    private static final String DATA = "https://w3id.org/arknet/id/";

    private final RDF rdf = new SimpleRdf();
    private final List<String> notes = new ArrayList<>();
    private final Graph content = rdf.createGraph();

    private final IRI adrType = rdf.createIRI(ARKARCH + "ADR");
    private final IRI supersedes = rdf.createIRI(ARKARCH + "supersedes");
    private final IRI supersededBy = rdf.createIRI(ARKARCH + "supersededBy");

    @Test
    void theLegacyEdgeGoesWhereTheSupersededDecisionRecordsItsSuccessor() {
        // given - ADR-70 supersedes ADR-55 in both forms
        IRI adr55 = decision("ADR-55");
        IRI adr70 = decision("ADR-70");
        content.add(adr70, supersedes, adr55);
        content.add(adr55, supersededBy, adr70);

        // when
        apply();

        // then
        assertThat(has(adr70, supersedes, adr55)).isFalse();
        assertThat(has(adr55, supersededBy, adr70)).isTrue();
        assertThat(notes).containsExactly("removed 1 legacy supersedes edge(s)");
    }

    @Test
    void aLegacyEdgeWithoutItsCounterpartBecomesTheSuccessorEdgeOfTheSupersededDecision() {
        // given - ADR-55 supersedes ADR-51 and ADR-10 supersedes ADR-9, neither older one names a successor
        IRI adr51 = decision("ADR-51");
        IRI adr55 = decision("ADR-55");
        IRI adr9 = decision("ADR-9");
        IRI adr10 = decision("ADR-10");
        content.add(adr55, supersedes, adr51);
        content.add(adr10, supersedes, adr9);

        // when
        apply();

        // then
        assertThat(has(adr55, supersedes, adr51)).isFalse();
        assertThat(has(adr10, supersedes, adr9)).isFalse();
        assertThat(has(adr51, supersededBy, adr55)).isTrue();
        assertThat(has(adr9, supersededBy, adr10)).isTrue();
        assertThat(notes).containsExactly(
                "ADR-10 supersedes ADR-9: added ADR-9 superseded by ADR-10",
                "ADR-55 supersedes ADR-51: added ADR-51 superseded by ADR-55",
                "removed 2 legacy supersedes edge(s)");
    }

    @Test
    void aSupersededDecisionThatNamesAnotherSuccessorGetsTheEdgeAddedAndTheConflictNoted() {
        // given - ADR-10 supersedes ADR-9, but ADR-9 already names ADR-11 as its successor
        IRI adr9 = decision("ADR-9");
        IRI adr10 = decision("ADR-10");
        IRI adr11 = decision("ADR-11");
        content.add(adr10, supersedes, adr9);
        content.add(adr9, supersededBy, adr11);

        // when
        apply();

        // then
        assertThat(has(adr10, supersedes, adr9)).isFalse();
        assertThat(has(adr9, supersededBy, adr10)).isTrue();
        assertThat(has(adr9, supersededBy, adr11)).isTrue();
        assertThat(notes).containsExactly(
                "ADR-10 supersedes ADR-9: added ADR-9 superseded by ADR-10;"
                        + " ADR-9 already names ADR-11 as its successor",
                "removed 1 legacy supersedes edge(s)");
    }

    @Test
    void twoLegacyEdgesToOneDecisionGiveItTwoSuccessorsAndTheSecondNoteNamesTheFirst() {
        // given - ADR-10 and ADR-12 both supersede ADR-9, which names no successor
        IRI adr9 = decision("ADR-9");
        IRI adr10 = decision("ADR-10");
        IRI adr12 = decision("ADR-12");
        content.add(adr10, supersedes, adr9);
        content.add(adr12, supersedes, adr9);

        // when
        apply();

        // then
        assertThat(has(adr10, supersedes, adr9)).isFalse();
        assertThat(has(adr12, supersedes, adr9)).isFalse();
        assertThat(has(adr9, supersededBy, adr10)).isTrue();
        assertThat(has(adr9, supersededBy, adr12)).isTrue();
        assertThat(notes).containsExactly(
                "ADR-10 supersedes ADR-9: added ADR-9 superseded by ADR-10",
                "ADR-12 supersedes ADR-9: added ADR-9 superseded by ADR-12;"
                        + " ADR-9 already names ADR-10 as its successor",
                "removed 2 legacy supersedes edge(s)");
    }

    @Test
    void aLegacyEdgeToNoDecisionOfTheDatasetGoesAndIsListedWithItsTarget() {
        // given - the target carries no arkarch:ADR type, or is no IRI at all
        IRI adr3 = decision("ADR-3");
        IRI missing = rdf.createIRI(DATA + "missing");
        Literal code = rdf.createLiteral("ADR-1");
        content.add(adr3, supersedes, missing);
        content.add(adr3, supersedes, code);

        // when
        apply();

        // then
        assertThat(content.stream(null, supersedes, null).toList()).isEmpty();
        assertThat(content.stream(null, supersededBy, null).toList()).isEmpty();
        assertThat(notes).containsExactly(
                "ADR-3 supersedes " + code.ntriplesString() + ": removed, " + code.ntriplesString()
                        + " is no stored decision",
                "ADR-3 supersedes <" + DATA + "missing>: removed, <" + DATA + "missing> is no stored decision",
                "removed 2 legacy supersedes edge(s)");
    }

    @Test
    void dataWithoutTheLegacyEdgeIsLeftAloneAndReportsNothing() {
        // given
        IRI adr1 = decision("ADR-1");
        IRI adr2 = decision("ADR-2");
        content.add(adr1, supersededBy, adr2);
        List<Triple> before = content.stream().toList();

        // when
        apply();

        // then
        assertThat(content.stream().toList()).containsExactlyInAnyOrderElementsOf(before);
        assertThat(notes).isEmpty();
    }

    @Test
    void theStepCarriesTheIdItsIndexLineNames() {
        assertThat(new AdrLegacySupersedesRemovedStep().id()).isEqualTo("0910-adr-legacy-supersedes-removed");
    }

    private boolean has(final IRI subject, final IRI predicate, final IRI object) {
        return content.contains(rdf.createTriple(subject, predicate, object));
    }

    private IRI decision(final String code) {
        IRI iri = rdf.createIRI(DATA + code.toLowerCase(Locale.ROOT));
        content.add(iri, VocabRdf.TYPE, adrType);
        content.add(iri, VocabDct.IDENTIFIER, rdf.createLiteral(code));
        return iri;
    }

    private void apply() {
        new AdrLegacySupersedesRemovedStep().apply(new SchemaMigrationStep.Work() {
            @Override
            public Graph content() {
                return content;
            }

            @Override
            public DatasetTx tx() {
                throw new UnsupportedOperationException();
            }

            @Override
            public Optional<String> defaultLanguage() {
                return Optional.empty();
            }

            @Override
            public void note(final String line) {
                notes.add(line);
            }
        });
    }
}
