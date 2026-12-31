// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package io.kogn.resourceengine.resource;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

import org.junit.jupiter.api.Test;

import io.kogn.rdf.terms.BlankNode;
import io.kogn.rdf.terms.BlankNodeOrIRI;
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
import io.kogn.resourceengine.kernel.DisplayLocale;
import io.kogn.resourceengine.kernel.LocalizedLiteral;
import io.kogn.resourceengine.permission.User;
import io.kogn.resourceengine.resource.application.port.in.AtMostOne;
import io.kogn.resourceengine.resource.application.port.in.Handles;
import io.kogn.resourceengine.resource.application.port.in.ReadResourceTypes;
import io.kogn.resourceengine.resource.application.port.in.ReadStoredResources;
import io.kogn.resourceengine.resource.domain.Deletion;
import io.kogn.resourceengine.resource.domain.HistoryEntry;
import io.kogn.resourceengine.resource.domain.PrefixBindings;
import io.kogn.resourceengine.resource.domain.PublishState;

/**
 * Another rendering than the one supplied can stand on the in-ports of this module alone (ADR-83): neither the
 * core nor the supplied rendering is on the classpath here ({@link ApiBringsNoCoreTest}). The minimal one below
 * turns a resource into lines of text, with the names of the resources it refers to and of those that refer to
 * it.
 */
class AnotherRenderingTest {

    private static final RDF RDF_FACTORY = new SimpleRdf();
    private static final String EX = "https://example.org/vocab#";
    private static final String STORE = "https://example.org/id/";
    private static final DatasetKey DATASET = new DatasetKey("chores");

    private static final IRI TASK = ex("Task");
    private static final IRI PERSON = ex("Person");
    private static final IRI TITLE = ex("title");
    private static final IRI NAME = ex("name");
    private static final IRI ASSIGNED_TO = ex("assignedTo");
    private static final IRI BLOCKED_BY = ex("blockedBy");

    private final Graph content = RDF_FACTORY.createGraph();

    @Test
    void aResourceIsShownWithTheNamesOfTheResourcesAroundIt() {
        resource("fence", TASK, "TASK-1", TITLE, "Paint the fence");
        resource("gate", TASK, "TASK-5", TITLE, "Hang the gate");
        resource("kim", PERSON, "PERSON-3", NAME, "Kim");
        content.add(store("fence"), ASSIGNED_TO, store("kim"));
        content.add(store("gate"), BLOCKED_BY, store("fence"));

        String text = new AsLines(new InMemory(content), new ChoreTypes()).show(DATASET, User.of("kim"), "TASK-1");

        assertEquals("""
                TASK-1 [Task] "Paint the fence"
                - assigned to: PERSON-3 "Kim"
                - blocks (incoming): TASK-5 "Hang the gate"
                """, text);
    }

    @Test
    void aHandleThatNamesNothingIsAnsweredWithTheReason() {
        assertEquals("no resource carries the code TASK-9",
                new AsLines(new InMemory(content), new ChoreTypes()).show(DATASET, User.NOT_NAMED, "TASK-9"));
    }

    private void resource(final String id, final IRI type, final String code, final IRI label, final String text) {
        content.add(store(id), VocabRdf.TYPE, type);
        content.add(store(id), VocabDct.IDENTIFIER, RDF_FACTORY.createLiteral(code));
        content.add(store(id), label, RDF_FACTORY.createLiteral(text));
    }

    /** The other rendering: two in-ports, and one read per call. */
    private record AsLines(ReadStoredResources resources, ReadResourceTypes types) {

        String show(final DatasetKey dataset, final User user, final String handle) {
            return resources.read(dataset, user, stored -> {
                Handles.Resolution resolved = new Handles(types.prefixes(), "it shows its parts")
                        .resolve(handle, stored);
                return resolved.iri().map(iri -> lines(iri, stored)).orElse(resolved.problem());
            });
        }

        private String lines(final IRI iri, final ReadStoredResources.Stored stored) {
            ReadableGraph slice = stored.resource(iri);
            ReadResourceTypes.ResourceFields fields = types.fieldsOf(typesIn(slice, iri));
            StringBuilder text = new StringBuilder(code(slice, iri)).append(" [")
                    .append(fields.resourceType().agreed().map(type -> label(types.labels(type))).orElse("?"))
                    .append("] ").append(name(slice, iri)).append('\n');
            for (ReadResourceTypes.Field field : fields.fields()) {
                slice.stream(iri, field.property(), null).map(Triple::getObject).filter(IRI.class::isInstance)
                        .map(IRI.class::cast).forEach(target -> text.append("- ")
                                .append(label(types.labels(field.property()))).append(": ")
                                .append(reference(target, stored)).append('\n'));
            }
            stored.pointingAt(iri).stream().forEach(edge -> text.append("- ")
                    .append(label(types.inverseLabels(edge.getPredicate()))).append(" (incoming): ")
                    .append(reference((IRI) edge.getSubject(), stored)).append('\n'));
            return text.toString();
        }

        private String reference(final IRI iri, final ReadStoredResources.Stored stored) {
            ReadableGraph slice = stored.resource(iri);
            return code(slice, iri) + " " + name(slice, iri);
        }

        private String name(final ReadableGraph slice, final IRI iri) {
            return types.fieldsOf(typesIn(slice, iri)).label().agreed()
                    .flatMap(field -> slice.stream(iri, field, null).map(Triple::getObject).findFirst())
                    .map(value -> "\"" + ((Literal) value).getLexicalForm() + "\"").orElse("");
        }

        private static String code(final ReadableGraph slice, final IRI iri) {
            return slice.stream(iri, VocabDct.IDENTIFIER, null).map(Triple::getObject).findFirst()
                    .map(value -> ((Literal) value).getLexicalForm()).orElse(iri.getIRIString());
        }

        private static Set<IRI> typesIn(final ReadableGraph slice, final IRI iri) {
            return slice.stream(iri, VocabRdf.TYPE, null).map(type -> (IRI) type.getObject())
                    .collect(Collectors.toSet());
        }

        private static String label(final List<LocalizedLiteral> labels) {
            return DisplayLocale.DEFAULT.select(labels).map(LocalizedLiteral::value).orElseThrow();
        }
    }

    /** What the shapes and the ontology of the example would say. */
    private static final class ChoreTypes implements ReadResourceTypes {

        private static final Map<IRI, String> LABELS = Map.of(TASK, "Task", PERSON, "Person", TITLE, "title",
                NAME, "name", ASSIGNED_TO, "assigned to", BLOCKED_BY, "blocked by");

        @Override
        public List<IRI> resourceTypes() {
            return List.of(PERSON, TASK);
        }

        @Override
        public List<IRI> resourceTypesUnder(final IRI type) {
            return resourceTypes().stream().filter(type::equals).toList();
        }

        @Override
        public List<IRI> superclasses(final IRI type) {
            return List.of(type);
        }

        @Override
        public ResourceFields fieldsOf(final Set<IRI> types) {
            List<Field> fields = new ArrayList<>();
            List<IRI> labels = new ArrayList<>();
            if (types.contains(PERSON)) {
                fields.add(new Field(NAME, false));
                labels.add(NAME);
            }
            if (types.contains(TASK)) {
                fields.addAll(List.of(new Field(TITLE, false), new Field(ASSIGNED_TO, false),
                        new Field(BLOCKED_BY, false)));
                labels.add(TITLE);
            }
            return new ResourceFields(fields, new AtMostOne<>(types.stream()
                    .sorted(Comparator.comparing(IRI::getIRIString)).toList()), new AtMostOne<>(labels),
                    new AtMostOne<>(List.of()));
        }

        @Override
        public Optional<OwnedChildren> ownedChildren(final IRI property) {
            return Optional.empty();
        }

        @Override
        public List<LocalizedLiteral> labels(final IRI term) {
            return Optional.ofNullable(LABELS.get(term)).map(label -> LocalizedLiteral.tagged(label, "en"))
                    .stream().toList();
        }

        @Override
        public List<LocalizedLiteral> inverseLabels(final IRI property) {
            return property.equals(BLOCKED_BY) ? List.of(LocalizedLiteral.tagged("blocks", "en")) : List.of();
        }

        @Override
        public boolean symmetric(final IRI property) {
            return false;
        }

        @Override
        public Optional<IRI> inverse(final IRI property) {
            return Optional.empty();
        }

        @Override
        public PrefixBindings prefixes() {
            return new PrefixBindings(Map.of("ex", EX));
        }
    }

    /** A dataset of resources without children, history or deletions. */
    private record InMemory(Graph content) implements ReadStoredResources, ReadStoredResources.Stored {

        @Override
        public <T> T read(final DatasetKey datasetKey, final User user, final Function<Stored, T> reading) {
            return reading.apply(this);
        }

        @Override
        public ReadableGraph resource(final IRI resource) {
            return matching(resource, null, null);
        }

        @Override
        public List<IRI> named(final String handle) {
            return content.stream(null, VocabDct.IDENTIFIER, RDF_FACTORY.createLiteral(handle))
                    .map(triple -> (IRI) triple.getSubject()).toList();
        }

        @Override
        public ReadableGraph pointingAt(final IRI object) {
            return matching(null, null, object);
        }

        @Override
        public Optional<IRI> resourceHolding(final BlankNode node) {
            return Optional.empty();
        }

        @Override
        public List<HistoryEntry> history(final IRI resource) {
            return List.of();
        }

        @Override
        public PublishState publishState(final IRI resource) {
            return PublishState.NEVER_PUBLISHED;
        }

        @Override
        public Optional<Deletion> deletion(final IRI resource) {
            return Optional.empty();
        }

        @Override
        public Set<IRI> typedWith(final Set<IRI> classes) {
            return content.stream(null, VocabRdf.TYPE, null).filter(triple -> classes.contains(triple.getObject()))
                    .map(triple -> (IRI) triple.getSubject()).collect(Collectors.toSet());
        }

        @Override
        public ReadableGraph literalsContaining(final String text) {
            Graph found = RDF_FACTORY.createGraph();
            content.stream().filter(triple -> triple.getObject() instanceof Literal literal && literal
                    .getLexicalForm().toLowerCase(Locale.ROOT).contains(text.toLowerCase(Locale.ROOT)))
                    .forEach(found::add);
            return found;
        }

        private ReadableGraph matching(final BlankNodeOrIRI subject, final IRI predicate, final RDFTerm object) {
            Graph found = RDF_FACTORY.createGraph();
            content.stream(subject, predicate, object).forEach(found::add);
            return found;
        }
    }

    private static IRI ex(final String localName) {
        return RDF_FACTORY.createIRI(EX + localName);
    }

    private static IRI store(final String localName) {
        return RDF_FACTORY.createIRI(STORE + localName);
    }
}
