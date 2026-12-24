// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package de.hauschel.arknet.resourcestore;

import java.nio.file.Path;
import java.time.Clock;
import java.util.Locale;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.context.annotation.Bean;

import io.kogn.rdf.dataset.GraphImport;
import io.kogn.rdf.dataset.hosting.DatasetLifecycle;
import io.kogn.rdf.shacl.ShaclValidation;

import de.hauschel.arknet.kernel.DisplayLocale;
import de.hauschel.arknet.kernel.ProjectId;
import de.hauschel.arknet.kernel.ResourceIdFactory;
import de.hauschel.arknet.kernel.UuidResourceIdFactory;
import de.hauschel.arknet.persistence.StorageBackend;
import de.hauschel.arknet.persistence.TurtlePrefixes;
import de.hauschel.arknet.resource.adapter.kogniordf.KognioRdfResourceRepositoryFactory;
import de.hauschel.arknet.resource.application.ReadService;
import de.hauschel.arknet.resource.application.SubmitService;
import de.hauschel.arknet.resource.application.port.in.DescribeResourceType;
import de.hauschel.arknet.resource.application.port.in.FindText;
import de.hauschel.arknet.resource.application.port.in.ListResources;
import de.hauschel.arknet.resource.application.port.in.ReadResources;
import de.hauschel.arknet.resource.application.port.in.ResourceHistory;
import de.hauschel.arknet.resource.application.port.out.ResourceRepository;

/**
 * Wires generic resource access (ADR-69) over one shared {@link DatasetLifecycle}, as Spring Boot
 * auto-configuration: the base an application needs to write and read resources from Java.
 *
 * <p><strong>What a consumer gets.</strong> The in-ports of generic resource access as beans:
 * {@link SubmitService} and {@link DescribeResourceType} for the write path, {@link ReadService} for
 * reading, history, listing and text search. Which resource types exist is decided by the ontologies
 * and shapes on the classpath, not here.</p>
 *
 * <p><strong>What it leaves out</strong> (ADR-73). No project registry, no MCP and no model analysis:
 * the module {@code arknet-resource-store-project-starter} adds the first two on top. Whoever uses
 * this one alone chooses the {@link ProjectId} of every call; an identifier
 * nobody used before is not rejected but leads to a new, empty dataset.</p>
 *
 * <p><strong>Outside every bounded context.</strong> It wires a component without a bounded context,
 * is not deployable and carries no application logic (ADR-73).</p>
 *
 * <p><strong>What an application has to bring.</strong> The storage backend: the module that
 * implements {@link StorageBackend}, {@link ShaclValidation}, {@link GraphImport} and
 * {@link TurtlePrefixes} with one storage technology. This module names none and works against the
 * ports alone (ADR-75); without a backend, or with two, the application does not start, see
 * {@link ExactlyOneStorageBackend}.</p>
 *
 * <p><strong>Defaults an application replaces.</strong> {@link #datasetLifecycle},
 * {@link #resourceIdFactory} and {@link #displayLocale} step back when the application declares its
 * own bean of that type. The default store opening is the only place this module and the one on top
 * of it open a store.</p>
 */
@AutoConfiguration
public class ResourceStoreAutoConfiguration {

    // --- Storage backend ---------------------------------------------------------------

    /**
     * Refuses to start unless each port of a storage backend has exactly one bean. Static, because it
     * runs before any bean is created.
     */
    @Bean
    static ExactlyOneStorageBackend exactlyOneStorageBackend() {
        return new ExactlyOneStorageBackend();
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
     * Mints the opaque {@link de.hauschel.arknet.kernel.ResourceId} of the resources and child
     * resources {@code submit} creates. A single bean so every write mints from the same kernel-owned
     * scheme (see {@link UuidResourceIdFactory}).
     */
    @Bean
    @ConditionalOnMissingBean
    ResourceIdFactory resourceIdFactory() {
        return new UuidResourceIdFactory();
    }

    /**
     * The display language this process reads labels in - a consumer-supplied context, injected once
     * per process as this single bean (unlike the {@link ProjectId}, which every call names). A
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
            final GraphImport graphImport, final TurtlePrefixes turtlePrefixes) {
        return new KognioRdfResourceRepositoryFactory(shaclValidation, graphImport, turtlePrefixes);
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

    // --- Generic resource access: describe and submit --------------------------------

    @Bean
    ResourceRepository resourceRepository(final KognioRdfResourceRepositoryFactory resourceRepositoryFactory,
            final DatasetLifecycle datasetLifecycle, final DisplayLocale displayLocale) {
        return resourceRepositoryFactory.over(datasetLifecycle, displayLocale);
    }

    @Bean
    SubmitService submitService(final KognioRdfResourceRepositoryFactory resourceRepositoryFactory,
            final ResourceRepository resourceRepository, final GraphImport graphImport,
            final ResourceIdFactory resourceIdFactory, final DatasetLifecycle datasetLifecycle) {
        return new SubmitService(resourceRepositoryFactory.schema(), resourceRepository,
                graphImport, resourceIdFactory, resourceRepositoryFactory.prefixes(),
                KognioRdfResourceRepositoryFactory.handles(datasetLifecycle), Clock.systemDefaultZone());
    }

    @Bean
    DescribeResourceType resourceDescriber(final KognioRdfResourceRepositoryFactory resourceRepositoryFactory,
            final DisplayLocale displayLocale) {
        return resourceRepositoryFactory.describer(displayLocale);
    }
}
