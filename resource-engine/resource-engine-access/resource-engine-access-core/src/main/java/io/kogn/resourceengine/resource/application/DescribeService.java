// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package io.kogn.resourceengine.resource.application;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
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
import io.kogn.rdf.terms.vocab.VocabDct;
import io.kogn.rdf.terms.vocab.VocabRdf;
import io.kogn.rdf.terms.vocab.VocabRdfs;
import io.kogn.rdf.terms.vocab.VocabXsd;

import io.kogn.resourceengine.kernel.DisplayLocale;
import io.kogn.resourceengine.kernel.LocalizedLiteral;
import io.kogn.resourceengine.resource.application.port.in.ChangeExample;
import io.kogn.resourceengine.resource.application.port.in.DescribeResourceType;
import io.kogn.resourceengine.resource.application.port.in.FieldDescription;
import io.kogn.resourceengine.resource.application.port.in.FieldDescription.Kind;
import io.kogn.resourceengine.resource.application.port.in.FieldDescription.OwnedChildren;
import io.kogn.resourceengine.resource.application.port.in.FieldDescription.Presence;
import io.kogn.resourceengine.resource.application.port.in.ResourceCatalog;
import io.kogn.resourceengine.resource.application.port.in.ResourceCatalog.VocabularyTerm;
import io.kogn.resourceengine.resource.application.port.in.ResourceTypeDescription;
import io.kogn.resourceengine.resource.application.port.in.ResourceTypeSummary;
import io.kogn.resourceengine.resource.application.port.in.StatusRules;
import io.kogn.resourceengine.resource.application.port.in.UniqueKeyDescription;
import io.kogn.resourceengine.resource.domain.ArkresVocabulary;
import io.kogn.resourceengine.resource.domain.PrefixBindings;
import io.kogn.resourceengine.resource.domain.ResourceIriBase;
import io.kogn.resourceengine.resource.domain.ResourceSchema;
import io.kogn.resourceengine.resource.domain.ResourceSchema.OwnedField;
import io.kogn.resourceengine.resource.domain.ResourceSchema.UniqueKey;

/**
 * Describes resource types from the shapes and the ontology alone (ADR-59, ADR-69).
 *
 * <p>A type's fields are the property shapes of every node shape that targets the type or one of
 * its superclasses in the ontology; several shapes on one property merge into one field. Labels and
 * comments come from the ontology, rule texts from the {@code sh:message} of the shapes, each in the
 * display language. Nothing here names a class or a property of the model: the only IRIs it knows
 * are those of SHACL, RDF, RDFS, XSD, Dublin Core's identifier and its own {@code arkres:}.</p>
 *
 * <p>The status rules of a type are the rule data {@code submit} applies, read off the same
 * {@link ResourceSchema}: the status field with its initial status, the transitions with their
 * conditions (each named shape with the messages of its constraints) and default values, the
 * deletable statuses and the field groups with their editable statuses. A field marked
 * {@code arkres:immutable} says so itself.</p>
 *
 * <p>The example of a type creates one resource of it with every required field and one child in
 * every owned field. A required edge to a resource type gets a resource of its own in the same
 * document, so the example runs as it stands against an empty dataset. A required status field gets
 * its initial status ({@code arkres:initialStatus}), not the first allowed value.</p>
 *
 * <p>The change examples name that resource by {@link ChangeExample#PLACEHOLDER} and run in their
 * order after the create example once it is replaced by the code or IRI submit returned: an update
 * sets the first text field, or else the first value or choice other than the status field, which
 * changes only along a transition; a type with owned children adds a second child to its
 * first owned field and removes the first; the delete comes last. Neither picks a field that keeps
 * the values its create wrote ({@code arkres:immutable}) or a field of a group not editable in the
 * initial status ({@code arkres:fieldGroup}).</p>
 */
public final class DescribeService implements DescribeResourceType {

    private static final RDF RDF_FACTORY = new SimpleRdf();
    private static final String SHACL = "http://www.w3.org/ns/shacl#";
    private static final IRI PROPERTY = sh("property");
    private static final IRI PATH = sh("path");
    private static final IRI MIN_COUNT = sh("minCount");
    private static final IRI MAX_COUNT = sh("maxCount");
    private static final IRI DATATYPE = sh("datatype");
    private static final IRI CLASS = sh("class");
    private static final IRI OR = sh("or");
    private static final IRI IN = sh("in");
    private static final IRI UNIQUE_LANG = sh("uniqueLang");
    private static final IRI NODE_KIND = sh("nodeKind");
    private static final IRI KIND_IRI = sh("IRI");
    private static final IRI MESSAGE = sh("message");
    private static final IRI SEVERITY = sh("severity");
    private static final IRI WARNING = sh("Warning");
    private static final IRI SPARQL = sh("sparql");
    private static final String LANG_STRING = "http://www.w3.org/1999/02/22-rdf-syntax-ns#langString";
    private static final Set<String> RULE_DATA = Set.of(ArkresVocabulary.RESOURCE_TYPE,
            ArkresVocabulary.CODE_PREFIX, ArkresVocabulary.CHILD_KIND, ArkresVocabulary.ORDERED_BY,
            ArkresVocabulary.INITIAL_STATUS, ArkresVocabulary.TRANSITION_CLASS, ArkresVocabulary.TRANSITION,
            ArkresVocabulary.FROM_STATUS, ArkresVocabulary.TO_STATUS, ArkresVocabulary.CONDITION,
            ArkresVocabulary.DELETABLE_IN, ArkresVocabulary.FIELD_GROUP_CLASS, ArkresVocabulary.FIELD_GROUP,
            ArkresVocabulary.GROUP_FIELD, ArkresVocabulary.EDITABLE_IN, ArkresVocabulary.IMMUTABLE,
            ArkresVocabulary.DEFAULT_CLASS, ArkresVocabulary.DEFAULT, ArkresVocabulary.DEFAULT_FIELD,
            ArkresVocabulary.DEFAULT_VALUE, ArkresVocabulary.TODAY, ArkresVocabulary.UNIQUE_KEY_CLASS,
            ArkresVocabulary.UNIQUE_KEY, ArkresVocabulary.KEY_FIELD, ArkresVocabulary.UNORDERED_PAIR_CLASS,
            ArkresVocabulary.UNORDERED_PAIR, ArkresVocabulary.PAIR_FIELD, ArkresVocabulary.WHEN_FIELD,
            ArkresVocabulary.WHEN_VALUE);
    private static final String EXAMPLE_TEXT = "Example text";
    private static final String EXAMPLE_STRING = "example";
    private static final String DEFAULT_LANGUAGE = "en";
    private static final String CHANGED_TEXT = "Changed example text";
    private static final String ADDED_TEXT = "Added example text";
    private static final int ADDED_POSITION = 2;
    private static final int REMOVED_POSITION = 1;
    private static final int UPDATED_POSITION = 1;

    /**
     * The order fields are listed in: required, recommended, optional, then by prefixed name - shared
     * by {@code describe} and the generic read.
     */
    static final Comparator<FieldDescription> FIELD_ORDER =
            Comparator.comparing(FieldDescription::presence).thenComparing(FieldDescription::name);

    private final ReadableGraph shapes;
    private final ReadableGraph ontology;
    private final ResourceSchema schema;
    private final PrefixBindings prefixes;
    private final ResourceIriBase base;
    private final DisplayLocale defaultLocale;

    /**
     * Creates the service.
     *
     * @param shapes        the shapes the write gate validates against, with their rule data
     * @param ontology      the ontologies of the model and of {@code arkres:}: class hierarchy, labels, comments
     * @param schema        the rule data read off {@code shapes}, and the node shapes of a type over the class
     *                      hierarchy - the same that decide which predicates {@code submit} knows
     * @param prefixes      the prefixes the shipped files bind
     * @param base          the base an IRI a create names for its new resource lies under
     * @param defaultLocale the display language when a call names none
     */
    public DescribeService(final ReadableGraph shapes, final ReadableGraph ontology, final ResourceSchema schema,
            final PrefixBindings prefixes, final ResourceIriBase base, final DisplayLocale defaultLocale) {
        this.shapes = Objects.requireNonNull(shapes, "shapes");
        this.ontology = Objects.requireNonNull(ontology, "ontology");
        this.schema = Objects.requireNonNull(schema, "schema");
        this.prefixes = Objects.requireNonNull(prefixes, "prefixes");
        this.base = Objects.requireNonNull(base, "base");
        this.defaultLocale = Objects.requireNonNull(defaultLocale, "defaultLocale");
    }

    @Override
    public ResourceCatalog catalog(final String displayLocale) {
        DisplayLocale locale = defaultLocale.withRequestedOverride(displayLocale);
        List<ResourceTypeSummary> types = resourceTypes().stream().map(type -> summary(type, locale)).toList();
        List<VocabularyTerm> vocabulary = ontology.stream(null, VocabRdfs.LABEL, null)
                .map(Triple::getSubject)
                .filter(IRI.class::isInstance)
                .map(IRI.class::cast)
                .filter(term -> term.getIRIString().startsWith(ArkresVocabulary.NAMESPACE))
                .filter(term -> !RULE_DATA.contains(term.getIRIString()))
                .distinct()
                .sorted(Comparator.comparing(IRI::getIRIString))
                .map(term -> new VocabularyTerm(prefixes.abbreviate(term.getIRIString()), label(term, locale),
                        comment(term, locale)))
                .toList();
        String names = types.stream().map(ResourceTypeSummary::name).collect(Collectors.joining(" "))
                + " " + vocabulary.stream().map(VocabularyTerm::name).collect(Collectors.joining(" "));
        return new ResourceCatalog(types, vocabulary, prefixes.usedIn(names).declarations(), base.value());
    }

    @Override
    public ResourceTypeDescription describe(final String type, final String displayLocale) {
        Objects.requireNonNull(type, "type");
        IRI iri = resolve(type);
        DisplayLocale locale = defaultLocale.withRequestedOverride(displayLocale);
        ResourceTypeSummary summary = summary(iri, locale);
        List<FieldDescription> fields = fields(iri, locale);
        Optional<StatusRules> status = status(iri, locale);
        List<String> rules = rules(iri, locale);
        List<UniqueKeyDescription> uniqueKeys = schema.uniqueKeys(Set.of(iri)).stream()
                .map(this::uniqueKey)
                .toList();
        String example = example(iri, locale);
        List<ChangeExample> changeExamples = changeExamples(iri, fields, locale);
        String rendered = Stream.of(Stream.of(summary.name(), summary.comment(), example),
                changeExamples.stream().map(ChangeExample::document), rules.stream(),
                uniqueKeys.stream().flatMap(DescribeService::names),
                fields.stream().flatMap(DescribeService::names), status.stream().flatMap(DescribeService::names))
                .flatMap(names -> names)
                .collect(Collectors.joining("\n"));
        return new ResourceTypeDescription(summary, fields, status, rules, uniqueKeys, example, changeExamples,
                prefixes.usedIn(rendered).declarations(), base.value());
    }

    private UniqueKeyDescription uniqueKey(final UniqueKey key) {
        return new UniqueKeyDescription(key.fields().stream().map(this::abbreviate).toList(),
                key.unorderedPair().map(pair -> new UniqueKeyDescription.UnorderedPair(
                        pair.fields().stream().map(this::abbreviate).toList(), abbreviate(pair.whenField()),
                        pair.whenValues().stream().map(value -> value instanceof IRI named ? abbreviate(named)
                                : value.toString()).sorted().toList())));
    }

    private String abbreviate(final IRI iri) {
        return prefixes.abbreviate(iri.getIRIString());
    }

    private static Stream<String> names(final UniqueKeyDescription key) {
        return Stream.concat(key.fields().stream(), key.unorderedPair().stream()
                .flatMap(pair -> Stream.of(Stream.of(pair.whenField()), pair.pairFields().stream(),
                        pair.whenValues().stream()).flatMap(names -> names)));
    }

    private static Stream<String> names(final StatusRules status) {
        return Stream.of(Stream.of(status.field(), status.initialStatus()), status.deletableIn().stream(),
                status.transitions().stream().flatMap(transition -> Stream.of(Stream.of(transition.from(),
                        transition.to()), transition.conditions().stream().flatMap(condition -> Stream.concat(
                                Stream.of(condition.shape()), condition.messages().stream())),
                        transition.defaults().stream().flatMap(value -> Stream.of(value.field(), value.value())))
                        .flatMap(names -> names)),
                status.frozenGroups().stream().flatMap(group -> Stream.concat(group.fields().stream(),
                        group.editableIn().stream())))
                .flatMap(names -> names);
    }

    private static Stream<String> names(final FieldDescription field) {
        return Stream.of(Stream.of(field.name(), field.comment()), field.datatype().stream(),
                field.valueTypes().stream(), field.allowedValues().stream(), field.rules().stream(),
                field.children().stream().flatMap(children -> Stream.concat(Stream.of(children.orderedBy()),
                        children.fields().stream().flatMap(DescribeService::names))))
                .flatMap(names -> names);
    }

    private List<IRI> resourceTypes() {
        return schema.resourceTypes().stream()
                .map(RDF_FACTORY::createIRI)
                .sorted(Comparator.comparing(type -> prefixes.abbreviate(type.getIRIString())))
                .toList();
    }

    private IRI resolve(final String type) {
        Optional<IRI> resolved = prefixes.expand(type)
                .filter(schema.resourceTypes()::contains)
                .map(RDF_FACTORY::createIRI);
        return resolved.orElseThrow(() -> new IllegalArgumentException("\"" + type + "\" is no resource type;"
                + " the resource types are " + resourceTypes().stream()
                        .map(known -> prefixes.abbreviate(known.getIRIString())).toList()
                + ". Name a type by its prefixed name or its full IRI.\n" + prefixes.declarations()));
    }

    private ResourceTypeSummary summary(final IRI type, final DisplayLocale locale) {
        return new ResourceTypeSummary(type.getIRIString(), prefixes.abbreviate(type.getIRIString()),
                label(type, locale), comment(type, locale), codePrefix(type));
    }

    private Optional<String> codePrefix(final IRI type) {
        return schema.resourceTypeOf(Set.of(type)).flatMap(ResourceSchema.ResourceType::codePrefix);
    }

    List<FieldDescription> fields(final IRI type, final DisplayLocale locale) {
        boolean coded = codePrefix(type).isPresent();
        Set<IRI> immutable = schema.immutableFields(Set.of(type));
        Map<IRI, List<BlankNodeOrIRI>> shapesByPath = new LinkedHashMap<>();
        nodeShapes(type).forEach(node -> shapes.stream(node, PROPERTY, null)
                .map(Triple::getObject)
                .filter(BlankNodeOrIRI.class::isInstance)
                .map(BlankNodeOrIRI.class::cast)
                .forEach(property -> single(shapes, property, PATH).filter(IRI.class::isInstance)
                        .map(IRI.class::cast)
                        .ifPresent(path -> shapesByPath.computeIfAbsent(path, any -> new ArrayList<>())
                                .add(property))));
        return shapesByPath.entrySet().stream()
                .map(entry -> field(entry.getKey(), entry.getValue(), coded, immutable.contains(entry.getKey()),
                        locale))
                .sorted(FIELD_ORDER)
                .toList();
    }

    private FieldDescription field(final IRI path, final List<BlankNodeOrIRI> propertyShapes, final boolean coded,
            final boolean immutable, final DisplayLocale locale) {
        int required = 0;
        int recommended = 0;
        Optional<Integer> maxCount = Optional.empty();
        for (BlankNodeOrIRI shape : propertyShapes) {
            boolean warning = single(shapes, shape, SEVERITY).filter(WARNING::equals).isPresent();
            int min = integer(shape, MIN_COUNT).orElse(0);
            if (warning) {
                recommended = Math.max(recommended, min);
                continue;
            }
            required = Math.max(required, min);
            Optional<Integer> max = integer(shape, MAX_COUNT);
            if (max.isPresent()) {
                maxCount = Optional.of(maxCount.map(earlier -> Math.min(earlier, max.get())).orElse(max.get()));
            }
        }
        Presence presence = required > 0 ? Presence.REQUIRED
                : recommended > 0 ? Presence.RECOMMENDED : Presence.OPTIONAL;
        Optional<String> datatype = values(propertyShapes, DATATYPE).filter(IRI.class::isInstance)
                .map(term -> ((IRI) term).getIRIString()).findFirst();
        List<String> valueTypes = Stream.concat(values(propertyShapes, CLASS),
                values(propertyShapes, OR).flatMap(this::list)
                        .filter(BlankNodeOrIRI.class::isInstance)
                        .flatMap(alternative -> shapes.stream((BlankNodeOrIRI) alternative, CLASS, null))
                        .map(Triple::getObject))
                .filter(IRI.class::isInstance)
                .map(term -> prefixes.abbreviate(((IRI) term).getIRIString()))
                .distinct()
                .toList();
        List<String> allowed = values(propertyShapes, IN).flatMap(this::list).map(this::turtle).distinct().toList();
        boolean onePerLanguage = values(propertyShapes, UNIQUE_LANG).anyMatch(DescribeService::isTrue);
        boolean iriValued = values(propertyShapes, NODE_KIND).anyMatch(KIND_IRI::equals);
        Optional<OwnedField> owned = schema.ownedField(path);
        Kind kind = owned.isPresent() ? Kind.CHILDREN
                : !allowed.isEmpty() ? Kind.CHOICE
                : !valueTypes.isEmpty() || iriValued ? Kind.REFERENCE
                : onePerLanguage || datatype.filter(LANG_STRING::equals).isPresent() ? Kind.TEXT
                : Kind.VALUE;
        List<String> rules = propertyShapes.stream()
                .map(shape -> text(shapes, shape, MESSAGE, locale))
                .flatMap(Optional::stream)
                .distinct()
                .toList();
        Optional<OwnedChildren> children = owned.map(field -> new OwnedChildren(field.childKind(),
                prefixes.abbreviate(field.orderedBy().getIRIString()), fields(field.childClass(), locale)));
        return new FieldDescription(path.getIRIString(), prefixes.abbreviate(path.getIRIString()),
                label(path, locale), comment(path, locale), kind, presence, maxCount,
                datatype.map(prefixes::abbreviate), valueTypes, allowed, onePerLanguage,
                coded && VocabDct.IDENTIFIER.equals(path), immutable, rules, children);
    }

    /**
     * The status rules of {@code type}, read off the same rule data {@code submit} applies.
     */
    private Optional<StatusRules> status(final IRI type, final DisplayLocale locale) {
        return schema.statusField(Set.of(type)).map(field -> new StatusRules(
                abbreviated(field.property().getIRIString()), turtle(field.initial()),
                field.transitions().stream()
                        .map(transition -> new StatusRules.Transition(turtle(transition.from()),
                                turtle(transition.to()),
                                transition.conditions().stream()
                                        .map(condition -> new StatusRules.Condition(
                                                abbreviated(condition.getIRIString()), messages(condition, locale)))
                                        .sorted(Comparator.comparing(StatusRules.Condition::shape))
                                        .toList(),
                                transition.defaults().stream()
                                        .map(value -> new StatusRules.DefaultValue(
                                                abbreviated(value.field().getIRIString()), turtle(value.value()),
                                                value.today()))
                                        .sorted(Comparator.comparing(StatusRules.DefaultValue::field))
                                        .toList()))
                        .sorted(Comparator.comparing(StatusRules.Transition::from)
                                .thenComparing(StatusRules.Transition::to))
                        .toList(),
                field.deletable().stream().map(this::turtle).sorted().toList(),
                field.groups().stream()
                        .map(group -> new StatusRules.FieldGroup(
                                group.fields().stream().map(property -> abbreviated(property.getIRIString()))
                                        .sorted().toList(),
                                group.editable().stream().map(this::turtle).sorted().toList()))
                        .toList()));
    }

    /**
     * The messages of a condition: its own, then those of its property and SPARQL constraints.
     */
    private List<String> messages(final IRI condition, final DisplayLocale locale) {
        return Stream.concat(Stream.of(condition), Stream.of(PROPERTY, SPARQL)
                        .flatMap(constraint -> shapes.stream(condition, constraint, null))
                        .map(Triple::getObject)
                        .filter(BlankNodeOrIRI.class::isInstance)
                        .map(BlankNodeOrIRI.class::cast))
                .map(shape -> text(shapes, shape, MESSAGE, locale))
                .flatMap(Optional::stream)
                .distinct()
                .toList();
    }

    private List<String> rules(final IRI type, final DisplayLocale locale) {
        return nodeShapes(type).stream()
                .flatMap(node -> Stream.concat(Stream.of(node),
                        shapes.stream(node, SPARQL, null).map(Triple::getObject)
                                .filter(BlankNodeOrIRI.class::isInstance)
                                .map(BlankNodeOrIRI.class::cast)))
                .map(node -> text(shapes, node, MESSAGE, locale))
                .flatMap(Optional::stream)
                .distinct()
                .toList();
    }

    private List<BlankNodeOrIRI> nodeShapes(final IRI type) {
        return schema.nodeShapes(type);
    }

    // --- example -------------------------------------------------------------

    private String example(final IRI type, final DisplayLocale locale) {
        ExampleWriter writer = new ExampleWriter(language(locale), locale, EXAMPLE_TEXT);
        writer.create(type);
        String body = writer.text();
        return prefixes.usedIn(body).declarations() + body;
    }

    private static String language(final DisplayLocale locale) {
        return Optional.ofNullable(locale.requested()).map(Locale::getLanguage)
                .filter(tag -> !tag.isBlank()).orElse(DEFAULT_LANGUAGE);
    }

    private List<ChangeExample> changeExamples(final IRI type, final List<FieldDescription> fields,
            final DisplayLocale locale) {
        String language = language(locale);
        String object = ChangeExample.PLACEHOLDER;
        String note = "# Replace " + object + " by " + codePrefix(type).map(prefix -> "<" + prefix + "12> (its code)"
                + " or <IRI>").orElse("<IRI>") + ", in angle brackets, as submit returned it for the resource of"
                + " the create example.\n";
        List<ChangeExample> examples = new ArrayList<>();
        updateValue(type, fields, language).ifPresent(set -> examples.add(change(ArkresVocabulary.UPDATE, note,
                activity(ArkresVocabulary.UPDATE, object) + " ;\n    " + abbreviated(ArkresVocabulary.SET)
                        + " [ " + set + " ] .\n")));
        fields.stream().filter(field -> field.kind() == Kind.CHILDREN && changeable(type, field)).findFirst()
                .ifPresent(owned -> {
            ExampleWriter writer = new ExampleWriter(language, locale, ADDED_TEXT);
            String child = writer.child(owned.children().orElseThrow(), ADDED_POSITION);
            examples.add(change(ArkresVocabulary.ADD_TO, note, writer.text()
                    + activity(ArkresVocabulary.ADD_TO, object) + " ;\n    " + abbreviated(ArkresVocabulary.FIELD)
                    + " " + owned.name() + " ;\n    " + abbreviated(ArkresVocabulary.VALUE) + " " + child + " .\n"));
            childText(owned).ifPresent(text -> examples.add(change(ArkresVocabulary.UPDATE_IN, note,
                    activity(ArkresVocabulary.UPDATE_IN, object) + " ;\n    " + abbreviated(ArkresVocabulary.FIELD)
                            + " " + owned.name() + " ;\n    " + abbreviated(ArkresVocabulary.POSITION) + " "
                            + UPDATED_POSITION + " ;\n    " + abbreviated(ArkresVocabulary.SET) + " [ " + text.name()
                            + " \"" + CHANGED_TEXT + "\"@" + language + " ] .\n")));
            examples.add(change(ArkresVocabulary.REMOVE_FROM, note, activity(ArkresVocabulary.REMOVE_FROM, object)
                    + " ;\n    " + abbreviated(ArkresVocabulary.FIELD) + " " + owned.name() + " ;\n    "
                    + abbreviated(ArkresVocabulary.POSITION) + " " + REMOVED_POSITION + " .\n"));
        });
        examples.add(change(ArkresVocabulary.DELETE, note, activity(ArkresVocabulary.DELETE, object) + " .\n"));
        return examples;
    }

    /**
     * The first text field of a child of {@code owned} an update-in may change: not assigned and not
     * immutable for the child class.
     */
    private Optional<FieldDescription> childText(final FieldDescription owned) {
        Set<IRI> childClass = schema.ownedField(RDF_FACTORY.createIRI(owned.iri()))
                .map(field -> Set.of(field.childClass())).orElse(Set.of());
        Set<IRI> immutable = schema.immutableFields(childClass);
        return owned.children().orElseThrow().fields().stream()
                .filter(field -> !field.assigned() && field.kind() == Kind.TEXT)
                .filter(field -> !immutable.contains(RDF_FACTORY.createIRI(field.iri())))
                .findFirst();
    }

    /**
     * The initial status, when {@code field} is the status field of {@code type}: a created resource
     * starts there whatever its first allowed value is.
     */
    private Optional<String> initialStatus(final IRI type, final FieldDescription field) {
        return schema.statusField(Set.of(type))
                .filter(status -> status.property().getIRIString().equals(field.iri()))
                .map(status -> turtle(status.initial()));
    }

    private Optional<String> updateValue(final IRI type, final List<FieldDescription> fields,
            final String language) {
        Optional<FieldDescription> text = fields.stream()
                .filter(field -> !field.assigned() && field.kind() == Kind.TEXT && changeable(type, field)).findFirst();
        if (text.isPresent()) {
            return text.map(field -> field.name() + " \"" + CHANGED_TEXT + "\"@" + language);
        }
        return fields.stream()
                .filter(field -> !field.assigned() && (field.kind() == Kind.VALUE || field.kind() == Kind.CHOICE))
                .filter(field -> initialStatus(type, field).isEmpty() && changeable(type, field))
                .findFirst()
                .map(field -> field.name() + " " + (field.kind() == Kind.VALUE ? literal(field.datatype())
                        : field.allowedValues().get(field.allowedValues().size() - 1)));
    }

    /**
     * Whether a document changes {@code field} of a freshly created resource freely: it is not
     * immutable, and no field group holds it that the initial status does not name as editable.
     */
    private boolean changeable(final IRI type, final FieldDescription field) {
        IRI property = RDF_FACTORY.createIRI(field.iri());
        if (schema.immutableFields(Set.of(type)).contains(property)) {
            return false;
        }
        return schema.statusField(Set.of(type)).map(status -> status.groups().stream()
                .noneMatch(group -> group.fields().contains(property) && !group.editableIn(status.initial())))
                .orElse(true);
    }

    private ChangeExample change(final String activity, final String note, final String body) {
        return new ChangeExample(abbreviated(activity), prefixes.usedIn(body).declarations() + note + body);
    }

    private String activity(final String activity, final String object) {
        return "[] a " + abbreviated(activity) + " ; " + abbreviated(ArkresVocabulary.OBJECT) + " " + object;
    }

    private String abbreviated(final String iri) {
        return prefixes.abbreviate(iri);
    }

    /**
     * Writes the creates of one example document, one per resource it needs.
     */
    private final class ExampleWriter {

        /** Most resources one example writes, counted as nodes, not as distinct types. */
        private static final int MAX_RESOURCES = 4;

        private final String language;
        private final DisplayLocale locale;
        private final String exampleText;
        private final Map<IRI, String> created = new LinkedHashMap<>();
        private final StringBuilder text = new StringBuilder();
        private int nodes;

        private ExampleWriter(final String language, final DisplayLocale locale, final String exampleText) {
            this.language = language;
            this.locale = locale;
            this.exampleText = exampleText;
        }

        private String create(final IRI type) {
            String existing = created.get(type);
            if (existing != null) {
                return existing;
            }
            return createNew(type);
        }

        /**
         * Writes one more resource of {@code type}. Two required references of one resource to the
         * same type get two resources, so a rule that keeps them apart (a relationship between two
         * different contexts) holds in the example.
         */
        private String createNew(final IRI type) {
            String node = "_:" + localName(type).toLowerCase(Locale.ROOT) + nodes;
            nodes++;
            created.putIfAbsent(type, node);
            Set<String> referenced = new HashSet<>();
            List<String> lines = new ArrayList<>();
            for (FieldDescription field : fields(type, locale)) {
                if (field.assigned() || field.presence() != Presence.REQUIRED && field.kind() != Kind.CHILDREN) {
                    continue;
                }
                Optional<String> value = initialStatus(type, field).or(() -> value(field, referenced));
                value.ifPresent(written -> lines.add(field.name() + " " + written));
            }
            StringBuilder resource = new StringBuilder()
                    .append("[] a ").append(prefixes.abbreviate(ArkresVocabulary.CREATE)).append(" ; ")
                    .append(prefixes.abbreviate(ArkresVocabulary.OBJECT)).append(' ').append(node).append(" .\n")
                    .append(node).append(" a ").append(prefixes.abbreviate(type.getIRIString()));
            lines.forEach(line -> resource.append(" ;\n    ").append(line));
            text.append(resource).append(" .\n");
            return node;
        }

        private Optional<String> value(final FieldDescription field, final Set<String> referenced) {
            return switch (field.kind()) {
                case TEXT -> Optional.of("\"" + exampleText + "\"@" + language);
                case VALUE -> Optional.of(literal(field.datatype()));
                case CHOICE -> field.allowedValues().stream().findFirst();
                case REFERENCE -> reference(field, referenced);
                case CHILDREN -> field.children().map(children -> child(children, 1));
            };
        }

        private Optional<String> reference(final FieldDescription field, final Set<String> referenced) {
            Optional<IRI> target = field.valueTypes().stream()
                    .map(prefixes::expand)
                    .flatMap(Optional::stream)
                    .filter(schema.resourceTypes()::contains)
                    .findFirst()
                    .map(RDF_FACTORY::createIRI);
            if (target.isEmpty()) {
                return Optional.empty();
            }
            String existing = created.get(target.get());
            if (existing != null && !referenced.contains(existing)) {
                referenced.add(existing);
                return Optional.of(existing);
            }
            if (nodes >= MAX_RESOURCES) {
                return Optional.empty();
            }
            String node = createNew(target.get());
            referenced.add(node);
            return Optional.of(node);
        }

        private String child(final OwnedChildren children, final int position) {
            List<String> lines = new ArrayList<>();
            lines.add(children.orderedBy() + " " + position);
            for (FieldDescription field : children.fields()) {
                if (field.name().equals(children.orderedBy()) || field.presence() != Presence.REQUIRED) {
                    continue;
                }
                value(field, new HashSet<>()).ifPresent(value -> lines.add(field.name() + " " + value));
            }
            return "[ " + String.join(" ; ", lines) + " ]";
        }

        private String text() {
            return text.toString();
        }
    }

    private String literal(final Optional<String> datatype) {
        Optional<String> iri = datatype.flatMap(prefixes::expand);
        if (iri.isEmpty() || iri.get().equals(VocabXsd.STRING.getIRIString())) {
            return "\"" + EXAMPLE_STRING + "\"";
        }
        String dt = iri.get();
        if (dt.equals(VocabXsd.INTEGER.getIRIString()) || dt.equals(VocabXsd.NON_NEGATIVE_INTEGER.getIRIString())) {
            return "1";
        }
        if (dt.equals(VocabXsd.BOOLEAN.getIRIString())) {
            return "true";
        }
        if (dt.equals(VocabXsd.DECIMAL.getIRIString())) {
            return "1.0";
        }
        if (dt.equals(VocabXsd.DATE.getIRIString())) {
            return "\"2026-01-01\"^^" + prefixes.abbreviate(dt);
        }
        if (dt.equals(VocabXsd.DATETIME.getIRIString())) {
            return "\"2026-01-01T00:00:00Z\"^^" + prefixes.abbreviate(dt);
        }
        return "\"" + EXAMPLE_STRING + "\"^^" + prefixes.abbreviate(dt);
    }

    // --- graph reading -------------------------------------------------------

    private String label(final IRI term, final DisplayLocale locale) {
        return text(ontology, term, VocabRdfs.LABEL, locale).orElseGet(() -> localName(term));
    }

    private String comment(final IRI term, final DisplayLocale locale) {
        return text(ontology, term, VocabRdfs.COMMENT, locale).orElse("");
    }

    private static Optional<String> text(final ReadableGraph graph, final BlankNodeOrIRI subject, final IRI property,
            final DisplayLocale locale) {
        List<LocalizedLiteral> candidates = graph.stream(subject, property, null)
                .map(Triple::getObject)
                .filter(Literal.class::isInstance)
                .map(Literal.class::cast)
                .map(literal -> literal.getLanguageTag()
                        .map(tag -> LocalizedLiteral.tagged(literal.getLexicalForm(), tag))
                        .orElseGet(() -> LocalizedLiteral.untagged(literal.getLexicalForm())))
                .toList();
        return locale.select(candidates).map(LocalizedLiteral::value);
    }

    private Stream<RDFTerm> values(final List<BlankNodeOrIRI> subjects, final IRI property) {
        return subjects.stream().flatMap(subject -> shapes.stream(subject, property, null)).map(Triple::getObject);
    }

    private Optional<Integer> integer(final BlankNodeOrIRI subject, final IRI property) {
        return single(shapes, subject, property).filter(Literal.class::isInstance)
                .map(term -> Integer.valueOf(((Literal) term).getLexicalForm()));
    }

    private Stream<RDFTerm> list(final RDFTerm head) {
        List<RDFTerm> items = new ArrayList<>();
        RDFTerm node = head;
        while (node instanceof BlankNodeOrIRI cell && !VocabRdf.NIL.equals(cell)) {
            single(shapes, cell, VocabRdf.FIRST).ifPresent(items::add);
            node = single(shapes, cell, VocabRdf.REST).orElse(VocabRdf.NIL);
        }
        return items.stream();
    }

    private String turtle(final RDFTerm term) {
        if (term instanceof IRI iri) {
            return prefixes.abbreviate(iri.getIRIString());
        }
        if (term instanceof Literal literal) {
            String quoted = "\"" + literal.getLexicalForm().replace("\\", "\\\\").replace("\"", "\\\"") + "\"";
            if (literal.getLanguageTag().isPresent()) {
                return quoted + "@" + literal.getLanguageTag().get();
            }
            String datatype = literal.getDatatype().getIRIString();
            return datatype.equals(VocabXsd.STRING.getIRIString()) ? quoted
                    : quoted + "^^" + prefixes.abbreviate(datatype);
        }
        return term.toString();
    }

    private static Optional<RDFTerm> single(final ReadableGraph graph, final BlankNodeOrIRI subject,
            final IRI property) {
        return graph.stream(subject, property, null).map(Triple::getObject).findFirst();
    }

    private static boolean isTrue(final RDFTerm term) {
        return term instanceof Literal literal && Boolean.parseBoolean(literal.getLexicalForm());
    }

    private static String localName(final IRI term) {
        String iri = term.getIRIString();
        int cut = Math.max(iri.lastIndexOf('#'), Math.max(iri.lastIndexOf('/'), iri.lastIndexOf(':')));
        return iri.substring(cut + 1);
    }

    private static IRI sh(final String localName) {
        return RDF_FACTORY.createIRI(SHACL + localName);
    }
}
