// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package de.hauschel.arknet.persistence;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Optional;
import java.util.Set;

import org.junit.jupiter.api.Test;

import io.kogn.rdf.terms.Graph;
import io.kogn.rdf.terms.IRI;
import io.kogn.rdf.terms.Literal;
import io.kogn.rdf.terms.RDF;
import io.kogn.rdf.terms.SimpleRdf;
import io.kogn.rdf.terms.Triple;
import io.kogn.rdf.terms.vocab.VocabRdf;
import io.kogn.rdf.terms.vocab.VocabXsd;

class LanguageTaggingTest {

    private static final String NS = "https://example.org/fixture#";
    private static final String THING = NS + "Thing";
    private static final String OTHER = NS + "Other";
    private static final String NAME = NS + "name";
    private static final String NOTE = NS + "note";
    private static final Optional<String> ENGLISH = Optional.of("en");

    private final RDF rdf = new SimpleRdf();
    private final LanguageTagging tagging = new LanguageTagging(Set.of(THING), List.of(NAME, NOTE));
    private final Graph content = rdf.createGraph();
    private final IRI thing = rdf.createIRI("https://example.org/id/thing");

    @Test
    void anUntaggedLiteralGetsTheDefaultLanguage() {
        // given
        typed(thing, THING);
        content.add(thing, rdf.createIRI(NAME), rdf.createLiteral("Parcel"));
        content.add(thing, rdf.createIRI(NOTE), rdf.createLiteral("A note"));

        // when
        List<String> lines = tagging.apply(content, ENGLISH);

        // then
        assertThat(values(thing, NAME)).containsExactly(rdf.createLiteral("Parcel", "en"));
        assertThat(values(thing, NOTE)).containsExactly(rdf.createLiteral("A note", "en"));
        assertThat(lines).containsExactly("tagged 2 literal(s) with @en");
    }

    @Test
    void withoutADefaultLanguageTheLiteralStaysAndIsReported() {
        // given
        typed(thing, THING);
        content.add(thing, rdf.createIRI(NAME), rdf.createLiteral("Parcel"));

        // when
        List<String> lines = tagging.apply(content, Optional.empty());

        // then
        assertThat(values(thing, NAME)).containsExactly(rdf.createLiteral("Parcel"));
        assertThat(lines).singleElement().asString()
                .startsWith("left untagged, the project has no default language: ")
                .contains("<https://example.org/id/thing>", "<" + NAME + ">", "\"Parcel\"");
    }

    @Test
    void anAlreadyTaggedLiteralIsLeftAlone() {
        // given
        typed(thing, THING);
        content.add(thing, rdf.createIRI(NAME), rdf.createLiteral("Paket", "de"));

        // when
        List<String> lines = tagging.apply(content, ENGLISH);

        // then
        assertThat(values(thing, NAME)).containsExactly(rdf.createLiteral("Paket", "de"));
        assertThat(lines).isEmpty();
    }

    @Test
    void anUntaggedLiteralBesideAValueUnderTheDefaultLanguageIsDroppedAndReported() {
        // given
        typed(thing, THING);
        content.add(thing, rdf.createIRI(NAME), rdf.createLiteral("Parcel", "EN"));
        content.add(thing, rdf.createIRI(NAME), rdf.createLiteral("Old parcel"));

        // when
        List<String> lines = tagging.apply(content, ENGLISH);

        // then
        assertThat(values(thing, NAME)).containsExactly(rdf.createLiteral("Parcel", "EN"));
        assertThat(lines).singleElement().asString()
                .startsWith("dropped, a value under @en already exists: ")
                .contains("\"Old parcel\"");
    }

    @Test
    void ofTwoUntaggedLiteralsOnlyOneIsTaggedAndTheOtherDropped() {
        // given
        typed(thing, THING);
        content.add(thing, rdf.createIRI(NAME), rdf.createLiteral("B name"));
        content.add(thing, rdf.createIRI(NAME), rdf.createLiteral("A name"));

        // when
        List<String> lines = tagging.apply(content, ENGLISH);

        // then
        assertThat(values(thing, NAME)).containsExactly(rdf.createLiteral("A name", "en"));
        assertThat(lines).hasSize(2).first().isEqualTo("tagged 1 literal(s) with @en");
    }

    @Test
    void aResourceOfAnotherTypeAndAPropertyNotGivenAreLeftAlone() {
        // given
        IRI other = rdf.createIRI("https://example.org/id/other");
        typed(other, OTHER);
        content.add(other, rdf.createIRI(NAME), rdf.createLiteral("Other"));
        typed(thing, THING);
        content.add(thing, rdf.createIRI(NS + "code"), rdf.createLiteral("T-1"));

        // when
        List<String> lines = tagging.apply(content, ENGLISH);

        // then
        assertThat(values(other, NAME)).containsExactly(rdf.createLiteral("Other"));
        assertThat(values(thing, NS + "code")).containsExactly(rdf.createLiteral("T-1"));
        assertThat(lines).isEmpty();
    }

    @Test
    void aLiteralOfAnotherDatatypeIsLeftAlone() {
        // given
        typed(thing, THING);
        Literal number = rdf.createLiteral("42", VocabXsd.INTEGER);
        content.add(thing, rdf.createIRI(NOTE), number);

        // when
        List<String> lines = tagging.apply(content, ENGLISH);

        // then
        assertThat(values(thing, NOTE)).containsExactly(number);
        assertThat(lines).isEmpty();
    }

    @Test
    void aSecondRunChangesNothing() {
        // given
        typed(thing, THING);
        content.add(thing, rdf.createIRI(NAME), rdf.createLiteral("Parcel"));
        tagging.apply(content, ENGLISH);
        List<Triple> afterFirstRun = content.stream().map(Triple.class::cast).toList();

        // when
        List<String> lines = tagging.apply(content, ENGLISH);

        // then
        assertThat(content.stream().map(Triple.class::cast).toList())
                .containsExactlyInAnyOrderElementsOf(afterFirstRun);
        assertThat(lines).isEmpty();
    }

    private void typed(final IRI subject, final String type) {
        content.add(subject, VocabRdf.TYPE, rdf.createIRI(type));
    }

    private List<Object> values(final IRI subject, final String property) {
        return content.stream(subject, rdf.createIRI(property), null).map(Triple::getObject).map(Object.class::cast)
                .toList();
    }
}
