// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package de.hauschel.arknet.mcp;

import java.nio.file.Path;
import java.time.Clock;
import java.util.Locale;
import java.util.Optional;

import org.springframework.ai.mcp.customizer.McpServerCustomizer;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.info.BuildProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.DependsOn;

import io.kogn.rdf.dataset.hosting.DatasetLifecycle;
import io.modelcontextprotocol.server.McpServer;

import de.hauschel.arknet.analysis.adapter.kogniordf.KognioRdfDecisionRecords;
import de.hauschel.arknet.analysis.adapter.kogniordf.KognioRdfModelSnapshots;
import de.hauschel.arknet.analysis.adapter.kogniordf.KognioRdfResourceHandleLookup;
import de.hauschel.arknet.analysis.adapter.mcp.AdrCheckMcpTools;
import de.hauschel.arknet.analysis.adapter.mcp.StoreCheckMcpTools;
import de.hauschel.arknet.analysis.adapter.mcp.TraceabilityMcpTools;
import de.hauschel.arknet.analysis.application.DecisionRecordCheckService;
import de.hauschel.arknet.analysis.application.ModelAnalysisService;
import de.hauschel.arknet.analysis.application.port.out.DecisionRecords;
import de.hauschel.arknet.analysis.application.port.out.ModelSnapshots;
import de.hauschel.arknet.analysis.application.port.out.ResourceHandleLookup;
import de.hauschel.arknet.kernel.DisplayLocale;
import de.hauschel.arknet.kernel.ProjectId;
import de.hauschel.arknet.kernel.ResourceIdFactory;
import de.hauschel.arknet.kernel.UuidResourceIdFactory;
import de.hauschel.arknet.mcp.dataset.DaemonStorageLock;
import de.hauschel.arknet.mcp.dataset.LockConflictReportingDatasetLifecycle;
import de.hauschel.arknet.mcp.dataset.StoreStartup;
import de.hauschel.arknet.mcp.store.StoreFieldLanguageLookup;
import de.hauschel.arknet.mcp.version.OntologyVersions;
import de.hauschel.arknet.mcp.version.ServerVersion;
import de.hauschel.arknet.mcp.version.ToolErrorVersionStamp;
import de.hauschel.arknet.mcpsupport.ProjectResolver;
import de.hauschel.arknet.mcpsupport.StaleTranslationHint;
import de.hauschel.arknet.persistence.ExportMetadata;
import de.hauschel.arknet.persistence.HandleResolver;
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
import de.hauschel.arknet.report.adapter.kogniordf.KognioRdfStoreSnapshots;
import de.hauschel.arknet.report.adapter.mcp.StoreReportTools;
import de.hauschel.arknet.report.adapter.resourceaccess.ResourceAccessModelSections;
import de.hauschel.arknet.report.adapter.web.StoreReportController;
import de.hauschel.arknet.report.application.StoreReportService;
import de.hauschel.arknet.report.application.port.in.RenderStoreReport;
import de.hauschel.arknet.report.application.port.out.ProjectLabels.ProjectLabel;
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
 * Bean wiring for the arknet MCP composition root.
 *
 * <p>Every bean declared here that exposes {@code @McpTool} methods is picked up
 * automatically by the Spring AI MCP server annotation scanner and registered as an MCP
 * tool - there is no manual tool-specification bridging.</p>
 *
 * <p><strong>The tool surface.</strong> The model is written through one path, {@code describe}
 * and {@code submit} of the generic resource-access component (ADR-69), and read through its
 * {@code resource_get}, {@code resource_history}, {@code resource_list} and {@code text_search};
 * that component belongs to no bounded context. Beside it stand the analysis tools of the model
 * analysis context, {@code adr_check}, the project registry and the store report. No model
 * component offers tools of its own type.</p>
 *
 * <p><strong>No model component is wired.</strong> The four model contexts contribute their
 * ontologies and shapes only; every resource type of theirs is read and written through the generic
 * resource access, which takes the types from those shapes at runtime ({@link SubmitService},
 * {@link ReadService}).</p>
 *
 * <p><strong>The project registry</strong> ({@link ProjectMcpTools} over {@link ProjectService}
 * over the RDF-persisted registry, assembled through {@link KognioRdfProjectRepositoryFactory}) is
 * shaped differently and deliberately so: it manages identity rather than model, its registry lives
 * in one reserved dataset instead of a per-project one, and it is the only component here wired
 * <em>without</em> a {@link ProjectResolver} - it reads the caller's anchor raw and looks it up.
 * Since it answers the routing question for everyone else, it cannot itself be routed, and a
 * project has to be resolved before anything can be submitted to it.</p>
 *
 * <p>All persistence hexagons share the single {@link DatasetLifecycle} bean (one store under
 * {@code arknet.rdf.storage}, no competing locks); the model hexagons additionally share the
 * single {@link ProjectResolver} bean. Every tool call resolves its {@link ProjectId} per request
 * by looking up the anchor the caller sent - in the request header (see
 * {@link AnchorHttpTransportConfiguration}) or as an explicit tool parameter - so the resources of
 * the <em>same</em> project land in the same dataset and can reference each other, while different
 * projects stay isolated.</p>
 *
 * <p><strong>One resolution path, no fallback.</strong> No bean derives a project from the
 * caller's directory, and none steps in when the anchor lookup finds nothing: a second path that
 * quietly takes over is how two different projects come to share one dataset, while it looks like
 * a safety net.</p>
 */
@Configuration(proxyBeanMethods = false)
public class ArknetMcpConfiguration {

    /**
     * The storage root of the one shared store, as a property placeholder. The single source for
     * {@link #daemonStorageLock} and {@link #datasetLifecycle}: the lock has to guard the very folder
     * the lifecycle opens.
     */
    static final String STORAGE_DIR = "${arknet.rdf.storage:${user.home}/.arknet/rdf}";

    // --- Shared store ----------------------------------------------------------

    /**
     * The daemon-wide guard against a second arknet process starting against the same storage
     * root (issue #139): an exclusive OS file lock over {@code storageDir}, acquired once here,
     * before {@link #datasetLifecycle} - and therefore the startup migration, the backup and
     * anything able to open a project dataset - is even constructed. {@link DependsOn} on
     * {@link #datasetLifecycle} makes Spring build this bean first, so a losing second daemon
     * fails the whole application context at startup with {@code DaemonAlreadyRunningException}
     * instead of migrating and backing up the same storage folder at the same time as the winner -
     * see {@link DaemonStorageLock}. Released via {@code destroyMethod = "close"} when the context
     * shuts down, so a subsequent daemon start against the same root succeeds again.
     */
    @Bean(destroyMethod = "close")
    DaemonStorageLock daemonStorageLock(@Value(STORAGE_DIR) final Path storageDir) {
        return DaemonStorageLock.acquire(storageDir);
    }

    /**
     * The single kognio-rdf dataset lifecycle shared by every store consumer: the generic
     * resource access, the project registry, the analysis and the store report.
     *
     * <p>One bean, so all consumers acquire datasets from the <em>same</em> persistent store under
     * {@code arknet.rdf.storage} instead of each factory building its own lifecycle over the same
     * directory, which would collide on the store's lock. {@link StoreStartup} opens it, wraps it in
     * {@link LockConflictReportingDatasetLifecycle} (a lock conflict on {@code acquire} - a second
     * process holding the same store open - becomes a message naming the cause and its remedy),
     * runs the startup migration with its backup and returns the schema-checked lifecycle; this
     * composition root stays free of any direct RDF4J dependency. Every migration step up to
     * v0.15.0 is retired (the code of the steps up to 0900 lives at tag v0.13.0, that of 0910 at
     * v0.15.0): a dataset that holds data but lacks one of them is refused and has to be upgraded
     * through v0.15.0 first. This bean depends on
     * {@link #daemonStorageLock}, so the migration runs exclusively over the storage root.</p>
     *
     * <p>{@code destroyMethod = "close"} (issue #140): the returned lifecycle closes every dataset
     * {@code list()} reports through the neutral port, so a daemon shutdown releases them in an
     * orderly way instead of relying on crash recovery. Best-effort only - it does not wait for an
     * in-flight request's open lease to be released, see
     * {@link LockConflictReportingDatasetLifecycle}.</p>
     */
    @Bean(destroyMethod = "close")
    @DependsOn("daemonStorageLock")
    DatasetLifecycle datasetLifecycle(@Value(STORAGE_DIR) final Path storageDir,
            final DisplayLocale displayLocale, final ServerVersion serverVersion) {
        return StoreStartup.open(storageDir, displayLocale, serverVersion.version(), Clock.systemUTC());
    }

    // --- Shared beans ----------------------------------------------------------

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
     * Resolves each tool call's target project by looking the caller's anchor up in the registry.
     * arknet-app is one shared server for every project on the machine, so there is no single
     * project fixed at boot; the anchor arrives per call in the request header (see
     * {@link AnchorHttpTransportConfiguration}) or as a tool parameter.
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
     * The display language this server instance reads labels in - a consumer-supplied context,
     * injected once per process as this single bean (unlike {@link ProjectId}, which arknet-app
     * resolves per call from the caller's anchor rather than fixing at boot).
     * A glossary concept may carry {@code skos:prefLabel} in several languages;
     * {@link DisplayLocale#select} then chooses which one the read paths surface, degrading
     * through a fixed fallback chain (requested language, {@code arknet.locale.requested} -> system
     * default, {@code arknet.locale.default} -> untagged literal -> a deterministic last resort) so
     * a term is never swallowed for lacking the requested language. Both properties default to
     * English; the untagged step here only surfaces a term written without a language tag.
     */
    @Bean
    DisplayLocale displayLocale(
            @Value("${arknet.locale.requested:en}") final String requested,
            @Value("${arknet.locale.default:en}") final String systemDefault) {
        return new DisplayLocale(Locale.forLanguageTag(requested), Locale.forLanguageTag(systemDefault));
    }

    // --- Project hexagon (the registry) -------------------------------

    /**
     * The project registry: which opaque, client-sent anchor belongs to which project.
     *
     * <p><strong>The one hexagon that is not project-scoped.</strong> Every other repository bean
     * here takes a per-call {@link ProjectId} and acquires that project's dataset; this one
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
     * Writes each project's self-description into that project's <em>own</em> dataset,
     * so the registry stays a rebuildable index rather than a single point of failure
     * and a dataset restored from a backup carries its own identity with it. A second bean rather
     * than a method on {@link #projectRegistry}, because it writes to a different dataset - there
     * is no shared transaction between the two, and the ordering (registry first, self-description
     * second) is a policy of the application service, not of either adapter.
     */
    @Bean
    ProjectSelfDescription projectSelfDescription(
            final DatasetLifecycle datasetLifecycle, final DisplayLocale displayLocale) {
        return KognioRdfProjectRepositoryFactory.selfDescriptionOver(datasetLifecycle, displayLocale);
    }

    /**
     * Lists which datasets the store physically holds - the one question the registry cannot answer,
     * because a dataset written before the registered-anchor model was never in it. Backs {@code project_adopt} and the
     * "unregistered datasets" section of {@code project_list}.
     *
     * <p>Reads over the same shared {@link DatasetLifecycle} as everything else, and only its
     * {@code list()}: no dataset is acquired or opened here.</p>
     */
    @Bean
    DatasetInventory datasetInventory(final DatasetLifecycle datasetLifecycle) {
        return new KognioRdfDatasetInventory(datasetLifecycle);
    }

    /**
     * Inspects, removes and backs up a project's own dataset - what {@code project_delete} and
     * {@code project_export} need beyond the registry. A bean of its own rather than a widening of {@link #datasetInventory}, which
     * promises to stay read-only and identity-only.
     *
     * <p>Over the same shared {@link DatasetLifecycle} as everything else: a removal waits briefly
     * for a lease another tool call still holds on that dataset, and this lifecycle is the one
     * every such lease is taken from.</p>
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
     * The project tools ({@code project_add}, {@code project_attach_anchor},
     * {@code project_rename}, {@code project_update}, {@code project_delete}, {@code project_list},
     * {@code project_adopt}).
     *
     * <p>Note what is <em>not</em> injected: no {@link ProjectResolver}. Every other
     * {@code *McpTools} bean gets one to turn a call's anchor into a {@link ProjectId}
     * by looking it up in the registry; this adapter also treats the anchor as opaque and
     * looks it up, same as every other anchor-aware adapter. Wiring it without a separate
     * resolver is not an omission but intentional - this component answers the routing question
     * and therefore cannot itself sit behind a routing answer. The resolver the other tools route
     * on is {@link #projectResolver}.</p>
     */
    @Bean
    ProjectMcpTools projectMcpTools(final ProjectService service,
            final StaleTranslationHint staleTranslationHint) {
        return new ProjectMcpTools(service, service, service, service, service, service, service, service,
                service, staleTranslationHint);
    }

    // --- Store read path: generic query, model-shaped report -------------------

    /**
     * The namespace prefixes every type-agnostic read renders IRIs with: the store report, the
     * handle resolution of the analysis and the analysis tools share this one bean: the generic
     * bindings plus the namespaces of arknet's bounded contexts, registered here at composition.
     */
    @Bean
    Prefixes prefixes() {
        return Prefixes.generic().with(DomainPrefixes.bindings());
    }

    @Bean
    StoreReader storeReader(final DatasetLifecycle datasetLifecycle) {
        return new StoreReader(datasetLifecycle);
    }

    /**
     * The stale-translation signal an update tool that writes a multilingual field appends to its
     * answer (kogn-io/arknet#474) - its one consumer is {@code project_update}, wired here rather
     * than inside the project registry.
     *
     * <p>It sits in the composition root for the same reason {@link #projectResolver} does: the
     * question "which languages does this field already carry" is answered generically, out of
     * {@link StoreReader}'s domain-agnostic read path, and only this class may know that a project
     * registry record lives in a different dataset than a model resource does.</p>
     */
    @Bean
    StaleTranslationHint staleTranslationHint(final StoreReader storeReader) {
        return new StaleTranslationHint(new StoreFieldLanguageLookup(storeReader));
    }

    /**
     * The store report (BC-6, the second component of model analysis): the digest, the HTML report
     * and the specification of a project. Its model sections come from generic resource access -
     * {@link ResourceAccessModelSections} reads every model resource type through
     * {@link ListResources} and maps it onto the cards; the snapshot behind the digest and the raw
     * view is the generic {@code SELECT ?s ?p ?o} of {@link StoreReader}.
     *
     * <p>The registered label of the project is read through {@code projectService} as
     * {@link de.hauschel.arknet.prj.application.port.in.FindProject}: the project registry is a
     * neighbour context the report names no module of, so the lookup is wired here, as the
     * report's {@code ProjectLabels} out-port.</p>
     */
    @Bean
    RenderStoreReport storeReport(
            final StoreReader storeReader, final ListResources resourceLister, final ProjectService projectService,
            final Prefixes prefixes, final DisplayLocale displayLocale) {
        return new StoreReportService(
                new KognioRdfStoreSnapshots(storeReader),
                new ResourceAccessModelSections(resourceLister),
                projectId -> projectService.findById(projectId)
                        .map(project -> new ProjectLabel(project.label(), project.description())),
                prefixes, displayLocale);
    }

    /**
     * The read-only store overview ({@code store_overview}): returns the digest and writes the HTML
     * report and the specification into {@code arknet.report.dir} (default: the working
     * directory). {@code arknet.report.host-dir} is the host-reachable equivalent of that
     * directory when it is a container-internal mount point the calling agent cannot reach
     * directly; unset on the non-containerized path, where {@code fallbackReportDir} is already
     * host-reachable.
     */
    @Bean
    StoreReportTools storeReportTools(
            final RenderStoreReport storeReport, final ProjectResolver projectResolver,
            @Value("${arknet.report.dir:${user.dir}}") final Path fallbackReportDir,
            @Value("${arknet.report.host-dir:#{null}}") final Path reportHostDir) {
        return new StoreReportTools(storeReport, projectResolver, fallbackReportDir, reportHostDir);
    }

    /**
     * The browser-reachable pages of the same report: {@code GET /report?projectAnchor=...} and
     * {@code GET /specification?projectAnchor=...} return them directly as the HTTP response
     * (issue #391), guarded by the same loopback allowlist as the MCP transport
     * ({@link LoopbackHostSecurity}).
     */
    @Bean
    StoreReportController storeReportController(final RenderStoreReport storeReport,
            final ProjectResolver projectResolver) {
        return new StoreReportController(storeReport, projectResolver, LoopbackHostSecurity.hostValidator());
    }

    /**
     * The build this daemon runs, as one string three places state (issue #194): the MCP
     * {@code initialize} handshake ({@link #serverInfoVersion}), every backup dump's envelope, and
     * the suffix on every failing tool call. All three take this bean, so an error suffix can never
     * disagree with the version the client was handed at connect time.
     *
     * <p>Read from {@code arknet.version}; a blank value becomes {@link ServerVersion#UNKNOWN}
     * ({@link ServerVersion#of}). The build time comes from Spring Boot's {@link BuildProperties},
     * present only when {@code build-info.properties} was produced by the Maven build; without it no
     * build time is claimed.</p>
     */
    @Bean
    ServerVersion serverVersion(
            @Value("${arknet.version:" + ServerVersion.UNKNOWN + "}") final String version,
            final ObjectProvider<BuildProperties> buildProperties) {
        return ServerVersion.of(version,
                Optional.ofNullable(buildProperties.getIfAvailable()).map(BuildProperties::getTime));
    }

    /**
     * Sets the {@code serverInfo} of the MCP {@code initialize} handshake from {@link #serverVersion},
     * so the handshake reports the same version as the error stamp and the export envelope. Spring
     * AI applies its server customizers after it has set the server info from
     * {@code spring.ai.mcp.server.*}, which is why {@code application.properties} sets no
     * {@code spring.ai.mcp.server.version}.
     */
    @Bean
    McpServerCustomizer<McpServer.SyncSpecification<?>> serverInfoVersion(
            @Value("${spring.ai.mcp.server.name:arknet}") final String serverName,
            final ServerVersion serverVersion) {
        return specification -> specification.serverInfo(serverName, serverVersion.version());
    }

    /**
     * The metadata graph appended to every {@code project_export} dump. Reads the shipped ontology
     * modules' {@code owl:versionInfo} once, at wiring time: they are classpath resources of a
     * running server and cannot change under it. Handed over as finished values, so the project
     * registry's store adapter that appends the envelope names neither {@link ServerVersion} nor
     * any other context's ontology.
     */
    @Bean
    ExportMetadata exportMetadata(final ServerVersion serverVersion) {
        return new ExportMetadata(serverVersion.version(), serverVersion.buildTime(),
                OntologyVersions.onClasspath(), Clock.systemUTC());
    }

    /**
     * Stamps the server version onto every failing tool call, across every tool bean class at once
     * (issue #194). Declared {@code static} because a {@link org.springframework.beans.factory.config.BeanPostProcessor}
     * is instantiated before ordinary beans; {@link ServerVersion} is therefore taken as a
     * provider and resolved on the first failure rather than during wiring.
     */
    @Bean
    static ToolErrorVersionStamp toolErrorVersionStamp(final ObjectProvider<ServerVersion> serverVersion) {
        return new ToolErrorVersionStamp(() -> serverVersion.getIfAvailable(ServerVersion::unknown));
    }

    /**
     * The one backup tool ({@code project_export}), the project registry's second MCP adapter
     * class. Project-scoped only on request: by default it exports every project
     * {@link ProjectService} (as its {@code ListProjects} in-port) reports as registered, in one
     * call, and narrows to this call's own project - resolved through {@code projectResolver} like
     * every other tool's - when the caller passes
     * {@code projectOnly=true}. {@code arknet.export.dir}/{@code arknet.export.host-dir} mirror
     * {@code arknet.report.dir}/{@code arknet.report.host-dir} for the same reason: on a
     * containerized daemon the export directory is a container-internal mount point the calling
     * agent cannot reach directly.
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

    /**
     * The out-adapters of the model-analysis hexagon (ADR-54): both serve their out-port out of
     * the very same {@link #storeReader}/{@link #prefixes} beans the composition
     * root's own type-agnostic tools use, rather than opening a second read path over the same
     * dataset. That the component reads every other context over its published language and
     * names no module of it is what makes it a bounded context of its own; the architecture
     * rules pin it.
     */
    @Bean
    ModelSnapshots modelSnapshots(final StoreReader storeReader) {
        return new KognioRdfModelSnapshots(storeReader);
    }

    @Bean
    ResourceHandleLookup resourceHandleLookup(final StoreReader storeReader, final Prefixes prefixes) {
        return new KognioRdfResourceHandleLookup(new HandleResolver(storeReader, prefixes));
    }

    /** The application service behind the five traceability tools and {@code store_check}. */
    @Bean
    ModelAnalysisService modelAnalysisService(
            final ModelSnapshots modelSnapshots, final ResourceHandleLookup resourceHandleLookup) {
        return new ModelAnalysisService(modelSnapshots, resourceHandleLookup);
    }

    /**
     * The checking tool over the whole model ({@code store_check}, kogn-io/arknet#412), driving adapter of the
     * model-analysis hexagon. Takes a {@link DisplayLocale} only for ORPHAN (kogn-io/arknet#473):
     * LANGUAGE, ROLE_TERM_DUPLICATE and STEP_ACCEPTANCE stay on the raw snapshot, since a language
     * check that resolved each field to one display language would only ever see the language it
     * resolved to, which is precisely the language it must not assume - but ORPHAN's text-mention
     * matching needs the very same project-language merge {@code trace_matrix} already applies.
     */
    @Bean
    StoreCheckMcpTools storeCheckMcpTools(
            final ModelAnalysisService modelAnalysisService, final Prefixes prefixes,
            final ProjectResolver projectResolver, final DisplayLocale displayLocale) {
        return new StoreCheckMcpTools(modelAnalysisService, modelAnalysisService, prefixes, projectResolver,
                displayLocale);
    }

    /**
     * The out-adapter that reads the recorded decisions for {@code adr_check}: the decision
     * context's published language, read from the same {@link #storeReader} the snapshot adapter
     * above reads (ADR-54).
     */
    @Bean
    DecisionRecords decisionRecords(final StoreReader storeReader) {
        return new KognioRdfDecisionRecords(storeReader);
    }

    /** The application service behind {@code adr_check} (kogn-io/arknet#387). */
    @Bean
    DecisionRecordCheckService decisionRecordCheckService(final DecisionRecords decisionRecords) {
        return new DecisionRecordCheckService(decisionRecords);
    }

    /**
     * The check of the decision corpus ({@code adr_check}), driving adapter of the model-analysis
     * hexagon. It reads one language variant per field: the caller's, else the project's default,
     * else the daemon's {@link DisplayLocale}.
     */
    @Bean
    AdrCheckMcpTools adrCheckMcpTools(
            final DecisionRecordCheckService decisionRecordCheckService, final ProjectResolver projectResolver,
            final DisplayLocale displayLocale) {
        return new AdrCheckMcpTools(decisionRecordCheckService, projectResolver, displayLocale);
    }

    /**
     * The five traceability reporting tools ({@code trace_matrix}, the deprecated {@code
     * orphan_check} alias for {@code store_check ORPHAN} (kogn-io/arknet#473), {@code
     * impact_analysis}, {@code role_usecase_matrix}, {@code term_cooccurrence}), driving
     * adapter of the same hexagon: one graph read per call, five questions asked of it.
     */
    @Bean
    TraceabilityMcpTools traceabilityMcpTools(
            final ModelAnalysisService modelAnalysisService, final Prefixes prefixes,
            final ProjectResolver projectResolver, final DisplayLocale displayLocale) {
        return new TraceabilityMcpTools(modelAnalysisService, modelAnalysisService, prefixes,
                projectResolver, displayLocale);
    }

    // --- Generic resource access -------------------------------------------------

    /**
     * The read side of the generic resource-access component (ADR-69, ADR-60): resources of every
     * type by handle, their history and the listing of a type, rendered from shapes and ontology.
     * One bean serves {@link ReadResources}, {@link ResourceHistory}, {@link ListResources} and
     * {@link FindText}, so the resource schema is built once per daemon start and they share it. It writes nothing.
     * Building it builds the resource schema from the shipped shapes, so a defect in their rule
     * data stops the daemon at start.
     */
    @Bean
    ReadService resourceReadService(final DatasetLifecycle datasetLifecycle, final DisplayLocale displayLocale) {
        return KognioRdfResourceRepositoryFactory.reading(datasetLifecycle, displayLocale);
    }

    /**
     * {@code resource_get} and {@code resource_history} of the generic resource-access component.
     */
    @Bean
    ResourceReadMcpTools resourceReadMcpTools(final ReadResources resourceReader,
            final ResourceHistory resourceHistory, final ProjectResolver projectResolver) {
        return new ResourceReadMcpTools(resourceReader, resourceHistory, projectResolver);
    }

    /** {@code resource_list} of the generic resource-access component, offered like the read tools. */
    @Bean
    ResourceListMcpTools resourceListMcpTools(final ListResources resourceLister,
            final ProjectResolver projectResolver) {
        return new ResourceListMcpTools(resourceLister, projectResolver);
    }

    /**
     * {@code text_search} of the generic resource-access component, offered like the read tools. It
     * searches over the one read service, so it shares the resource schema with them.
     */
    @Bean
    TextSearchMcpTools textSearchMcpTools(final FindText textFinder, final ProjectResolver projectResolver) {
        return new TextSearchMcpTools(textFinder, projectResolver);
    }

    // --- Resource access: describe and submit ---------------------------------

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
     * The writing part of the generic resource-access component (ADR-69): {@code describe} and
     * {@code submit} over the resources of every bounded context - the only write surface of the
     * model, offered by every daemon.
     */
    @Bean
    ResourceAccessMcpTools resourceAccessMcpTools(final DescribeResourceType resourceDescriber,
            final SubmitService submitService, final ProjectResolver projectResolver) {
        return new ResourceAccessMcpTools(resourceDescriber, submitService, projectResolver);
    }
}
