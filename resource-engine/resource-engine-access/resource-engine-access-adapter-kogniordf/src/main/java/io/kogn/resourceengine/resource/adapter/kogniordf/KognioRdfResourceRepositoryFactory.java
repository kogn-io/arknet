// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package io.kogn.resourceengine.resource.adapter.kogniordf;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.UncheckedIOException;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.util.function.Predicate;
import java.util.stream.Stream;

import io.kogn.rdf.dataset.GraphExport;
import io.kogn.rdf.dataset.GraphImport;
import io.kogn.rdf.dataset.hosting.DatasetLifecycle;
import io.kogn.rdf.dataset.hosting.DatasetStoreLockedException;
import io.kogn.rdf.shacl.ShaclValidation;
import io.kogn.rdf.shacl.ValidationOptions;
import io.kogn.rdf.terms.Graph;
import io.kogn.rdf.terms.ReadableGraph;
import io.kogn.rdf.terms.SimpleRdf;

import io.kogn.resourceengine.kernel.DisplayLocale;
import io.kogn.resourceengine.persistence.HandleResolver;
import io.kogn.resourceengine.persistence.Prefixes;
import io.kogn.resourceengine.persistence.ShaclWriteGate;
import io.kogn.resourceengine.persistence.StoreIris;
import io.kogn.resourceengine.persistence.StoreReader;
import io.kogn.resourceengine.persistence.TurtlePrefixes;
import io.kogn.resourceengine.persistence.VersionedWriteFunnel;
import io.kogn.resourceengine.resource.application.DescribeService;
import io.kogn.resourceengine.resource.application.DocumentReadService;
import io.kogn.resourceengine.resource.application.ReadService;
import io.kogn.resourceengine.resource.application.ResourceTypeReadService;
import io.kogn.resourceengine.resource.application.StoredReadService;
import io.kogn.resourceengine.resource.application.port.in.DescribeResourceType;
import io.kogn.resourceengine.resource.application.port.in.FindText;
import io.kogn.resourceengine.resource.application.port.in.ListResources;
import io.kogn.resourceengine.resource.application.port.in.ReadResourceDocument;
import io.kogn.resourceengine.resource.application.port.in.ReadResourceTypes;
import io.kogn.resourceengine.resource.application.port.in.ReadResources;
import io.kogn.resourceengine.resource.application.port.in.ReadStoredResources;
import io.kogn.resourceengine.resource.application.port.in.ResourceHistory;
import io.kogn.resourceengine.resource.application.port.out.HandleLookup;
import io.kogn.resourceengine.resource.application.port.out.ResourceRepository;
import io.kogn.resourceengine.resource.domain.PrefixBindings;
import io.kogn.resourceengine.resource.domain.ResourceIriBase;
import io.kogn.resourceengine.resource.domain.ResourceSchema;

/**
 * Assembles generic resource access against the kognio-rdf store, over the ports of a storage backend
 * the caller hands in: how shapes are validated and Turtle is read is the backend's business, and so
 * is opening the store - the methods here take the opened {@link DatasetLifecycle} (ADR-74).
 *
 * <p><strong>One gate over every resource type.</strong> The shapes of all model files are
 * validated as one graph, with the model ontologies merged into the data and subclass reasoning on,
 * so a shape targeting a superclass ({@code Requirement} for a functional requirement) fires. The
 * typed out-adapters assert a referenced neighbour by its type alone and filter foreign shapes out
 * of their gate; one gate over everything cannot, since the type would activate the neighbour's
 * own node shape. The engine asserts the neighbour's real slice instead.</p>
 *
 * <p>The files are found, not listed: every ontology module ships a {@value #ONTOLOGY_INDEX} naming
 * its live files, and the factory reads every such index on the classpath. The component depends on
 * no module of a bounded context at build time (ADR-69, consequence 8); the composition root puts
 * their ontology modules on the classpath, and a shapes file a context adds takes part without a
 * line here. A file whose name ends in {@value #SHAPES_SUFFIX} is a shapes file, every other one an
 * ontology. A file its module marks {@value #OUTSIDE_GENERIC_ACCESS} in the index is left out: the
 * module that ships it knows whether it is model, this component does not.</p>
 */
public final class KognioRdfResourceRepositoryFactory {

    /** The classpath name under which every ontology module lists its live files, one per line. */
    static final String ONTOLOGY_INDEX = "META-INF/resource-engine/ontology.index";

    /** The file name suffix that marks a shapes file in an index. */
    static final String SHAPES_SUFFIX = "-shapes.ttl";

    /** The vocabulary of generic access itself: its labels and comments explain the activities. */
    static final String RESOURCE_ONTOLOGY = "/arknet-resource.ttl";

    /**
     * The mark behind a file name in an index: shipped and indexed, but outside generic access -
     * neither its shapes nor its axioms take part in the one gate, and no prefix is read off it.
     */
    static final String OUTSIDE_GENERIC_ACCESS = "outside-generic-access";

    /**
     * Recognises a {@link DatasetLifecycle#acquire} failure caused by a second instance already
     * holding the storage directory's file lock: the kognio-rdf hosting port reports it as
     * {@link DatasetStoreLockedException}, so this one type is the complete signal. Offered as a
     * default rather than hard-wired, because a different store behind {@link DatasetLifecycle} may
     * fail its lock conflicts differently.
     */
    public static final Predicate<RuntimeException> DEFAULT_LOCK_CONFLICT =
            DatasetStoreLockedException.class::isInstance;

    private final ShaclValidation validation;
    private final GraphImport turtle;
    private final TurtlePrefixes turtlePrefixes;
    private final StoreIris iris;

    /**
     * @param validation     validates a write against the shapes
     * @param turtle         reads the shapes and ontologies off the classpath
     * @param turtlePrefixes reads the prefixes those files declare
     * @param iris           names the graphs and the resources of the application
     */
    public KognioRdfResourceRepositoryFactory(final ShaclValidation validation, final GraphImport turtle,
            final TurtlePrefixes turtlePrefixes, final StoreIris iris) {
        this.validation = Objects.requireNonNull(validation, "validation");
        this.turtle = Objects.requireNonNull(turtle, "turtle");
        this.turtlePrefixes = Objects.requireNonNull(turtlePrefixes, "turtlePrefixes");
        this.iris = Objects.requireNonNull(iris, "iris");
    }

    /**
     * The store side of generic resource access over a dataset lifecycle the caller owns.
     *
     * @param lifecycle     the dataset lifecycle every dataset is acquired from
     * @param displayLocale the language a rejected write is reported in
     * @return the repository
     */
    public ResourceRepository over(final DatasetLifecycle lifecycle, final DisplayLocale displayLocale) {
        Objects.requireNonNull(lifecycle, "lifecycle");
        Objects.requireNonNull(displayLocale, "displayLocale");
        return over(lifecycle, displayLocale, shapes(), union(ontologyResources()));
    }

    /**
     * The store side over explicit shapes and ontologies instead of the indexed files - for a test
     * that brings rule data of its own.
     *
     * @param lifecycle     the dataset lifecycle every dataset is acquired from
     * @param displayLocale the language a rejected write is reported in
     * @param shapes        the shapes with their rule data
     * @param ontology      the model ontologies the gate reasons over
     * @return the repository
     */
    ResourceRepository over(final DatasetLifecycle lifecycle, final DisplayLocale displayLocale,
            final ReadableGraph shapes, final ReadableGraph ontology) {
        ShaclWriteGate gate = new ShaclWriteGate(validation, shapes, ontology,
                new ValidationOptions(true), displayLocale);
        return new KognioRdfResourceRepository(new VersionedWriteFunnel(lifecycle, gate, iris,
                VersionedWriteFunnel.DEFAULT_WRITE_CONFLICT),
                new TransitionConditions(validation, shapes, ontology, displayLocale));
    }

    /**
     * The gate {@link #over} writes through, on its own: every shape file of the indexed model, with
     * the model ontologies and subclass reasoning - the current rules of every resource type in one
     * gate, for a caller that checks stored data against them rather than writing a submitted
     * document.
     *
     * <p>Static, because it needs no prefixes: a caller that only checks hands in the two ports a
     * check takes.</p>
     *
     * @param validation    validates the data against the shapes
     * @param turtle        reads the shapes and ontologies off the classpath
     * @param displayLocale the language a violation is reported in
     * @return the gate
     */
    public static ShaclWriteGate gate(final ShaclValidation validation, final GraphImport turtle,
            final DisplayLocale displayLocale) {
        Objects.requireNonNull(validation, "validation");
        Objects.requireNonNull(turtle, "turtle");
        Objects.requireNonNull(displayLocale, "displayLocale");
        return new ShaclWriteGate(validation, union(turtle, shapeResources()), union(turtle, ontologyResources()),
                new ValidationOptions(true), displayLocale);
    }

    /**
     * The handle lookup over the same dataset lifecycle: a bare code resolves the way
     * {@code resource_get} resolves it.
     *
     * @param lifecycle the dataset lifecycle every dataset is acquired from
     * @param iris      names the graphs the lookup reads
     * @return the lookup
     */
    public static HandleLookup handles(final DatasetLifecycle lifecycle, final StoreIris iris) {
        Objects.requireNonNull(lifecycle, "lifecycle");
        Objects.requireNonNull(iris, "iris");
        // no prefixes: the lookup lets a bare code through only, and the default bindings name the
        // namespaces of the bounded contexts
        return new KognioRdfHandleLookup(new HandleResolver(new StoreReader(lifecycle, iris),
                new Prefixes(List.of())));
    }

    /**
     * The generic read side over the same dataset lifecycle, shapes and ontologies as
     * {@link #describer}: resources by handle, their history and the listing of a type, all served by
     * one object.
     *
     * <p>Building it builds the {@link ResourceSchema} once. A caller that needs the three ports
     * calls this once and hands the one instance to all of them, so the schema is built once per
     * daemon start, not once per port.</p>
     *
     * @param lifecycle     the dataset lifecycle every dataset is acquired from
     * @param displayLocale the display language when a call names none
     * @return the read service, which is {@link ReadResources}, {@link ResourceHistory},
     *         {@link ListResources} and {@link FindText} at once
     */
    public ReadService reading(final DatasetLifecycle lifecycle, final DisplayLocale displayLocale) {
        Objects.requireNonNull(lifecycle, "lifecycle");
        Objects.requireNonNull(displayLocale, "displayLocale");
        ReadableGraph shapes = shapes();
        ReadableGraph ontology = union(describedOntologies());
        ResourceSchema schema = ResourceSchema.of(shapes, union(ontologyResources()));
        PrefixBindings prefixes = prefixes();
        return new ReadService(new KognioRdfResourceReader(new StoreReader(lifecycle, iris), iris),
                schema, ontology, prefixes,
                new DescribeService(shapes, ontology, schema, prefixes, resourceIriBase(), displayLocale), displayLocale);
    }

    /**
     * The read of the stored statements over a dataset lifecycle, without any rendering. Handles use the
     * same prefixes as every other read, see {@link #prefixes}.
     *
     * @param lifecycle the dataset lifecycle every dataset is acquired from
     * @return the read of resources as RDF
     */
    public ReadStoredResources stored(final DatasetLifecycle lifecycle) {
        Objects.requireNonNull(lifecycle, "lifecycle");
        return new StoredReadService(new KognioRdfResourceReader(new StoreReader(lifecycle, iris), iris), prefixes());
    }

    /**
     * The read of a resource as a document, on top of the read of the stored statements.
     *
     * @param resources   reads the stored statements, see {@link #stored}
     * @param graphExport writes a graph in the formats the backend offers
     * @return the read of resources as documents
     */
    public ReadResourceDocument documents(final ReadStoredResources resources, final GraphExport graphExport) {
        return new DocumentReadService(resources, graphExport, prefixes());
    }

    /**
     * What a rendering has to know about the resource types, read off the same shapes and ontologies as
     * {@link #describer}, with the prefixes of {@link #prefixes}.
     *
     * @return the in-port for the resource types
     * @throws IllegalStateException if the rule data of the shapes contradicts itself
     */
    public ReadResourceTypes types() {
        ReadableGraph shapes = shapes();
        ReadableGraph ontology = union(describedOntologies());
        ResourceSchema schema = ResourceSchema.of(shapes, union(ontologyResources()));
        PrefixBindings prefixes = prefixes();
        return new ResourceTypeReadService(schema, ontology, prefixes, new DescribeService(shapes, ontology,
                schema, prefixes, resourceIriBase(), DisplayLocale.DEFAULT));
    }

    /**
     * The resource types and owned fields, read off the shapes' rule data, with the class hierarchy
     * and ranges of the model ontologies for the fields of a type and the edges pointing at it.
     *
     * @return the schema
     */
    public ResourceSchema schema() {
        return ResourceSchema.of(shapes(), union(ontologyResources()));
    }

    /**
     * The union of the shape files.
     *
     * @return the shapes
     */
    ReadableGraph shapes() {
        return union(shapeResources());
    }

    /**
     * The shape files of the resource types generic access writes, with their {@code arkres:} rule
     * data, as the indices on the classpath name them.
     *
     * @return absolute classpath names, sorted
     */
    static List<String> shapeResources() {
        List<String> shapes = indexed(name -> name.endsWith(SHAPES_SUFFIX));
        if (shapes.isEmpty()) {
            throw new IllegalStateException("no ontology module on the classpath lists a shapes file in "
                    + ONTOLOGY_INDEX);
        }
        return shapes;
    }

    /**
     * The model ontologies whose axioms the gate reasons over, as the indices on the classpath name
     * them.
     *
     * @return absolute classpath names, sorted
     */
    static List<String> ontologyResources() {
        return indexed(name -> !name.endsWith(SHAPES_SUFFIX) && !RESOURCE_ONTOLOGY.equals(name));
    }

    /**
     * Every live file any index on the classpath names, of one kind, minus the files outside generic
     * access. Sorted, so the gate and the prefixes do not depend on the classpath order.
     *
     * @param kind which of the indexed files to keep
     * @return absolute classpath names, sorted
     */
    static List<String> indexed(final Predicate<String> kind) {
        return indexedFiles().stream()
                .filter(entry -> !entry.outsideGenericAccess())
                .map(IndexEntry::name)
                .filter(kind)
                .toList();
    }

    /**
     * Every file any {@value #ONTOLOGY_INDEX} on the classpath lists; blank lines and lines starting
     * with {@code #} are no file.
     *
     * @return the entries, sorted by name
     */
    static List<IndexEntry> indexedFiles() {
        Map<String, IndexEntry> entries = new TreeMap<>();
        try {
            for (URL index : Collections.list(
                    KognioRdfResourceRepositoryFactory.class.getClassLoader().getResources(ONTOLOGY_INDEX))) {
                try (BufferedReader reader = new BufferedReader(
                        new InputStreamReader(index.openStream(), StandardCharsets.UTF_8))) {
                    reader.lines()
                            .map(String::strip)
                            .filter(line -> !line.isEmpty() && !line.startsWith("#"))
                            .map(IndexEntry::parse)
                            .forEach(entry -> entries.put(entry.name(), entry));
                }
            }
        } catch (IOException e) {
            throw new UncheckedIOException("failed to read " + ONTOLOGY_INDEX, e);
        }
        return List.copyOf(entries.values());
    }

    /**
     * One file line of an index: the absolute classpath name, optionally followed by
     * {@value #OUTSIDE_GENERIC_ACCESS}.
     *
     * @param name                 the absolute classpath name
     * @param outsideGenericAccess whether the module keeps the file out of generic access
     */
    record IndexEntry(String name, boolean outsideGenericAccess) {

        /**
         * @param line a stripped, non-empty line that is no comment
         * @return the entry
         * @throws IllegalStateException if anything but the known mark follows the name - a mistyped
         *                               mark would otherwise put the file into the one gate
         */
        static IndexEntry parse(final String line) {
            String[] parts = line.split("\\s+", 2);
            if (parts.length == 1) {
                return new IndexEntry(line, false);
            }
            if (!OUTSIDE_GENERIC_ACCESS.equals(parts[1])) {
                throw new IllegalStateException("unknown mark in " + ONTOLOGY_INDEX + ": " + line);
            }
            return new IndexEntry(parts[0], true);
        }
    }

    /**
     * The type descriptions, read off the shapes and the ontologies of the model and of {@code arkres:}.
     *
     * @param displayLocale the display language when a call names none
     * @return the describing in-port
     */
    public DescribeResourceType describer(final DisplayLocale displayLocale) {
        Objects.requireNonNull(displayLocale, "displayLocale");
        ReadableGraph shapes = shapes();
        return new DescribeService(shapes, union(describedOntologies()),
                ResourceSchema.of(shapes, union(ontologyResources())), prefixes(),
                resourceIriBase(), displayLocale);
    }

    private ResourceIriBase resourceIriBase() {
        return new ResourceIriBase(iris.resourceBase());
    }

    /**
     * The prefixes the shipped ontologies and shapes declare, each with the namespace it stands for.
     *
     * <p>Read off the {@code @prefix} lines of the files, so no namespace is written down here. The
     * ontologies are read first; a prefix a later file binds to a different namespace, and a second
     * prefix for a namespace already bound, are left out, so every prefix and every namespace has one
     * reading.</p>
     *
     * @return the bindings
     */
    public PrefixBindings prefixes() {
        Map<String, String> byPrefix = new LinkedHashMap<>();
        Set<String> namespaces = new HashSet<>();
        Stream.concat(describedOntologies().stream(), shapeResources().stream())
                .flatMap(resource -> prefixesOf(resource).entrySet().stream())
                .filter(binding -> !binding.getKey().isEmpty())
                .filter(binding -> !byPrefix.containsKey(binding.getKey()))
                .filter(binding -> namespaces.add(binding.getValue()))
                .forEach(binding -> byPrefix.put(binding.getKey(), binding.getValue()));
        return new PrefixBindings(byPrefix);
    }

    private static List<String> describedOntologies() {
        return Stream.concat(ontologyResources().stream(), Stream.of(RESOURCE_ONTOLOGY)).toList();
    }

    private Map<String, String> prefixesOf(final String classpathResource) {
        URL resource = KognioRdfResourceRepositoryFactory.class.getResource(classpathResource);
        Objects.requireNonNull(resource, "missing classpath resource " + classpathResource);
        try (InputStream in = resource.openStream()) {
            return turtlePrefixes.read(in);
        } catch (IOException e) {
            throw new IllegalStateException("failed to load " + classpathResource, e);
        }
    }

    private Graph union(final List<String> resources) {
        return union(turtle, resources);
    }

    private static Graph union(final GraphImport turtle, final List<String> resources) {
        Graph union = new SimpleRdf().createGraph();
        resources.forEach(resource -> load(turtle, resource).stream().forEach(union::add));
        return union;
    }

    private static Graph load(final GraphImport turtle, final String classpathResource) {
        URL resource = KognioRdfResourceRepositoryFactory.class.getResource(classpathResource);
        Objects.requireNonNull(resource, "missing classpath resource " + classpathResource);
        try (InputStream in = resource.openStream()) {
            return turtle.readTurtle(in);
        } catch (IOException e) {
            throw new IllegalStateException("failed to load " + classpathResource, e);
        }
    }
}
