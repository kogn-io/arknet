// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package io.kogn.resourceengine.resource.application;

import java.time.LocalDate;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.function.Predicate;
import java.util.stream.Collectors;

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
import io.kogn.rdf.terms.vocab.VocabXsd;

import io.kogn.resourceengine.kernel.ResourceIdFactory;
import io.kogn.resourceengine.resource.application.port.in.SubmittedChange;
import io.kogn.resourceengine.resource.application.port.in.SubmittedChange.WrittenText;
import io.kogn.resourceengine.resource.application.port.out.ChildNames;
import io.kogn.resourceengine.resource.application.port.out.ResourceBatch;
import io.kogn.resourceengine.resource.domain.ArkresVocabulary;
import io.kogn.resourceengine.resource.domain.ResourceSchema;
import io.kogn.resourceengine.resource.domain.ResourceSchema.DefaultValue;
import io.kogn.resourceengine.resource.domain.ResourceSchema.FieldGroup;
import io.kogn.resourceengine.resource.domain.ResourceSchema.OwnedField;
import io.kogn.resourceengine.resource.domain.ResourceSchema.StatusField;
import io.kogn.resourceengine.resource.domain.ResourceSchema.Transition;
import io.kogn.resourceengine.resource.domain.ResourceSchema.UniqueKey;
import io.kogn.resourceengine.resource.domain.ResourceSchema.UnorderedPair;
import io.kogn.resourceengine.resource.domain.SubmitRejectedException;
import io.kogn.resourceengine.resource.domain.SubmittedDocument;
import io.kogn.resourceengine.resource.domain.SubmittedDocument.Activity;
import io.kogn.resourceengine.resource.domain.SubmittedDocument.AddTo;
import io.kogn.resourceengine.resource.domain.SubmittedDocument.Create;
import io.kogn.resourceengine.resource.domain.SubmittedDocument.Delete;
import io.kogn.resourceengine.resource.domain.SubmittedDocument.RemoveFrom;
import io.kogn.resourceengine.resource.domain.SubmittedDocument.UpdateIn;
import io.kogn.resourceengine.resource.domain.SubmittedDocument.Update;

/**
 * Applies one {@link SubmittedDocument} inside one {@link ResourceBatch}: computes the slice every
 * touched resource has after the document, then names the writes. One instance serves one attempt.
 *
 * <p><strong>End state first.</strong> All new slices are built before the first write, from the
 * state before the document; the document has no order, so no activity sees the effect of another.
 * Every write is then validated by the shapes together with an asserted context: the slices, after
 * the document, of every resource reachable over the written slice's references. A neighbour
 * asserted by its type alone would activate its own node shape and fail on fields the context does
 * not carry; its real slice passes, and a reference to a resource that does not exist after the
 * document finds no type and fails the shape's {@code sh:class}.</p>
 *
 * <p><strong>Known predicates.</strong> The document writes only fields: a create, an inline child,
 * a set and an add-to name only predicates some property shape gives the node's class or one of its
 * superclasses ({@link ResourceSchema#fields}, the fields {@code describe} lists), besides
 * {@code rdf:type}; an inline value written as a blank node is held to the classes it is typed with,
 * and is rejected if one of them is a class of resources ({@link ResourceSchema#isResourceClass}):
 * every resource is stored under an IRI, never as a blank node inside another one's slice.
 * A literal the document writes to a multilingual field ({@code sh:uniqueLang true}) carries a
 * language tag; a stored literal without one stays and blocks nothing.
 * The shapes are open, so this is checked on the document, not on the stored slice: a stored
 * predicate outside the fields stays, and a clear or a remove-from may still take it away.</p>
 *
 * <p><strong>Delete guard.</strong> A resource is deleted only if no stored edge is left pointing at
 * it: a triple of another resource, or of one of its children, over a property the shapes or the
 * ontology make an edge to the deleted resource's class ({@link ResourceSchema#edgesTo}). An edge
 * whose holder the same document deletes, or whose slice after the document no longer carries it,
 * does not count; an edge the document itself writes, into a created or an updated resource, counts
 * like a stored one, whether or not its shape names a {@code sh:class} the gate would check. The gate cannot catch this itself: it validates what is written, and the holder
 * of the edge is not.</p>
 *
 * <p><strong>Status.</strong> A type whose shapes mark a status field ({@link ResourceSchema#statusField})
 * moves only as its rule data says. A create that writes no status gets the initial one, a create
 * writing another is rejected. An update changes the status only along a declared transition, from
 * the single status before the document to the single status after it; writing the status a resource
 * already has is no change and checks nothing. A transition's conditions are named shapes checked on
 * the changed resource alone, in its state after the document together with the slices it reaches
 * then ({@link ResourceBatch#violations}) - not on a resource merely referenced, and not later: once
 * taken, a transition is not undone by a condition that stops holding. A delete is rejected in a
 * status the field does not name as deletable; a resource stored without status counts as in the
 * initial status there. A type without a status field is not touched by any
 * of this.</p>
 *
 * <p><strong>Before and after.</strong> The gate sees only the state after the document; the rules
 * that compare it with the state before are the engine's. A field group of the status field
 * ({@link FieldGroup}) is checked when the status before the document is none it names as editable:
 * its fields keep every value and take only values in a language none of them carried, and a list it
 * holds keeps every child with its position and values, grows only after the last child, and a kept
 * child takes only text in a language it did not carry. An immutable field
 * ({@link ResourceSchema#immutableFields}) of the resource or a kept child keeps exactly its values.
 * A transition writes its defaults into every field the document does not name for that resource,
 * replacing what the field held, after these checks and before its conditions: the defaults are the
 * rule data's own write, not the document's. A type without such rule data is not touched by any of
 * this.</p>
 *
 * <p><strong>Unique keys.</strong> A resource the document creates, or one whose key fields it
 * changes, is rejected when another resource of the key's type holds the same values in every field
 * of a unique key ({@link ResourceSchema#uniqueKeys}) after the document: a stored one, found over the
 * edges pointing at the target of the key's lookup edge ({@link ResourceBatch#pointingAt}), or one
 * the same document creates or changes. A resource the document deletes holds no key; one without a
 * value in a key field is not compared, and a stored duplicate blocks no write that leaves its key as
 * it is. A key with an unordered pair ({@link ResourceSchema.UnorderedPair}) compares its two pair
 * fields in either order while its when field holds only when values: such a resource holds the key
 * of one holding its pair the other way round, found over the partner of the lookup edge as well, and
 * swapping its pair leaves its key as it is. An end-state shape cannot do this: the gate validates what is written and what it reaches,
 * and the stored resource a new one duplicates is reached by neither.</p>
 *
 * <p><strong>Given IRIs.</strong> A create may name the IRI of its new resource (ADR-77). If the store
 * holds a resource of that IRI, the slice the create would write is compared with the stored one
 * ({@link SliceComparison}): the same content fulfils the create without a write, a revision or a
 * code, any difference rejects the document. A deleted resource holds no slice, so its IRI is free
 * again and the new resource gets a new code.</p>
 *
 * <p><strong>Written texts.</strong> An updated resource's change names the languages the document wrote
 * in each multilingual field and those the field carried before ({@link WrittenTexts}), read from the
 * slices of this attempt; a second run against a new state starts from none of it.</p>
 *
 * <p><strong>Codes and children.</strong> A created resource of a type with a code prefix gets the
 * next free code of that prefix, counted over living resources and codes kept by deleted ones. An
 * owned child is the fragment {@code <resource>#<kind>-<id>} of its resource and keeps that name
 * across every later write that keeps it (ADR-64); positions are renumbered {@code 1..n} on every
 * write that touches the field.</p>
 */
final class DocumentApplication {

    private static final RDF RDF_FACTORY = new SimpleRdf();
    private static final IRI IDENTIFIER = VocabDct.IDENTIFIER;

    private final SubmittedDocument document;
    private final ResourceSchema schema;
    private final ResourceBatch batch;
    private final ResourceIdFactory ids;
    private final LocalDate today;
    private final ReadableGraph source;
    private final Map<BlankNode, IRI> minted = new HashMap<>();
    private final Map<IRI, Graph> after = new LinkedHashMap<>();
    private final Map<IRI, String> codes = new HashMap<>();
    private final Set<IRI> created = new LinkedHashSet<>();
    private final Set<IRI> unchanged = new LinkedHashSet<>();
    private final Set<IRI> deleted = new HashSet<>();
    private final Map<IRI, Set<IRI>> deletedTypes = new HashMap<>();
    private final Map<Set<IRI>, Set<IRI>> fieldsByTypes = new HashMap<>();
    private final Map<Set<IRI>, Set<IRI>> multilingualByTypes = new HashMap<>();
    private final Map<Set<IRI>, Set<IRI>> immutableByTypes = new HashMap<>();
    private final Map<String, Integer> nextNumber = new HashMap<>();
    private final Map<IRI, Transition> transitions = new LinkedHashMap<>();
    private final Map<IRI, Graph> before = new HashMap<>();
    private final Map<IRI, List<WrittenText>> texts = new HashMap<>();
    private final List<String> problems = new ArrayList<>();

    DocumentApplication(final SubmittedDocument document, final ResourceSchema schema, final ResourceBatch batch,
            final ResourceIdFactory ids, final LocalDate today) {
        this.document = document;
        this.schema = schema;
        this.batch = batch;
        this.ids = ids;
        this.today = today;
        this.source = document.graph();
    }

    /**
     * Builds every new slice and names the writes on the batch.
     *
     * @return the changes, created resources first, then the existing ones a create found unchanged, then
     *         updated, then deleted
     */
    List<SubmittedChange> apply() {
        document.creates().forEach(create -> {
            if (create.object() instanceof BlankNode node) {
                minted.put(node, RDF_FACTORY.createIRI(ids.newId().value()));
            }
        });
        for (Create create : document.creates()) {
            IRI subject = create.object() instanceof IRI given ? given : minted.get(create.object());
            Graph slice = createdSlice(create, subject);
            startInInitialStatus(subject, slice);
            if (create.object() instanceof IRI && existsAlready(subject, slice)) {
                continue;
            }
            assignCode(create, subject, slice);
            after.put(subject, slice);
            created.add(subject);
        }
        List<IRI> updated = new ArrayList<>();
        document.changesByObject().forEach((object, activities) -> {
            Graph current = copy(batch.slice(object));
            if (current.isEmpty()) {
                problems.add("the store holds no resource " + object.getIRIString());
                return;
            }
            codeOf(current, object).ifPresent(code -> codes.put(object, code));
            Set<IRI> types = typesOf(current, object);
            Optional<StatusField> status = schema.statusField(types);
            Set<RDFTerm> statusBefore = status.map(field -> values(current, object, field.property()))
                    .orElse(Set.of());
            if (activities.get(0) instanceof Delete) {
                status.ifPresent(field -> rejectDeleteInStatus(object, field, statusBefore));
                deleted.add(object);
                deletedTypes.put(object, types);
                return;
            }
            Graph stored = copy(current);
            before.put(object, stored);
            Graph changed = changedSlice(object, current, activities);
            texts.put(object, new WrittenTexts(source, schema).of(object, stored, changed,
                    batch.childNames(object, stored), activities));
            Optional<Transition> taken = status.flatMap(field -> checkTransition(object, field, statusBefore,
                    values(changed, object, field.property())));
            rejectChangedImmutableFields(stored, changed);
            status.ifPresent(field -> rejectChangesOfFrozenGroups(object, field, statusBefore, stored, changed));
            taken.ifPresent(transition -> writeDefaults(object, changed, transition, activities));
            after.put(object, changed);
            updated.add(object);
        });
        deletedTypes.forEach(this::rejectEdgesLeftPointingAt);
        rejectDuplicateKeys();
        transitions.forEach(this::checkConditions);
        if (!problems.isEmpty()) {
            throw new SubmitRejectedException(String.join("; ", problems));
        }

        List<SubmittedChange> changes = new ArrayList<>();
        for (IRI subject : created) {
            batch.create(subject, codes.get(subject), after.get(subject), context(subject));
            changes.add(new SubmittedChange(SubmittedChange.Kind.CREATED, subject.getIRIString(), codes.get(subject)));
        }
        for (IRI subject : unchanged) {
            changes.add(new SubmittedChange(SubmittedChange.Kind.UNCHANGED, subject.getIRIString(),
                    codes.get(subject)));
        }
        for (IRI subject : updated) {
            batch.update(subject, after.get(subject), context(subject));
            changes.add(new SubmittedChange(SubmittedChange.Kind.UPDATED, subject.getIRIString(), codes.get(subject),
                    texts.get(subject)));
        }
        for (IRI subject : deleted) {
            batch.delete(subject, codes.get(subject));
            changes.add(new SubmittedChange(SubmittedChange.Kind.DELETED, subject.getIRIString(), codes.get(subject)));
        }
        return changes;
    }

    /**
     * Whether the store holds a resource of the IRI a create names. The same content fulfils the
     * create; any other is recorded as a rejection.
     */
    private boolean existsAlready(final IRI subject, final ReadableGraph slice) {
        ReadableGraph stored = batch.slice(subject);
        if (stored.isEmpty()) {
            return false;
        }
        Optional<String> code = codeOf(stored, subject);
        code.ifPresent(assigned -> codes.put(subject, assigned));
        List<String> differences = SliceComparison.differences(schema, subject, stored, slice);
        if (differences.isEmpty()) {
            unchanged.add(subject);
        } else {
            problems.add(code.map(assigned -> assigned + " ").orElse("") + subject.getIRIString()
                    + " exists already and is not the resource this create would write; they differ in "
                    + String.join(", ", differences) + ". A create changes no existing resource: read it, then"
                    + " leave it as it is, change it with " + ArkresVocabulary.UPDATE + ", or name another IRI");
        }
        return true;
    }

    private void assignCode(final Create create, final IRI subject, final Graph slice) {
        create.type().codePrefix().ifPresent(prefix -> {
            String code = prefix + next(prefix);
            codes.put(subject, code);
            slice.add(subject, IDENTIFIER, RDF_FACTORY.createLiteral(code));
        });
    }

    private Graph createdSlice(final Create create, final IRI subject) {
        Graph slice = RDF_FACTORY.createGraph();
        Map<IRI, List<BlankNode>> children = new LinkedHashMap<>();
        Set<IRI> types = typesOf(source, create.object());
        source.stream(create.object(), null, null).forEach(triple -> {
            IRI property = triple.getPredicate();
            if (IDENTIFIER.equals(property)) {
                problems.add("a created resource carries no " + IDENTIFIER.getIRIString()
                        + "; the store assigns its code");
                return;
            }
            if (!known(property, types, "a created resource")) {
                return;
            }
            Optional<OwnedField> owned = schema.ownedField(property);
            if (owned.isEmpty()) {
                rejectUntaggedText(property, types, "a created resource", triple.getObject());
                addValue(slice, subject, property, triple.getObject());
                return;
            }
            if (triple.getObject() instanceof BlankNode child) {
                children.computeIfAbsent(property, key -> new ArrayList<>()).add(child);
            } else {
                problems.add(property.getIRIString() + " owns its children: a created resource writes each new"
                        + " child inline as a blank node, not " + triple.getObject());
            }
        });
        ChildNames fragments = batch.childNames(subject, RDF_FACTORY.createGraph());
        children.forEach((property, nodes) -> {
            OwnedField field = schema.ownedField(property).orElseThrow();
            List<BlankNode> ordered = byRequestedPosition(field, nodes, subject, true);
            Map<Integer, IRI> names = fragments.name(field.childKind(), ordered.size(), Map.of());
            for (int index = 0; index < ordered.size(); index++) {
                addNewChild(slice, subject, field, ordered.get(index), names.get(index + 1), index + 1);
            }
        });
        return slice;
    }

    private Graph changedSlice(final IRI subject, final Graph slice, final List<Activity> activities) {
        Map<IRI, Set<Integer>> removedChildren = new HashMap<>();
        Map<IRI, Set<Integer>> updatedChildren = new HashMap<>();
        Map<IRI, List<BlankNode>> addedChildren = new LinkedHashMap<>();
        rejectConflictingFieldWrites(subject, activities);
        for (Activity activity : activities) {
            switch (activity) {
                case Update update -> applyUpdate(subject, slice, update);
                case AddTo addTo -> applyAddTo(subject, slice, addTo, addedChildren);
                case RemoveFrom removeFrom -> applyRemoveFrom(subject, slice, removeFrom, removedChildren);
                case UpdateIn updateIn -> applyUpdateIn(subject, slice, updateIn, updatedChildren);
                default -> problems.add(subject.getIRIString() + " is deleted and changed in the same document");
            }
        }
        updatedChildren.forEach((property, positions) -> positions.stream()
                .filter(position -> removedChildren.getOrDefault(property, Set.of()).contains(position)).sorted()
                .forEach(position -> problems.add("the child at position " + position + " of "
                        + property.getIRIString() + " of " + subject.getIRIString() + " is changed and removed in"
                        + " the same document")));
        Set<IRI> touched = new HashSet<>(removedChildren.keySet());
        touched.addAll(addedChildren.keySet());
        if (!touched.isEmpty()) {
            ChildNames fragments = batch.childNames(subject, copy(slice));
            touched.forEach(property -> reorder(subject, slice, schema.ownedField(property).orElseThrow(), fragments,
                    removedChildren.getOrDefault(property, Set.of()), addedChildren.getOrDefault(property, List.of())));
        }
        return slice;
    }

    /**
     * Rejects two activities on one field of one resource whose result would depend on the order they
     * are applied in - the document has none. Independent are only: sets of distinct languages, and
     * add-to/remove-from of distinct values of a list. A clear, a set without language tag, or a list
     * change next to any other write of the same field is a contradiction.
     */
    private void rejectConflictingFieldWrites(final IRI subject, final List<Activity> activities) {
        Map<IRI, List<String>> writesByField = new LinkedHashMap<>();
        for (Activity activity : activities) {
            switch (activity) {
                case Update update -> collectWrites(update.sets(), update.clears(), writesByField);
                case AddTo addTo when schema.ownedField(addTo.field()).isEmpty() -> writesByField
                        .computeIfAbsent(addTo.field(), key -> new ArrayList<>()).add("list " + addTo.value());
                case RemoveFrom removeFrom when removeFrom.value().isPresent() -> writesByField
                        .computeIfAbsent(removeFrom.field(), key -> new ArrayList<>())
                        .add("list " + removeFrom.value().get());
                default -> {
                }
            }
        }
        rejectContradictions(subject.getIRIString(), writesByField);
    }

    /** Collects the writes of sets and clears on one node, by field, as {@link #rejectContradictions} reads them. */
    private void collectWrites(final List<BlankNode> sets, final List<IRI> clears,
            final Map<IRI, List<String>> writesByField) {
        clears.forEach(field -> writesByField.computeIfAbsent(field, key -> new ArrayList<>()).add("clear"));
        for (BlankNode values : sets) {
            Map<IRI, Set<String>> languages = new LinkedHashMap<>();
            source.stream(values, null, null).forEach(triple -> languages
                    .computeIfAbsent(triple.getPredicate(), key -> new HashSet<>())
                    .add(languageOf(triple.getObject()).map(tag -> "set@" + tag).orElse("set")));
            languages.forEach((field, tags) -> writesByField.computeIfAbsent(field, key -> new ArrayList<>())
                    .addAll(tags.contains("set") ? Set.of("set") : tags));
        }
    }

    private void rejectContradictions(final String node, final Map<IRI, List<String>> writesByField) {
        writesByField.forEach((field, writes) -> {
            Set<String> kinds = new HashSet<>();
            writes.forEach(write -> kinds.add(write.startsWith("set@") ? "set@" : write.startsWith("list ")
                    ? "list" : write));
            boolean repeated = new HashSet<>(writes).size() < writes.size() && !kinds.equals(Set.of("clear"));
            if (kinds.size() > 1 || repeated) {
                problems.add("the activities on " + field.getIRIString() + " of " + node
                        + " contradict each other: a document has no order, so a field takes either one clear, or"
                        + " one set without language tag, or sets of distinct languages, or changes of distinct"
                        + " list values");
            }
        });
    }

    private void applyUpdate(final IRI subject, final Graph slice, final Update update) {
        applySetsAndClears(subject, slice, update.sets(), update.clears(), field -> writable(subject, field));
    }

    /**
     * Changes the child an update-in names in place: its name and position stay, and only the fields
     * the activity sets or clears change, a language-tagged value replacing only its own language.
     */
    private void applyUpdateIn(final IRI subject, final Graph slice, final UpdateIn updateIn,
            final Map<IRI, Set<Integer>> updatedChildren) {
        OwnedField field = schema.ownedField(updateIn.field()).orElseThrow();
        if (!updatedChildren.computeIfAbsent(field.property(), key -> new HashSet<>()).add(updateIn.position())) {
            problems.add("more than one update-in names the child at position " + updateIn.position() + " of "
                    + field.property().getIRIString() + " of " + subject.getIRIString() + "; one update-in"
                    + " carries every set and clear of a child");
            return;
        }
        IRI child = batch.childNames(subject, copy(slice))
                .storedByPosition(field.property(), field.orderedBy()).get(updateIn.position());
        if (child == null) {
            problems.add(subject.getIRIString() + " holds no child at position " + updateIn.position() + " of "
                    + field.property().getIRIString());
            return;
        }
        Map<IRI, List<String>> writesByField = new LinkedHashMap<>();
        collectWrites(updateIn.sets(), updateIn.clears(), writesByField);
        rejectContradictions(child.getIRIString(), writesByField);
        applySetsAndClears(child, slice, updateIn.sets(), updateIn.clears(),
                property -> writableOnChild(child, field, property));
    }

    private void applySetsAndClears(final IRI subject, final Graph slice, final List<BlankNode> sets,
            final List<IRI> clears, final Predicate<IRI> writable) {
        for (IRI field : clears) {
            if (writable.test(field)) {
                removeValues(slice, subject, field, object -> true);
            }
        }
        for (BlankNode values : sets) {
            Map<IRI, List<RDFTerm>> byField = new LinkedHashMap<>();
            source.stream(values, null, null)
                    .forEach(triple -> byField.computeIfAbsent(triple.getPredicate(), key -> new ArrayList<>())
                            .add(triple.getObject()));
            byField.forEach((field, newValues) -> {
                if (!writable.test(field) || !known(field, typesOf(slice, subject), subject.getIRIString())) {
                    return;
                }
                Set<Optional<String>> languages = new HashSet<>();
                newValues.forEach(value -> languages.add(languageOf(value)));
                for (Optional<String> language : languages) {
                    removeValues(slice, subject, field, old -> language.isEmpty()
                            || language.equals(languageOf(old)));
                }
                Set<IRI> types = typesOf(slice, subject);
                newValues.forEach(value -> rejectUntaggedText(field, types, subject.getIRIString(), value));
                newValues.forEach(value -> addValue(slice, subject, field, value));
            });
        }
    }

    private void applyAddTo(final IRI subject, final Graph slice, final AddTo addTo,
            final Map<IRI, List<BlankNode>> addedChildren) {
        if (schema.ownedField(addTo.field()).isPresent()) {
            if (addTo.value() instanceof BlankNode child && !minted.containsKey(child)) {
                addedChildren.computeIfAbsent(addTo.field(), key -> new ArrayList<>()).add(child);
            } else {
                problems.add(addTo.field().getIRIString() + " owns its children: an add-to writes the new child"
                        + " inline as a blank node, not " + addTo.value());
            }
            return;
        }
        if (!writable(subject, addTo.field())
                || !known(addTo.field(), typesOf(slice, subject), subject.getIRIString())) {
            return;
        }
        RDFTerm value = resolve(addTo.value());
        if (slice.contains(RDF_FACTORY.createTriple(subject, addTo.field(), value))) {
            problems.add(subject.getIRIString() + " already holds " + value + " in " + addTo.field().getIRIString());
            return;
        }
        rejectUntaggedText(addTo.field(), typesOf(slice, subject), subject.getIRIString(), addTo.value());
        addValue(slice, subject, addTo.field(), addTo.value());
    }

    private void applyRemoveFrom(final IRI subject, final Graph slice, final RemoveFrom removeFrom,
            final Map<IRI, Set<Integer>> removedChildren) {
        if (removeFrom.position().isPresent()) {
            if (!removedChildren.computeIfAbsent(removeFrom.field(), key -> new HashSet<>())
                    .add(removeFrom.position().getAsInt())) {
                problems.add("two remove-from activities name position " + removeFrom.position().getAsInt()
                        + " of " + removeFrom.field().getIRIString() + " of " + subject.getIRIString());
            }
            return;
        }
        if (!writable(subject, removeFrom.field())) {
            return;
        }
        RDFTerm value = resolve(removeFrom.value().orElseThrow());
        if (!slice.contains(RDF_FACTORY.createTriple(subject, removeFrom.field(), value))) {
            problems.add(subject.getIRIString() + " holds no " + value + " in " + removeFrom.field().getIRIString());
            return;
        }
        removeValues(slice, subject, removeFrom.field(), value::equals);
    }

    private void reorder(final IRI subject, final Graph slice, final OwnedField field, final ChildNames fragments,
            final Set<Integer> removed, final List<BlankNode> added) {
        Map<Integer, IRI> stored = new TreeMap<>(fragments.storedByPosition(field.property(), field.orderedBy()));
        removed.stream().filter(position -> !stored.containsKey(position)).forEach(position -> problems.add(
                subject.getIRIString() + " holds no child at position " + position + " of "
                        + field.property().getIRIString()));
        List<Integer> keptPositions = stored.keySet().stream().filter(position -> !removed.contains(position)).toList();
        List<Object> order = new ArrayList<>(keptPositions);
        for (BlankNode child : byRequestedPosition(field, added, subject, false)) {
            OptionalInt requested = requestedPosition(field, child);
            int index = requested.isPresent() ? Math.min(requested.getAsInt() - 1, order.size()) : order.size();
            order.add(index, child);
        }
        Map<Integer, Integer> newPositionOf = new HashMap<>();
        for (int index = 0; index < order.size(); index++) {
            if (order.get(index) instanceof Integer storedPosition) {
                newPositionOf.put(storedPosition, index + 1);
            }
        }
        Map<Integer, IRI> kept = fragments.carried(field.property(), field.orderedBy(),
                storedPosition -> newPositionOf.containsKey(storedPosition)
                        ? OptionalInt.of(newPositionOf.get(storedPosition)) : OptionalInt.empty());
        Map<Integer, IRI> names = fragments.name(field.childKind(), order.size(), kept);

        stored.forEach((storedPosition, child) -> {
            if (removed.contains(storedPosition)) {
                removeChild(slice, child);
                removeValues(slice, subject, field.property(), child::equals);
            }
        });
        kept.forEach((position, child) -> setPosition(slice, child, field, position));
        for (int index = 0; index < order.size(); index++) {
            if (order.get(index) instanceof BlankNode child) {
                addNewChild(slice, subject, field, child, names.get(index + 1), index + 1);
            }
        }
    }

    private void addNewChild(final Graph slice, final IRI subject, final OwnedField field, final BlankNode child,
            final IRI name, final int position) {
        slice.add(subject, field.property(), name);
        source.stream(child, VocabRdf.TYPE, null).map(Triple::getObject)
                .filter(type -> !field.childClass().equals(type))
                .forEach(type -> problems.add("a child in " + field.property().getIRIString() + " is a "
                        + field.childClass().getIRIString() + " and nothing else, not " + type));
        Set<IRI> childTypes = Set.of(field.childClass());
        source.stream(child, null, null).forEach(triple -> {
            IRI property = triple.getPredicate();
            if (!property.equals(field.orderedBy()) && !VocabRdf.TYPE.equals(property)
                    && known(property, childTypes, "a new child in " + field.property().getIRIString())) {
                rejectUntaggedText(property, childTypes, "a new child in " + field.property().getIRIString(),
                        triple.getObject());
                addValue(slice, name, property, triple.getObject());
            }
        });
        slice.add(name, VocabRdf.TYPE, field.childClass());
        setPosition(slice, name, field, position);
    }

    private void setPosition(final Graph slice, final IRI child, final OwnedField field, final int position) {
        removeValues(slice, child, field.orderedBy(), object -> true);
        slice.add(child, field.orderedBy(), RDF_FACTORY.createLiteral(Integer.toString(position), VocabXsd.INTEGER));
    }

    private static void removeChild(final Graph slice, final IRI child) {
        List<Triple> triples = slice.stream(child, null, null).toList();
        triples.forEach(triple -> {
            slice.remove(triple);
            if (triple.getObject() instanceof BlankNode node) {
                removeBlankNodeClosure(slice, node);
            }
        });
    }

    private List<BlankNode> byRequestedPosition(final OwnedField field, final List<BlankNode> children,
            final IRI subject, final boolean required) {
        Set<Integer> seen = new HashSet<>();
        for (BlankNode child : children) {
            OptionalInt position = requestedPosition(field, child);
            if (position.isEmpty() && required) {
                problems.add("every new child in " + field.property().getIRIString() + " of a created resource"
                        + " carries its position as " + field.orderedBy().getIRIString() + " (1, 2, ...)");
            }
            if (position.isPresent() && !seen.add(position.getAsInt())) {
                problems.add("two new children in " + field.property().getIRIString() + " of "
                        + subject.getIRIString() + " ask for position " + position.getAsInt());
            }
        }
        return children.stream()
                .sorted(Comparator.comparingInt(child -> requestedPosition(field, child).orElse(Integer.MAX_VALUE)))
                .toList();
    }

    private OptionalInt requestedPosition(final OwnedField field, final BlankNode child) {
        return source.stream(child, field.orderedBy(), null).map(Triple::getObject)
                .map(SubmittedDocument::positionOf).filter(OptionalInt::isPresent).findFirst()
                .orElse(OptionalInt.empty());
    }

    private boolean writable(final IRI subject, final IRI field) {
        if (VocabRdf.TYPE.equals(field) || IDENTIFIER.equals(field)) {
            problems.add(field.getIRIString() + " of " + subject.getIRIString()
                    + " is not changed by an activity: the type stays, the store assigns the code");
            return false;
        }
        if (schema.ownedField(field).isPresent()) {
            problems.add(field.getIRIString() + " owns its children: change it with " + ArkresVocabulary.ADD_TO
                    + " and " + ArkresVocabulary.REMOVE_FROM + ", not with an update");
            return false;
        }
        return true;
    }

    /**
     * Whether an update-in may write {@code property} of {@code child}: not its type, not its
     * position - the engine numbers a list, and a child moves by removing it and adding a new one -
     * and nothing a resource may not write either. Records the rejection otherwise.
     */
    private boolean writableOnChild(final IRI child, final OwnedField field, final IRI property) {
        if (field.orderedBy().equals(property)) {
            problems.add(property.getIRIString() + " of " + child.getIRIString() + " is not changed by an"
                    + " update-in: the engine numbers the positions of " + field.property().getIRIString()
                    + "; a child moves by removing it and adding a new one at the position it asks for");
            return false;
        }
        return writable(child, property);
    }

    private void addValue(final Graph slice, final BlankNodeOrIRI subject, final IRI property, final RDFTerm value) {
        RDFTerm resolved = resolve(value);
        slice.add(subject, property, resolved);
        if (value instanceof BlankNode node && !minted.containsKey(node)) {
            Set<IRI> types = typesOf(source, node);
            types.stream().filter(schema::isResourceClass).sorted(Comparator.comparing(IRI::getIRIString))
                    .forEach(type -> problems.add("a blank node written inline as the value of "
                            + property.getIRIString() + " is typed " + type.getIRIString() + ", a class of"
                            + " resources: a resource is stored under its own IRI, so write it with its own "
                            + ArkresVocabulary.CREATE + " in the same document and name that create's blank node"
                            + " as the value, or name an existing resource by its IRI or code"));
            source.stream(node, null, null)
                    .filter(triple -> known(triple.getPredicate(), types,
                            "a blank node written inline as the value of " + property.getIRIString()))
                    .forEach(triple -> {
                        rejectUntaggedText(triple.getPredicate(), types,
                                "a blank node written inline as the value of " + property.getIRIString(),
                                triple.getObject());
                        addValue(slice, node, triple.getPredicate(), triple.getObject());
                    });
        }
    }

    /**
     * Records a rejection when {@code value} is a literal without a language tag written to a
     * multilingual field of a node typed with {@code types} ({@link ResourceSchema#multilingualFields}).
     * Checked on the document only, like the known fields: a stored literal without a tag stays and
     * blocks nothing.
     */
    private void rejectUntaggedText(final IRI property, final Set<IRI> types, final String node,
            final RDFTerm value) {
        if (value instanceof Literal literal && literal.getLanguageTag().isEmpty()
                && multilingualByTypes.computeIfAbsent(types, schema::multilingualFields).contains(property)) {
            problems.add(property.getIRIString() + " of " + node + " is text in a language: write each value"
                    + " with a language tag, such as \"" + literal.getLexicalForm() + "\"@en, not without one");
        }
    }

    /**
     * Whether a document may write {@code property} on a node typed with {@code types}: it is
     * {@code rdf:type} or a field a shape gives one of the types or a superclass. Records the
     * rejection otherwise.
     */
    private boolean known(final IRI property, final Set<IRI> types, final String node) {
        if (VocabRdf.TYPE.equals(property)
                || fieldsByTypes.computeIfAbsent(types, schema::fields).contains(property)) {
            return true;
        }
        problems.add(property.getIRIString() + " is no field of " + node + " typed "
                + types.stream().map(IRI::getIRIString).sorted().toList() + ": no shape of those classes or"
                + " their superclasses names it, so a document does not write it; describe lists the fields,"
                + " and a stored value outside them can still be cleared");
        return false;
    }

    /**
     * Gives a created resource of a type with a status field the initial status, and rejects a
     * create that writes another one.
     */
    private void startInInitialStatus(final IRI subject, final Graph slice) {
        schema.statusField(typesOf(slice, subject)).ifPresent(field -> {
            Set<RDFTerm> written = values(slice, subject, field.property());
            if (written.isEmpty()) {
                slice.add(subject, field.property(), field.initial());
                return;
            }
            if (!written.equals(Set.of(field.initial()))) {
                problems.add("a created resource starts in the status " + field.initial() + " of "
                        + field.property().getIRIString() + ", not " + sorted(written) + ": leave the status out or"
                        + " write that one, and change it later with an update along an "
                        + ArkresVocabulary.TRANSITION + " the status field declares");
            }
        });
    }

    /**
     * Records the transition an update takes, or rejects a status change no transition allows. The
     * same status before and after is no change; a resource stored without a status takes the
     * initial status first.
     */
    private Optional<Transition> checkTransition(final IRI subject, final StatusField field,
            final Set<RDFTerm> before, final Set<RDFTerm> after) {
        if (before.equals(after)) {
            return Optional.empty();
        }
        String status = field.property().getIRIString() + " of " + subject.getIRIString();
        if (after.size() != 1) {
            problems.add(status + " is its status and holds exactly one value after the document, not "
                    + sorted(after) + "; change it with a set of the new status");
            return Optional.empty();
        }
        RDFTerm to = after.iterator().next();
        if (before.isEmpty()) {
            if (!to.equals(field.initial())) {
                problems.add(status + " holds no status yet, so it takes the initial status " + field.initial()
                        + " first, not " + to);
            }
            return Optional.empty();
        }
        RDFTerm from = before.size() == 1 ? before.iterator().next() : null;
        Optional<Transition> transition = from == null ? Optional.empty() : field.transition(from, to);
        if (transition.isEmpty()) {
            List<String> reachable = field.transitions().stream()
                    .filter(candidate -> candidate.from().equals(from))
                    .map(candidate -> candidate.to().toString())
                    .sorted()
                    .toList();
            problems.add(status + " does not change from " + sorted(before) + " to " + to + ": no "
                    + ArkresVocabulary.TRANSITION + " of the status field allows it; from this status it leads to "
                    + (reachable.isEmpty() ? "no other status" : String.join(", ", reachable)));
            return Optional.empty();
        }
        if (!transition.get().conditions().isEmpty()) {
            transitions.put(subject, transition.get());
        }
        return transition;
    }

    /**
     * Rejects every change of an immutable field of the resource or of a child it keeps: the values
     * after the document are exactly those before it, none added, none removed.
     */
    private void rejectChangedImmutableFields(final ReadableGraph before, final ReadableGraph after) {
        before.stream().map(Triple::getSubject).filter(IRI.class::isInstance).map(IRI.class::cast).distinct()
                .forEach(node -> {
                    Set<IRI> types = typesOf(before, node);
                    if (types.isEmpty() || typesOf(after, node).isEmpty()) {
                        return;
                    }
                    for (IRI field : immutableByTypes.computeIfAbsent(types, schema::immutableFields)) {
                        Set<RDFTerm> was = values(before, node, field);
                        Set<RDFTerm> now = values(after, node, field);
                        if (!was.equals(now)) {
                            problems.add(field.getIRIString() + " of " + node.getIRIString()
                                    + " keeps the values its create wrote (" + ArkresVocabulary.IMMUTABLE
                                    + "): it holds " + sorted(was) + ", and the document would leave " + sorted(now));
                        }
                    }
                });
    }

    /**
     * Rejects the changes of every field group the status before the document does not name as
     * editable, beyond what a group takes outside those statuses: values in a language new to the
     * group, new children after the last, and text in a language new to a kept child. A resource
     * stored without status counts as in the initial status; one holding two counts as in none.
     */
    private void rejectChangesOfFrozenGroups(final IRI subject, final StatusField field,
            final Set<RDFTerm> statusBefore, final ReadableGraph before, final ReadableGraph after) {
        Set<RDFTerm> current = statusBefore.isEmpty() ? Set.of(field.initial()) : statusBefore;
        for (FieldGroup group : field.groups()) {
            if (current.size() == 1 && group.editableIn(current.iterator().next())) {
                continue;
            }
            List<String> changes = new ArrayList<>();
            List<IRI> plain = group.fields().stream().filter(property -> schema.ownedField(property).isEmpty())
                    .toList();
            List<Triple> held = plain.stream().flatMap(property -> before.stream(subject, property, null)).toList();
            List<Triple> kept = plain.stream().flatMap(property -> after.stream(subject, property, null)).toList();
            Set<String> groupLanguages = languages(held);
            changes.addAll(grownOnly(held, kept, before, after, groupLanguages));
            group.fields().stream().filter(property -> schema.ownedField(property).isPresent())
                    .forEach(property -> before.stream(subject, property, null).map(Triple::getObject)
                            .filter(IRI.class::isInstance).map(IRI.class::cast)
                            .forEach(child -> {
                                if (!after.contains(RDF_FACTORY.createTriple(subject, property, child))) {
                                    changes.add("removes the child " + child.getIRIString() + " from "
                                            + property.getIRIString());
                                    return;
                                }
                                List<Triple> childBefore = before.stream(child, null, null).toList();
                                changes.addAll(grownOnly(childBefore, after.stream(child, null, null).toList(),
                                        before, after, languages(childBefore)));
                            }));
            if (!changes.isEmpty()) {
                problems.add(subject.getIRIString() + " is in the status " + sorted(current) + ", in which its fields "
                        + group.fields().stream().map(IRI::getIRIString).sorted().toList() + " only grow ("
                        + ArkresVocabulary.FIELD_GROUP + ", " + ArkresVocabulary.EDITABLE_IN + " "
                        + sorted(group.editable()) + "): they keep every value and take only values in a language"
                        + " none of them carries yet (they carry " + new TreeSet<>(groupLanguages) + "), and a list"
                        + " keeps every child with its position and values, takes new children after the last one,"
                        + " and a kept child takes only text in a language that child does not carry yet; the"
                        + " document " + String.join("; ", changes));
            }
        }
    }

    /**
     * The changes from {@code was} to {@code now} beyond growth: a triple removed, or one added that
     * is no literal in a language outside {@code languages}.
     */
    private static List<String> grownOnly(final List<Triple> was, final List<Triple> now, final ReadableGraph before,
            final ReadableGraph after, final Set<String> languages) {
        List<String> changes = new ArrayList<>();
        was.stream().filter(triple -> !after.contains(triple)).forEach(triple -> changes.add("removes "
                + triple.getObject() + " from " + triple.getPredicate().getIRIString() + " of "
                + triple.getSubject()));
        now.stream().filter(triple -> !before.contains(triple))
                .filter(triple -> languageOf(triple.getObject()).map(tag -> languages.contains(normalized(tag)))
                        .orElse(true))
                .forEach(triple -> changes.add("adds " + triple.getObject() + " to "
                        + triple.getPredicate().getIRIString() + " of " + triple.getSubject()));
        return changes;
    }

    private static Set<String> languages(final List<Triple> triples) {
        return triples.stream().map(Triple::getObject).map(DocumentApplication::languageOf).flatMap(Optional::stream)
                .map(DocumentApplication::normalized).collect(Collectors.toUnmodifiableSet());
    }

    private static String normalized(final String languageTag) {
        return languageTag.toLowerCase(Locale.ROOT);
    }

    /**
     * Writes the defaults of a transition into every field the document names nowhere for the
     * resource, replacing what the field held.
     */
    private void writeDefaults(final IRI subject, final Graph slice, final Transition transition,
            final List<Activity> activities) {
        Set<IRI> named = namedFields(activities);
        for (DefaultValue value : transition.defaults()) {
            if (named.contains(value.field())) {
                continue;
            }
            removeValues(slice, subject, value.field(), object -> true);
            slice.add(subject, value.field(), value.today()
                    ? RDF_FACTORY.createLiteral(today.toString(), VocabXsd.DATE) : value.value());
        }
    }

    /** The fields the activities on one resource name: cleared, set, added to or removed from. */
    private Set<IRI> namedFields(final List<Activity> activities) {
        Set<IRI> named = new HashSet<>();
        for (Activity activity : activities) {
            switch (activity) {
                case Update update -> {
                    named.addAll(update.clears());
                    update.sets().forEach(values -> source.stream(values, null, null)
                            .forEach(triple -> named.add(triple.getPredicate())));
                }
                case AddTo addTo -> named.add(addTo.field());
                case RemoveFrom removeFrom -> named.add(removeFrom.field());
                case UpdateIn updateIn -> named.add(updateIn.field());
                default -> {
                }
            }
        }
        return named;
    }

    /**
     * Checks the conditions of a transition on the changed resource, in its state after the document
     * together with every slice it reaches then.
     */
    private void checkConditions(final IRI subject, final Transition transition) {
        Graph data = copy(after.get(subject));
        context(subject).stream().forEach(data::add);
        for (IRI condition : transition.conditions()) {
            List<String> violations = batch.violations(condition, subject, data);
            if (!violations.isEmpty()) {
                problems.add(subject.getIRIString() + " does not change its status from " + transition.from() + " to "
                        + transition.to() + ": the condition " + condition.getIRIString() + " of that "
                        + ArkresVocabulary.TRANSITION + " does not hold after the document: "
                        + String.join("; ", violations));
            }
        }
    }

    /**
     * Rejects the delete of a resource whose status the status field does not name as deletable. A
     * resource stored without status counts as in the initial status, as for an update.
     */
    private void rejectDeleteInStatus(final IRI subject, final StatusField field, final Set<RDFTerm> status) {
        Set<RDFTerm> current = status.isEmpty() ? Set.of(field.initial()) : status;
        if (field.deletable().isEmpty() || current.size() == 1 && field.deletableIn(current.iterator().next())) {
            return;
        }
        String held = status.isEmpty() ? "it holds no status, so it counts as in the initial status "
                + field.initial() + ", which" : "its status " + sorted(status);
        problems.add(subject.getIRIString() + " is not deleted: " + held + " in "
                + field.property().getIRIString() + " is none of the statuses it may be deleted in ("
                + ArkresVocabulary.DELETABLE_IN + "): " + sorted(field.deletable()));
    }

    /**
     * Records a rejection for every resource the document creates, or whose key fields it changes,
     * that holds the same values in every field of a unique key as another resource of the key's
     * type after the document - in a key with an unordered pair, compared as {@link ComparedKey}. A
     * pair the document writes both of is reported once.
     */
    private void rejectDuplicateKeys() {
        Set<Set<IRI>> reported = new HashSet<>();
        after.forEach((subject, slice) -> {
            for (UniqueKey key : schema.uniqueKeys(typesOf(slice, subject))) {
                Map<IRI, Set<RDFTerm>> values = keyValues(slice, subject, key);
                if (values.isEmpty()) {
                    continue;
                }
                ComparedKey compared = ComparedKey.of(key, values);
                if (before.containsKey(subject)
                        && compared.equals(ComparedKey.of(key, keyValues(before.get(subject), subject, key)))) {
                    continue;
                }
                for (IRI other : keyCandidates(subject, key, values, compared.unordered())) {
                    ReadableGraph state = stateAfter(other);
                    boolean sameType = typesOf(state, other).stream()
                            .anyMatch(type -> schema.superclasses(type).contains(key.type()));
                    Map<IRI, Set<RDFTerm>> otherValues = keyValues(state, other, key);
                    if (sameType && !otherValues.isEmpty() && compared.equals(ComparedKey.of(key, otherValues))
                            && reported.add(Set.of(subject, other))) {
                        problems.add(written(subject) + " is not written: " + named(other, state)
                                + " already holds the same " + key.fields().stream().map(IRI::getIRIString)
                                        .collect(Collectors.joining(", "))
                                + swapped(key, values, otherValues)
                                + " (" + ArkresVocabulary.UNIQUE_KEY + " of " + key.type().getIRIString() + "): "
                                + key.fields().stream().map(field -> sorted(values.get(field)).toString())
                                        .collect(Collectors.joining(", "))
                                + "; change or delete " + named(other, state) + " instead of writing a second one");
                    }
                }
            }
        });
    }

    /**
     * The part of a rejection that says why a resource holding other values in the pair fields holds
     * the same key: the pair fields swapped, and the when field holding only when values. Empty for a
     * resource holding the same values in every field.
     */
    private static String swapped(final UniqueKey key, final Map<IRI, Set<RDFTerm>> values,
            final Map<IRI, Set<RDFTerm>> otherValues) {
        if (values.equals(otherValues)) {
            return "";
        }
        UnorderedPair pair = key.unorderedPair().orElseThrow();
        return " with " + pair.fields().get(0).getIRIString() + " and " + pair.fields().get(1).getIRIString()
                + " swapped, which count as the same in either order because " + pair.whenField().getIRIString()
                + " holds " + sorted(values.get(pair.whenField())) + ", one of " + sorted(pair.whenValues()) + " ("
                + ArkresVocabulary.UNORDERED_PAIR + ")";
    }

    /**
     * The values of every field of {@code key}, empty if one of them holds none: such a resource is
     * not compared.
     */
    private static Map<IRI, Set<RDFTerm>> keyValues(final ReadableGraph slice, final IRI subject, final UniqueKey key) {
        Map<IRI, Set<RDFTerm>> values = new HashMap<>();
        for (IRI field : key.fields()) {
            Set<RDFTerm> held = values(slice, subject, field);
            if (held.isEmpty()) {
                return Map.of();
            }
            values.put(field, held);
        }
        return values;
    }

    /**
     * The resources that may hold the same key as {@code subject}: every other resource the document
     * creates or changes, and every stored resource holding an edge over the key's lookup edge to a
     * resource {@code subject} holds one to. When the pair fields of {@code subject} are compared
     * unordered and the lookup edge is one of them, a stored resource holding an edge over the other
     * pair field to such a resource as well: it may hold the pair the other way round.
     */
    private Set<IRI> keyCandidates(final IRI subject, final UniqueKey key, final Map<IRI, Set<RDFTerm>> values,
            final boolean unordered) {
        Set<IRI> candidates = new LinkedHashSet<>(after.keySet());
        List<IRI> edges = new ArrayList<>(List.of(key.lookupEdge()));
        if (unordered) {
            key.partnerOf(key.lookupEdge()).ifPresent(edges::add);
        }
        values.get(key.lookupEdge()).stream().filter(IRI.class::isInstance).map(IRI.class::cast)
                .forEach(target -> {
                    ReadableGraph pointing = batch.pointingAt(target);
                    edges.forEach(edge -> pointing.stream(null, edge, target)
                            .map(Triple::getSubject)
                            .filter(IRI.class::isInstance)
                            .map(IRI.class::cast)
                            .filter(holder -> resourceOf(holder).equals(holder))
                            .forEach(candidates::add));
                });
        candidates.remove(subject);
        return candidates;
    }

    /**
     * The values of a unique key as two resources are compared: every field in its order, except that
     * the two fields of an unordered pair become one unordered pair of value sets when the condition
     * of the pair holds. Two resources hold the same key exactly when their compared keys are equal;
     * swapping the pair fields of a resource meeting the condition leaves its compared key as it is.
     *
     * @param ordered   the values of the fields compared in their order
     * @param unordered whether the pair fields are compared unordered
     * @param pair      the value sets of the two pair fields, empty when they are compared in order
     */
    private record ComparedKey(Map<IRI, Set<RDFTerm>> ordered, boolean unordered, Set<Set<RDFTerm>> pair) {

        static ComparedKey of(final UniqueKey key, final Map<IRI, Set<RDFTerm>> values) {
            Optional<UnorderedPair> pair = key.unorderedPair().filter(unordered -> unordered.holdsFor(values));
            if (pair.isEmpty()) {
                return new ComparedKey(Map.copyOf(values), false, Set.of());
            }
            Map<IRI, Set<RDFTerm>> ordered = new HashMap<>(values);
            pair.get().fields().forEach(ordered::remove);
            return new ComparedKey(Map.copyOf(ordered), true, Set.copyOf(pair.get().fields().stream()
                    .map(field -> values.getOrDefault(field, Set.of())).toList()));
        }
    }

    /** Names a resource the document writes: its code if it has one, and its IRI. */
    private String written(final IRI subject) {
        String code = codes.containsKey(subject) ? codes.get(subject) + " " : "";
        String created = this.created.contains(subject) ? " (created by this document)" : "";
        return code + subject.getIRIString() + created;
    }

    /** Names another resource: its code if it has one, and its IRI. */
    private String named(final IRI resource, final ReadableGraph state) {
        if (after.containsKey(resource)) {
            return written(resource);
        }
        return codeOf(state, resource).map(code -> code + " ").orElse("") + resource.getIRIString();
    }

    private static Set<RDFTerm> values(final ReadableGraph slice, final IRI subject, final IRI property) {
        return slice.stream(subject, property, null).map(Triple::getObject).collect(Collectors.toUnmodifiableSet());
    }

    private static List<String> sorted(final Set<RDFTerm> terms) {
        return terms.stream().map(RDFTerm::toString).sorted().toList();
    }

    /**
     * Records a rejection for every edge left pointing at {@code target} after the document: a stored
     * edge to its class whose holder is neither deleted nor rid of it by the same document, and an
     * edge to its class the same document writes into a created or an updated resource.
     */
    private void rejectEdgesLeftPointingAt(final IRI target, final Set<IRI> types) {
        Set<IRI> edges = schema.edgesTo(types);
        Map<String, Set<String>> predicatesByHolder = new TreeMap<>();
        batch.pointingAt(target).stream()
                .filter(edge -> edges.contains(edge.getPredicate()))
                .filter(edge -> !(edge.getSubject() instanceof IRI holder) || leftAfter(edge, holder, target))
                .forEach(edge -> predicatesByHolder.computeIfAbsent(edge.getSubject() instanceof IRI holder
                        ? holder.getIRIString() : "a stored blank node", key -> new TreeSet<>())
                        .add(edge.getPredicate().getIRIString()));
        after.forEach((resource, slice) -> slice.stream(null, null, target)
                .filter(edge -> edges.contains(edge.getPredicate()))
                .forEach(edge -> predicatesByHolder.computeIfAbsent(holderOf(edge, resource), key -> new TreeSet<>())
                        .add(edge.getPredicate().getIRIString())));
        predicatesByHolder.forEach((holder, predicates) -> problems.add(target.getIRIString() + " is not deleted: "
                + holder + " still points at it over " + String.join(", ", predicates)
                + "; delete that resource or remove the edge in the same document, or keep "
                + target.getIRIString()));
    }

    /**
     * A stored edge counts if the resource holding it, or holding the child that does, is not the
     * deleted resource and still carries the edge after the document; a resource the document
     * deletes carries nothing after it.
     */
    private boolean leftAfter(final Triple edge, final IRI holder, final IRI target) {
        IRI resource = resourceOf(holder);
        return !resource.equals(target) && stateAfter(resource).contains(edge);
    }

    /** Names the holder of an edge in a slice the document writes: the node, or its resource. */
    private String holderOf(final Triple edge, final IRI resource) {
        String created = this.created.contains(resource) ? " (created by this document)" : "";
        return edge.getSubject() instanceof IRI holder ? holder.getIRIString() + created
                : "a blank node of " + resource.getIRIString() + created;
    }

    private static Set<IRI> typesOf(final ReadableGraph graph, final BlankNodeOrIRI node) {
        return graph.stream(node, VocabRdf.TYPE, null).map(Triple::getObject)
                .filter(IRI.class::isInstance)
                .map(IRI.class::cast)
                .collect(Collectors.toUnmodifiableSet());
    }

    private RDFTerm resolve(final RDFTerm value) {
        if (value instanceof BlankNode node && minted.containsKey(node)) {
            return minted.get(node);
        }
        return value;
    }

    private static void removeValues(final Graph slice, final BlankNodeOrIRI subject, final IRI property,
            final java.util.function.Predicate<RDFTerm> which) {
        List<Triple> doomed = slice.stream(subject, property, null).filter(triple -> which.test(triple.getObject()))
                .toList();
        doomed.forEach(triple -> {
            slice.remove(triple);
            if (triple.getObject() instanceof BlankNode node) {
                removeBlankNodeClosure(slice, node);
            }
        });
    }

    private static void removeBlankNodeClosure(final Graph slice, final BlankNode node) {
        Deque<BlankNode> pending = new ArrayDeque<>(List.of(node));
        while (!pending.isEmpty()) {
            List<Triple> triples = slice.stream(pending.pop(), null, null).toList();
            triples.forEach(triple -> {
                slice.remove(triple);
                if (triple.getObject() instanceof BlankNode next) {
                    pending.push(next);
                }
            });
        }
    }

    private static Optional<String> languageOf(final RDFTerm term) {
        return term instanceof Literal literal ? literal.getLanguageTag() : Optional.empty();
    }

    private int next(final String prefix) {
        int number = nextNumber.computeIfAbsent(prefix, key -> batch.highestRunningNumber(key)) + 1;
        nextNumber.put(prefix, number);
        return number;
    }

    private static Optional<String> codeOf(final ReadableGraph slice, final IRI subject) {
        return slice.stream(subject, IDENTIFIER, null).map(Triple::getObject).filter(Literal.class::isInstance)
                .map(object -> ((Literal) object).getLexicalForm()).findFirst();
    }

    private ReadableGraph context(final IRI subject) {
        Graph context = RDF_FACTORY.createGraph();
        Set<IRI> seen = new HashSet<>(Set.of(subject));
        Deque<IRI> pending = new ArrayDeque<>(references(after.get(subject), subject));
        while (!pending.isEmpty()) {
            IRI neighbour = resourceOf(pending.pop());
            if (!seen.add(neighbour)) {
                continue;
            }
            ReadableGraph slice = stateAfter(neighbour);
            slice.stream().forEach(context::add);
            pending.addAll(references(slice, neighbour));
        }
        return context;
    }

    private ReadableGraph stateAfter(final IRI resource) {
        if (deleted.contains(resource)) {
            return RDF_FACTORY.createGraph();
        }
        Graph changed = after.get(resource);
        return changed != null ? changed : batch.slice(resource);
    }

    private static List<IRI> references(final ReadableGraph slice, final IRI subject) {
        String ownFragments = subject.getIRIString() + "#";
        return slice.stream()
                .filter(triple -> !VocabRdf.TYPE.equals(triple.getPredicate()))
                .map(Triple::getObject)
                .filter(IRI.class::isInstance)
                .map(IRI.class::cast)
                .filter(object -> !object.equals(subject) && !object.getIRIString().startsWith(ownFragments))
                .distinct()
                .toList();
    }

    private static IRI resourceOf(final IRI iri) {
        int hash = iri.getIRIString().indexOf('#');
        return hash < 0 ? iri : RDF_FACTORY.createIRI(iri.getIRIString().substring(0, hash));
    }

    private static Graph copy(final ReadableGraph graph) {
        Graph copy = RDF_FACTORY.createGraph();
        graph.stream().forEach(copy::add);
        return copy;
    }
}
