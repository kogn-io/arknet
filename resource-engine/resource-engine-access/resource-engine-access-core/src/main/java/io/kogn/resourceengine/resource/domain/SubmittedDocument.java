// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package io.kogn.resourceengine.resource.domain;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.Set;
import java.util.stream.Collectors;

import io.kogn.rdf.terms.BlankNode;
import io.kogn.rdf.terms.BlankNodeOrIRI;
import io.kogn.rdf.terms.IRI;
import io.kogn.rdf.terms.Literal;
import io.kogn.rdf.terms.RDF;
import io.kogn.rdf.terms.RDFTerm;
import io.kogn.rdf.terms.ReadableGraph;
import io.kogn.rdf.terms.SimpleRdf;
import io.kogn.rdf.terms.Triple;
import io.kogn.rdf.terms.vocab.VocabRdf;

/**
 * A parsed submit document: its activities and the graph they point into.
 *
 * <p>A document is a set of triples and has no order. Every triple belongs to an activity - to the
 * activity node itself, to a blank node reachable from it (the new resource of a create, the
 * values of an update, a new child) or to the new resource a create names by an IRI of its own; a triple about anything else is rejected, since the only way
 * to change a stored resource is an activity naming it. The checks here need nothing but the
 * document and the {@link ResourceSchema}; whether a named resource exists is the engine's to
 * check against the store.</p>
 */
public final class SubmittedDocument {

    private static final RDF RDF_FACTORY = new SimpleRdf();
    private static final char FRAGMENT = '#';
    private static final IRI OBJECT = RDF_FACTORY.createIRI(ArkresVocabulary.OBJECT);
    private static final IRI SET = RDF_FACTORY.createIRI(ArkresVocabulary.SET);
    private static final IRI CLEAR = RDF_FACTORY.createIRI(ArkresVocabulary.CLEAR);
    private static final IRI FIELD = RDF_FACTORY.createIRI(ArkresVocabulary.FIELD);
    private static final IRI VALUE = RDF_FACTORY.createIRI(ArkresVocabulary.VALUE);
    private static final IRI POSITION = RDF_FACTORY.createIRI(ArkresVocabulary.POSITION);

    private final ReadableGraph graph;
    private final List<Create> creates;
    private final Map<IRI, List<Activity>> changesByObject;

    private SubmittedDocument(final ReadableGraph graph, final List<Create> creates,
            final Map<IRI, List<Activity>> changesByObject) {
        this.graph = graph;
        this.creates = List.copyOf(creates);
        this.changesByObject = changesByObject;
    }

    /**
     * Reads the activities of a parsed document.
     *
     * @param graph  the parsed document
     * @param schema the resource types and owned fields
     * @param base   the base an IRI a create names for its new resource lies under
     * @return the document
     * @throws SubmitRejectedException naming every problem found
     */
    public static SubmittedDocument of(final ReadableGraph graph, final ResourceSchema schema,
            final ResourceIriBase base) {
        Objects.requireNonNull(graph, "graph");
        Objects.requireNonNull(schema, "schema");
        Objects.requireNonNull(base, "base");
        List<String> problems = new ArrayList<>();
        List<Create> creates = new ArrayList<>();
        Map<IRI, List<Activity>> changes = new LinkedHashMap<>();
        Set<BlankNodeOrIRI> activityNodes = new HashSet<>();

        graph.stream(null, VocabRdf.TYPE, null).forEach(typing -> {
            if (typing.getObject() instanceof IRI type && type.getIRIString().startsWith(ArkresVocabulary.NAMESPACE)) {
                activityNodes.add(typing.getSubject());
            }
            Optional<Activity> activity = read(graph, schema, base, typing.getSubject(), typing.getObject(),
                    problems);
            activity.ifPresent(found -> {
                if (found instanceof Create create) {
                    creates.add(create);
                } else {
                    changes.computeIfAbsent((IRI) found.object(), key -> new ArrayList<>()).add(found);
                }
            });
        });
        if (creates.isEmpty() && changes.isEmpty() && problems.isEmpty()) {
            problems.add("the document states no activity: give at least one node typed "
                    + ArkresVocabulary.CREATE + ", " + ArkresVocabulary.UPDATE + ", " + ArkresVocabulary.ADD_TO
                    + ", " + ArkresVocabulary.REMOVE_FROM + ", " + ArkresVocabulary.UPDATE_IN + " or "
                    + ArkresVocabulary.DELETE);
        }
        Set<BlankNodeOrIRI> createObjects = new HashSet<>();
        creates.forEach(create -> {
            if (!createObjects.add(create.object())) {
                problems.add(create.object() instanceof IRI given
                        ? given.getIRIString() + " is the " + ArkresVocabulary.OBJECT + " of two creates; each new"
                                + " resource is created once"
                        : "one blank node is the " + ArkresVocabulary.OBJECT + " of two creates; each new"
                                + " resource is created once");
            }
            if (create.object() instanceof IRI given && changes.containsKey(given)) {
                problems.add(given.getIRIString() + " is created and also changed or deleted in the same document;"
                        + " a document has no order, so write every value into the create, or submit the change"
                        + " after it");
            }
        });
        if (hasBlankNodeCycle(graph, createObjects)) {
            problems.add("blank nodes in the document form a cycle; a value written inline is a tree, and new"
                    + " resources refer to each other through the blank node or the IRI their create names");
        }
        changes.forEach((object, activities) -> {
            if (activities.size() > 1 && activities.stream().anyMatch(Delete.class::isInstance)) {
                problems.add(object.getIRIString() + " is deleted and changed in the same document");
            }
        });
        strayTriples(graph, activityNodes).forEach(triple -> problems.add("the triple " + triple
                + " belongs to no activity; a stored resource changes only through an activity naming it"));
        if (!problems.isEmpty()) {
            throw new SubmitRejectedException(String.join("; ", problems));
        }
        return new SubmittedDocument(graph, creates, changes);
    }

    /**
     * The parsed document.
     *
     * @return the graph
     */
    public ReadableGraph graph() {
        return graph;
    }

    /**
     * The create activities.
     *
     * @return the creates
     */
    public List<Create> creates() {
        return creates;
    }

    /**
     * Every other activity, grouped by the existing resource it acts on.
     *
     * @return the activities by object
     */
    public Map<IRI, List<Activity>> changesByObject() {
        return changesByObject;
    }

    private static Optional<Activity> read(final ReadableGraph graph, final ResourceSchema schema,
            final ResourceIriBase base,
            final BlankNodeOrIRI node, final RDFTerm type, final List<String> problems) {
        if (!(type instanceof IRI typeIri) || !typeIri.getIRIString().startsWith(ArkresVocabulary.NAMESPACE)) {
            return Optional.empty();
        }
        String kind = typeIri.getIRIString();
        List<RDFTerm> objects = values(graph, node, OBJECT);
        if (objects.size() != 1) {
            problems.add("an activity of type " + kind + " names exactly one " + ArkresVocabulary.OBJECT
                    + ", this one names " + objects.size());
            return Optional.empty();
        }
        RDFTerm object = objects.get(0);
        if (ArkresVocabulary.CREATE.equals(kind)) {
            return readCreate(graph, schema, base, object, problems);
        }
        if (!(object instanceof IRI target)) {
            problems.add("the " + ArkresVocabulary.OBJECT + " of an activity of type " + kind
                    + " is the IRI of an existing resource, not " + object);
            return Optional.empty();
        }
        if (target.getIRIString().indexOf(FRAGMENT) >= 0) {
            problems.add("the " + ArkresVocabulary.OBJECT + " of an activity of type " + kind
                    + " is the IRI of an existing resource, which carries no '#'; <" + target.getIRIString()
                    + "> names a term of the ontology or a child inside a resource: change a child with "
                    + ArkresVocabulary.UPDATE_IN + " or " + ArkresVocabulary.REMOVE_FROM
                    + " on the resource holding it");
            return Optional.empty();
        }
        return switch (kind) {
            case ArkresVocabulary.UPDATE -> readUpdate(graph, node, target, problems);
            case ArkresVocabulary.ADD_TO -> readAddTo(graph, node, target, problems);
            case ArkresVocabulary.REMOVE_FROM -> readRemoveFrom(graph, schema, node, target, problems);
            case ArkresVocabulary.UPDATE_IN -> readUpdateIn(graph, schema, node, target, problems);
            case ArkresVocabulary.DELETE -> Optional.of(new Delete(target));
            default -> {
                problems.add(kind + " is no activity this document can carry");
                yield Optional.empty();
            }
        };
    }

    private static Optional<Activity> readCreate(final ReadableGraph graph, final ResourceSchema schema,
            final ResourceIriBase base, final RDFTerm object, final List<String> problems) {
        if (!(object instanceof BlankNodeOrIRI resource)) {
            problems.add("the " + ArkresVocabulary.OBJECT + " of a create is the new resource, a blank node or an"
                    + " IRI under <" + base.value() + ">, not " + object);
            return Optional.empty();
        }
        Optional<String> refusal = resource instanceof IRI given ? base.refusal(given.getIRIString())
                : Optional.empty();
        if (refusal.isPresent()) {
            problems.add("a create may not name its new resource " + object + ": " + refusal.get() + ". Name a whole"
                    + " IRI that starts with <" + base.value() + "> and goes on after it, or write the new resource"
                    + " as a blank node to have its IRI assigned. " + ResourceIriBase.ADVICE);
            return Optional.empty();
        }
        Set<IRI> types = graph.stream(resource, VocabRdf.TYPE, null).map(Triple::getObject)
                .filter(IRI.class::isInstance).map(IRI.class::cast).collect(Collectors.toSet());
        Optional<ResourceSchema.ResourceType> type = schema.resourceTypeOf(types);
        if (type.isEmpty()) {
            problems.add("a created resource is typed with one resource type (" + String.join(", ",
                    schema.resourceTypes().stream().sorted().toList()) + "), this one with "
                    + types.stream().map(IRI::getIRIString).sorted().toList());
            return Optional.empty();
        }
        return Optional.of(new Create(resource, type.get()));
    }

    private static Optional<Activity> readUpdate(final ReadableGraph graph, final BlankNodeOrIRI node,
            final IRI target, final List<String> problems) {
        List<BlankNode> sets = sets(graph, node, "an update on " + target.getIRIString(), problems);
        List<IRI> clears = clears(graph, node, "an update on " + target.getIRIString(), problems);
        if (sets.isEmpty() && clears.isEmpty()) {
            problems.add("an update on " + target.getIRIString() + " names at least one " + ArkresVocabulary.SET
                    + " or " + ArkresVocabulary.CLEAR);
            return Optional.empty();
        }
        return Optional.of(new Update(target, sets, clears));
    }

    private static Optional<Activity> readUpdateIn(final ReadableGraph graph, final ResourceSchema schema,
            final BlankNodeOrIRI node, final IRI target, final List<String> problems) {
        Optional<IRI> field = field(graph, node, target, ArkresVocabulary.UPDATE_IN, problems);
        if (field.isEmpty()) {
            return Optional.empty();
        }
        String activity = "an update-in on " + field.get().getIRIString() + " of " + target.getIRIString();
        if (schema.ownedField(field.get()).isEmpty()) {
            problems.add(activity + " names a field that owns its children; " + field.get().getIRIString()
                    + " owns no children, so change it with " + ArkresVocabulary.UPDATE + ", "
                    + ArkresVocabulary.ADD_TO + " or " + ArkresVocabulary.REMOVE_FROM);
            return Optional.empty();
        }
        List<RDFTerm> positions = values(graph, node, POSITION);
        OptionalInt position = positions.size() == 1 ? positionOf(positions.get(0)) : OptionalInt.empty();
        if (position.isEmpty() || !values(graph, node, VALUE).isEmpty()) {
            problems.add(activity + " names the child by exactly one " + ArkresVocabulary.POSITION
                    + " (a positive integer, counted before the document) and no " + ArkresVocabulary.VALUE);
            return Optional.empty();
        }
        List<BlankNode> sets = sets(graph, node, activity, problems);
        List<IRI> clears = clears(graph, node, activity, problems);
        if (sets.isEmpty() && clears.isEmpty()) {
            problems.add(activity + " names at least one " + ArkresVocabulary.SET + " or " + ArkresVocabulary.CLEAR);
            return Optional.empty();
        }
        return Optional.of(new UpdateIn(target, field.get(), position.getAsInt(), sets, clears));
    }

    private static List<BlankNode> sets(final ReadableGraph graph, final BlankNodeOrIRI node, final String activity,
            final List<String> problems) {
        List<BlankNode> sets = new ArrayList<>();
        for (RDFTerm set : values(graph, node, SET)) {
            if (set instanceof BlankNode values) {
                sets.add(values);
            } else {
                problems.add("the " + ArkresVocabulary.SET + " of " + activity
                        + " is a blank node carrying the new values, not " + set);
            }
        }
        return sets;
    }

    private static List<IRI> clears(final ReadableGraph graph, final BlankNodeOrIRI node, final String activity,
            final List<String> problems) {
        List<IRI> clears = new ArrayList<>();
        for (RDFTerm clear : values(graph, node, CLEAR)) {
            if (clear instanceof IRI field) {
                clears.add(field);
            } else {
                problems.add("the " + ArkresVocabulary.CLEAR + " of " + activity
                        + " names a field by its property IRI, not " + clear);
            }
        }
        return clears;
    }

    private static Optional<Activity> readAddTo(final ReadableGraph graph, final BlankNodeOrIRI node,
            final IRI target, final List<String> problems) {
        Optional<IRI> field = field(graph, node, target, ArkresVocabulary.ADD_TO, problems);
        List<RDFTerm> values = values(graph, node, VALUE);
        if (values.size() != 1) {
            problems.add("an add-to on " + target.getIRIString() + " names exactly one " + ArkresVocabulary.VALUE
                    + ", this one names " + values.size());
            return Optional.empty();
        }
        return field.map(property -> new AddTo(target, property, values.get(0)));
    }

    private static Optional<Activity> readRemoveFrom(final ReadableGraph graph, final ResourceSchema schema,
            final BlankNodeOrIRI node, final IRI target, final List<String> problems) {
        Optional<IRI> field = field(graph, node, target, ArkresVocabulary.REMOVE_FROM, problems);
        if (field.isEmpty()) {
            return Optional.empty();
        }
        List<RDFTerm> values = values(graph, node, VALUE);
        List<RDFTerm> positions = values(graph, node, POSITION);
        boolean owned = schema.ownedField(field.get()).isPresent();
        if (owned) {
            OptionalInt position = positions.size() == 1 ? positionOf(positions.get(0)) : OptionalInt.empty();
            if (!values.isEmpty() || position.isEmpty()) {
                problems.add("a remove-from on " + field.get().getIRIString() + " of " + target.getIRIString()
                        + " names the child by exactly one " + ArkresVocabulary.POSITION
                        + " (a positive integer, counted before the document) and no " + ArkresVocabulary.VALUE);
                return Optional.empty();
            }
            return Optional.of(new RemoveFrom(target, field.get(), Optional.empty(), position));
        }
        if (values.size() != 1 || !positions.isEmpty()) {
            problems.add("a remove-from on " + field.get().getIRIString() + " of " + target.getIRIString()
                    + " names exactly one " + ArkresVocabulary.VALUE + " and no " + ArkresVocabulary.POSITION);
            return Optional.empty();
        }
        return Optional.of(new RemoveFrom(target, field.get(), Optional.of(values.get(0)), OptionalInt.empty()));
    }

    private static Optional<IRI> field(final ReadableGraph graph, final BlankNodeOrIRI node, final IRI target,
            final String kind, final List<String> problems) {
        List<RDFTerm> fields = values(graph, node, FIELD);
        if (fields.size() == 1 && fields.get(0) instanceof IRI field) {
            return Optional.of(field);
        }
        problems.add("an activity of type " + kind + " on " + target.getIRIString() + " names exactly one "
                + ArkresVocabulary.FIELD + " by its property IRI");
        return Optional.empty();
    }

    /**
     * Reads a position: a positive integer literal.
     *
     * @param term the term
     * @return the position, empty if the term is none
     */
    public static OptionalInt positionOf(final RDFTerm term) {
        if (term instanceof Literal literal && literal.getLexicalForm().matches("[0-9]{1,9}")) {
            int position = Integer.parseInt(literal.getLexicalForm());
            return position > 0 ? OptionalInt.of(position) : OptionalInt.empty();
        }
        return OptionalInt.empty();
    }

    private static List<RDFTerm> values(final ReadableGraph graph, final BlankNodeOrIRI node, final IRI property) {
        return graph.stream(node, property, null).map(Triple::getObject).toList();
    }

    /**
     * Whether blank nodes other than new resources reach themselves again - inline values and children
     * are trees; only the new resources of the document may refer to each other in a cycle.
     */
    private static boolean hasBlankNodeCycle(final ReadableGraph graph, final Set<BlankNodeOrIRI> createObjects) {
        Map<BlankNode, Boolean> onPath = new HashMap<>();
        for (Triple triple : graph.stream().toList()) {
            if (triple.getSubject() instanceof BlankNode node && !createObjects.contains(node)
                    && reachesItself(graph, node, createObjects, onPath)) {
                return true;
            }
        }
        return false;
    }

    private static boolean reachesItself(final ReadableGraph graph, final BlankNode node,
            final Set<BlankNodeOrIRI> createObjects, final Map<BlankNode, Boolean> onPath) {
        Boolean visiting = onPath.get(node);
        if (visiting != null) {
            return visiting;
        }
        onPath.put(node, Boolean.TRUE);
        for (BlankNode child : children(graph, node, createObjects)) {
            if (reachesItself(graph, child, createObjects, onPath)) {
                return true;
            }
        }
        onPath.put(node, Boolean.FALSE);
        return false;
    }

    private static List<BlankNode> children(final ReadableGraph graph, final BlankNode node,
            final Set<BlankNodeOrIRI> createObjects) {
        return graph.stream(node, null, null).map(Triple::getObject).filter(BlankNode.class::isInstance)
                .map(BlankNode.class::cast).filter(child -> !createObjects.contains(child)).toList();
    }

    private static List<Triple> strayTriples(final ReadableGraph graph, final Set<BlankNodeOrIRI> activityNodes) {
        Set<BlankNodeOrIRI> reachable = new HashSet<>(activityNodes);
        graph.stream(null, VocabRdf.TYPE, RDF_FACTORY.createIRI(ArkresVocabulary.CREATE))
                .flatMap(create -> graph.stream(create.getSubject(), OBJECT, null))
                .map(Triple::getObject).filter(IRI.class::isInstance).map(IRI.class::cast)
                .forEach(reachable::add);
        Deque<BlankNodeOrIRI> pending = new ArrayDeque<>(reachable);
        while (!pending.isEmpty()) {
            graph.stream(pending.pop(), null, null).map(Triple::getObject)
                    .filter(BlankNode.class::isInstance).map(BlankNode.class::cast)
                    .filter(reachable::add)
                    .forEach(pending::push);
        }
        return graph.stream().filter(triple -> !reachable.contains(triple.getSubject())).toList();
    }

    /** One activity of the document. */
    public sealed interface Activity permits Create, Update, AddTo, RemoveFrom, UpdateIn, Delete {

        /**
         * The resource the activity acts on: the blank node or the given IRI of a create, the IRI of an
         * existing resource otherwise.
         *
         * @return the object
         */
        BlankNodeOrIRI object();
    }

    /**
     * Creates a resource.
     *
     * @param object the new resource as written in the document: a blank node, or the IRI it is to have
     * @param type   its resource type
     */
    public record Create(BlankNodeOrIRI object, ResourceSchema.ResourceType type) implements Activity {
    }

    /**
     * Replaces or removes values of fields.
     *
     * @param object the resource
     * @param sets   the blank nodes carrying new values
     * @param clears the fields whose values go
     */
    public record Update(IRI object, List<BlankNode> sets, List<IRI> clears) implements Activity {

        /**
         * Copies the lists.
         *
         * @param object the resource
         * @param sets   the blank nodes carrying new values
         * @param clears the fields whose values go
         */
        public Update {
            sets = List.copyOf(sets);
            clears = List.copyOf(clears);
        }
    }

    /**
     * Adds a value or a new child to a multi-valued field.
     *
     * @param object the resource
     * @param field  the field
     * @param value  the value, or the new child as a blank node
     */
    public record AddTo(IRI object, IRI field, RDFTerm value) implements Activity {
    }

    /**
     * Removes a value, or the child at a position, from a multi-valued field.
     *
     * @param object   the resource
     * @param field    the field
     * @param value    the value to remove, for a field that does not own its values
     * @param position the position before the document, for a field that owns its children
     */
    public record RemoveFrom(IRI object, IRI field, Optional<RDFTerm> value, OptionalInt position)
            implements Activity {
    }

    /**
     * Replaces or removes values of fields of one owned child in place: the child keeps its name and
     * its position.
     *
     * @param object   the resource
     * @param field    the field that owns the child
     * @param position the position of the child before the document
     * @param sets     the blank nodes carrying new values of the child
     * @param clears   the fields of the child whose values go
     */
    public record UpdateIn(IRI object, IRI field, int position, List<BlankNode> sets, List<IRI> clears)
            implements Activity {

        /**
         * Copies the lists.
         *
         * @param object   the resource
         * @param field    the field that owns the child
         * @param position the position of the child before the document
         * @param sets     the blank nodes carrying new values of the child
         * @param clears   the fields of the child whose values go
         */
        public UpdateIn {
            sets = List.copyOf(sets);
            clears = List.copyOf(clears);
        }
    }

    /**
     * Deletes a resource with everything it owns.
     *
     * @param object the resource
     */
    public record Delete(IRI object) implements Activity {
    }
}
