// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package io.kogn.resourceengine.dataset.adapter.kogniordf;

import java.io.IOException;
import java.io.InputStream;
import java.net.URL;
import java.util.Objects;

import io.kogn.rdf.dataset.GraphImport;
import io.kogn.rdf.dataset.hosting.DatasetLifecycle;
import io.kogn.rdf.shacl.ShaclValidation;
import io.kogn.rdf.shacl.ValidationOptions;
import io.kogn.rdf.terms.ReadableGraph;
import io.kogn.rdf.terms.SimpleRdf;

import io.kogn.resourceengine.dataset.application.port.out.DatasetRegistry;
import io.kogn.resourceengine.dataset.application.port.out.DatasetSelfDescription;
import io.kogn.resourceengine.kernel.DisplayLocale;
import io.kogn.resourceengine.persistence.DatasetNameLookup;
import io.kogn.resourceengine.persistence.DefaultLanguageLookup;
import io.kogn.resourceengine.persistence.ShaclWriteGate;

/**
 * Assembles {@link KognioRdfDatasetRegistry} and {@link KognioRdfDatasetSelfDescription} over the
 * dataset lifecycle the caller hands in; this factory opens no store.
 *
 * <p>It names no storage technology either: validating the dataset shapes and reading them off the
 * classpath go through the ports of a storage backend the caller hands in (ADR-74). The class
 * assembles two ports, not one repository; what the registry knows without a store - where a
 * name and a language are recorded - is static.</p>
 */
public final class KognioRdfDatasetRepositoryFactory {

    private static final String SHAPES_RESOURCE = "/project-shapes.ttl";

    private final ShaclValidation validation;
    private final GraphImport turtle;
    private final RegistryIris iris;

    /**
     * @param validation validates a write against the dataset shapes
     * @param turtle     reads the dataset shapes off the classpath
     * @param iris       names datasets, anchors and the graphs their records lie in
     */
    public KognioRdfDatasetRepositoryFactory(ShaclValidation validation, GraphImport turtle,
            RegistryIris iris) {
        this.validation = Objects.requireNonNull(validation, "validation");
        this.turtle = Objects.requireNonNull(turtle, "turtle");
        this.iris = Objects.requireNonNull(iris, "iris");
    }

    /**
     * Assembles a {@link DatasetRegistry} over an already-created dataset lifecycle, wired with
     * the dataset SHACL write-gate and an explicit display language.
     *
     * @param lifecycle     the kognio-rdf dataset lifecycle to acquire datasets from
     * @param displayLocale the display-language preference for SHACL violation messages
     * @return a ready-to-use {@link DatasetRegistry}
     */
    public DatasetRegistry registryOver(DatasetLifecycle lifecycle, DisplayLocale displayLocale) {
        Objects.requireNonNull(lifecycle, "lifecycle");
        Objects.requireNonNull(displayLocale, "displayLocale");
        return new KognioRdfDatasetRegistry(lifecycle, iris, displayLocale,
                new RegistryWrites(lifecycle, buildGate(displayLocale)));
    }

    /**
     * Assembles a {@link DatasetSelfDescription} over an already-created dataset lifecycle, wired
     * with the dataset SHACL write-gate and an explicit display language.
     *
     * @param lifecycle     the kognio-rdf dataset lifecycle to acquire datasets from
     * @param displayLocale the display-language preference for SHACL violation messages
     * @return a ready-to-use {@link DatasetSelfDescription}
     */
    public DatasetSelfDescription selfDescriptionOver(DatasetLifecycle lifecycle, DisplayLocale displayLocale) {
        Objects.requireNonNull(lifecycle, "lifecycle");
        Objects.requireNonNull(displayLocale, "displayLocale");
        return new KognioRdfDatasetSelfDescription(lifecycle, iris, buildGate(displayLocale));
    }

    /**
     * Tells the default language of a dataset, as the registry records it -
     * what the startup migration hands to its steps.
     *
     * @param iris names the graphs of the registry and the self-description
     * @return the lookup
     */
    public static DefaultLanguageLookup defaultLanguages(RegistryIris iris) {
        Objects.requireNonNull(iris, "iris");
        return (lifecycle, id) -> DatasetFacts.defaultLanguage(iris, lifecycle, id);
    }

    /**
     * Tells the name of a dataset, as its self-description records it - what a
     * backup is labelled with.
     *
     * @param iris names the graphs of the registry and the self-description
     * @return the lookup
     */
    public static DatasetNameLookup names(RegistryIris iris) {
        Objects.requireNonNull(iris, "iris");
        return (lifecycle, id) -> DatasetFacts.name(iris, lifecycle, id);
    }

    /**
     * Builds the dataset write-gate.
     *
     * <p>{@code prjshapes:ProjectShape}/{@code prjshapes:AnchorShape} target
     * {@code arkprj:Project}/{@code arkprj:Anchor} directly - the types every candidate graph
     * already carries (see {@link RegistrationGraphs#buildGraph}) - so no RDFS reasoning or ontology
     * axioms are needed (unlike the requirements adapter, whose shape targets an abstract
     * superclass): an empty {@code axioms} graph and {@link ValidationOptions#defaults()} suffice,
     * the same choice the bounded-context and ubiquitous-language adapters make for the same
     * reason.</p>
     *
     * <p>Package-private (not private) so {@code KognioRdfDatasetRegistryTest} can drive the gate
     * directly, at gate level, without duplicating this shapes-loading logic.</p>
     *
     * @param displayLocale the language a rejected write is reported in
     * @return the assembled dataset SHACL write-gate
     */
    ShaclWriteGate buildGate(DisplayLocale displayLocale) {
        ReadableGraph shapes = loadGraph(SHAPES_RESOURCE);
        ReadableGraph axioms = new SimpleRdf().createGraph();
        return new ShaclWriteGate(validation, shapes, axioms, ValidationOptions.defaults(),
                displayLocale);
    }

    private ReadableGraph loadGraph(String classpathResource) {
        URL resource = KognioRdfDatasetRepositoryFactory.class.getResource(classpathResource);
        Objects.requireNonNull(resource, "missing classpath resource " + classpathResource);
        try (InputStream in = resource.openStream()) {
            return turtle.readTurtle(in);
        } catch (IOException e) {
            throw new IllegalStateException("failed to load " + classpathResource, e);
        }
    }
}
