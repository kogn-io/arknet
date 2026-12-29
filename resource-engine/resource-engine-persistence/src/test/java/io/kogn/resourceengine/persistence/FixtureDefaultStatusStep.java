// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package io.kogn.resourceengine.persistence;

import java.util.List;

import io.kogn.rdf.terms.IRI;
import io.kogn.rdf.terms.RDF;
import io.kogn.rdf.terms.SimpleRdf;
import io.kogn.rdf.terms.Triple;
import io.kogn.rdf.terms.vocab.VocabRdf;

/**
 * A fixture step given as Java: every {@code fixture:Thing} without a {@code fixture:status} gets
 * the status {@code "draft"}. Does nothing on a Thing that has one.
 */
public final class FixtureDefaultStatusStep implements SchemaMigrationStep {

    static final String ID = "0002-fixture-default-status";
    static final String NS = "https://example.org/fixture#";

    private final RDF rdf = new SimpleRdf();

    @Override
    public String id() {
        return ID;
    }

    @Override
    public void apply(Work work) {
        IRI status = rdf.createIRI(NS + "status");
        List<Triple> things = work.content().stream(null, VocabRdf.TYPE, rdf.createIRI(NS + "Thing")).toList();
        int set = 0;
        for (Triple thing : things) {
            if (work.content().stream(thing.getSubject(), status, null).findAny().isEmpty()) {
                work.content().add(thing.getSubject(), status, rdf.createLiteral("draft"));
                set++;
            }
        }
        work.note("set the default status on " + set + " things");
    }
}
