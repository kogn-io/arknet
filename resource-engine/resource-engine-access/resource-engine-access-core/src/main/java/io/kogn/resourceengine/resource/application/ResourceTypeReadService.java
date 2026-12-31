// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package io.kogn.resourceengine.resource.application;

import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import io.kogn.rdf.terms.IRI;
import io.kogn.rdf.terms.Literal;
import io.kogn.rdf.terms.RDF;
import io.kogn.rdf.terms.ReadableGraph;
import io.kogn.rdf.terms.SimpleRdf;
import io.kogn.rdf.terms.Triple;
import io.kogn.rdf.terms.vocab.VocabRdf;
import io.kogn.rdf.terms.vocab.VocabRdfs;

import io.kogn.resourceengine.kernel.DisplayLocale;
import io.kogn.resourceengine.kernel.LocalizedLiteral;
import io.kogn.resourceengine.resource.application.port.in.AtMostOne;
import io.kogn.resourceengine.resource.application.port.in.FieldDescription;
import io.kogn.resourceengine.resource.application.port.in.ReadResourceTypes;
import io.kogn.resourceengine.resource.domain.ArkresVocabulary;
import io.kogn.resourceengine.resource.domain.PrefixBindings;
import io.kogn.resourceengine.resource.domain.ResourceSchema;

/**
 * Tells a rendering what the shapes and the ontology say about the resource types. Which fields a type has
 * and in which order comes from {@link DescribeService}, so {@code describe} and every rendering agree.
 */
public final class ResourceTypeReadService implements ReadResourceTypes {

    private static final RDF RDF_FACTORY = new SimpleRdf();
    private static final String OWL = "http://www.w3.org/2002/07/owl#";
    private static final IRI INVERSE_OF = RDF_FACTORY.createIRI(OWL + "inverseOf");
    private static final IRI SYMMETRIC_PROPERTY = RDF_FACTORY.createIRI(OWL + "SymmetricProperty");
    private static final IRI INVERSE_LABEL = RDF_FACTORY.createIRI(ArkresVocabulary.INVERSE_LABEL);
    private static final Comparator<IRI> BY_IRI = Comparator.comparing(IRI::getIRIString);

    private final ResourceSchema schema;
    private final ReadableGraph ontology;
    private final PrefixBindings prefixes;
    private final DescribeService describer;
    private final Map<IRI, IRI> inverse;
    private final Map<IRI, List<FieldDescription>> fieldsByType = new ConcurrentHashMap<>();
    private final Map<Set<IRI>, ResourceFields> fieldsByTypes = new ConcurrentHashMap<>();

    /**
     * Creates the service.
     *
     * @param schema    the rule data of the shapes: resource types, label, status and owned fields
     * @param ontology  the model ontologies: labels, inverse labels, inverse and symmetric properties
     * @param prefixes  the prefixes of the shipped files
     * @param describer the description of the types, whose fields and order are the ones handed out
     */
    public ResourceTypeReadService(final ResourceSchema schema, final ReadableGraph ontology,
            final PrefixBindings prefixes, final DescribeService describer) {
        this.schema = Objects.requireNonNull(schema, "schema");
        this.ontology = Objects.requireNonNull(ontology, "ontology");
        this.prefixes = Objects.requireNonNull(prefixes, "prefixes");
        this.describer = Objects.requireNonNull(describer, "describer");
        Map<IRI, IRI> inverses = new HashMap<>();
        ontology.stream(null, INVERSE_OF, null).forEach(triple -> {
            if (triple.getSubject() instanceof IRI one && triple.getObject() instanceof IRI other) {
                inverses.putIfAbsent(one, other);
                inverses.putIfAbsent(other, one);
            }
        });
        this.inverse = Map.copyOf(inverses);
    }

    @Override
    public List<IRI> resourceTypes() {
        return schema.resourceTypes().stream().sorted().map(RDF_FACTORY::createIRI).toList();
    }

    @Override
    public List<IRI> resourceTypesUnder(final IRI type) {
        Objects.requireNonNull(type, "type");
        return resourceTypes().stream().filter(known -> schema.superclasses(known).contains(type)).toList();
    }

    @Override
    public List<IRI> superclasses(final IRI type) {
        return List.copyOf(schema.superclasses(Objects.requireNonNull(type, "type")));
    }

    @Override
    public ResourceFields fieldsOf(final Set<IRI> types) {
        return fieldsByTypes.computeIfAbsent(Set.copyOf(types), this::read);
    }

    private ResourceFields read(final Set<IRI> types) {
        Set<IRI> multilingual = schema.multilingualFields(types);
        return new ResourceFields(
                descriptions(types).stream().map(field -> RDF_FACTORY.createIRI(field.iri()))
                        .map(property -> new Field(property, multilingual.contains(property))).toList(),
                new AtMostOne<>(schema.resourceTypesOf(types).stream().map(ResourceSchema.ResourceType::type)
                        .toList()),
                new AtMostOne<>(schema.labelFields(types).stream().sorted(BY_IRI).toList()),
                new AtMostOne<>(schema.statusFields(types).stream()
                        .map(field -> new StatusField(field.property(), statuses(field)))
                        .sorted(Comparator.comparing(StatusField::property, BY_IRI))
                        .toList()));
    }

    /** The fields of all types; one that several of them have counts as the first of them describes it. */
    private List<FieldDescription> descriptions(final Set<IRI> types) {
        Map<String, FieldDescription> byIri = new LinkedHashMap<>();
        types.stream().sorted(BY_IRI)
                .flatMap(type -> fieldsByType.computeIfAbsent(type,
                        // the language decides about texts alone, which are left out here
                        any -> describer.fields(type, DisplayLocale.DEFAULT)).stream())
                .forEach(description -> byIri.putIfAbsent(description.iri(), description));
        return byIri.values().stream().sorted(DescribeService.FIELD_ORDER).toList();
    }

    private static List<IRI> statuses(final ResourceSchema.StatusField field) {
        Stream<IRI> others = Stream.concat(field.transitions().stream()
                        .flatMap(transition -> Stream.of(transition.from(), transition.to())),
                field.deletable().stream())
                .filter(IRI.class::isInstance)
                .map(IRI.class::cast)
                .sorted(BY_IRI);
        return Stream.concat(Stream.of(field.initial()).filter(IRI.class::isInstance).map(IRI.class::cast), others)
                .distinct()
                .toList();
    }

    @Override
    public Optional<OwnedChildren> ownedChildren(final IRI property) {
        return schema.ownedField(Objects.requireNonNull(property, "property"))
                .map(owned -> new OwnedChildren(owned.orderedBy(), owned.childClass()));
    }

    @Override
    public List<LocalizedLiteral> labels(final IRI term) {
        return texts(term, VocabRdfs.LABEL);
    }

    @Override
    public List<LocalizedLiteral> inverseLabels(final IRI property) {
        return texts(property, INVERSE_LABEL);
    }

    private List<LocalizedLiteral> texts(final IRI term, final IRI annotation) {
        return ontology.stream(Objects.requireNonNull(term, "term"), annotation, null)
                .map(Triple::getObject)
                .filter(Literal.class::isInstance)
                .map(Literal.class::cast)
                .map(literal -> literal.getLanguageTag()
                        .map(tag -> LocalizedLiteral.tagged(literal.getLexicalForm(), tag))
                        .orElseGet(() -> LocalizedLiteral.untagged(literal.getLexicalForm())))
                .collect(Collectors.toUnmodifiableList());
    }

    @Override
    public boolean symmetric(final IRI property) {
        return ontology.stream(Objects.requireNonNull(property, "property"), VocabRdf.TYPE, SYMMETRIC_PROPERTY)
                .findAny().isPresent();
    }

    @Override
    public Optional<IRI> inverse(final IRI property) {
        return Optional.ofNullable(inverse.get(Objects.requireNonNull(property, "property")));
    }

    @Override
    public PrefixBindings prefixes() {
        return prefixes;
    }
}
