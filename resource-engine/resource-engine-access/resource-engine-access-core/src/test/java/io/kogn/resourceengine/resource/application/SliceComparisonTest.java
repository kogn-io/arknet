// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package io.kogn.resourceengine.resource.application;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.List;

import org.junit.jupiter.api.Test;

import io.kogn.rdf.terms.BlankNode;
import io.kogn.rdf.terms.Graph;
import io.kogn.rdf.terms.IRI;
import io.kogn.rdf.terms.RDF;
import io.kogn.rdf.terms.SimpleRdf;
import io.kogn.rdf.terms.vocab.VocabDct;

import io.kogn.resourceengine.resource.domain.ResourceSchema;

/**
 * What counts as the same content of a resource where no document of the example vocabulary can
 * produce the case: values that are blank nodes, and stored triples no field leads to.
 */
class SliceComparisonTest {

    private static final RDF RDF_FACTORY = new SimpleRdf();
    private static final IRI SUBJECT = RDF_FACTORY.createIRI("https://example.org/store/thing");
    private static final IRI NOTE = RDF_FACTORY.createIRI("https://example.org/vocab#note");
    private static final IRI TEXT = RDF_FACTORY.createIRI("https://example.org/vocab#text");
    private static final IRI NEXT = RDF_FACTORY.createIRI("https://example.org/vocab#next");
    private static final ResourceSchema SCHEMA =
            ResourceSchema.of(RDF_FACTORY.createGraph(), RDF_FACTORY.createGraph());

    private final Graph stored = RDF_FACTORY.createGraph();
    private final Graph created = RDF_FACTORY.createGraph();

    @Test
    void blankNodesAreComparedByTheirContent() {
        // given
        noteWithNested(stored, "first", "inner");
        noteWithNested(created, "first", "inner");

        // then
        assertEquals(List.of(), differences());
    }

    @Test
    void aDifferenceInsideABlankNodeIsOneOfTheFieldHoldingIt() {
        // given
        noteWithNested(stored, "first", "inner");
        noteWithNested(created, "first", "other");

        // then
        assertEquals(List.of(NOTE.getIRIString()), differences());
    }

    @Test
    void twoBlankNodesOfTheSameContentAreNotOne() {
        // given
        note(stored, "same");
        note(stored, "same");
        note(created, "same");

        // then
        assertEquals(List.of(NOTE.getIRIString()), differences());
    }

    @Test
    void aStoredCycleOfBlankNodesEqualsNothing() {
        // given
        BlankNode note = note(stored, "same");
        stored.add(note, NEXT, note);
        BlankNode twin = note(created, "same");
        created.add(twin, NEXT, RDF_FACTORY.createBlankNode());

        // then
        assertEquals(List.of(NOTE.getIRIString()), differences());
    }

    @Test
    void theCodeDoesNotCountAndATripleNoFieldLeadsToDoes() {
        // given
        note(stored, "same");
        note(created, "same");
        stored.add(SUBJECT, VocabDct.IDENTIFIER, RDF_FACTORY.createLiteral("T-1"));
        assertEquals(List.of(), differences());

        // when
        stored.add(RDF_FACTORY.createIRI(SUBJECT.getIRIString() + "#Orphan-1"), TEXT,
                RDF_FACTORY.createLiteral("left behind"));

        // then
        assertEquals(List.of(TEXT.getIRIString()), differences());
    }

    private List<String> differences() {
        return SliceComparison.differences(SCHEMA, SUBJECT, stored, created);
    }

    private static BlankNode note(final Graph slice, final String text) {
        BlankNode note = RDF_FACTORY.createBlankNode();
        slice.add(SUBJECT, NOTE, note);
        slice.add(note, TEXT, RDF_FACTORY.createLiteral(text));
        return note;
    }

    private static void noteWithNested(final Graph slice, final String text, final String inner) {
        BlankNode nested = RDF_FACTORY.createBlankNode();
        slice.add(note(slice, text), NEXT, nested);
        slice.add(nested, TEXT, RDF_FACTORY.createLiteral(inner));
    }
}
