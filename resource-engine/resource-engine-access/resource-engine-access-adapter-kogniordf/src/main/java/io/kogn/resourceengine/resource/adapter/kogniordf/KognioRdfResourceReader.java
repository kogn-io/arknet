// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package io.kogn.resourceengine.resource.adapter.kogniordf;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

import io.kogn.rdf.dataset.DatasetTx;
import io.kogn.rdf.terms.BlankNode;
import io.kogn.rdf.terms.BlankNodeOrIRI;
import io.kogn.rdf.terms.Graph;
import io.kogn.rdf.terms.IRI;
import io.kogn.rdf.terms.RDF;
import io.kogn.rdf.terms.RDFTerm;
import io.kogn.rdf.terms.ReadableGraph;
import io.kogn.rdf.terms.SimpleRdf;
import io.kogn.rdf.terms.Triple;
import io.kogn.rdf.terms.vocab.VocabRdf;

import io.kogn.resourceengine.kernel.DatasetKey;
import io.kogn.resourceengine.persistence.DeletedResource;
import io.kogn.resourceengine.persistence.RdfNode;
import io.kogn.resourceengine.persistence.ReadConflictException;
import io.kogn.resourceengine.persistence.StoreIris;
import io.kogn.resourceengine.persistence.StoreReader;
import io.kogn.resourceengine.persistence.VersionEntry;
import io.kogn.resourceengine.resource.application.port.out.ResourceReader;
import io.kogn.resourceengine.resource.domain.Deletion;
import io.kogn.resourceengine.resource.domain.HistoryEntry;
import io.kogn.resourceengine.resource.domain.PublishState;
import io.kogn.resourceengine.resource.domain.ResourceReadConflictException;

/**
 * {@link ResourceReader} over the generic store read path of {@code resource-engine-persistence}:
 * every call runs in one read transaction ({@link StoreReader#read}), the model in the dataset's
 * content graph, history and deletions in the library versioning.
 */
final class KognioRdfResourceReader implements ResourceReader {

    private static final RDF RDF_FACTORY = new SimpleRdf();
    private static final String BLANK_NODE_PREFIX = "_:";

    private final StoreReader storeReader;
    private final IRI contentGraph;

    KognioRdfResourceReader(final StoreReader storeReader, final StoreIris iris) {
        this.storeReader = Objects.requireNonNull(storeReader, "storeReader");
        this.contentGraph = RDF_FACTORY.createIRI(iris.contentGraph());
    }

    @Override
    public <T> T read(final DatasetKey datasetKey, final Function<Snapshot, T> reading) {
        Objects.requireNonNull(reading, "reading");
        try {
            return storeReader.read(datasetKey, tx -> reading.apply(new InTransaction(tx)));
        } catch (ReadConflictException e) {
            throw new ResourceReadConflictException(e.getMessage(), e);
        }
    }

    /** The reads of one transaction. */
    private final class InTransaction implements Snapshot {

        private final DatasetTx tx;

        private InTransaction(final DatasetTx tx) {
            this.tx = tx;
        }

        /** Asks the store itself: only its own conversion knows what it refuses. */
        @Override
        public boolean accepts(final IRI iri) {
            try {
                tx.contains(contentGraph, iri, VocabRdf.TYPE, null);
                return true;
            } catch (IllegalArgumentException e) {
                return false;
            }
        }

        @Override
        public ReadableGraph slice(final IRI resource) {
            return storeReader.draft(tx, resource.getIRIString());
        }

        @Override
        public ReadableGraph pointingAt(final IRI resource) {
            return copy(tx.match(contentGraph, null, null, resource));
        }

        @Override
        public Optional<IRI> holding(final BlankNode node) {
            Set<RDFTerm> visited = new HashSet<>();
            List<RDFTerm> pending = new ArrayList<>(List.of(node));
            while (!pending.isEmpty()) {
                RDFTerm current = pending.remove(pending.size() - 1);
                if (!visited.add(current)) {
                    continue;
                }
                for (Triple triple : tx.match(contentGraph, null, null, current).stream().toList()) {
                    if (triple.getSubject() instanceof IRI subject) {
                        return Optional.of(subject);
                    }
                    pending.add(triple.getSubject());
                }
            }
            return Optional.empty();
        }

        @Override
        public List<IRI> withCode(final String code) {
            return storeReader.findByIdentifier(tx, code).stream()
                    .filter(subject -> !subject.startsWith(BLANK_NODE_PREFIX))
                    .map(RDF_FACTORY::createIRI)
                    .toList();
        }

        @Override
        public Optional<IRI> deletedWithCode(final String code) {
            return storeReader.findDeletedByCode(tx, code).map(RDF_FACTORY::createIRI);
        }

        @Override
        public Optional<Deletion> deletion(final IRI resource) {
            return storeReader.findDeleted(tx, resource.getIRIString()).map(deleted -> toDeletion(resource, deleted));
        }

        @Override
        public List<HistoryEntry> history(final IRI resource) {
            return storeReader.history(tx, resource.getIRIString()).stream()
                    .map(KognioRdfResourceReader::entry)
                    .toList();
        }

        @Override
        public PublishState publishState(final IRI resource) {
            return switch (storeReader.publishState(tx, resource.getIRIString())) {
                case NEVER_PUBLISHED -> PublishState.NEVER_PUBLISHED;
                case PUBLISHED_UNCHANGED -> PublishState.PUBLISHED_UNCHANGED;
                case PUBLISHED_WITH_UNPUBLISHED_CHANGES -> PublishState.PUBLISHED_WITH_UNPUBLISHED_CHANGES;
                case DELETED -> PublishState.DELETED;
            };
        }

        @Override
        public Set<IRI> typedWith(final Set<IRI> classes) {
            return classes.stream()
                    .flatMap(type -> tx.match(contentGraph, null, VocabRdf.TYPE, type).stream())
                    .map(Triple::getSubject)
                    .filter(IRI.class::isInstance)
                    .map(IRI.class::cast)
                    .filter(subject -> subject.getIRIString().indexOf('#') < 0)
                    .collect(Collectors.toUnmodifiableSet());
        }

        @Override
        public ReadableGraph literalsContaining(final String text) {
            Graph found = RDF_FACTORY.createGraph();
            storeReader.literalContaining(tx, text).forEach(triple -> found.add(triple(triple)));
            return found;
        }
    }

    private static Deletion toDeletion(final IRI resource, final DeletedResource deleted) {
        Graph lastVersion = RDF_FACTORY.createGraph();
        deleted.lastStatements().forEach(statement -> lastVersion.add(triple(statement)));
        return new Deletion(resource, deleted.optionalDeletedAt(), deleted.optionalComment(), deleted.identifier(),
                lastVersion);
    }

    private static HistoryEntry entry(final VersionEntry entry) {
        return new HistoryEntry(entry.sequence(), entry.tombstone(), entry.created(), Optional.ofNullable(entry.cid()),
                Optional.ofNullable(entry.comment()), Optional.ofNullable(entry.creator()).map(RDF_FACTORY::createIRI));
    }

    private static Graph copy(final ReadableGraph source) {
        Graph copy = RDF_FACTORY.createGraph();
        source.stream().forEach(copy::add);
        return copy;
    }

    private static Triple triple(final io.kogn.resourceengine.persistence.Triple statement) {
        return RDF_FACTORY.createTriple((BlankNodeOrIRI) term(new RdfNode.Resource(statement.subject())),
                RDF_FACTORY.createIRI(statement.predicate()), term(statement.object()));
    }

    private static RDFTerm term(final RdfNode node) {
        return switch (node) {
            case RdfNode.Resource resource -> resource.iri().startsWith(BLANK_NODE_PREFIX)
                    ? RDF_FACTORY.createBlankNode(resource.iri().substring(BLANK_NODE_PREFIX.length()))
                    : RDF_FACTORY.createIRI(resource.iri());
            case RdfNode.Literal literal -> literal.languageTag() != null
                    ? RDF_FACTORY.createLiteral(literal.lexicalForm(), literal.languageTag())
                    : literal.datatypeIri() != null
                            ? RDF_FACTORY.createLiteral(literal.lexicalForm(),
                                    RDF_FACTORY.createIRI(literal.datatypeIri()))
                            : RDF_FACTORY.createLiteral(literal.lexicalForm());
        };
    }
}
