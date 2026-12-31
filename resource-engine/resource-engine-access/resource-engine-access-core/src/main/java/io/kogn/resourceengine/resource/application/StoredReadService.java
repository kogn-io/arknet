// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package io.kogn.resourceengine.resource.application;

import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

import io.kogn.rdf.terms.BlankNode;
import io.kogn.rdf.terms.IRI;
import io.kogn.rdf.terms.RDF;
import io.kogn.rdf.terms.ReadableGraph;
import io.kogn.rdf.terms.SimpleRdf;

import io.kogn.resourceengine.kernel.DatasetKey;
import io.kogn.resourceengine.permission.User;
import io.kogn.resourceengine.resource.application.port.in.Handles;
import io.kogn.resourceengine.resource.application.port.in.ReadStoredResources;
import io.kogn.resourceengine.resource.application.port.out.ResourceReader;
import io.kogn.resourceengine.resource.domain.Deletion;
import io.kogn.resourceengine.resource.domain.HistoryEntry;
import io.kogn.resourceengine.resource.domain.PrefixBindings;
import io.kogn.resourceengine.resource.domain.PublishState;

/**
 * Hands the stored statements out as they are: the reads of the store, with handles resolved over the
 * prefixes of the shipped files and an answer for every IRI, also one that names no resource.
 */
public final class StoredReadService implements ReadStoredResources {

    private static final RDF RDF_FACTORY = new SimpleRdf();
    private static final char FRAGMENT = '#';

    private final ResourceReader reader;
    private final PrefixBindings prefixes;

    /**
     * Creates the service.
     *
     * @param reader   the store
     * @param prefixes the prefixes of the shipped files, for handles
     */
    public StoredReadService(final ResourceReader reader, final PrefixBindings prefixes) {
        this.reader = Objects.requireNonNull(reader, "reader");
        this.prefixes = Objects.requireNonNull(prefixes, "prefixes");
    }

    @Override
    public <T> T read(final DatasetKey datasetKey, final User user, final Function<Stored, T> reading) {
        Objects.requireNonNull(datasetKey, "datasetKey");
        Objects.requireNonNull(user, "user");
        Objects.requireNonNull(reading, "reading");
        return reader.read(datasetKey, snapshot -> reading.apply(new InSnapshot(snapshot)));
    }

    /**
     * The reads of one call. The store refuses an IRI with a {@code #} where it expects a resource, and
     * everywhere a string that is no IRI; here both are answered like an unknown IRI.
     */
    private final class InSnapshot implements Stored {

        private final ResourceReader.Snapshot snapshot;

        private InSnapshot(final ResourceReader.Snapshot snapshot) {
            this.snapshot = snapshot;
        }

        @Override
        public ReadableGraph resource(final IRI resource) {
            return namesAResource(resource) ? snapshot.slice(resource) : RDF_FACTORY.createGraph();
        }

        @Override
        public List<IRI> named(final String handle) {
            String written = Objects.requireNonNull(handle, "handle").strip();
            if (Handles.isCode(written)) {
                List<IRI> living = snapshot.withCode(written);
                return living.isEmpty() ? snapshot.deletedWithCode(written).stream().toList() : living;
            }
            return prefixes.expand(written).map(RDF_FACTORY::createIRI).filter(snapshot::accepts).stream().toList();
        }

        @Override
        public ReadableGraph pointingAt(final IRI object) {
            return snapshot.accepts(Objects.requireNonNull(object, "object")) ? snapshot.pointingAt(object)
                    : RDF_FACTORY.createGraph();
        }

        @Override
        public Optional<IRI> resourceHolding(final BlankNode node) {
            return snapshot.holding(Objects.requireNonNull(node, "node")).map(StoredReadService::withoutFragment);
        }

        @Override
        public List<HistoryEntry> history(final IRI resource) {
            return namesAResource(resource) ? snapshot.history(resource) : List.of();
        }

        @Override
        public PublishState publishState(final IRI resource) {
            return namesAResource(resource) ? snapshot.publishState(resource) : PublishState.NEVER_PUBLISHED;
        }

        @Override
        public Optional<Deletion> deletion(final IRI resource) {
            return namesAResource(resource) ? snapshot.deletion(resource) : Optional.empty();
        }

        @Override
        public Set<IRI> typedWith(final Set<IRI> classes) {
            return snapshot.typedWith(classes.stream().filter(snapshot::accepts)
                    .collect(Collectors.toUnmodifiableSet()));
        }

        @Override
        public ReadableGraph literalsContaining(final String text) {
            if (text.isBlank()) {
                throw new IllegalArgumentException("the text to find must not be blank");
            }
            return snapshot.literalsContaining(text);
        }

        private boolean namesAResource(final IRI iri) {
            return Objects.requireNonNull(iri, "resource").getIRIString().indexOf(FRAGMENT) < 0
                    && snapshot.accepts(iri);
        }
    }

    private static IRI withoutFragment(final IRI iri) {
        int fragment = iri.getIRIString().indexOf(FRAGMENT);
        return fragment < 0 ? iri : RDF_FACTORY.createIRI(iri.getIRIString().substring(0, fragment));
    }
}
