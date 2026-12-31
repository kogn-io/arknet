// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package io.kogn.resourceengine.starter;

import java.nio.file.Path;
import java.time.Clock;
import java.util.Locale;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.context.annotation.Bean;

import io.kogn.rdf.dataset.GraphExport;
import io.kogn.rdf.dataset.GraphImport;
import io.kogn.rdf.dataset.hosting.DatasetLifecycle;
import io.kogn.rdf.shacl.ShaclValidation;

import io.kogn.resourceengine.kernel.DatasetKey;
import io.kogn.resourceengine.kernel.DisplayLocale;
import io.kogn.resourceengine.kernel.ResourceIdFactory;
import io.kogn.resourceengine.kernel.UuidResourceIdFactory;
import io.kogn.resourceengine.persistence.IriSettings;
import io.kogn.resourceengine.persistence.StorageBackend;
import io.kogn.resourceengine.persistence.StoreIris;
import io.kogn.resourceengine.persistence.TurtlePrefixes;
import io.kogn.resourceengine.resource.adapter.kogniordf.KognioRdfResourceRepositoryFactory;
import io.kogn.resourceengine.resource.application.ReadService;
import io.kogn.resourceengine.resource.application.SubmitService;
import io.kogn.resourceengine.resource.application.port.in.DescribeResourceType;
import io.kogn.resourceengine.resource.application.port.in.FindText;
import io.kogn.resourceengine.resource.application.port.in.ListResources;
import io.kogn.resourceengine.resource.application.port.in.ReadResourceDocument;
import io.kogn.resourceengine.resource.application.port.in.ReadResourceTypes;
import io.kogn.resourceengine.resource.application.port.in.ReadResources;
import io.kogn.resourceengine.resource.application.port.in.ReadStoredResources;
import io.kogn.resourceengine.resource.application.port.in.ResourceHistory;
import io.kogn.resourceengine.resource.application.port.out.ResourceRepository;
import io.kogn.resourceengine.resource.domain.ResourceIriBase;

/**
 * Wires generic resource access (ADR-69) over one shared {@link DatasetLifecycle}, as Spring Boot
 * auto-configuration: the base an application needs to write and read resources from Java.
 *
 * <p><strong>What a consumer gets.</strong> The in-ports of generic resource access as beans:
 * {@link SubmitService} and {@link DescribeResourceType} for the write path, {@link ReadService} for
 * reading, history, listing and text search, {@link ReadStoredResources} and {@link ReadResourceDocument} for
 * the statements as they are stored, {@link ReadResourceTypes} for what a rendering of them has to know. Which resource types exist is decided by the ontologies
 * and shapes on the classpath, not here.</p>
 *
 * <p><strong>What it leaves out</strong> (ADR-73). No dataset registry, no MCP and no model analysis:
 * the module {@code resource-engine-dataset-starter} adds the first two on top. Whoever uses
 * this one alone chooses the {@link DatasetKey} of every call; an identifier
 * nobody used before is not rejected but leads to a new, empty dataset.</p>
 *
 * <p><strong>Outside every bounded context.</strong> It wires a component without a bounded context,
 * is not deployable and carries no application logic (ADR-73).</p>
 *
 * <p><strong>What an application has to bring.</strong> The storage backend: the module that
 * implements {@link StorageBackend}, {@link ShaclValidation}, {@link GraphImport}, {@link GraphExport} and
 * {@link TurtlePrefixes} with one storage technology. This module names none and works against the
 * ports alone (ADR-75); without a backend, or with two, the application does not start, see
 * {@link ExactlyOneStorageBackend}.</p>
 *
 * <p><strong>What an application has to name.</strong> {@code arknet.iri.resource-base}, the base of
 * the IRIs of new resources (ADR-76), and {@code arknet.iri.graph-base}, the base of the names of the
 * internal graphs. Neither has a default; a missing or invalid one stops the start, see
 * {@link #storeIris}.</p>
 *
 * <p><strong>Defaults an application replaces.</strong> {@link #datasetLifecycle},
 * {@link #resourceIdFactory} and {@link #displayLocale} step back when the application declares its
 * own bean of that type. The default store opening is the only place this module and the one on top
 * of it open a store.</p>
 */
@AutoConfiguration
public class ResourceStoreAutoConfiguration {

    private static final String RESOURCE_BASE = "arknet.iri.resource-base";
    private static final String GRAPH_BASE = "arknet.iri.graph-base";

    // --- Storage backend ---------------------------------------------------------------

    /**
     * Refuses to start unless each port of a storage backend has exactly one bean. Static, because it
     * runs before any bean is created.
     */
    @Bean
    static ExactlyOneStorageBackend exactlyOneStorageBackend() {
        return new ExactlyOneStorageBackend();
    }

    // --- What the application has to name ----------------------------------------------

    /**
     * The bases of the IRIs of new resources and of the internal graph names. The resource base is
     * required even if the application mints its identifiers with a {@link ResourceIdFactory} of its
     * own (ADR-76): the check for dangling references recognises the application's resources by it.
     *
     * @param resourceBase the base of the IRIs of new resources, {@code null} when it is not set
     * @param graphBase    the base of the names of the internal graphs, {@code null} when it is not set
     * @throws IllegalStateException if one of the two is missing or no base for IRIs
     */
    @Bean
    StoreIris storeIris(@Value("${" + RESOURCE_BASE + ":#{null}}") final String resourceBase,
            @Value("${" + GRAPH_BASE + ":#{null}}") final String graphBase) {
        return new StoreIris(IriSettings.requireBase(RESOURCE_BASE, resourceBase),
                IriSettings.requireBase(GRAPH_BASE, graphBase));
    }

    // --- Defaults an application replaces --------------------------------------------

    /**
     * The one dataset lifecycle every store consumer shares: a plain persistent store the
     * application's backend opens under {@code arknet.rdf.storage}, without a storage lock over the
     * whole location, schema migration or schema check. An application that opens its store itself
     * declares its own bean; everything
     * wired here and on top of this module then works on that one, and the property is not read.
     * {@code shutDownAll} releases every dataset when the context closes.
     *
     * @param storageDir     the directory the store persists into, {@code null} when it is not set
     * @param storageBackend opens the store
     * @throws IllegalStateException if {@code arknet.rdf.storage} is not set: a default would let two
     *                               applications write into the same store unnoticed
     */
    @Bean(destroyMethod = "shutDownAll")
    @ConditionalOnMissingBean
    DatasetLifecycle datasetLifecycle(@Value("${arknet.rdf.storage:#{null}}") final Path storageDir,
            final StorageBackend storageBackend) {
        if (storageDir == null) {
            throw new IllegalStateException("arknet.rdf.storage is not set. Set it to the directory the resource "
                    + "store is kept in, or declare a DatasetLifecycle bean that opens the store. There is no "
                    + "default, so that no application writes into the store of another one.");
        }
        return storageBackend.open(storageDir);
    }

    /**
     * Mints the opaque {@link io.kogn.resourceengine.kernel.ResourceId} of the resources and child
     * resources {@code submit} creates. A single bean so every write mints from the same scheme
     * (see {@link UuidResourceIdFactory}), under the base the application names.
     */
    @Bean
    @ConditionalOnMissingBean
    ResourceIdFactory resourceIdFactory(final StoreIris storeIris) {
        return new UuidResourceIdFactory(storeIris.resourceBase());
    }

    /**
     * The display language this process reads labels in - a consumer-supplied context, injected once
     * per process as this single bean (unlike the {@link DatasetKey}, which every call names). A
     * multilingual field may carry several languages; {@link DisplayLocale#select} then chooses which
     * one the read paths surface, degrading through a fixed fallback chain (requested language,
     * {@code arknet.locale.requested} -> system default, {@code arknet.locale.default} -> untagged
     * literal -> a deterministic last resort) so a value is never swallowed for lacking the requested
     * language. Both properties default to English.
     */
    @Bean
    @ConditionalOnMissingBean
    DisplayLocale displayLocale(
            @Value("${arknet.locale.requested:en}") final String requested,
            @Value("${arknet.locale.default:en}") final String systemDefault) {
        return new DisplayLocale(Locale.forLanguageTag(requested), Locale.forLanguageTag(systemDefault));
    }

    // --- Generic resource access: store side ------------------------------------------

    /** Assembles the store side of generic resource access over the ports of the backend. */
    @Bean
    KognioRdfResourceRepositoryFactory resourceRepositoryFactory(final ShaclValidation shaclValidation,
            final GraphImport graphImport, final TurtlePrefixes turtlePrefixes, final StoreIris storeIris) {
        return new KognioRdfResourceRepositoryFactory(shaclValidation, graphImport, turtlePrefixes, storeIris);
    }

    // --- Generic resource access: read path ------------------------------------------

    /**
     * The read side of generic resource access (ADR-69, ADR-60): resources of every type by handle,
     * their history and the listing of a type, rendered from shapes and ontology. One bean serves
     * {@link ReadResources}, {@link ResourceHistory}, {@link ListResources} and {@link FindText}, so
     * the resource schema is built once per start and they share it. It writes nothing. Building it
     * builds the resource schema from the shapes on the classpath, so a defect in their rule data
     * stops the context at start.
     */
    @Bean
    ReadService resourceReadService(final KognioRdfResourceRepositoryFactory resourceRepositoryFactory,
            final DatasetLifecycle datasetLifecycle, final DisplayLocale displayLocale) {
        return resourceRepositoryFactory.reading(datasetLifecycle, displayLocale);
    }

    /** Resources as they are stored, as RDF (ADR-82): the read without any rendering. */
    @Bean
    ReadStoredResources storedResourceReader(final KognioRdfResourceRepositoryFactory resourceRepositoryFactory,
            final DatasetLifecycle datasetLifecycle) {
        return resourceRepositoryFactory.stored(datasetLifecycle);
    }

    /** A resource as a document, in the formats the storage backend offers. */
    @Bean
    ReadResourceDocument resourceDocumentReader(final KognioRdfResourceRepositoryFactory resourceRepositoryFactory,
            final ReadStoredResources storedResourceReader, final GraphExport graphExport) {
        return resourceRepositoryFactory.documents(storedResourceReader, graphExport);
    }

    /**
     * What the shapes and the ontology say about the resource types, for a rendering of what
     * {@link ReadStoredResources} hands out.
     */
    @Bean
    ReadResourceTypes resourceTypeReader(final KognioRdfResourceRepositoryFactory resourceRepositoryFactory) {
        return resourceRepositoryFactory.types();
    }

    // --- Generic resource access: describe and submit --------------------------------

    @Bean
    ResourceRepository resourceRepository(final KognioRdfResourceRepositoryFactory resourceRepositoryFactory,
            final DatasetLifecycle datasetLifecycle, final DisplayLocale displayLocale) {
        return resourceRepositoryFactory.over(datasetLifecycle, displayLocale);
    }

    @Bean
    SubmitService submitService(final KognioRdfResourceRepositoryFactory resourceRepositoryFactory,
            final ResourceRepository resourceRepository, final GraphImport graphImport,
            final ResourceIdFactory resourceIdFactory, final DatasetLifecycle datasetLifecycle,
            final StoreIris storeIris) {
        return new SubmitService(resourceRepositoryFactory.schema(), resourceRepository,
                graphImport, resourceIdFactory, new ResourceIriBase(storeIris.resourceBase()),
                resourceRepositoryFactory.prefixes(),
                KognioRdfResourceRepositoryFactory.handles(datasetLifecycle, storeIris), Clock.systemDefaultZone());
    }

    @Bean
    DescribeResourceType resourceDescriber(final KognioRdfResourceRepositoryFactory resourceRepositoryFactory,
            final DisplayLocale displayLocale) {
        return resourceRepositoryFactory.describer(displayLocale);
    }
}
