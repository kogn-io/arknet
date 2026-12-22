// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package de.hauschel.arknet.resourcestore;

import java.nio.file.Path;
import java.time.Clock;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.context.annotation.Bean;

import io.kogn.rdf.dataset.hosting.DatasetLifecycle;

import de.hauschel.arknet.kernel.DisplayLocale;
import de.hauschel.arknet.kernel.ProjectId;
import de.hauschel.arknet.kernel.ResourceIdFactory;
import de.hauschel.arknet.kernel.UuidResourceIdFactory;
import de.hauschel.arknet.mcpsupport.ProjectResolver;
import de.hauschel.arknet.mcpsupport.StaleTranslationHint;
import de.hauschel.arknet.persistence.ExportMetadata;
import de.hauschel.arknet.persistence.LabelPredicates;
import de.hauschel.arknet.persistence.Prefixes;
import de.hauschel.arknet.persistence.StoreReader;
import de.hauschel.arknet.prj.adapter.kogniordf.KognioRdfDatasetInventory;
import de.hauschel.arknet.prj.adapter.kogniordf.KognioRdfProjectDatasets;
import de.hauschel.arknet.prj.adapter.kogniordf.KognioRdfProjectRepositoryFactory;
import de.hauschel.arknet.prj.adapter.mcp.ProjectExportMcpTools;
import de.hauschel.arknet.prj.adapter.mcp.ProjectMcpTools;
import de.hauschel.arknet.prj.application.ProjectService;
import de.hauschel.arknet.prj.application.port.out.DatasetInventory;
import de.hauschel.arknet.prj.application.port.out.ProjectDatasets;
import de.hauschel.arknet.prj.application.port.out.ProjectRegistry;
import de.hauschel.arknet.prj.application.port.out.ProjectSelfDescription;
import de.hauschel.arknet.resource.adapter.kogniordf.KognioRdfResourceRepositoryFactory;
import de.hauschel.arknet.resource.adapter.mcp.ResourceAccessMcpTools;
import de.hauschel.arknet.resource.adapter.mcp.ResourceListMcpTools;
import de.hauschel.arknet.resource.adapter.mcp.ResourceReadMcpTools;
import de.hauschel.arknet.resource.adapter.mcp.TextSearchMcpTools;
import de.hauschel.arknet.resource.application.ReadService;
import de.hauschel.arknet.resource.application.SubmitService;
import de.hauschel.arknet.resource.application.port.in.DescribeResourceType;
import de.hauschel.arknet.resource.application.port.in.FindText;
import de.hauschel.arknet.resource.application.port.in.ListResources;
import de.hauschel.arknet.resource.application.port.in.ReadResources;
import de.hauschel.arknet.resource.application.port.in.ResourceHistory;
import de.hauschel.arknet.resource.application.port.out.ResourceRepository;

/**
 * Wires the resource store: generic resource access (ADR-69) and the project registry (BC-5) over
 * one shared {@link DatasetLifecycle}, as Spring Boot auto-configuration.
 *
 * <p><strong>What a consumer gets.</strong> A working store with its MCP tools: {@code describe}
 * and {@code submit} as the one write path, {@code resource_get}, {@code resource_history},
 * {@code resource_list} and {@code text_search} as the read path, and the {@code project_*} tools
 * that register the anchors every other tool routes on. Every bean here that exposes
 * {@code @McpTool} methods is picked up by the Spring AI MCP server annotation scanner of whichever
 * application includes this starter. Which resource types exist is decided by the ontologies and
 * shapes on the classpath, not here; this starter names no module of a model context and none of
 * model analysis.</p>
 *
 * <p><strong>Outside every bounded context.</strong> It wires a component without a bounded
 * context together with one bounded context, which only a composition unit may do; it is not
 * deployable and carries no application logic (ADR-70). The architecture rules admit its package
 * beside the composition root's as the only names of generic resource access, following the
 * decision proposed in #906.</p>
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
 * <p><strong>Defaults an application replaces.</strong> {@link #datasetLifecycle},
 * {@link #prefixes}, {@link #labelPredicates} and {@link #exportMetadata} step back when
 * the application declares its own bean of that type: arknet's daemon opens the store behind a
 * storage lock and its schema migration, registers the namespaces of its bounded contexts and their
 * label predicate, and stamps its own build into every
 * export.</p>
 */
@AutoConfiguration
public class ResourceStoreAutoConfiguration {

    /**
     * The HTTP header a client carries its project anchor in, paired with a {@code .mcp.json}
     * {@code "headers": { "X-Arknet-Project-Anchor": "${PWD}" }} entry on the client side. The
     * application's transport reads it; the resolver's answer to a call without an anchor names it
     * as the remedy, so both take it from here.
     */
    public static final String ANCHOR_HEADER = "X-Arknet-Project-Anchor";

    // --- Shared store and shared beans -------------------------------------------

    /**
     * The one dataset lifecycle every store consumer shares, under {@code arknet.rdf.storage}: a
     * plain persistent store without a storage lock or schema migration. One bean, so all consumers
     * acquire datasets from the same store instead of each factory building its own lifecycle over
     * the same directory, which would collide on the store's lock. {@code shutDownAll} releases
     * every dataset when the context closes.
     */
    @Bean(destroyMethod = "shutDownAll")
    @ConditionalOnMissingBean
    DatasetLifecycle datasetLifecycle(
            @Value("${arknet.rdf.storage:${user.home}/.arknet/rdf}") final Path storageDir) {
        return KognioRdfResourceRepositoryFactory.persistentLifecycle(storageDir);
    }

    /**
     * Mints the opaque {@link de.hauschel.arknet.kernel.ResourceId} of the resources and child
     * resources {@code submit} creates. A single bean so every write mints from the same kernel-owned
     * scheme (see {@link UuidResourceIdFactory}).
     */
    @Bean
    ResourceIdFactory resourceIdFactory() {
        return new UuidResourceIdFactory();
    }

    /**
     * The display language this process reads labels in - a consumer-supplied context, injected once
     * per process as this single bean (unlike {@link ProjectId}, which is resolved per call from the
     * caller's anchor rather than fixed at boot). A multilingual field may carry several languages;
     * {@link DisplayLocale#select} then chooses which one the read paths surface, degrading through a
     * fixed fallback chain (requested language, {@code arknet.locale.requested} -> system default,
     * {@code arknet.locale.default} -> untagged literal -> a deterministic last resort) so a value is
     * never swallowed for lacking the requested language. Both properties default to English.
     */
    @Bean
    DisplayLocale displayLocale(
            @Value("${arknet.locale.requested:en}") final String requested,
            @Value("${arknet.locale.default:en}") final String systemDefault) {
        return new DisplayLocale(Locale.forLanguageTag(requested), Locale.forLanguageTag(systemDefault));
    }

    /**
     * Resolves each tool call's target project by looking the caller's anchor up in the registry.
     * There is no single project fixed at boot; the anchor arrives per call in the request header or
     * as a tool parameter.
     *
     * <p>This bean is where the other components meet the project registry: it adapts the
     * {@link ProjectResolver} port onto {@link ProjectService}'s {@code ResolveProject} in-port, so
     * they depend on the neutral port and never on {@code arknet-project} - see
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
    StoreReader storeReader(final DatasetLifecycle datasetLifecycle, final LabelPredicates labelPredicates) {
        return new StoreReader(datasetLifecycle, labelPredicates);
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
    StaleTranslationHint staleTranslationHint(final StoreReader storeReader) {
        return new StaleTranslationHint(new StoreFieldLanguageLookup(storeReader,
                KognioRdfProjectRepositoryFactory.registryGraph()));
    }

    /**
     * The metadata graph appended to every {@code project_export} dump, without a known build: the
     * version is {@code unknown}, no build time and no ontology versions are claimed. An application
     * that knows its build replaces it.
     */
    @Bean
    @ConditionalOnMissingBean
    ExportMetadata exportMetadata() {
        return new ExportMetadata("unknown", Optional.empty(), Map.of(), Clock.systemUTC());
    }

    // --- Project registry ----------------------------------------------------------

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
            final DatasetLifecycle datasetLifecycle, final DisplayLocale displayLocale) {
        return KognioRdfProjectRepositoryFactory.registryOver(datasetLifecycle, displayLocale);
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
            final DatasetLifecycle datasetLifecycle, final DisplayLocale displayLocale) {
        return KognioRdfProjectRepositoryFactory.selfDescriptionOver(datasetLifecycle, displayLocale);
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
    ProjectDatasets projectDatasets(final DatasetLifecycle datasetLifecycle, final ExportMetadata exportMetadata,
            final Prefixes prefixes) {
        return new KognioRdfProjectDatasets(datasetLifecycle, exportMetadata, prefixes);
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
     */
    @Bean
    ProjectExportMcpTools projectExportMcpTools(
            final ProjectService projectService, final ProjectResolver projectResolver,
            @Value("${arknet.export.dir:${user.home}/.arknet/export}") final Path fallbackExportDir,
            @Value("${arknet.export.host-dir:#{null}}") final Path exportHostDir) {
        return new ProjectExportMcpTools(
                projectService, projectService, projectResolver, projectService, fallbackExportDir,
                exportHostDir);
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
    ReadService resourceReadService(final DatasetLifecycle datasetLifecycle, final DisplayLocale displayLocale) {
        return KognioRdfResourceRepositoryFactory.reading(datasetLifecycle, displayLocale);
    }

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

    // --- Generic resource access: describe and submit ----------------------------------

    @Bean
    ResourceRepository resourceRepository(final DatasetLifecycle datasetLifecycle, final DisplayLocale displayLocale) {
        return KognioRdfResourceRepositoryFactory.over(datasetLifecycle, displayLocale);
    }

    @Bean
    SubmitService submitService(final ResourceRepository resourceRepository,
            final ResourceIdFactory resourceIdFactory, final DatasetLifecycle datasetLifecycle) {
        return new SubmitService(KognioRdfResourceRepositoryFactory.schema(), resourceRepository,
                KognioRdfResourceRepositoryFactory.parser(), resourceIdFactory,
                KognioRdfResourceRepositoryFactory.prefixes(),
                KognioRdfResourceRepositoryFactory.handles(datasetLifecycle), Clock.systemDefaultZone());
    }

    @Bean
    DescribeResourceType resourceDescriber(final DisplayLocale displayLocale) {
        return KognioRdfResourceRepositoryFactory.describer(displayLocale);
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
