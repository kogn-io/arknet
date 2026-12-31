// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package io.kogn.resourceengine.resource.domain;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import io.kogn.rdf.terms.BlankNodeOrIRI;
import io.kogn.rdf.terms.IRI;
import io.kogn.rdf.terms.Literal;
import io.kogn.rdf.terms.RDF;
import io.kogn.rdf.terms.RDFTerm;
import io.kogn.rdf.terms.ReadableGraph;
import io.kogn.rdf.terms.SimpleRdf;
import io.kogn.rdf.terms.Triple;
import io.kogn.rdf.terms.vocab.VocabRdf;
import io.kogn.rdf.terms.vocab.VocabRdfs;

/**
 * What generic resource access knows about the resource types, read at runtime from the rule data
 * the shape files carry ({@code arkres:} annotations, see {@code arknet-resource.ttl}) - never
 * written down in code (ADR-69).
 *
 * <p>Two kinds of facts: which classes are resource types and the prefix of their business codes
 * ({@code arkres:ResourceType}, {@code arkres:codePrefix} on the class), and which fields own their
 * values as children ({@code arkres:childKind}, {@code arkres:orderedBy} on a property shape, the
 * field being the shape's {@code sh:path}). An owned field is identified by its property alone: two
 * property shapes annotating the same property differently are a defect of the rule data and fail
 * construction. So is an owned field whose shapes name no {@code sh:class} for its children, or more
 * than one: the
 * class is what makes a child a focus node of its own node shape, and the engine types every new
 * child with it.</p>
 *
 * <p>Beside the rule data it answers two questions over shapes and ontology together, for any class:
 * its <em>fields</em> - the {@code sh:path} of every property shape of every node shape whose
 * {@code sh:targetClass} is the class or one of its superclasses ({@code rdfs:subClassOf} of the
 * ontology), at any severity; {@code describe} lists exactly these - and the <em>edges</em> pointing
 * at it - every property a property shape constrains to the class or a superclass by
 * {@code sh:class} or by an {@code sh:or} over classes, and every property the ontology gives such a
 * class as {@code rdfs:range}.</p>
 *
 * <p>A third kind of rule data marks the <em>status field</em> of a type: a property shape carrying
 * {@code arkres:initialStatus} makes its {@code sh:path} the status of every class its node shape
 * targets, and of their subclasses. On the same property shape, {@code arkres:transition} names
 * each allowed change ({@code arkres:fromStatus}, {@code arkres:toStatus}, any number of
 * {@code arkres:condition} shapes, each a named shape) and {@code arkres:deletableIn} each status a
 * resource may be deleted in. Transition or deletability data on a shape that marks no status field,
 * a transition without exactly one source and one target status, a condition that is no IRI, no
 * shape the shapes declare, or a shape with a target of its own, a status the {@code sh:in} of the
 * status field's shape does not allow, and two status fields reaching one class - on the class itself
 * or across its superclasses, including two superclasses of a class without a field of its own - are
 * defects of the rule data and fail construction.</p>
 *
 * <p>A fourth kind compares a resource before and after a document. On the property shape of a
 * status field, {@code arkres:fieldGroup} names fields ({@code arkres:groupField}) a document changes
 * freely only in the statuses the group names ({@code arkres:editableIn}); outside them the group only
 * grows ({@link FieldGroup}). On any property shape, {@code arkres:immutable true} keeps a field as the
 * create wrote it. On a transition, {@code arkres:default} names a field ({@code arkres:defaultField})
 * and the value ({@code arkres:defaultValue}, or {@code arkres:today}) the engine writes when the
 * transition is taken and the document does not name the field. A group or default on a shape that
 * marks no status field, a group without a field or an editable status, a group or default field the
 * shapes do not give the status field's classes, a field in two groups, the status field in a group,
 * an editable status outside the status field's {@code sh:in}, an {@code arkres:immutable} that is not
 * the boolean {@code true} or that sits on an owned field or a status field, and a default into an
 * owned, an immutable or the status field, or without exactly one field and value, and a default
 * value outside the {@code sh:datatype} or {@code sh:in} of its field ({@code arkres:today} being an
 * {@code xsd:date}) fail construction as well. A default may go into a field of a group: the
 * transition writes it, and the group freezes it afterwards.</p>
 *
 * <p>A fifth kind is a reading hint, which no write consults: on any property shape,
 * {@code arkres:labelField true} makes its {@code sh:path} the label of every class its node shape
 * targets and of their subclasses ({@link #labelFields}). A class has at most one label path; the
 * same path marked on several shapes of a class is one path. A type without a text field carries
 * none. An {@code arkres:labelField} that is not the boolean {@code true} or that sits on an owned
 * field, a property shape without {@code sh:path}, and two different label paths reaching one class
 * - on the class itself or across its superclasses - are defects of the rule data and fail
 * construction.</p>
 *
 * <p>A sixth kind sits on a resource type itself: {@code arkres:uniqueKey} names fields
 * ({@code arkres:keyField}) no two resources of the type, or of its subclasses, hold the same values
 * in ({@link UniqueKey}). A key on a class that is no resource type, a key without a field, a key
 * field that is no IRI, that the shapes do not give the type or that owns its children, and a key
 * without a field whose property shapes name a {@code sh:class} - the edge the engine finds the
 * stored resources to compare over - fail construction. A key may carry one
 * {@code arkres:unorderedPair} ({@link UnorderedPair}): two of its fields compared in either order
 * while a third holds only listed values; a pair without exactly two pair fields, a pair field that is
 * no field of the key or no edge naming a {@code sh:class}, a when field that is missing, no field of
 * the key or a pair field, a pair without a when value or with one the {@code sh:in} of the when field
 * does not allow, and two pairs on one key fail construction as well.</p>
 */
public final class ResourceSchema {

    private static final String SHACL = "http://www.w3.org/ns/shacl#";
    private static final RDF RDF_FACTORY = new SimpleRdf();
    private static final IRI TARGET_CLASS = RDF_FACTORY.createIRI(SHACL + "targetClass");
    private static final IRI PROPERTY = RDF_FACTORY.createIRI(SHACL + "property");
    private static final IRI PATH = RDF_FACTORY.createIRI(SHACL + "path");
    private static final IRI CLASS = RDF_FACTORY.createIRI(SHACL + "class");
    private static final IRI OR = RDF_FACTORY.createIRI(SHACL + "or");
    private static final IRI SUB_CLASS_OF = RDF_FACTORY.createIRI(VocabRdfs.NAMESPACE + "subClassOf");
    private static final IRI RANGE = RDF_FACTORY.createIRI(VocabRdfs.NAMESPACE + "range");
    private static final IRI IMMUTABLE = RDF_FACTORY.createIRI(ArkresVocabulary.IMMUTABLE);
    private static final IRI LABEL_FIELD = RDF_FACTORY.createIRI(ArkresVocabulary.LABEL_FIELD);
    private static final IRI UNIQUE_LANG = RDF_FACTORY.createIRI(SHACL + "uniqueLang");
    private static final String XSD_BOOLEAN = "http://www.w3.org/2001/XMLSchema#boolean";
    private static final String XSD_DATE = "http://www.w3.org/2001/XMLSchema#date";
    private static final IRI DATATYPE = RDF_FACTORY.createIRI(SHACL + "datatype");

    private final Map<IRI, Optional<String>> codePrefixByType;
    private final Map<IRI, OwnedField> ownedFieldByProperty;
    private final Map<IRI, StatusField> statusFieldByClass;
    private final Map<IRI, List<UniqueKey>> uniqueKeysByType = new HashMap<>();
    private final ReadableGraph shapes;
    private final ReadableGraph ontology;

    private ResourceSchema(final Map<IRI, Optional<String>> codePrefixByType,
            final Map<IRI, OwnedField> ownedFieldByProperty, final Map<IRI, StatusField> statusFieldByClass,
            final ReadableGraph shapes, final ReadableGraph ontology) {
        this.codePrefixByType = Map.copyOf(codePrefixByType);
        this.ownedFieldByProperty = Map.copyOf(ownedFieldByProperty);
        this.statusFieldByClass = Map.copyOf(statusFieldByClass);
        this.shapes = shapes;
        this.ontology = ontology;
    }

    /**
     * Reads the schema off the shapes graph and the class hierarchy of the ontologies.
     *
     * @param shapes   the shapes with their {@code arkres:} rule data
     * @param ontology the model ontologies: class hierarchy ({@code rdfs:subClassOf}) and ranges
     *                 ({@code rdfs:range})
     * @return the schema
     * @throws IllegalStateException if the rule data contradicts itself
     */
    public static ResourceSchema of(final ReadableGraph shapes, final ReadableGraph ontology) {
        Objects.requireNonNull(shapes, "shapes");
        Objects.requireNonNull(ontology, "ontology");
        RDF rdf = RDF_FACTORY;
        IRI codePrefix = rdf.createIRI(ArkresVocabulary.CODE_PREFIX);
        IRI childKind = rdf.createIRI(ArkresVocabulary.CHILD_KIND);
        IRI orderedBy = rdf.createIRI(ArkresVocabulary.ORDERED_BY);
        IRI path = rdf.createIRI(SHACL + "path");
        IRI shaclClass = rdf.createIRI(SHACL + "class");

        Map<IRI, Optional<String>> prefixes = new HashMap<>();
        shapes.stream(null, VocabRdf.TYPE, rdf.createIRI(ArkresVocabulary.RESOURCE_TYPE))
                .map(Triple::getSubject)
                .filter(IRI.class::isInstance)
                .map(IRI.class::cast)
                .forEach(type -> prefixes.put(type, single(shapes, type, codePrefix).map(ResourceSchema::lexical)));

        Map<IRI, OwnedField> owned = new HashMap<>();
        shapes.stream(null, childKind, null).forEach(annotation -> {
            IRI property = single(shapes, annotation.getSubject(), path).filter(IRI.class::isInstance)
                    .map(IRI.class::cast)
                    .orElseThrow(() -> new IllegalStateException(
                            annotation.getSubject() + " carries arkres:childKind but no sh:path"));
            IRI order = single(shapes, annotation.getSubject(), orderedBy).filter(IRI.class::isInstance)
                    .map(IRI.class::cast)
                    .orElseThrow(() -> new IllegalStateException(
                            annotation.getSubject() + " carries arkres:childKind but no arkres:orderedBy"));
            Set<IRI> childClasses = shapes.stream(null, path, property)
                    .flatMap(shape -> shapes.stream(shape.getSubject(), shaclClass, null))
                    .map(Triple::getObject)
                    .filter(IRI.class::isInstance)
                    .map(IRI.class::cast)
                    .collect(Collectors.toSet());
            if (childClasses.size() != 1) {
                throw new IllegalStateException(annotation.getSubject() + " owns its children, so the property"
                        + " shapes on " + property + " name exactly one sh:class for them - the class every new"
                        + " child is typed with; they name " + childClasses);
            }
            IRI childClass = childClasses.iterator().next();
            OwnedField field = new OwnedField(property, lexical(annotation.getObject()), order, childClass);
            OwnedField earlier = owned.putIfAbsent(property, field);
            if (earlier != null && !earlier.equals(field)) {
                throw new IllegalStateException("the rule data annotates " + property + " twice: " + earlier
                        + " and " + field);
            }
        });
        ResourceSchema schema = new ResourceSchema(prefixes, owned, statusFields(shapes), shapes, ontology);
        Set<IRI> classes = new LinkedHashSet<>(schema.statusFieldByClass.keySet());
        ontology.stream(null, SUB_CLASS_OF, null).map(Triple::getSubject)
                .filter(IRI.class::isInstance)
                .map(IRI.class::cast)
                .forEach(classes::add);
        classes.forEach(type -> {
            Set<StatusField> reached = schema.statusFields(Set.of(type));
            if (reached.size() > 1) {
                throw new IllegalStateException(type + " reaches two status fields over itself and its superclasses: "
                        + reached.stream().map(field -> field.property().getIRIString()).sorted().toList());
            }
        });
        checkImmutableMarkers(shapes, owned.keySet(), schema.statusFieldByClass.values());
        schema.statusFieldByClass.forEach(schema::checkBeforeAfterRules);
        schema.checkLabelFields(owned.keySet());
        schema.readUniqueKeys();
        return schema;
    }

    /**
     * Reads every {@code arkres:uniqueKey}: on a resource type, with at least one field, each an IRI
     * the shapes give the type and owning no children, and at least one of them an edge whose
     * property shapes name a {@code sh:class}.
     */
    private void readUniqueKeys() {
        IRI uniqueKey = RDF_FACTORY.createIRI(ArkresVocabulary.UNIQUE_KEY);
        IRI keyField = RDF_FACTORY.createIRI(ArkresVocabulary.KEY_FIELD);
        shapes.stream(null, uniqueKey, null).forEach(annotation -> {
            if (!(annotation.getSubject() instanceof IRI type) || !codePrefixByType.containsKey(type)) {
                throw new IllegalStateException(annotation.getSubject() + " carries " + ArkresVocabulary.UNIQUE_KEY
                        + ", but it is no " + ArkresVocabulary.RESOURCE_TYPE);
            }
            if (!(annotation.getObject() instanceof BlankNodeOrIRI key)) {
                throw new IllegalStateException(type + " names the unique key " + annotation.getObject()
                        + "; a key is a node carrying " + ArkresVocabulary.KEY_FIELD);
            }
            List<RDFTerm> named = shapes.stream(key, keyField, null).map(Triple::getObject).toList();
            if (named.isEmpty()) {
                throw new IllegalStateException("a unique key of " + type + " names no "
                        + ArkresVocabulary.KEY_FIELD);
            }
            Set<IRI> typeFields = fields(Set.of(type));
            List<IRI> fields = named.stream().map(field -> {
                if (!(field instanceof IRI property) || !typeFields.contains(property)) {
                    throw new IllegalStateException("the unique key of " + type + " names " + field
                            + ", which is no field the shapes give it");
                }
                if (ownedFieldByProperty.containsKey(property)) {
                    throw new IllegalStateException("the unique key of " + type + " names " + property
                            + ", which owns its children; a key compares values, not children");
                }
                return property;
            }).sorted(Comparator.comparing(IRI::getIRIString)).toList();
            List<IRI> edges = fields.stream().filter(field -> isClassEdge(type, field)).toList();
            if (edges.isEmpty()) {
                throw new IllegalStateException("the unique key of " + type + " names no edge whose shapes name a"
                        + " sh:class; the engine finds the resources to compare over such an edge: " + fields);
            }
            uniqueKeysByType.computeIfAbsent(type, ignored -> new ArrayList<>())
                    .add(new UniqueKey(type, fields, edges.get(0), unorderedPair(type, key, fields)));
        });
    }

    /**
     * Reads the {@code arkres:unorderedPair} of a unique key, if it carries one: exactly two pair
     * fields, each a field of the key and an edge whose shapes name a {@code sh:class}; exactly one
     * when field, a field of the key that is no pair field; and at least one when value, each one the
     * {@code sh:in} of the when field allows if its shapes carry one.
     */
    private Optional<UnorderedPair> unorderedPair(final IRI type, final BlankNodeOrIRI key, final List<IRI> fields) {
        List<RDFTerm> pairs = shapes.stream(key, RDF_FACTORY.createIRI(ArkresVocabulary.UNORDERED_PAIR), null)
                .map(Triple::getObject).distinct().toList();
        if (pairs.isEmpty()) {
            return Optional.empty();
        }
        String owner = "the " + ArkresVocabulary.UNORDERED_PAIR + " of the unique key of " + type;
        if (pairs.size() > 1) {
            throw new IllegalStateException("the unique key of " + type + " carries " + pairs.size() + " "
                    + ArkresVocabulary.UNORDERED_PAIR + "; a key carries at most one");
        }
        if (!(pairs.get(0) instanceof BlankNodeOrIRI pair)) {
            throw new IllegalStateException(owner + " is " + pairs.get(0) + "; a pair is a node carrying "
                    + ArkresVocabulary.PAIR_FIELD);
        }
        List<RDFTerm> pairFields = shapes.stream(pair, RDF_FACTORY.createIRI(ArkresVocabulary.PAIR_FIELD), null)
                .map(Triple::getObject).distinct().toList();
        if (pairFields.size() != 2) {
            throw new IllegalStateException(owner + " names " + pairFields.size() + " "
                    + ArkresVocabulary.PAIR_FIELD + "; an unordered pair names exactly two");
        }
        List<IRI> pairEdges = pairFields.stream().map(field -> {
            if (!(field instanceof IRI property) || !fields.contains(property)) {
                throw new IllegalStateException(owner + " names the pair field " + field + ", which is no "
                        + ArkresVocabulary.KEY_FIELD + " of the key");
            }
            if (!isClassEdge(type, property)) {
                throw new IllegalStateException(owner + " names the pair field " + property
                        + ", which is no edge whose shapes name a sh:class");
            }
            return property;
        }).sorted(Comparator.comparing(IRI::getIRIString)).toList();
        List<RDFTerm> whenFields = shapes.stream(pair, RDF_FACTORY.createIRI(ArkresVocabulary.WHEN_FIELD), null)
                .map(Triple::getObject).distinct().toList();
        if (whenFields.size() != 1) {
            throw new IllegalStateException(owner + " names " + whenFields.size() + " "
                    + ArkresVocabulary.WHEN_FIELD + "; an unordered pair names exactly one");
        }
        if (!(whenFields.get(0) instanceof IRI whenField) || !fields.contains(whenField)) {
            throw new IllegalStateException(owner + " names the when field " + whenFields.get(0) + ", which is no "
                    + ArkresVocabulary.KEY_FIELD + " of the key");
        }
        if (pairEdges.contains(whenField)) {
            throw new IllegalStateException(owner + " names the when field " + whenField
                    + ", which is one of its pair fields");
        }
        Set<RDFTerm> whenValues = shapes.stream(pair, RDF_FACTORY.createIRI(ArkresVocabulary.WHEN_VALUE), null)
                .map(Triple::getObject).collect(Collectors.toCollection(LinkedHashSet::new));
        if (whenValues.isEmpty()) {
            throw new IllegalStateException(owner + " names no " + ArkresVocabulary.WHEN_VALUE);
        }
        propertyShapes(type, whenField).forEach(shape -> allowedValues(shapes, shape).ifPresent(allowed ->
                whenValues.stream().filter(value -> !allowed.contains(value)).findFirst().ifPresent(value -> {
                    throw new IllegalStateException(owner + " names the when value " + value + ", which the sh:in of "
                            + whenField + " does not allow: " + allowed);
                })));
        return Optional.of(new UnorderedPair(pairEdges, whenField, whenValues));
    }

    /** The property shapes of {@code type} whose path is {@code field}. */
    private List<BlankNodeOrIRI> propertyShapes(final IRI type, final IRI field) {
        return nodeShapes(type).stream()
                .flatMap(node -> shapes.stream(node, PROPERTY, null))
                .map(Triple::getObject)
                .filter(BlankNodeOrIRI.class::isInstance)
                .map(BlankNodeOrIRI.class::cast)
                .filter(property -> shapes.stream(property, PATH, field).findAny().isPresent())
                .toList();
    }

    /** Whether a property shape of {@code type} on {@code field} names a {@code sh:class}. */
    private boolean isClassEdge(final IRI type, final IRI field) {
        return nodeShapes(type).stream()
                .flatMap(node -> shapes.stream(node, PROPERTY, null))
                .map(Triple::getObject)
                .filter(BlankNodeOrIRI.class::isInstance)
                .map(BlankNodeOrIRI.class::cast)
                .filter(property -> shapes.stream(property, PATH, field).findAny().isPresent())
                .anyMatch(property -> shapes.stream(property, CLASS, null).findAny().isPresent());
    }

    /**
     * Every {@code arkres:labelField} is the boolean {@code true} on a property shape with a path that
     * is no owned field, and no class reaches two different label paths.
     */
    private void checkLabelFields(final Set<IRI> ownedFields) {
        markedProperties(shapes, LABEL_FIELD).forEach(property -> {
            if (ownedFields.contains(property)) {
                throw new IllegalStateException(property + " is marked " + ArkresVocabulary.LABEL_FIELD
                        + ", but it owns its children; a label is a text field");
            }
        });
        Set<IRI> classes = new LinkedHashSet<>();
        shapes.stream(null, TARGET_CLASS, null).map(Triple::getObject)
                .filter(IRI.class::isInstance)
                .map(IRI.class::cast)
                .forEach(classes::add);
        ontology.stream(null, SUB_CLASS_OF, null).map(Triple::getSubject)
                .filter(IRI.class::isInstance)
                .map(IRI.class::cast)
                .forEach(classes::add);
        classes.forEach(type -> {
            Set<IRI> reached = labelFields(Set.of(type));
            if (reached.size() > 1) {
                throw new IllegalStateException(type + " reaches two label fields over itself and its superclasses: "
                        + reached.stream().map(IRI::getIRIString).sorted().toList());
            }
        });
    }

    /**
     * Every {@code arkres:immutable} is the boolean {@code true} on a property shape with a path that
     * is neither an owned field nor a status field.
     */
    private static void checkImmutableMarkers(final ReadableGraph shapes, final Set<IRI> ownedFields,
            final Collection<StatusField> statusFields) {
        Set<IRI> statusProperties = statusFields.stream().map(StatusField::property).collect(Collectors.toSet());
        markedProperties(shapes, IMMUTABLE).forEach(property -> {
            if (ownedFields.contains(property) || statusProperties.contains(property)) {
                throw new IllegalStateException(property + " is marked " + ArkresVocabulary.IMMUTABLE + ", but it "
                        + (ownedFields.contains(property) ? "owns its children; a field group freezes a list"
                                : "is a status field; its transitions say how it changes"));
            }
        });
    }

    /**
     * The paths of the property shapes carrying a boolean marker; a marker that is not the boolean
     * {@code true} or sits on a shape without {@code sh:path} fails the build.
     */
    private static List<IRI> markedProperties(final ReadableGraph shapes, final IRI marker) {
        return shapes.stream(null, marker, null).map(triple -> {
            if (!(triple.getObject() instanceof Literal literal) || !XSD_BOOLEAN.equals(literal.getDatatype()
                    .getIRIString()) || !"true".equals(literal.getLexicalForm())) {
                throw new IllegalStateException(triple.getSubject() + " carries " + marker.getIRIString() + " "
                        + triple.getObject() + "; it takes the boolean true, or is left out");
            }
            return single(shapes, triple.getSubject(), PATH).filter(IRI.class::isInstance)
                    .map(IRI.class::cast)
                    .orElseThrow(() -> new IllegalStateException(triple.getSubject() + " carries " + marker.getIRIString()
                            + " but no sh:path"));
        }).toList();
    }

    /**
     * The fields the field groups and defaults of a status field name are fields of the class the
     * status field belongs to: a group field owned by no group but this one and not the status itself,
     * a default field neither owned, nor immutable, nor the status.
     */
    private void checkBeforeAfterRules(final IRI type, final StatusField status) {
        Set<IRI> fields = fields(Set.of(type));
        Set<IRI> immutable = immutableFields(Set.of(type));
        Set<IRI> grouped = new HashSet<>();
        for (FieldGroup group : status.groups()) {
            for (IRI field : group.fields()) {
                if (!fields.contains(field) || field.equals(status.property())) {
                    throw new IllegalStateException("a field group of " + status.property() + " names " + field
                            + (field.equals(status.property()) ? ", the status field itself; its transitions say"
                                    + " how it changes" : ", which no shape gives " + type + " as a field"));
                }
                if (!grouped.add(field)) {
                    throw new IllegalStateException(field + " belongs to two field groups of " + status.property()
                            + "; a field belongs to at most one");
                }
            }
        }
        for (Transition transition : status.transitions()) {
            for (DefaultValue value : transition.defaults()) {
                IRI field = value.field();
                String reason = !fields.contains(field) ? "no shape gives " + type + " this field"
                        : ownedFieldByProperty.containsKey(field) ? "it owns its children"
                        : immutable.contains(field) ? "it is " + ArkresVocabulary.IMMUTABLE
                        : field.equals(status.property()) ? "it is the status field" : null;
                if (reason == null) {
                    reason = defaultValueBreaking(type, value);
                }
                if (reason != null) {
                    throw new IllegalStateException("the transition from " + transition.from() + " to "
                            + transition.to() + " of " + status.property() + " writes a default into " + field
                            + ", but " + reason);
                }
            }
        }
    }

    /**
     * Why a default value breaks the {@code sh:datatype} or {@code sh:in} the property shapes of its
     * field on {@code type} declare, null if it keeps both: {@code arkres:today} is an
     * {@code xsd:date} and in no {@code sh:in} list; a literal carries the declared datatype
     * ({@code rdf:langString} for one with a language tag).
     */
    private String defaultValueBreaking(final IRI type, final DefaultValue value) {
        List<BlankNodeOrIRI> fieldShapes = nodeShapes(type).stream()
                .flatMap(node -> shapes.stream(node, PROPERTY, null))
                .map(Triple::getObject)
                .filter(BlankNodeOrIRI.class::isInstance)
                .map(BlankNodeOrIRI.class::cast)
                .filter(shape -> shapes.stream(shape, PATH, value.field()).findAny().isPresent())
                .toList();
        String written = value.today() ? ArkresVocabulary.TODAY + " (an xsd:date)" : String.valueOf(value.value());
        for (BlankNodeOrIRI shape : fieldShapes) {
            Optional<String> datatype = single(shapes, shape, DATATYPE)
                    .map(term -> term instanceof IRI iri ? iri.getIRIString() : term.toString());
            Optional<String> actual = value.today() ? Optional.of(XSD_DATE) : datatypeOf(value.value());
            if (datatype.isPresent() && !actual.equals(datatype)) {
                return "the field's sh:datatype is " + datatype.get() + " and " + written + " is "
                        + actual.orElse("no literal");
            }
            Optional<Set<RDFTerm>> allowed = allowedValues(shapes, shape);
            if (allowed.isPresent() && (value.today() || !allowed.get().contains(value.value()))) {
                return "the field's sh:in allows " + allowed.get() + ", not " + written;
            }
        }
        return null;
    }

    private static Optional<String> datatypeOf(final RDFTerm term) {
        if (!(term instanceof Literal literal)) {
            return Optional.empty();
        }
        return Optional.of(literal.getLanguageTag().isPresent() ? VocabRdf.NAMESPACE + "langString"
                : literal.getDatatype().getIRIString());
    }

    /**
     * Reads the status rule data: for every property shape marking a status field, the classes its
     * node shapes target.
     */
    private static Map<IRI, StatusField> statusFields(final ReadableGraph shapes) {
        IRI initialStatus = RDF_FACTORY.createIRI(ArkresVocabulary.INITIAL_STATUS);
        for (String marker : List.of(ArkresVocabulary.TRANSITION, ArkresVocabulary.DELETABLE_IN,
                ArkresVocabulary.FIELD_GROUP)) {
            shapes.stream(null, RDF_FACTORY.createIRI(marker), null).map(Triple::getSubject)
                    .filter(shape -> single(shapes, shape, initialStatus).isEmpty())
                    .findFirst()
                    .ifPresent(shape -> {
                        throw new IllegalStateException(shape + " carries " + marker + " but no "
                                + ArkresVocabulary.INITIAL_STATUS + ": transitions, deletable statuses and field"
                                + " groups belong to the property shape that marks the status field");
                    });
        }
        Map<IRI, StatusField> byClass = new HashMap<>();
        shapes.stream(null, initialStatus, null).map(Triple::getSubject).distinct().forEach(shape -> {
            StatusField field = statusField(shapes, shape);
            List<IRI> classes = shapes.stream(null, PROPERTY, shape).map(Triple::getSubject)
                    .flatMap(node -> shapes.stream(node, TARGET_CLASS, null))
                    .map(Triple::getObject)
                    .filter(IRI.class::isInstance)
                    .map(IRI.class::cast)
                    .toList();
            if (classes.isEmpty()) {
                throw new IllegalStateException(shape + " marks a status field, but no node shape with an"
                        + " sh:targetClass holds it");
            }
            classes.forEach(type -> {
                StatusField earlier = byClass.putIfAbsent(type, field);
                if (earlier != null && !earlier.equals(field)) {
                    throw new IllegalStateException(type + " has two status fields: " + earlier.property() + " and "
                            + field.property());
                }
            });
        });
        return byClass;
    }

    private static StatusField statusField(final ReadableGraph shapes, final BlankNodeOrIRI shape) {
        IRI property = single(shapes, shape, PATH).filter(IRI.class::isInstance).map(IRI.class::cast)
                .orElseThrow(() -> new IllegalStateException(shape + " marks a status field but has no sh:path"));
        RDFTerm initial = exactlyOne(shapes, shape, ArkresVocabulary.INITIAL_STATUS);
        List<Transition> transitions = shapes.stream(shape, RDF_FACTORY.createIRI(ArkresVocabulary.TRANSITION), null)
                .map(Triple::getObject)
                .map(transition -> {
                    if (!(transition instanceof BlankNodeOrIRI node)) {
                        throw new IllegalStateException(shape + " names the literal " + transition + " as "
                                + ArkresVocabulary.TRANSITION);
                    }
                    List<IRI> conditions = shapes.stream(node, RDF_FACTORY.createIRI(ArkresVocabulary.CONDITION), null)
                            .map(Triple::getObject)
                            .map(condition -> {
                                if (condition instanceof IRI named) {
                                    return declaredCondition(shapes, property, named);
                                }
                                throw new IllegalStateException("a transition of " + property + " names " + condition
                                        + " as " + ArkresVocabulary.CONDITION + "; a condition is a named shape");
                            })
                            .sorted((a, b) -> a.getIRIString().compareTo(b.getIRIString()))
                            .toList();
                    return new Transition(exactlyOne(shapes, node, ArkresVocabulary.FROM_STATUS),
                            exactlyOne(shapes, node, ArkresVocabulary.TO_STATUS), conditions,
                            defaults(shapes, property, node));
                })
                .toList();
        Set<Transition> distinct = Set.copyOf(transitions);
        Set<RDFTerm> deletable = shapes.stream(shape, RDF_FACTORY.createIRI(ArkresVocabulary.DELETABLE_IN), null)
                .map(Triple::getObject)
                .collect(Collectors.toUnmodifiableSet());
        long pairs = distinct.stream().map(transition -> List.of(transition.from(), transition.to())).distinct()
                .count();
        if (pairs < distinct.size()) {
            throw new IllegalStateException(property + " declares one transition twice with different conditions"
                    + " or defaults");
        }
        List<FieldGroup> groups = shapes.stream(shape, RDF_FACTORY.createIRI(ArkresVocabulary.FIELD_GROUP), null)
                .map(Triple::getObject)
                .map(group -> fieldGroup(shapes, property, group))
                .toList();
        Set<RDFTerm> statuses = new LinkedHashSet<>(List.of(initial));
        distinct.forEach(transition -> statuses.addAll(List.of(transition.from(), transition.to())));
        statuses.addAll(deletable);
        groups.forEach(group -> statuses.addAll(group.editable()));
        allowedValues(shapes, shape).ifPresent(allowed -> statuses.stream().filter(status -> !allowed.contains(status))
                .findFirst()
                .ifPresent(status -> {
                    throw new IllegalStateException("the status rule data of " + property + " names " + status
                            + ", which the sh:in of the status field does not allow: " + allowed);
                }));
        return new StatusField(property, initial, distinct, deletable, groups);
    }

    private static FieldGroup fieldGroup(final ReadableGraph shapes, final IRI property, final RDFTerm group) {
        if (!(group instanceof BlankNodeOrIRI node)) {
            throw new IllegalStateException(property + " names the literal " + group + " as "
                    + ArkresVocabulary.FIELD_GROUP);
        }
        Set<IRI> fields = shapes.stream(node, RDF_FACTORY.createIRI(ArkresVocabulary.GROUP_FIELD), null)
                .map(Triple::getObject)
                .map(field -> {
                    if (field instanceof IRI named) {
                        return named;
                    }
                    throw new IllegalStateException("a field group of " + property + " names " + field + " as "
                            + ArkresVocabulary.GROUP_FIELD + "; a field is a property IRI");
                })
                .collect(Collectors.toUnmodifiableSet());
        Set<RDFTerm> editable = shapes.stream(node, RDF_FACTORY.createIRI(ArkresVocabulary.EDITABLE_IN), null)
                .map(Triple::getObject)
                .collect(Collectors.toUnmodifiableSet());
        if (fields.isEmpty() || editable.isEmpty()) {
            throw new IllegalStateException("a field group of " + property + " names " + fields.size() + " "
                    + ArkresVocabulary.GROUP_FIELD + " and " + editable.size() + " " + ArkresVocabulary.EDITABLE_IN
                    + "; it takes at least one of each");
        }
        return new FieldGroup(fields, editable);
    }

    private static List<DefaultValue> defaults(final ReadableGraph shapes, final IRI property,
            final BlankNodeOrIRI transition) {
        List<DefaultValue> defaults = shapes.stream(transition, RDF_FACTORY.createIRI(ArkresVocabulary.DEFAULT), null)
                .map(Triple::getObject)
                .map(value -> {
                    if (!(value instanceof BlankNodeOrIRI node)) {
                        throw new IllegalStateException("a transition of " + property + " names the literal " + value
                                + " as " + ArkresVocabulary.DEFAULT);
                    }
                    RDFTerm field = exactlyOne(shapes, node, ArkresVocabulary.DEFAULT_FIELD);
                    if (!(field instanceof IRI named)) {
                        throw new IllegalStateException("a default of a transition of " + property + " names " + field
                                + " as " + ArkresVocabulary.DEFAULT_FIELD + "; a field is a property IRI");
                    }
                    return new DefaultValue(named, exactlyOne(shapes, node, ArkresVocabulary.DEFAULT_VALUE));
                })
                .sorted((a, b) -> a.field().getIRIString().compareTo(b.field().getIRIString()))
                .toList();
        if (defaults.stream().map(DefaultValue::field).distinct().count() < defaults.size()) {
            throw new IllegalStateException("a transition of " + property + " writes two defaults into one field");
        }
        return defaults;
    }

    /**
     * A condition is a shape the shapes declare and that targets nothing itself: a target would make
     * the write gate check it on every write, not only at the transition.
     */
    private static IRI declaredCondition(final ReadableGraph shapes, final IRI property, final IRI condition) {
        if (shapes.stream(condition, null, null).findAny().isEmpty()) {
            throw new IllegalStateException("a transition of " + property + " names " + condition + " as "
                    + ArkresVocabulary.CONDITION + ", but the shapes declare no such shape");
        }
        shapes.stream(condition, null, null).map(Triple::getPredicate)
                .filter(predicate -> predicate.getIRIString().startsWith(SHACL + "target"))
                .findFirst()
                .ifPresent(target -> {
                    throw new IllegalStateException("the condition " + condition + " of a transition of " + property
                            + " carries " + target + "; a condition names no target of its own, the engine checks"
                            + " it on the changed resource only");
                });
        return condition;
    }

    /**
     * The values the {@code sh:in} lists of a status field's shape allow, every list applying; empty
     * if it names none.
     */
    private static Optional<Set<RDFTerm>> allowedValues(final ReadableGraph shapes, final BlankNodeOrIRI shape) {
        IRI in = RDF_FACTORY.createIRI(SHACL + "in");
        Set<RDFTerm> allowed = null;
        for (RDFTerm head : shapes.stream(shape, in, null).map(Triple::getObject).toList()) {
            Set<RDFTerm> items = new LinkedHashSet<>();
            RDFTerm cell = head;
            while (cell instanceof BlankNodeOrIRI node && !VocabRdf.NIL.equals(node)) {
                single(shapes, node, VocabRdf.FIRST).ifPresent(items::add);
                cell = single(shapes, node, VocabRdf.REST).orElse(VocabRdf.NIL);
            }
            if (allowed == null) {
                allowed = items;
            } else {
                allowed.retainAll(items);
            }
        }
        return Optional.ofNullable(allowed);
    }

    private static RDFTerm exactlyOne(final ReadableGraph shapes, final BlankNodeOrIRI subject, final String property) {
        List<RDFTerm> values = shapes.stream(subject, RDF_FACTORY.createIRI(property), null).map(Triple::getObject)
                .distinct().toList();
        if (values.size() != 1) {
            throw new IllegalStateException("rule data on " + subject + " names " + values.size()
                    + " values of " + property + "; it takes exactly one");
        }
        return values.get(0);
    }

    /**
     * The classes {@code type} is an instance of by the ontology: itself and every class it reaches
     * over {@code rdfs:subClassOf}.
     *
     * @param type a class
     * @return the class and its superclasses, the class first
     */
    public Set<IRI> superclasses(final IRI type) {
        Set<IRI> seen = new LinkedHashSet<>();
        Deque<IRI> open = new ArrayDeque<>(List.of(type));
        while (!open.isEmpty()) {
            IRI next = open.pop();
            if (seen.add(next)) {
                ontology.stream(next, SUB_CLASS_OF, null).map(Triple::getObject)
                        .filter(IRI.class::isInstance)
                        .map(IRI.class::cast)
                        .forEach(open::push);
            }
        }
        return seen;
    }

    /**
     * The node shapes that apply to an instance of {@code type}: every shape whose
     * {@code sh:targetClass} is the class or one of its superclasses.
     *
     * @param type a class
     * @return the node shapes, without duplicates
     */
    public List<BlankNodeOrIRI> nodeShapes(final IRI type) {
        return superclasses(type).stream()
                .flatMap(superclass -> shapes.stream(null, TARGET_CLASS, superclass).map(Triple::getSubject))
                .distinct()
                .toList();
    }

    /**
     * The fields of a node typed with {@code types}: the {@code sh:path} of every property shape of
     * every node shape that applies to one of them, at any severity - the fields {@code describe}
     * lists.
     *
     * @param types the {@code rdf:type} values of a node
     * @return the field properties
     */
    public Set<IRI> fields(final Set<IRI> types) {
        return types.stream()
                .flatMap(type -> nodeShapes(type).stream())
                .distinct()
                .flatMap(node -> shapes.stream(node, PROPERTY, null))
                .map(Triple::getObject)
                .flatMap(property -> single(shapes, property, PATH).stream())
                .filter(IRI.class::isInstance)
                .map(IRI.class::cast)
                .collect(Collectors.toUnmodifiableSet());
    }

    /**
     * The fields of a node typed with {@code types} that stay as the create wrote them: those of
     * {@link #fields} whose property shape carries {@code arkres:immutable true}.
     *
     * @param types the {@code rdf:type} values of a node
     * @return the immutable field properties
     */
    public Set<IRI> immutableFields(final Set<IRI> types) {
        return types.stream()
                .flatMap(type -> nodeShapes(type).stream())
                .distinct()
                .flatMap(node -> shapes.stream(node, PROPERTY, null))
                .map(Triple::getObject)
                .filter(property -> property instanceof BlankNodeOrIRI node
                        && shapes.stream(node, IMMUTABLE, null).findAny().isPresent())
                .flatMap(property -> single(shapes, property, PATH).stream())
                .filter(IRI.class::isInstance)
                .map(IRI.class::cast)
                .collect(Collectors.toUnmodifiableSet());
    }

    /**
     * The label fields of a node typed with {@code types}: the paths of the property shapes carrying
     * {@code arkres:labelField true} on a shape of one of the types or a superclass. A hint for
     * reading; no write consults it.
     *
     * @param types the {@code rdf:type} values of a node
     * @return the label property, none for a type without a text field; more than one only for a node typed
     *         with several unrelated classes - one class never reaches two, the schema build rejects that
     */
    public Set<IRI> labelFields(final Set<IRI> types) {
        return types.stream()
                .flatMap(type -> nodeShapes(type).stream())
                .distinct()
                .flatMap(node -> shapes.stream(node, PROPERTY, null))
                .map(Triple::getObject)
                .filter(property -> property instanceof BlankNodeOrIRI node
                        && shapes.stream(node, LABEL_FIELD, null).findAny().isPresent())
                .flatMap(property -> single(shapes, property, PATH).stream())
                .filter(IRI.class::isInstance)
                .map(IRI.class::cast)
                .collect(Collectors.toUnmodifiableSet());
    }

    /**
     * The fields of a node typed with {@code types} that hold text in a language: those of
     * {@link #fields} whose property shape carries {@code sh:uniqueLang true}. A document writes each
     * of their values with a language tag.
     *
     * @param types the {@code rdf:type} values of a node
     * @return the multilingual field properties
     */
    public Set<IRI> multilingualFields(final Set<IRI> types) {
        return types.stream()
                .flatMap(type -> nodeShapes(type).stream())
                .distinct()
                .flatMap(node -> shapes.stream(node, PROPERTY, null))
                .map(Triple::getObject)
                .filter(property -> property instanceof BlankNodeOrIRI node
                        && shapes.stream(node, UNIQUE_LANG, null).map(Triple::getObject)
                                .anyMatch(value -> value instanceof Literal literal
                                        && Boolean.parseBoolean(literal.getLexicalForm())))
                .flatMap(property -> single(shapes, property, PATH).stream())
                .filter(IRI.class::isInstance)
                .map(IRI.class::cast)
                .collect(Collectors.toUnmodifiableSet());
    }

    /**
     * The edges that point at a node typed with {@code types}: every property a property shape
     * constrains to one of those classes or their superclasses ({@code sh:class}, or an
     * {@code sh:or} over shapes naming a {@code sh:class}), and every property the ontology gives
     * such a class as {@code rdfs:range}.
     *
     * @param types the {@code rdf:type} values of a node
     * @return the edge properties
     */
    public Set<IRI> edgesTo(final Set<IRI> types) {
        Set<IRI> classes = types.stream().flatMap(type -> superclasses(type).stream())
                .collect(Collectors.toSet());
        Set<IRI> edges = new LinkedHashSet<>();
        for (IRI target : classes) {
            ontology.stream(null, RANGE, target).map(Triple::getSubject)
                    .filter(IRI.class::isInstance)
                    .map(IRI.class::cast)
                    .forEach(edges::add);
            shapes.stream(null, CLASS, target).map(Triple::getSubject)
                    .flatMap(this::constrainedShapes)
                    .flatMap(shape -> single(shapes, shape, PATH).stream())
                    .filter(IRI.class::isInstance)
                    .map(IRI.class::cast)
                    .forEach(edges::add);
        }
        return Set.copyOf(edges);
    }

    /**
     * The property shapes a shape naming {@code sh:class} constrains: the shape itself, and, when it
     * is an alternative of an {@code sh:or}, every shape carrying that list.
     */
    private Stream<BlankNodeOrIRI> constrainedShapes(final BlankNodeOrIRI classShape) {
        List<BlankNodeOrIRI> found = new ArrayList<>(List.of(classShape));
        shapes.stream(null, VocabRdf.FIRST, classShape).map(Triple::getSubject).forEach(cell -> {
            BlankNodeOrIRI head = cell;
            Optional<BlankNodeOrIRI> previous = listPredecessor(head);
            while (previous.isPresent()) {
                head = previous.get();
                previous = listPredecessor(head);
            }
            shapes.stream(null, OR, head).map(Triple::getSubject).forEach(found::add);
        });
        return found.stream();
    }

    private Optional<BlankNodeOrIRI> listPredecessor(final BlankNodeOrIRI cell) {
        return shapes.stream(null, VocabRdf.REST, cell).map(Triple::getSubject).findFirst();
    }

    /**
     * The resource type among {@code types}.
     *
     * @param types the {@code rdf:type} values of a node
     * @return the resource type, empty if none of them is one
     * @throws SubmitRejectedException if they name resource types with different code prefixes
     */
    public Optional<ResourceType> resourceTypeOf(final Set<IRI> types) {
        List<ResourceType> resourceTypes = resourceTypesOf(types);
        if (resourceTypes.size() > 1) {
            throw new SubmitRejectedException("a resource has exactly one resource type, but this one names "
                    + resourceTypes.stream().map(type -> type.type().getIRIString()).toList());
        }
        return resourceTypes.stream().findFirst();
    }

    /**
     * The resource types among {@code types}. Several sharing one code prefix count as one, the first by
     * IRI: they say the same about a resource.
     *
     * @param types the {@code rdf:type} values of a node
     * @return the resource type, none if no type is one; more than one, sorted by IRI, if they contradict
     *         each other
     */
    public List<ResourceType> resourceTypesOf(final Set<IRI> types) {
        List<ResourceType> resourceTypes = types.stream().filter(codePrefixByType::containsKey)
                .sorted(Comparator.comparing(IRI::getIRIString))
                .map(type -> new ResourceType(type, codePrefixByType.get(type)))
                .toList();
        return resourceTypes.stream().map(ResourceType::codePrefix).distinct().count() > 1 ? resourceTypes
                : resourceTypes.stream().limit(1).toList();
    }

    /**
     * The status field of a node typed with {@code types}: the one a shape on one of the types or a
     * superclass marks with {@code arkres:initialStatus}.
     *
     * @param types the {@code rdf:type} values of a node
     * @return the status field, empty for a type without status rules
     * @throws SubmitRejectedException if the types reach two different status fields - one class
     *                                  never does, the schema build rejects that, so only a node typed
     *                                  with several unrelated classes can
     */
    public Optional<StatusField> statusField(final Set<IRI> types) {
        Set<StatusField> found = statusFields(types);
        if (found.size() > 1) {
            throw new SubmitRejectedException("a resource has at most one status field, but one typed "
                    + types.stream().map(IRI::getIRIString).sorted().toList() + " reaches "
                    + found.stream().map(field -> field.property().getIRIString()).sorted().toList()
                    + "; type it with one class only");
        }
        return found.stream().findFirst();
    }

    /**
     * The status fields of a node typed with {@code types}, see {@link #statusField}, which rejects more
     * than one.
     *
     * @param types the {@code rdf:type} values of a node
     * @return the status fields, more than one only for a node typed with several unrelated classes
     */
    public Set<StatusField> statusFields(final Set<IRI> types) {
        return types.stream()
                .flatMap(type -> superclasses(type).stream())
                .map(statusFieldByClass::get)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
    }

    /**
     * The unique keys of a node typed with {@code types}: those of each type and of its superclasses.
     *
     * @param types the {@code rdf:type} values of a node
     * @return the keys, empty for a type without one
     */
    public List<UniqueKey> uniqueKeys(final Set<IRI> types) {
        return types.stream()
                .flatMap(type -> superclasses(type).stream())
                .distinct()
                .flatMap(type -> uniqueKeysByType.getOrDefault(type, List.of()).stream())
                .distinct()
                .toList();
    }

    /**
     * The owned field a property names.
     *
     * @param property a field's property
     * @return the owned field, empty if the property refers to values it does not own
     */
    public Optional<OwnedField> ownedField(final IRI property) {
        return Optional.ofNullable(ownedFieldByProperty.get(property));
    }

    /**
     * Whether {@code type} is a class of resources: a resource type or a superclass of one. A node of
     * such a class is a resource of its own and has an IRI, never a value written inline.
     *
     * @param type a class
     * @return true for a resource type and every superclass of one
     */
    public boolean isResourceClass(final IRI type) {
        return codePrefixByType.keySet().stream().anyMatch(resourceType -> superclasses(resourceType).contains(type));
    }

    /**
     * The resource types this schema knows, by IRI.
     *
     * @return the resource type IRIs
     */
    public Set<String> resourceTypes() {
        return codePrefixByType.keySet().stream().map(IRI::getIRIString).collect(Collectors.toUnmodifiableSet());
    }

    private static Optional<RDFTerm> single(final ReadableGraph graph, final RDFTerm subject, final IRI property) {
        if (!(subject instanceof BlankNodeOrIRI node)) {
            return Optional.empty();
        }
        return graph.stream(node, property, null).map(Triple::getObject).findFirst();
    }

    private static String lexical(final RDFTerm term) {
        if (term instanceof Literal literal) {
            return literal.getLexicalForm();
        }
        throw new IllegalStateException("expected a literal, found " + term);
    }

    /**
     * A resource type and the prefix of its business codes.
     *
     * @param type       the class
     * @param codePrefix the literal its codes start with, empty for a type without codes
     */
    public record ResourceType(IRI type, Optional<String> codePrefix) {
    }

    /**
     * A field that owns its values as children of the resource.
     *
     * @param property   the field's property
     * @param childKind  the fragment kind naming its children ({@code <resource>#<kind>-<id>})
     * @param orderedBy  the property carrying each child's position
     * @param childClass the class the shapes require of a child; every new child is typed with it
     */
    public record OwnedField(IRI property, String childKind, IRI orderedBy, IRI childClass) {
    }

    /**
     * The field carrying the status of a resource type, with the rules of its changes.
     *
     * @param property    the field's property
     * @param initial     the status every created resource starts with
     * @param transitions the allowed changes
     * @param deletable   the statuses a resource may be deleted in; empty for deletion in every status
     * @param groups      the field groups that freeze outside their editable statuses
     */
    public record StatusField(IRI property, RDFTerm initial, Set<Transition> transitions, Set<RDFTerm> deletable,
            List<FieldGroup> groups) {

        /**
         * Copies the collections.
         */
        public StatusField {
            transitions = Set.copyOf(transitions);
            deletable = Set.copyOf(deletable);
            groups = List.copyOf(groups);
        }

        /**
         * The transition from one status to another.
         *
         * @param from the status before the document
         * @param to   the status after it
         * @return the transition, empty if the field allows no such change
         */
        public Optional<Transition> transition(final RDFTerm from, final RDFTerm to) {
            return transitions.stream().filter(transition -> transition.from().equals(from)
                    && transition.to().equals(to)).findFirst();
        }

        /**
         * Whether a resource in {@code status} may be deleted.
         *
         * @param status the status before the document
         * @return true if the field names no deletable status or names this one
         */
        public boolean deletableIn(final RDFTerm status) {
            return deletable.isEmpty() || deletable.contains(status);
        }
    }

    /**
     * One allowed change of a status field.
     *
     * @param from       the status it leaves
     * @param to         the status it reaches
     * @param conditions the named shapes the resource must satisfy after the document, sorted
     * @param defaults   the values written when the transition is taken, sorted by field
     */
    public record Transition(RDFTerm from, RDFTerm to, List<IRI> conditions, List<DefaultValue> defaults) {

        /**
         * Copies the lists.
         */
        public Transition {
            conditions = List.copyOf(conditions);
            defaults = List.copyOf(defaults);
        }
    }

    /**
     * Fields a document changes freely only in some statuses, judged by the status before the
     * document. In any other status the group only grows: a field that owns no children keeps every
     * value and takes only values in a language none of the group's fields carries yet; a field that
     * owns its children keeps every child with its position and values, takes new children after the
     * last, and a kept child takes only text in a language that child does not carry yet.
     *
     * @param fields   the fields of the group
     * @param editable the statuses in which a document changes them freely, at least one
     */
    public record FieldGroup(Set<IRI> fields, Set<RDFTerm> editable) {

        /**
         * Copies the sets.
         */
        public FieldGroup {
            fields = Set.copyOf(fields);
            editable = Set.copyOf(editable);
        }

        /**
         * Whether a document changes the group freely in {@code status}.
         *
         * @param status the status before the document
         * @return true if the group names it as editable
         */
        public boolean editableIn(final RDFTerm status) {
            return editable.contains(status);
        }
    }

    /**
     * Fields no two resources of a type hold the same values in, after a document. Compared are the
     * value sets of every field of the key; a resource without a value in one of them is not compared.
     *
     * @param type   the resource type carrying the key; it holds for the type's subclasses as well
     * @param fields the fields of the key, sorted by IRI, none owning children
     * @param lookupEdge a field of the key whose shapes name a {@code sh:class}: every resource holding the
     *               same values holds an edge over it to the same resource, so the engine finds the
     *               stored ones over the edges pointing at that resource
     */
    public record UniqueKey(IRI type, List<IRI> fields, IRI lookupEdge, Optional<UnorderedPair> unorderedPair) {

        /**
         * Copies the fields.
         */
        public UniqueKey {
            Objects.requireNonNull(type, "type");
            fields = List.copyOf(fields);
            Objects.requireNonNull(lookupEdge, "lookupEdge");
            Objects.requireNonNull(unorderedPair, "unorderedPair");
        }

        /**
         * A key whose fields are all compared in their order.
         *
         * @param type       the resource type carrying the key
         * @param fields     the fields of the key
         * @param lookupEdge the edge the engine finds the stored resources to compare over
         */
        public UniqueKey(final IRI type, final List<IRI> fields, final IRI lookupEdge) {
            this(type, fields, lookupEdge, Optional.empty());
        }

        /**
         * The other field of the unordered pair, if {@code field} is one of its two.
         *
         * @param field a field of the key
         * @return the partner field, empty for a field outside the pair or a key without one
         */
        public Optional<IRI> partnerOf(final IRI field) {
            return unorderedPair.flatMap(pair -> pair.partnerOf(field));
        }
    }

    /**
     * Two fields of a unique key compared as an unordered pair while a third field of the key holds
     * only listed values ({@code arkres:unorderedPair}): two resources both meeting that condition,
     * equal in every other field of the key and equal crosswise in the two, hold the same key.
     *
     * @param fields     the two pair fields, sorted by IRI, each an edge whose shapes name a {@code sh:class}
     * @param whenField  the key field whose values decide whether the pair is unordered
     * @param whenValues the values under which it is; a resource whose when field holds values and only
     *                   these meets the condition
     */
    public record UnorderedPair(List<IRI> fields, IRI whenField, Set<RDFTerm> whenValues) {

        /**
         * Copies the collections.
         */
        public UnorderedPair {
            fields = List.copyOf(fields);
            Objects.requireNonNull(whenField, "whenField");
            whenValues = Set.copyOf(whenValues);
        }

        /**
         * Whether the condition holds for the values a resource holds in the fields of the key.
         *
         * @param values the values per key field
         * @return true if the when field holds values and only listed ones
         */
        public boolean holdsFor(final Map<IRI, Set<RDFTerm>> values) {
            Set<RDFTerm> held = values.getOrDefault(whenField, Set.of());
            return !held.isEmpty() && whenValues.containsAll(held);
        }

        /**
         * The other pair field.
         *
         * @param field a field of the key
         * @return the other of the two, empty for a field that is none of them
         */
        public Optional<IRI> partnerOf(final IRI field) {
            if (fields.get(0).equals(field)) {
                return Optional.of(fields.get(1));
            }
            if (fields.get(1).equals(field)) {
                return Optional.of(fields.get(0));
            }
            return Optional.empty();
        }
    }

    /**
     * A value a transition writes into a field unless the document names that field itself.
     *
     * @param field the field
     * @param value the value, or {@code arkres:today} for the day the document is applied
     */
    public record DefaultValue(IRI field, RDFTerm value) {

        /**
         * Whether the value stands for the day the document is applied.
         *
         * @return true for {@code arkres:today}
         */
        public boolean today() {
            return value instanceof IRI iri && ArkresVocabulary.TODAY.equals(iri.getIRIString());
        }
    }
}
