// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package io.kogn.resourceengine.resource.rendering.application;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

import io.kogn.rdf.terms.BlankNode;
import io.kogn.rdf.terms.Graph;
import io.kogn.rdf.terms.IRI;
import io.kogn.rdf.terms.Literal;
import io.kogn.rdf.terms.RDF;
import io.kogn.rdf.terms.RDFTerm;
import io.kogn.rdf.terms.ReadableGraph;
import io.kogn.rdf.terms.SimpleRdf;
import io.kogn.rdf.terms.Triple;
import io.kogn.rdf.terms.vocab.VocabDct;
import io.kogn.rdf.terms.vocab.VocabRdf;

import io.kogn.resourceengine.kernel.DatasetKey;
import io.kogn.resourceengine.permission.User;
import io.kogn.resourceengine.resource.application.port.in.ReadStoredResources;
import io.kogn.resourceengine.resource.domain.Deletion;
import io.kogn.resourceengine.resource.domain.HistoryEntry;
import io.kogn.resourceengine.resource.domain.PrefixBindings;
import io.kogn.resourceengine.resource.domain.PublishState;

/**
 * An in-memory {@link ReadStoredResources}: the content graph, the history and the deletions are what the
 * test puts in, and every call is noted with its user. A resource is a subject, its {@code #} fragments and
 * the blank nodes they reach, as in the store.
 */
final class FakeStoredResources implements ReadStoredResources {

    /** What this store refuses in an IRI; an example of a rule only the store knows. */
    static final String REFUSED = " ";

    private static final RDF RDF_FACTORY = new SimpleRdf();

    final Graph content = RDF_FACTORY.createGraph();
    final Map<IRI, List<HistoryEntry>> histories = new HashMap<>();
    final Map<IRI, Deletion> deletions = new HashMap<>();
    final Map<String, IRI> retainedCodes = new HashMap<>();
    /** Children written past the versioning: the read of their resource leaves out what they say. */
    final Set<IRI> unknownChildren = new HashSet<>();
    /** The user of every call, in the order of the calls. */
    final List<User> users = new ArrayList<>();

    private final PrefixBindings prefixes;

    FakeStoredResources(final PrefixBindings prefixes) {
        this.prefixes = prefixes;
    }

    @Override
    public <T> T read(final DatasetKey datasetKey, final User user, final Function<Stored, T> reading) {
        users.add(user);
        return reading.apply(new InMemory());
    }

    private static boolean namesAResource(final IRI iri) {
        return iri.getIRIString().indexOf('#') < 0 && !iri.getIRIString().contains(REFUSED);
    }

    private final class InMemory implements Stored {

        @Override
        public ReadableGraph resource(final IRI resource) {
            Graph slice = RDF_FACTORY.createGraph();
            if (!namesAResource(resource)) {
                return slice;
            }
            content.stream().filter(triple -> triple.getSubject() instanceof IRI subject
                    && !unknownChildren.contains(subject)
                    && (subject.equals(resource)
                            || subject.getIRIString().startsWith(resource.getIRIString() + "#")))
                    .forEach(slice::add);
            List<BlankNode> pending = new ArrayList<>(slice.stream().map(Triple::getObject)
                    .filter(BlankNode.class::isInstance).map(BlankNode.class::cast).toList());
            while (!pending.isEmpty()) {
                BlankNode node = pending.remove(pending.size() - 1);
                content.stream(node, null, null).filter(triple -> !slice.contains(triple)).forEach(triple -> {
                    slice.add(triple);
                    if (triple.getObject() instanceof BlankNode next) {
                        pending.add(next);
                    }
                });
            }
            return slice;
        }

        @Override
        public ReadableGraph pointingAt(final IRI resource) {
            Graph pointing = RDF_FACTORY.createGraph();
            if (!resource.getIRIString().contains(REFUSED)) {
                content.stream(null, null, resource).forEach(pointing::add);
            }
            return pointing;
        }

        @Override
        public Optional<IRI> resourceHolding(final BlankNode node) {
            Set<RDFTerm> visited = new HashSet<>();
            List<RDFTerm> pending = new ArrayList<>(List.of(node));
            while (!pending.isEmpty()) {
                RDFTerm current = pending.remove(pending.size() - 1);
                if (!visited.add(current)) {
                    continue;
                }
                for (Triple triple : content.stream(null, null, current).toList()) {
                    if (triple.getSubject() instanceof IRI subject) {
                        return Optional.of(RDF_FACTORY.createIRI(subject.getIRIString().split("#", 2)[0]));
                    }
                    pending.add(triple.getSubject());
                }
            }
            return Optional.empty();
        }

        @Override
        public List<IRI> named(final String written) {
            String handle = written.strip();
            if (handle.isEmpty() || handle.startsWith("_:")) {
                return List.of();
            }
            if (handle.indexOf(':') >= 0) {
                return prefixes.expand(handle).filter(iri -> !iri.contains(REFUSED)).map(RDF_FACTORY::createIRI)
                        .stream().toList();
            }
            List<IRI> living = content.stream(null, VocabDct.IDENTIFIER, RDF_FACTORY.createLiteral(handle))
                    .map(Triple::getSubject)
                    .map(IRI.class::cast)
                    .distinct()
                    .toList();
            return living.isEmpty() ? Optional.ofNullable(retainedCodes.get(handle)).stream().toList() : living;
        }

        @Override
        public Optional<Deletion> deletion(final IRI resource) {
            return namesAResource(resource) ? Optional.ofNullable(deletions.get(resource)) : Optional.empty();
        }

        @Override
        public List<HistoryEntry> history(final IRI resource) {
            return namesAResource(resource) ? histories.getOrDefault(resource, List.of()) : List.of();
        }

        @Override
        public PublishState publishState(final IRI resource) {
            if (!namesAResource(resource)) {
                return PublishState.NEVER_PUBLISHED;
            }
            if (deletions.containsKey(resource)) {
                return PublishState.DELETED;
            }
            return histories.containsKey(resource) ? PublishState.PUBLISHED_UNCHANGED
                    : PublishState.NEVER_PUBLISHED;
        }

        @Override
        public Set<IRI> typedWith(final Set<IRI> classes) {
            return content.stream(null, VocabRdf.TYPE, null)
                    .filter(triple -> classes.contains(triple.getObject()))
                    .map(Triple::getSubject)
                    .map(IRI.class::cast)
                    .collect(Collectors.toSet());
        }

        @Override
        public ReadableGraph literalsContaining(final String text) {
            if (text.isBlank()) {
                throw new IllegalArgumentException("the text to find must not be blank");
            }
            String needle = text.toLowerCase(Locale.ROOT);
            Graph found = RDF_FACTORY.createGraph();
            List<Triple> matches = new ArrayList<>();
            content.stream().filter(triple -> triple.getObject() instanceof Literal literal
                    && literal.getLexicalForm().toLowerCase(Locale.ROOT).contains(needle))
                    .forEach(matches::add);
            matches.forEach(found::add);
            return found;
        }
    }
}
