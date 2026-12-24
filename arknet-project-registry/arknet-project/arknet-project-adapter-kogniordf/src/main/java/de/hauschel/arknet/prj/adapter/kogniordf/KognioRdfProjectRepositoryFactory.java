// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package de.hauschel.arknet.prj.adapter.kogniordf;

import java.io.IOException;
import java.io.InputStream;
import java.net.URL;
import java.util.Objects;
import java.util.Set;

import io.kogn.rdf.dataset.GraphImport;
import io.kogn.rdf.dataset.hosting.DatasetLifecycle;
import io.kogn.rdf.shacl.ShaclValidation;
import io.kogn.rdf.shacl.ValidationOptions;
import io.kogn.rdf.terms.ReadableGraph;
import io.kogn.rdf.terms.SimpleRdf;

import de.hauschel.arknet.kernel.DisplayLocale;
import de.hauschel.arknet.persistence.DatasetNameLookup;
import de.hauschel.arknet.persistence.DefaultLanguageLookup;
import de.hauschel.arknet.persistence.ShaclWriteGate;
import de.hauschel.arknet.prj.application.port.out.ProjectRegistry;
import de.hauschel.arknet.prj.application.port.out.ProjectSelfDescription;

/**
 * Assembles {@link KognioRdfProjectRegistry} and {@link KognioRdfProjectSelfDescription} over the
 * dataset lifecycle the caller hands in; this factory opens no store.
 *
 * <p>It names no storage technology either: validating the project shapes and reading them off the
 * classpath go through the ports of a storage backend the caller hands in (ADR-74). The class
 * assembles two ports, not one repository; what the registry knows without a store - which graphs it
 * keeps, where a name and a language are recorded - is static.</p>
 */
public final class KognioRdfProjectRepositoryFactory {

    private static final String SHAPES_RESOURCE = "/project-shapes.ttl";

    private final ShaclValidation validation;
    private final GraphImport turtle;

    /**
     * @param validation validates a write against the project shapes
     * @param turtle     reads the project shapes off the classpath
     */
    public KognioRdfProjectRepositoryFactory(ShaclValidation validation, GraphImport turtle) {
        this.validation = Objects.requireNonNull(validation, "validation");
        this.turtle = Objects.requireNonNull(turtle, "turtle");
    }

    /**
     * Assembles a {@link ProjectRegistry} over an already-created dataset lifecycle, wired with
     * the project SHACL write-gate and an explicit display language.
     *
     * @param lifecycle     the kognio-rdf dataset lifecycle to acquire datasets from
     * @param displayLocale the display-language preference for SHACL violation messages
     * @return a ready-to-use {@link ProjectRegistry}
     */
    public ProjectRegistry registryOver(DatasetLifecycle lifecycle, DisplayLocale displayLocale) {
        Objects.requireNonNull(lifecycle, "lifecycle");
        Objects.requireNonNull(displayLocale, "displayLocale");
        return new KognioRdfProjectRegistry(lifecycle, displayLocale,
                new RegistryWrites(lifecycle, buildGate(displayLocale)));
    }

    /**
     * Assembles a {@link ProjectSelfDescription} over an already-created dataset lifecycle, wired
     * with the project SHACL write-gate and an explicit display language.
     *
     * @param lifecycle     the kognio-rdf dataset lifecycle to acquire datasets from
     * @param displayLocale the display-language preference for SHACL violation messages
     * @return a ready-to-use {@link ProjectSelfDescription}
     */
    public ProjectSelfDescription selfDescriptionOver(DatasetLifecycle lifecycle, DisplayLocale displayLocale) {
        Objects.requireNonNull(lifecycle, "lifecycle");
        Objects.requireNonNull(displayLocale, "displayLocale");
        return new KognioRdfProjectSelfDescription(lifecycle, buildGate(displayLocale));
    }

    /**
     * Tells the default language of the project a dataset belongs to, as the registry records it -
     * what the startup migration hands to its steps.
     *
     * @return the lookup
     */
    public static DefaultLanguageLookup defaultLanguages() {
        return ProjectDatasetFacts::defaultLanguage;
    }

    /**
     * Tells the name of the project a dataset belongs to, as its self-description records it - what a
     * backup is labelled with.
     *
     * @return the lookup
     */
    public static DatasetNameLookup names() {
        return ProjectDatasetFacts::name;
    }

    /**
     * The graphs this component keeps in a project dataset that are no model: a dataset holding
     * nothing else counts as empty.
     *
     * @return the absolute graph IRIs
     */
    public static Set<String> infrastructureGraphs() {
        return Set.of(ArkprjVocabulary.IDENTITY_GRAPH);
    }

    /**
     * The graph of the reserved system dataset the registry records lie in.
     *
     * @return the absolute graph IRI
     */
    public static String registryGraph() {
        return ArkprjVocabulary.REGISTRY_GRAPH;
    }

    /**
     * Builds the project write-gate.
     *
     * <p>{@code prjshapes:ProjectShape}/{@code prjshapes:AnchorShape} target
     * {@code arkprj:Project}/{@code arkprj:Anchor} directly - the types every candidate graph
     * already carries (see {@link ProjectGraphs#buildGraph}) - so no RDFS reasoning or ontology
     * axioms are needed (unlike the requirements adapter, whose shape targets an abstract
     * superclass): an empty {@code axioms} graph and {@link ValidationOptions#defaults()} suffice,
     * the same choice the bounded-context and ubiquitous-language adapters make for the same
     * reason.</p>
     *
     * <p>Package-private (not private) so {@code KognioRdfProjectRegistryTest} can drive the gate
     * directly, at gate level, without duplicating this shapes-loading logic.</p>
     *
     * @param displayLocale the language a rejected write is reported in
     * @return the assembled project SHACL write-gate
     */
    ShaclWriteGate buildGate(DisplayLocale displayLocale) {
        ReadableGraph shapes = loadGraph(SHAPES_RESOURCE);
        ReadableGraph axioms = new SimpleRdf().createGraph();
        return new ShaclWriteGate(validation, shapes, axioms, ValidationOptions.defaults(),
                displayLocale);
    }

    private ReadableGraph loadGraph(String classpathResource) {
        URL resource = KognioRdfProjectRepositoryFactory.class.getResource(classpathResource);
        Objects.requireNonNull(resource, "missing classpath resource " + classpathResource);
        try (InputStream in = resource.openStream()) {
            return turtle.readTurtle(in);
        } catch (IOException e) {
            throw new IllegalStateException("failed to load " + classpathResource, e);
        }
    }
}
