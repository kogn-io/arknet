// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package io.kogn.resourceengine.starter.project;

import java.nio.file.Path;
import java.time.Clock;
import java.util.Map;
import java.util.Optional;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.context.annotation.Bean;

import io.kogn.rdf.dataset.GraphImport;
import io.kogn.rdf.dataset.hosting.DatasetLifecycle;
import io.kogn.rdf.shacl.ShaclValidation;

import io.kogn.resourceengine.kernel.DisplayLocale;
import io.kogn.resourceengine.kernel.ProjectId;
import io.kogn.resourceengine.mcpsupport.ProjectResolver;
import io.kogn.resourceengine.mcpsupport.StaleTranslationHint;
import io.kogn.resourceengine.persistence.ExportIris;
import io.kogn.resourceengine.persistence.ExportMetadata;
import io.kogn.resourceengine.persistence.IriSettings;
import io.kogn.resourceengine.persistence.LabelPredicates;
import io.kogn.resourceengine.persistence.Prefixes;
import io.kogn.resourceengine.persistence.StoreIris;
import io.kogn.resourceengine.persistence.StoreReader;
import io.kogn.resourceengine.project.adapter.kogniordf.KognioRdfDatasetInventory;
import io.kogn.resourceengine.project.adapter.kogniordf.KognioRdfProjectDatasets;
import io.kogn.resourceengine.project.adapter.kogniordf.KognioRdfProjectRepositoryFactory;
import io.kogn.resourceengine.project.adapter.kogniordf.RegistryIris;
import io.kogn.resourceengine.project.adapter.mcp.ProjectExportMcpTools;
import io.kogn.resourceengine.project.adapter.mcp.ProjectMcpTools;
import io.kogn.resourceengine.project.application.ProjectService;
import io.kogn.resourceengine.project.application.port.out.DatasetInventory;
import io.kogn.resourceengine.project.application.port.out.ProjectDatasets;
import io.kogn.resourceengine.project.application.port.out.ProjectRegistry;
import io.kogn.resourceengine.project.application.port.out.ProjectSelfDescription;
import io.kogn.resourceengine.resource.adapter.mcp.ResourceAccessMcpTools;
import io.kogn.resourceengine.resource.adapter.mcp.ResourceListMcpTools;
import io.kogn.resourceengine.resource.adapter.mcp.ResourceReadMcpTools;
import io.kogn.resourceengine.resource.adapter.mcp.TextSearchMcpTools;
import io.kogn.resourceengine.resource.application.SubmitService;
import io.kogn.resourceengine.resource.application.port.in.DescribeResourceType;
import io.kogn.resourceengine.resource.application.port.in.FindText;
import io.kogn.resourceengine.resource.application.port.in.ListResources;
import io.kogn.resourceengine.resource.application.port.in.ReadResources;
import io.kogn.resourceengine.resource.application.port.in.ResourceHistory;
import io.kogn.resourceengine.starter.ResourceStoreAutoConfiguration;

/**
 * Adds the project registry (BC-5) and the MCP tools to the resource store that
 * {@link ResourceStoreAutoConfiguration} wires, as Spring Boot auto-configuration.
 *
 * <p><strong>What a consumer gets.</strong> A working store with its MCP tools: {@code describe}
 * and {@code submit} as the one write path, {@code resource_get}, {@code resource_history},
 * {@code resource_list} and {@code text_search} as the read path, and the {@code project_*} tools
 * that register the anchors every other tool routes on. Every bean here that exposes
 * {@code @McpTool} methods is picked up by the Spring AI MCP server annotation scanner of whichever
 * application includes this starter; the transport that delivers the anchor with each call is the
 * application's own.</p>
 *
 * <p><strong>Outside every bounded context.</strong> It wires a component without a bounded
 * context together with one bounded context, which only a composition unit may do; it is not
 * deployable, carries no application logic and names no module of model analysis (ADR-73).</p>
 *
 * <p><strong>The project registry</strong> ({@link ProjectMcpTools} over {@link ProjectService}
 * over the RDF-persisted registry, assembled through {@link KognioRdfProjectRepositoryFactory}) is
 * shaped differently and deliberately so: it manages identity rather than model, its registry lives
 * in one reserved dataset instead of a per-project one, and it is the only component here wired
 * <em>without</em> a {@link ProjectResolver} - it reads the caller's anchor raw and looks it up.
 * Since it answers the routing question for everyone else, it cannot itself be routed, and a
 * project has to be resolved before anything can be submitted to it.</p>
 *
 * <p><strong>One resolution path, no fallback.</strong> Every tool call resolves its
 * {@link ProjectId} per request by looking up the anchor the caller sent, through the single
 * {@link #projectResolver} bean. No bean derives a project from the caller's directory, and none
 * steps in when the anchor lookup finds nothing: a second path that quietly takes over is how two
 * different projects come to share one dataset, while it looks like a safety net.</p>
 *
 * <p><strong>One store.</strong> The registry works on the {@link DatasetLifecycle} of the base, so an
 * application that replaces the store opening there replaces it for the registry too; this class
 * opens no store. The registry validates and reads its shapes through the ports of the same storage
 * backend, the one the application includes (ADR-75).</p>
 *
 * <p><strong>What an application has to name</strong>, on top of the bases of
 * {@link ResourceStoreAutoConfiguration}: {@code arknet.iri.registry-base}, the base of the IRIs of
 * projects, anchors and exports, and {@code arknet.iri.server-agent}, the IRI an export names the
 * exporting software by. Neither has a default; a missing or invalid one stops the start.</p>
 *
 * <p><strong>Defaults an application replaces.</strong> {@link #prefixes}, {@link #labelPredicates}
 * and {@link #exportMetadata} step back when the application declares its own bean of that type:
 * arknet's daemon registers the namespaces of its bounded contexts and their label predicate, and
 * stamps its own build into every export.</p>
 */
@AutoConfiguration(after = ResourceStoreAutoConfiguration.class)
public class ResourceStoreProjectAutoConfiguration {

    /**
     * The HTTP header a client carries its project anchor in, paired with a {@code .mcp.json}
     * {@code "headers": { "X-Arknet-Project-Anchor": "${PWD}" }} entry on the client side. The
     * application's transport reads it; the resolver's answer to a call without an anchor names it
     * as the remedy, so both take it from here.
     */
    public static final String ANCHOR_HEADER = "X-Arknet-Project-Anchor";

    private static final String REGISTRY_BASE = "arknet.iri.registry-base";
    private static final String SERVER_AGENT = "arknet.iri.server-agent";

    // --- What the application has to name ----------------------------------------------

    /**
     * The IRIs of projects and anchors and the graphs their records lie in.
     *
     * @param registryBase the base of the IRIs of projects, anchors and exports, {@code null} when it
     *                     is not set
     * @param storeIris    names the base of the internal graphs
     * @throws IllegalStateException if {@code arknet.iri.registry-base} is missing or no base for IRIs
     */
    @Bean
    RegistryIris registryIris(@Value("${" + REGISTRY_BASE + ":#{null}}") final String registryBase,
            final StoreIris storeIris) {
        return new RegistryIris(IriSettings.requireBase(REGISTRY_BASE, registryBase), storeIris.graphBase());
    }

    /**
     * The IRIs of the envelope every export carries. Required even if the application declares its own
     * {@link ExportMetadata}, which takes them from here.
     *
     * @param serverAgent the IRI of the exporting software, {@code null} when it is not set
     * @throws IllegalStateException if {@code arknet.iri.server-agent} is missing or no absolute https IRI
     */
    @Bean
    ExportIris exportIris(@Value("${" + SERVER_AGENT + ":#{null}}") final String serverAgent,
            final StoreIris storeIris, final RegistryIris registryIris) {
        return new ExportIris(storeIris.exportMetadataGraph(), registryIris.exportBase(),
                IriSettings.requireIri(SERVER_AGENT, serverAgent));
    }

    // --- Shared beans of the tools ---------------------------------------------------

    /**
     * Resolves each tool call's target project by looking the caller's anchor up in the registry.
     * There is no single project fixed at boot; the anchor arrives per call in the request header or
     * as a tool parameter.
     *
     * <p>This bean is where the other components meet the project registry: it adapts the
     * {@link ProjectResolver} port onto {@link ProjectService}'s {@code ResolveProject} in-port, so
     * they depend on the neutral port and never on {@code resource-engine-project} - see
     * {@link RegisteredAnchorProjectResolver}. It takes no configuration at all: the registry is the
     * one place an anchor resolves.</p>
     */
    @Bean
    ProjectResolver projectResolver(final ProjectService projectService) {
        return new RegisteredAnchorProjectResolver(projectService);
    }

    /**
     * The namespace prefixes every type-agnostic read renders IRIs with: the generic bindings only.
     * An application that knows the vocabularies of its bounded contexts registers them by declaring
     * its own bean.
     */
    @Bean
    @ConditionalOnMissingBean
    Prefixes prefixes() {
        return Prefixes.generic();
    }

    /**
     * The predicates a type-agnostic read takes a resource's label from: the generic ones only. An
     * application whose vocabularies name resources by a predicate of their own registers it by
     * declaring its own bean.
     */
    @Bean
    @ConditionalOnMissingBean
    LabelPredicates labelPredicates() {
        return LabelPredicates.generic();
    }

    @Bean
    StoreReader storeReader(final DatasetLifecycle datasetLifecycle, final StoreIris storeIris,
            final LabelPredicates labelPredicates) {
        return new StoreReader(datasetLifecycle, storeIris, labelPredicates);
    }

    /**
     * The stale-translation signal an update tool that writes a multilingual field appends to its
     * answer (kogn-io/arknet#474) - its one consumer is {@code project_update}, wired here rather
     * than inside the project registry.
     *
     * <p>It sits here for the same reason {@link #projectResolver} does: the question "which
     * languages does this field already carry" is answered generically, out of
     * {@link StoreReader}'s domain-agnostic read path, and only wiring outside every bounded context
     * may know that a project registry record lives in a different dataset than a model resource
     * does.</p>
     */
    @Bean
    StaleTranslationHint staleTranslationHint(final StoreReader storeReader, final StoreIris storeIris,
            final RegistryIris registryIris) {
        return new StaleTranslationHint(new StoreFieldLanguageLookup(storeReader, storeIris.contentGraph(),
                registryIris.registryGraph()));
    }

    /**
     * The metadata graph appended to every {@code project_export} dump, without a known build: the
     * version is {@code unknown}, no build time and no ontology versions are claimed. An application
     * that knows its build replaces it.
     */
    @Bean
    @ConditionalOnMissingBean
    ExportMetadata exportMetadata(final ExportIris exportIris) {
        return new ExportMetadata(exportIris, "unknown", Optional.empty(), Map.of(), Clock.systemUTC());
    }

    // --- Project registry --------------------------------------------------------------

    /**
     * The project registry: which opaque, client-sent anchor belongs to which project.
     *
     * <p><strong>The one repository that is not project-scoped.</strong> Every other repository
     * bean here takes a per-call {@link ProjectId} and acquires that project's dataset; this one
     * always addresses a single reserved dataset ({@code ProjectId.RESERVED_SYSTEM_DATASET}) and
     * therefore takes no routing key at all. It has to be that way round: the registry is what
     * answers the routing question, so it cannot itself be behind an answer to it. It shares the
     * same {@link DatasetLifecycle} bean as everything else - one store, one lock, one reserved
     * dataset inside it alongside the project datasets.</p>
     */
    @Bean
    ProjectRegistry projectRegistry(
            final DatasetLifecycle datasetLifecycle, final DisplayLocale displayLocale,
            final ShaclValidation shaclValidation, final GraphImport graphImport,
            final RegistryIris registryIris) {
        return new KognioRdfProjectRepositoryFactory(shaclValidation, graphImport, registryIris)
                .registryOver(datasetLifecycle, displayLocale);
    }

    /**
     * Writes each project's self-description into that project's <em>own</em> dataset, so the
     * registry stays a rebuildable index rather than a single point of failure and a dataset
     * restored from a backup carries its own identity with it. A second bean rather than a method on
     * {@link #projectRegistry}, because it writes to a different dataset - there is no shared
     * transaction between the two, and the ordering (registry first, self-description second) is a
     * policy of the application service, not of either adapter.
     */
    @Bean
    ProjectSelfDescription projectSelfDescription(
            final DatasetLifecycle datasetLifecycle, final DisplayLocale displayLocale,
            final ShaclValidation shaclValidation, final GraphImport graphImport,
            final RegistryIris registryIris) {
        return new KognioRdfProjectRepositoryFactory(shaclValidation, graphImport, registryIris)
                .selfDescriptionOver(datasetLifecycle, displayLocale);
    }

    /**
     * Lists which datasets the store physically holds - the one question the registry cannot answer,
     * because a dataset written before the registered-anchor model was never in it. Backs
     * {@code project_adopt} and the "unregistered datasets" section of {@code project_list}. Reads
     * only the lifecycle's {@code list()}: no dataset is acquired or opened here.
     */
    @Bean
    DatasetInventory datasetInventory(final DatasetLifecycle datasetLifecycle) {
        return new KognioRdfDatasetInventory(datasetLifecycle);
    }

    /**
     * Inspects, removes and backs up a project's own dataset - what {@code project_delete} and
     * {@code project_export} need beyond the registry. A bean of its own rather than a widening of
     * {@link #datasetInventory}, which promises to stay read-only and identity-only. A removal waits
     * briefly for a lease another tool call still holds on that dataset, and the shared lifecycle is
     * the one every such lease is taken from.
     */
    @Bean
    ProjectDatasets projectDatasets(final DatasetLifecycle datasetLifecycle, final StoreIris storeIris,
            final ExportMetadata exportMetadata, final Prefixes prefixes) {
        return new KognioRdfProjectDatasets(datasetLifecycle, storeIris, exportMetadata, prefixes);
    }

    @Bean
    ProjectService projectService(
            final ProjectRegistry projectRegistry, final ProjectSelfDescription projectSelfDescription,
            final DatasetInventory datasetInventory, final ProjectDatasets projectDatasets) {
        return new ProjectService(projectRegistry, projectSelfDescription, datasetInventory, projectDatasets);
    }

    /**
     * The project tools ({@code project_add}, {@code project_attach_anchor}, {@code project_rename},
     * {@code project_update}, {@code project_delete}, {@code project_list}, {@code project_adopt}).
     *
     * <p>Note what is <em>not</em> injected: no {@link ProjectResolver}. This adapter treats the
     * anchor as opaque and looks it up itself - this component answers the routing question and
     * therefore cannot itself sit behind a routing answer. The resolver the other tools route on is
     * {@link #projectResolver}.</p>
     */
    @Bean
    ProjectMcpTools projectMcpTools(final ProjectService service,
            final StaleTranslationHint staleTranslationHint) {
        return new ProjectMcpTools(service, service, service, service, service, service, service, service,
                service, staleTranslationHint);
    }

    /**
     * The one backup tool ({@code project_export}), the project registry's second MCP adapter class.
     * Project-scoped only on request: by default it exports every project {@link ProjectService}
     * reports as registered, in one call, and narrows to this call's own project - resolved through
     * {@code projectResolver} like every other tool's - when the caller passes
     * {@code projectOnly=true}. {@code arknet.export.host-dir} is the host-reachable equivalent of
     * {@code arknet.export.dir} when that is a container-internal mount point the calling agent
     * cannot reach directly.
     *
     * @throws IllegalStateException if {@code arknet.export.dir} is not set: a default would mix the
     *                               exports of two applications
     */
    @Bean
    ProjectExportMcpTools projectExportMcpTools(
            final ProjectService projectService, final ProjectResolver projectResolver,
            @Value("${arknet.export.dir:#{null}}") final Path fallbackExportDir,
            @Value("${arknet.export.host-dir:#{null}}") final Path exportHostDir) {
        if (fallbackExportDir == null) {
            throw new IllegalStateException("arknet.export.dir is not set. Set it to the directory project_export "
                    + "writes its files into. There is no default, so that no application writes into the export "
                    + "directory of another one.");
        }
        return new ProjectExportMcpTools(
                projectService, projectService, projectResolver, projectService, fallbackExportDir,
                exportHostDir);
    }

    // --- MCP tools of generic resource access ------------------------------------------

    /** {@code resource_get} and {@code resource_history} of generic resource access. */
    @Bean
    ResourceReadMcpTools resourceReadMcpTools(final ReadResources resourceReader,
            final ResourceHistory resourceHistory, final ProjectResolver projectResolver) {
        return new ResourceReadMcpTools(resourceReader, resourceHistory, projectResolver);
    }

    /** {@code resource_list} of generic resource access, offered like the read tools. */
    @Bean
    ResourceListMcpTools resourceListMcpTools(final ListResources resourceLister,
            final ProjectResolver projectResolver) {
        return new ResourceListMcpTools(resourceLister, projectResolver);
    }

    /**
     * {@code text_search} of generic resource access, offered like the read tools. It searches over
     * the one read service, so it shares the resource schema with them.
     */
    @Bean
    TextSearchMcpTools textSearchMcpTools(final FindText textFinder, final ProjectResolver projectResolver) {
        return new TextSearchMcpTools(textFinder, projectResolver);
    }

    /**
     * The writing part of generic resource access (ADR-69): {@code describe} and {@code submit} over
     * the resources of every type the shapes on the classpath define - the only write surface of the
     * model.
     */
    @Bean
    ResourceAccessMcpTools resourceAccessMcpTools(final DescribeResourceType resourceDescriber,
            final SubmitService submitService, final ProjectResolver projectResolver) {
        return new ResourceAccessMcpTools(resourceDescriber, submitService, projectResolver);
    }
}
