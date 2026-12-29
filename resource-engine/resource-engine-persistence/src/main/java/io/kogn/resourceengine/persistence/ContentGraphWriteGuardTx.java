// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package io.kogn.resourceengine.persistence;

import java.util.Map;
import java.util.Objects;
import java.util.stream.Stream;

import io.kogn.rdf.dataset.BindingSet;
import io.kogn.rdf.dataset.DatasetTx;
import io.kogn.rdf.terms.BlankNodeOrIRI;
import io.kogn.rdf.terms.IRI;
import io.kogn.rdf.terms.RDFTerm;
import io.kogn.rdf.terms.ReadableGraph;

/**
 * The transaction a {@link SchemaMigrationStep} gets through {@link SchemaMigrationStep.Work#tx()}:
 * every read passes through, a write to {@link StoreIris#contentGraph()} is refused. A step changes
 * the content graph only through its working copy; the {@link SchemaMigration} publishes what
 * changed there. A write past it would either be overwritten by that publish or leave a draft
 * without a history entry.
 *
 * <p>A SPARQL update is refused as a whole: which graphs it writes is not known before it runs.
 * A step writes other graphs through {@code add}, {@code remove} and {@code clear}.</p>
 */
final class ContentGraphWriteGuardTx implements DatasetTx {

    private final DatasetTx delegate;
    private final String contentGraph;

    ContentGraphWriteGuardTx(DatasetTx delegate, String contentGraph) {
        this.delegate = Objects.requireNonNull(delegate, "delegate");
        this.contentGraph = Objects.requireNonNull(contentGraph, "contentGraph");
    }

    @Override
    public long add(IRI graph, ReadableGraph data) {
        requireOtherGraph(graph);
        return delegate.add(graph, data);
    }

    @Override
    public long remove(IRI graph, ReadableGraph data) {
        requireOtherGraph(graph);
        return delegate.remove(graph, data);
    }

    @Override
    public void clear(IRI graph) {
        requireOtherGraph(graph);
        delegate.clear(graph);
    }

    @Override
    public void update(String sparqlUpdate) {
        throw refusedUpdate();
    }

    @Override
    public void update(String sparqlUpdate, Map<String, RDFTerm> bindings) {
        throw refusedUpdate();
    }

    @Override
    public boolean contains(IRI graph, BlankNodeOrIRI subject, IRI predicate, RDFTerm object) {
        return delegate.contains(graph, subject, predicate, object);
    }

    @Override
    public ReadableGraph match(IRI graph, BlankNodeOrIRI subject, IRI predicate, RDFTerm object) {
        return delegate.match(graph, subject, predicate, object);
    }

    @Override
    public boolean ask(String query) {
        return delegate.ask(query);
    }

    @Override
    public boolean ask(String query, Map<String, RDFTerm> bindings) {
        return delegate.ask(query, bindings);
    }

    @Override
    public ReadableGraph snapshot(IRI graph) {
        return delegate.snapshot(graph);
    }

    @Override
    public long count(IRI graph) {
        return delegate.count(graph);
    }

    @Override
    public long count() {
        return delegate.count();
    }

    @Override
    public Stream<BindingSet> select(String query) {
        return delegate.select(query);
    }

    @Override
    public Stream<BindingSet> select(String query, Map<String, RDFTerm> bindings) {
        return delegate.select(query, bindings);
    }

    @Override
    public ReadableGraph construct(String query) {
        return delegate.construct(query);
    }

    @Override
    public ReadableGraph construct(String query, Map<String, RDFTerm> bindings) {
        return delegate.construct(query, bindings);
    }

    private void requireOtherGraph(IRI graph) {
        if (graph != null && contentGraph.equals(graph.getIRIString())) {
            throw new IllegalStateException("a migration step must not write the content graph <"
                    + contentGraph + "> through its transaction; change Work#content() instead");
        }
    }

    private static IllegalStateException refusedUpdate() {
        return new IllegalStateException("a migration step must not run a SPARQL update through its transaction:"
                + " the graphs it writes are not known before it runs; use add, remove or clear on a graph other"
                + " than the content graph");
    }
}
