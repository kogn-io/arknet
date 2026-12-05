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
import io.kogn.rdf.terms.RDF;
import io.kogn.rdf.terms.SimpleRdf;
import io.kogn.rdf.terms.Triple;
import io.kogn.rdf.terms.vocab.VocabDct;

import de.hauschel.arknet.persistence.SchemaMigrationStep;

/**
 * The step as a transformation on a content graph in the state v0.13.0 left: a legacy
 * {@code A arkarch:supersedes B} goes where {@code B arkarch:supersededBy A} records the same
 * succession, and stays, listed in the report, where nothing else records it. The IRIs are spelled
 * out here, as the step spells out what it removes.
 */
class AdrLegacySupersedesRemovedStepTest {

    private static final String ARKARCH = "https://w3id.org/arknet/architecture#";
    private static final String DATA = "https://w3id.org/arknet/id/";

    private final RDF rdf = new SimpleRdf();
    private final List<String> notes = new ArrayList<>();
    private final Graph content = rdf.createGraph();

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
        assertThat(notes).containsExactly("removed 1 legacy supersedes edge(s) whose successor edge exists");
    }

    @Test
    void aLegacyEdgeWithoutItsCounterpartStaysAndIsListed() {
        // given - ADR-55 supersedes ADR-51, but ADR-51 names no successor; ADR-9 names another one
        IRI adr51 = decision("ADR-51");
        IRI adr55 = decision("ADR-55");
        IRI adr9 = decision("ADR-9");
        IRI adr10 = decision("ADR-10");
        IRI adr11 = decision("ADR-11");
        content.add(adr55, supersedes, adr51);
        content.add(adr10, supersedes, adr9);
        content.add(adr9, supersededBy, adr11);

        // when
        apply();

        // then
        assertThat(has(adr55, supersedes, adr51)).isTrue();
        assertThat(has(adr10, supersedes, adr9)).isTrue();
        assertThat(notes).containsExactly(
                "ADR-10 supersedes ADR-9: kept, ADR-9 does not record ADR-10 as its successor",
                "ADR-55 supersedes ADR-51: kept, ADR-51 does not record ADR-55 as its successor");
    }

    @Test
    void aLegacyEdgeToNoDecisionOfTheDatasetIsListedByItsIri() {
        // given
        IRI adr3 = decision("ADR-3");
        IRI missing = rdf.createIRI(DATA + "missing");
        content.add(adr3, supersedes, missing);

        // when
        apply();

        // then
        assertThat(has(adr3, supersedes, missing)).isTrue();
        assertThat(notes).containsExactly("ADR-3 supersedes <" + DATA + "missing>: kept, <" + DATA
                + "missing> does not record ADR-3 as its successor");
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
