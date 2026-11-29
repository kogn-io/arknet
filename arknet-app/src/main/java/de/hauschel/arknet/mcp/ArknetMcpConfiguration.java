// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package de.hauschel.arknet.mcp;

import java.nio.file.Path;
import java.time.Clock;
import java.util.Locale;
import java.util.Optional;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.info.BuildProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.DependsOn;

import io.kogn.rdf.dataset.hosting.DatasetLifecycle;

import de.hauschel.arknet.kernel.DisplayLocale;
import de.hauschel.arknet.kernel.ResourceIdFactory;
import de.hauschel.arknet.kernel.UuidResourceIdFactory;
import de.hauschel.arknet.kernel.ProjectId;
import de.hauschel.arknet.mcpsupport.ProjectResolver;
import de.hauschel.arknet.mcpsupport.StaleTranslationHint;
import de.hauschel.arknet.mcp.dataset.DaemonStorageLock;
import de.hauschel.arknet.mcp.dataset.LegacyLayoutMigration;
import de.hauschel.arknet.mcp.dataset.LockConflictReportingDatasetLifecycle;
import de.hauschel.arknet.mcp.report.ActorCards;
import de.hauschel.arknet.mcp.report.AdrCards;
import de.hauschel.arknet.mcp.report.BoundedContextCards;
import de.hauschel.arknet.mcp.report.ConstraintCards;
import de.hauschel.arknet.mcp.report.HtmlReportRenderer;
import de.hauschel.arknet.mcp.report.ModelViews;
import de.hauschel.arknet.mcp.report.RequirementCards;
import de.hauschel.arknet.mcp.report.RoleCards;
import de.hauschel.arknet.mcp.report.SpecificationRenderer;
import de.hauschel.arknet.mcp.report.TermCards;
import de.hauschel.arknet.mcp.report.UseCaseCards;
import de.hauschel.arknet.analysis.adapter.kogniordf.KognioRdfModelSnapshots;
import de.hauschel.arknet.analysis.adapter.kogniordf.KognioRdfResourceHandleLookup;
import de.hauschel.arknet.analysis.adapter.mcp.StoreCheckMcpTools;
import de.hauschel.arknet.persistence.ExportMetadata;
import de.hauschel.arknet.persistence.Prefixes;
import de.hauschel.arknet.persistence.ContentGraph;
import de.hauschel.arknet.persistence.MigrationBackup;
import de.hauschel.arknet.persistence.SchemaMigration;
import de.hauschel.arknet.persistence.SchemaMigrationSteps;
import de.hauschel.arknet.persistence.SchemaStateRefusingDatasetLifecycle;
import de.hauschel.arknet.persistence.ShaclWriteGate;
import de.hauschel.arknet.persistence.StorageFolderBackup;
import de.hauschel.arknet.mcp.version.OntologyVersions;
import de.hauschel.arknet.mcp.version.ServerVersion;
import de.hauschel.arknet.mcp.version.ToolErrorVersionStamp;
import de.hauschel.arknet.actor.adapter.kogniordf.KognioRdfActorRepositoryFactory;
import de.hauschel.arknet.actor.adapter.kogniordf.KognioRdfRoleRepositoryFactory;
import de.hauschel.arknet.actor.application.ActorService;
import de.hauschel.arknet.actor.application.RoleService;
import de.hauschel.arknet.actor.application.port.in.ResolveRoles;
import de.hauschel.arknet.actor.application.port.out.ActorRepository;
import de.hauschel.arknet.actor.application.port.out.RoleRepository;
import de.hauschel.arknet.adr.adapter.kogniordf.KognioRdfAdrRepositoryFactory;
import de.hauschel.arknet.adr.adapter.mcp.AdrCheckMcpTools;
import de.hauschel.arknet.adr.application.AdrCheckService;
import de.hauschel.arknet.adr.application.AdrService;
import de.hauschel.arknet.adr.application.port.out.AdrRepository;
import de.hauschel.arknet.adr.application.port.out.BoundedContextLookup;
import de.hauschel.arknet.bc.adapter.kogniordf.KognioRdfBoundedContextRepositoryFactory;
import de.hauschel.arknet.bc.adapter.kogniordf.KognioRdfContextRelationshipRepositoryFactory;
import de.hauschel.arknet.bc.application.BoundedContextService;
import de.hauschel.arknet.bc.application.port.in.ResolveBoundedContexts;
import de.hauschel.arknet.bc.application.port.out.BoundedContextRepository;
import de.hauschel.arknet.bc.application.port.out.ContextRelationshipRepository;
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
import de.hauschel.arknet.mcp.store.StoreFieldLanguageLookup;
import de.hauschel.arknet.persistence.HandleResolver;
import de.hauschel.arknet.persistence.StoreReader;
import de.hauschel.arknet.mcp.store.StoreReportController;
import de.hauschel.arknet.mcp.store.StoreReportTools;
import de.hauschel.arknet.analysis.adapter.mcp.TraceabilityMcpTools;
import de.hauschel.arknet.analysis.application.ModelAnalysisService;
import de.hauschel.arknet.analysis.application.port.out.ModelSnapshots;
import de.hauschel.arknet.analysis.application.port.out.ResourceHandleLookup;
import de.hauschel.arknet.persistence.VersionedWriteFunnel;
import de.hauschel.arknet.req.adapter.kogniordf.KognioRdfConstraintRepositoryFactory;
import de.hauschel.arknet.req.adapter.kogniordf.KognioRdfRequirementRepositoryFactory;
import de.hauschel.arknet.req.adapter.kogniordf.KognioRdfTermLookup;
import de.hauschel.arknet.req.application.ConstraintService;
import de.hauschel.arknet.req.application.RequirementService;
import de.hauschel.arknet.req.application.port.in.ResolveConstraints;
import de.hauschel.arknet.req.application.port.in.ResolveRequirements;
import de.hauschel.arknet.req.application.port.out.ConstraintRepository;
import de.hauschel.arknet.req.application.port.out.RequirementRepository;
import de.hauschel.arknet.req.application.port.out.RequirementSchemaSource;
import de.hauschel.arknet.req.application.port.out.TermLookup;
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
import de.hauschel.arknet.ul.adapter.kogniordf.KognioRdfTermRepositoryFactory;
import de.hauschel.arknet.ul.application.TermService;
import de.hauschel.arknet.ul.application.port.in.ResolveTerms;
import de.hauschel.arknet.ul.application.port.out.TermRepository;
import de.hauschel.arknet.uc.adapter.kogniordf.KognioRdfRequirementLookup;
import de.hauschel.arknet.uc.adapter.kogniordf.KognioRdfRoleLookup;
import de.hauschel.arknet.uc.adapter.kogniordf.KognioRdfUseCaseRepositoryFactory;
import de.hauschel.arknet.uc.application.UseCaseService;
import de.hauschel.arknet.uc.application.port.out.RequirementLookup;
import de.hauschel.arknet.uc.application.port.out.RoleLookup;
import de.hauschel.arknet.uc.application.port.out.UseCaseRepository;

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
 * component offers tools of its own type any more.</p>
 *
 * <p><strong>The model components behind it.</strong> The cores and store adapters of the six model
 * components (requirements with constraints, use cases, ubiquitous language, bounded contexts with
 * context relationships, architecture decisions, the actor register with roles) are still wired, each
 * over its {@code KognioRdf*RepositoryFactory} and its {@link VersionedWriteFunnel}: the store
 * report reads the model through their services ({@code ModelViews}), and the comparison tests of
 * the generic write path measure it against them. Requirements and constraints share
 * {@link #requirementsWriteFunnel}, actors and roles {@link #actorWriteFunnel}, because each pair
 * shares its resource files. The cross-context lookups ({@code KognioRdf*Lookup}) and borrowed
 * in-ports ({@link ResolveTerms}, {@link ResolveRequirements}, {@link ResolveConstraints},
 * {@link ResolveRoles}, {@link ResolveBoundedContexts}) the services take stay wired with them.
 * {@code adr_check} sits in a tools class and an application service of its own
 * ({@link AdrCheckMcpTools} over {@link AdrCheckService}), because it neither writes nor judges.</p>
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
 * {@link AnchorHttpTransportConfiguration}) or as an explicit tool parameter - so requirements,
 * glossary terms, use cases, bounded contexts and architecture decisions of the <em>same</em>
 * project land in the same dataset and can reference each other, while different projects stay
 * isolated.</p>
 *
 * <p><strong>What is no longer wired here, and why that is the point.</strong>
 * There used to be a resolver bean deriving that identity from the caller's directory
 * ({@code arknet.workspace.id}, a git top-level lookup, slugging, a fallback to the daemon's own
 * working directory). It is gone in full rather than kept as a fallback: a second resolution path
 * that quietly takes over when the first finds nothing is precisely how two different projects came
 * to share one dataset, and a fallback would have reinstated that failure while
 * looking like a safety net.</p>
 */
@Configuration(proxyBeanMethods = false)
public class ArknetMcpConfiguration {

    // --- Shared store ----------------------------------------------------------

    /**
     * The daemon-wide guard against a second arknet process starting against the same storage
     * root (issue #139): an exclusive OS file lock over {@code storageDir}, acquired once here,
     * before {@link #datasetLifecycle} - and therefore anything able to open a project dataset -
     * is even constructed. {@link DependsOn} on {@link #datasetLifecycle} makes Spring build this
     * bean first, so a losing second daemon fails the whole application context at startup with
     * {@code DaemonAlreadyRunningException} instead of racing the winner to open a freshly
     * registered project's dataset - see {@link DaemonStorageLock} for why only a lock scoped to
     * the whole root, not to one dataset, closes that race. Released via
     * {@code destroyMethod = "close"} when the context shuts down, so a subsequent daemon start
     * against the same root succeeds again.
     */
    @Bean(destroyMethod = "close")
    DaemonStorageLock daemonStorageLock(
            @Value("${arknet.rdf.storage:${user.home}/.arknet/rdf}") final Path storageDir) {
        return DaemonStorageLock.acquire(storageDir);
    }

    /**
     * The single kognio-rdf dataset lifecycle shared by every store consumer: the
     * requirements and ubiquitous-language repositories and the generic store report.
     *
     * <p>Extracted into one bean so all consumers acquire datasets from the <em>same</em>
     * persistent store under {@code arknet.rdf.storage} instead of each factory building its
     * own {@code DatasetLifecycleRdf4j} over the same directory (a lock risk). The lifecycle
     * is created via {@link KognioRdfRequirementRepositoryFactory#persistentLifecycle(Path)},
     * which returns the technology-neutral {@link DatasetLifecycle} - so this composition root
     * stays free of any direct RDF4J dependency.</p>
     *
     * <p>Wrapped in {@link LockConflictReportingDatasetLifecycle}: if this shared
     * instance is not actually the only one holding {@code storageDir} open - a client/subagent
     * MCP config that spawns arknet as a local {@code stdio} subprocess instead of pointing at the
     * one running daemon, say - the first {@code acquire} call fails with a storage-level lock
     * exception. The wrapper recognises that failure via the injected {@code isLockConflict}
     * predicate ({@link KognioRdfRequirementRepositoryFactory#DEFAULT_LOCK_CONFLICT}, next to the
     * lifecycle that factory builds) and translates it into a message naming the actual cause
     * and its remedy instead of leaving a caller to decode a storage exception; a failure the
     * predicate does not recognise - a permissions problem, a full disk, a corrupted store -
     * passes through unchanged rather than being misdiagnosed as a lock conflict. A second full
     * daemon instance no longer reaches this path at all - {@link #daemonStorageLock} above fails
     * it first, at startup. arknet-app itself stays free of any direct RDF4J dependency either
     * way.</p>
     *
     * <p>Before any tool can reach a dataset, {@link SchemaMigration} brings every project dataset
     * to the current schema: the migration steps every module on the classpath lists
     * ({@link SchemaMigrationSteps#fromClasspath}) run on each dataset that has not recorded them
     * yet, step 0 being {@link LegacyLayoutMigration}, which moves the storage layout up to v0.12.0
     * into the content graph. Each dataset is backed up once, through {@link StorageFolderBackup},
     * whose note records the {@link ServerVersion}, and its end state is checked against the gate over
     * every current shape. This bean depends on {@link #daemonStorageLock}, so the migration runs
     * exclusively over the unguarded lifecycle. Outermost, {@link SchemaStateRefusingDatasetLifecycle}
     * refuses a dataset whose recorded steps are not this daemon's, in either direction - among them
     * a dataset still in the earlier layout because its migration failed.</p>
     *
     * <p>{@code destroyMethod = "close"} (issue #140): {@link LockConflictReportingDatasetLifecycle}
     * is {@link AutoCloseable}, closing every dataset {@code list()} reports through the neutral
     * port so a daemon shutdown releases them in an orderly way instead of relying on crash
     * recovery. Best-effort only - it does not wait for an in-flight request's open lease to be
     * released, see that class's own Javadoc.</p>
     */
    @Bean(destroyMethod = "close")
    @DependsOn("daemonStorageLock")
    DatasetLifecycle datasetLifecycle(
            @Value("${arknet.rdf.storage:${user.home}/.arknet/rdf}") final Path storageDir,
            final DisplayLocale displayLocale, final ServerVersion serverVersion) {
        LockConflictReportingDatasetLifecycle store = new LockConflictReportingDatasetLifecycle(
                KognioRdfRequirementRepositoryFactory.persistentLifecycle(storageDir), storageDir,
                KognioRdfRequirementRepositoryFactory.DEFAULT_LOCK_CONFLICT);
        MigrationBackup backup = new StorageFolderBackup(store.storageDir(), serverVersion.version());
        SchemaMigrationSteps steps =
                SchemaMigrationSteps.fromClasspath(ArknetMcpConfiguration.class.getClassLoader());
        ShaclWriteGate currentRules = KognioRdfResourceRepositoryFactory.gate(displayLocale);
        VersionedWriteFunnel migrationFunnel = new VersionedWriteFunnel(store, currentRules, ContentGraph.GRAPH_IRI,
                VersionedWriteFunnel.DEFAULT_WRITE_CONFLICT);
        new SchemaMigration(steps, migrationFunnel, currentRules, backup, Clock.systemUTC()).migrateAll(store);
        return new SchemaStateRefusingDatasetLifecycle(store, steps, serverVersion.version(), Clock.systemUTC());
    }

    // --- Requirements hexagon --------------------------------------------------

    /**
     * The shared {@link VersionedWriteFunnel} every write path of the requirements hexagon runs through -
     * both {@link #requirementRepository} and {@link #constraintRepository} (issue #223): a
     * {@code Constraint} shares the requirements SHACL shapes and ontology axioms, so this bean is
     * built once and handed to both repositories rather than each building its own, functionally
     * identical one.
     */
    @Bean
    VersionedWriteFunnel requirementsWriteFunnel(final DatasetLifecycle datasetLifecycle, final DisplayLocale displayLocale) {
        return KognioRdfRequirementRepositoryFactory.buildFunnel(datasetLifecycle, displayLocale);
    }

    @Bean
    RequirementRepository requirementRepository(final DatasetLifecycle datasetLifecycle,
            final DisplayLocale displayLocale, final VersionedWriteFunnel requirementsWriteFunnel) {
        return KognioRdfRequirementRepositoryFactory.over(
                datasetLifecycle, displayLocale, requirementsWriteFunnel);
    }

    /**
     * {@code Constraint} (issue #223) lives inside this same hexagon, not a bounded context of
     * its own - so this repository shares {@link #requirementsWriteFunnel} rather than getting a
     * SHACL write-gate/write-funnel pair of its own (see
     * {@code KognioRdfConstraintRepositoryFactory}'s javadoc).
     */
    @Bean
    ConstraintRepository constraintRepository(
            final DatasetLifecycle datasetLifecycle, final DisplayLocale displayLocale,
            final VersionedWriteFunnel requirementsWriteFunnel) {
        return KognioRdfConstraintRepositoryFactory.over(
                datasetLifecycle, displayLocale, requirementsWriteFunnel);
    }

    /**
     * Resolves a glossary term's human-typed business code (e.g. {@code TERM-1}) to its opaque
     * subject identity - the strict cross-BC lookup {@code RequirementService} needs to link a term.
     * Acquires datasets from the same shared {@link DatasetLifecycle} as
     * {@link #requirementRepository}, so it reads the same project the ubiquitous-language
     * hexagon writes into.
     */
    @Bean
    TermLookup requirementTermLookup(final DatasetLifecycle datasetLifecycle) {
        return new KognioRdfTermLookup(datasetLifecycle);
    }

    /**
     * Supplies the {@code arkreq:} requirement vocabulary as data, which {@link RequirementService}
     * takes as a constructor argument; no tool reads it any more ({@code describe} lists the same
     * values from the shapes). Reads only the classpath ontology ({@code arknet-requirements.ttl}), not the
     * project store, so unlike every other bean in this hexagon it takes no
     * {@link DatasetLifecycle}.
     */
    @Bean
    RequirementSchemaSource requirementSchemaSource() {
        return KognioRdfRequirementRepositoryFactory.buildSchemaSource();
    }

    /**
     * Mints the opaque {@link de.hauschel.arknet.kernel.ResourceId} of newly added resources
     * (requirements, glossary terms, use cases and their derived step nodes). A single bean so
     * every write path mints from the same kernel-owned scheme (see {@link UuidResourceIdFactory}).
     */
    @Bean
    ResourceIdFactory resourceIdFactory() {
        return new UuidResourceIdFactory();
    }

    @Bean
    RequirementService requirementService(
            final RequirementRepository repository, final ResourceIdFactory resourceIdFactory,
            final TermLookup requirementTermLookup, final ConstraintRepository constraintRepository,
            final RequirementSchemaSource requirementSchemaSource) {
        return new RequirementService(
                repository, resourceIdFactory, requirementTermLookup, constraintRepository,
                requirementSchemaSource);
    }

    @Bean
    ConstraintService constraintService(
            final ConstraintRepository constraintRepository, final ResourceIdFactory resourceIdFactory) {
        return new ConstraintService(constraintRepository, resourceIdFactory);
    }

    /**
     * Resolves each tool call's target project by looking the caller's anchor up in the registry
     *. arknet-app is one shared server for every project on the machine, so there is no
     * single project fixed at boot; the anchor arrives per call in the request header (see
     * {@link AnchorHttpTransportConfiguration}) or as a tool parameter.
     *
     * <p>This bean is where the model hexagons meet the project hexagon: it adapts the
     * kernel's {@link ProjectResolver} port onto {@link ProjectService}'s {@code ResolveProject}
     * in-port, so the model hexagons depend on the neutral port and never on {@code arknet-project} - see
     * {@link RegisteredAnchorProjectResolver}. It takes no configuration at all, which is the
     * point: {@code arknet.workspace.id}, the working-directory fallback and the git derivation
     * they fed are gone, not made optional.</p>
     */
    @Bean
    ProjectResolver projectResolver(final ProjectService projectService) {
        return new RegisteredAnchorProjectResolver(projectService);
    }

    // --- Ubiquitous-language hexagon -------------------------------------------

    /**
     * The display language this server instance reads labels in - a consumer-supplied context,
     * injected once per process as this single bean (unlike {@link ProjectId}, which arknet-app
     * resolves per call from the caller's anchor rather than fixing at boot).
     * A glossary concept may carry {@code skos:prefLabel} in several languages;
     * {@link DisplayLocale#select} then chooses which one the read paths surface, degrading
     * through a fixed fallback chain (requested language, {@code arknet.locale.requested} -> system
     * default, {@code arknet.locale.default} -> untagged literal -> a deterministic last resort) so
     * a term is never swallowed for lacking the requested language. Both properties default to
     * English; a project with a configured {@code defaultLanguage} now has the term
     * service write under that tag rather than untagged (issue #258), so the
     * untagged step here only surfaces a term for a project without one, or an older term written
     * before it had one.
     */
    @Bean
    DisplayLocale displayLocale(
            @Value("${arknet.locale.requested:en}") final String requested,
            @Value("${arknet.locale.default:en}") final String systemDefault) {
        return new DisplayLocale(Locale.forLanguageTag(requested), Locale.forLanguageTag(systemDefault));
    }

    @Bean
    TermRepository termRepository(final DatasetLifecycle datasetLifecycle, final DisplayLocale displayLocale) {
        return KognioRdfTermRepositoryFactory.over(datasetLifecycle, displayLocale);
    }

    @Bean
    TermService termService(final TermRepository repository, final ResourceIdFactory resourceIdFactory) {
        return new TermService(repository, resourceIdFactory);
    }

    // --- Use-cases hexagon -----------------------------------------------------

    /**
     * The use-case out-adapter, assembled over the <em>shared</em> {@link DatasetLifecycle}
     * bean. This adapter no longer performs any cross-BC lookup itself - it
     * persists the already-resolved {@link de.hauschel.arknet.uc.domain.RoleRef}/
     * {@link de.hauschel.arknet.uc.domain.RequirementRef} identities {@link UseCaseService}
     * hands it (resolved via {@link #useCaseRequirementLookup}/{@link #useCaseRoleLookup}
     * below).
     */
    @Bean
    UseCaseRepository useCaseRepository(final DatasetLifecycle datasetLifecycle, final DisplayLocale displayLocale) {
        return KognioRdfUseCaseRepositoryFactory.over(datasetLifecycle, displayLocale);
    }

    /**
     * Resolves a requirement's human-typed business code (e.g. {@code FR-1}) to its opaque
     * subject identity - the strict cross-BC lookup the step-level
     * {@code realises} references of {@code UseCaseService#add} need. Acquires datasets from the same shared
     * {@link DatasetLifecycle} as {@link #requirementRepository}, so it reads the same
     * project the requirements hexagon writes into.
     */
    @Bean
    RequirementLookup useCaseRequirementLookup(final DatasetLifecycle datasetLifecycle) {
        return new KognioRdfRequirementLookup(datasetLifecycle);
    }

    /**
     * Resolves a role's human-typed business code (e.g. {@code ROLE-4}) to its opaque subject
     * identity - the strict cross-BC lookup the {@code primaryRole}/
     * {@code supportingRoles} references of {@code UseCaseService#add} need (ADR-37/kogn-io/arknet#405 Part C). Acquires
     * datasets from the same shared {@link DatasetLifecycle} as {@link #roleRepository}, so it
     * reads the same project the actor hexagon's role resource type writes into.
     */
    @Bean
    RoleLookup useCaseRoleLookup(final DatasetLifecycle datasetLifecycle) {
        return new KognioRdfRoleLookup(datasetLifecycle);
    }

    /**
     * Resolves a glossary term's human-typed business code (e.g. {@code TERM-1}) to its opaque
     * subject identity - the strict cross-BC lookup {@code UseCaseService} needs to link a term (issue #329).
     * Own implementation in the use-cases adapter module (Borrowed In-Port), not the requirements
     * hexagon's identically-named {@code KognioRdfTermLookup} bean ({@link #requirementTermLookup}).
     * Acquires datasets from the same shared {@link DatasetLifecycle} as {@link #termRepository},
     * so it reads the same project the ubiquitous-language hexagon writes into.
     */
    @Bean
    de.hauschel.arknet.uc.application.port.out.TermLookup useCaseTermLookup(
            final DatasetLifecycle datasetLifecycle) {
        return new de.hauschel.arknet.uc.adapter.kogniordf.KognioRdfTermLookup(datasetLifecycle);
    }

    /**
     * Resolves a constraint's human-typed business code (e.g. {@code TCON-1}) to its opaque
     * subject identity - the strict cross-BC lookup {@code UseCaseService} needs to link a constraint
     * (issue #329). Acquires datasets from the same shared {@link DatasetLifecycle} as
     * {@link #constraintRepository}, so it reads the same project the requirements hexagon's
     * constraint resource type writes into.
     */
    @Bean
    de.hauschel.arknet.uc.application.port.out.ConstraintLookup useCaseConstraintLookup(
            final DatasetLifecycle datasetLifecycle) {
        return new de.hauschel.arknet.uc.adapter.kogniordf.KognioRdfConstraintLookup(datasetLifecycle);
    }

    @Bean
    UseCaseService useCaseService(
            final UseCaseRepository repository, final ResourceIdFactory resourceIdFactory,
            final RequirementLookup useCaseRequirementLookup, final RoleLookup useCaseRoleLookup,
            final de.hauschel.arknet.uc.application.port.out.TermLookup useCaseTermLookup,
            final de.hauschel.arknet.uc.application.port.out.ConstraintLookup useCaseConstraintLookup) {
        return new UseCaseService(repository, resourceIdFactory, useCaseRequirementLookup, useCaseRoleLookup,
                useCaseTermLookup, useCaseConstraintLookup);
    }

    // --- Bounded-context hexagon -----------------------------------------------

    @Bean
    BoundedContextRepository boundedContextRepository(final DatasetLifecycle datasetLifecycle,
            final DisplayLocale displayLocale) {
        return KognioRdfBoundedContextRepositoryFactory.over(datasetLifecycle, displayLocale);
    }

    /**
     * Persists the {@code arkddd:ContextRelationship} resources of {@code BoundedContextService} - its own
     * bean, not folded into {@link #boundedContextRepository}, since a relationship is its own
     * resource rather than a field on either {@code BoundedContext} it references (see
     * {@link de.hauschel.arknet.bc.domain.ContextRelationship}'s javadoc). Acquires datasets from
     * the same shared {@link DatasetLifecycle} as {@link #boundedContextRepository}, so both write
     * into the same project.
     */
    @Bean
    ContextRelationshipRepository contextRelationshipRepository(
            final DatasetLifecycle datasetLifecycle, final DisplayLocale displayLocale) {
        return KognioRdfContextRelationshipRepositoryFactory.over(datasetLifecycle, displayLocale);
    }

    /**
     * Resolves a glossary term's human-typed business code (e.g. {@code TERM-1}) to its opaque
     * subject identity - the strict cross-BC lookup {@code BoundedContextService} needs to link a term.
     * Acquires datasets from the same shared {@link DatasetLifecycle} as
     * {@link #termRepository}, so it reads the same project the ubiquitous-language hexagon
     * writes into.
     */
    @Bean
    de.hauschel.arknet.bc.application.port.out.TermLookup boundedContextTermLookup(
            final DatasetLifecycle datasetLifecycle) {
        return new de.hauschel.arknet.bc.adapter.kogniordf.KognioRdfTermLookup(datasetLifecycle);
    }

    @Bean
    BoundedContextService boundedContextService(
            final BoundedContextRepository repository, final ResourceIdFactory resourceIdFactory,
            final de.hauschel.arknet.bc.application.port.out.TermLookup boundedContextTermLookup,
            final ContextRelationshipRepository contextRelationshipRepository) {
        return new BoundedContextService(
                repository, resourceIdFactory, boundedContextTermLookup, contextRelationshipRepository);
    }

    // --- ADR hexagon -----------------------------------------------------------

    @Bean
    AdrRepository adrRepository(final DatasetLifecycle datasetLifecycle, final DisplayLocale displayLocale) {
        return KognioRdfAdrRepositoryFactory.over(datasetLifecycle, displayLocale);
    }

    /**
     * Resolves a requirement's human-typed business code (e.g. {@code FR-1}) to its opaque subject
     * identity - the strict cross-BC lookup the {@code addressesRequirements}
     * references of {@link AdrService} need. A second, ADR-owned bean rather than a shared one with the use-cases hexagon:
     * each hexagon declares the capability it needs on its own out-port, and the two implementations
     * only happen to read the same sibling graph. Acquires datasets from the same shared
     * {@link DatasetLifecycle} as {@link #requirementRepository}, so it reads the same project the
     * requirements hexagon writes into.
     */
    @Bean
    de.hauschel.arknet.adr.application.port.out.RequirementLookup adrRequirementLookup(
            final DatasetLifecycle datasetLifecycle) {
        return new de.hauschel.arknet.adr.adapter.kogniordf.KognioRdfRequirementLookup(datasetLifecycle);
    }

    /**
     * Resolves a bounded context's human-typed business code (e.g. {@code BC-1}) to its opaque
     * subject identity - the strict cross-BC lookup the {@code affectsContexts}
     * references of {@link AdrService} need. Acquires datasets from the same shared {@link DatasetLifecycle} as
     * {@link #boundedContextRepository}, so it reads the same project the bounded-context hexagon
     * writes into.
     */
    @Bean
    BoundedContextLookup adrBoundedContextLookup(final DatasetLifecycle datasetLifecycle) {
        return new de.hauschel.arknet.adr.adapter.kogniordf.KognioRdfBoundedContextLookup(datasetLifecycle);
    }

    /**
     * Resolves a glossary term's human-typed business code (e.g. {@code TERM-1}) to its opaque
     * subject identity - the strict cross-BC lookup the {@code usesTerms} references of
     * {@link AdrService} need (kogn-io/arknet#393). A third, ADR-owned bean rather than a shared one with the
     * requirements/use-cases/bounded-context hexagons' identically-shaped lookups: each hexagon
     * declares the capability it needs on its own out-port. Acquires datasets from the same shared
     * {@link DatasetLifecycle} as {@link #termRepository}, so it reads the same project the
     * ubiquitous-language hexagon writes into.
     */
    @Bean
    de.hauschel.arknet.adr.application.port.out.TermLookup adrTermLookup(final DatasetLifecycle datasetLifecycle) {
        return new de.hauschel.arknet.adr.adapter.kogniordf.KognioRdfTermLookup(datasetLifecycle);
    }

    /**
     * The clock supplies the day {@link AdrService} stamps onto a decision it accepts or rejects
     * (kogn-io/arknet#374). System default zone rather than UTC: the date recorded is the one the
     * person making the decision would write down, and this is a local single-user client,
     * not a service serving callers in other zones.
     */
    @Bean
    AdrService adrService(
            final AdrRepository repository, final ResourceIdFactory resourceIdFactory,
            final de.hauschel.arknet.adr.application.port.out.RequirementLookup adrRequirementLookup,
            final BoundedContextLookup adrBoundedContextLookup,
            final de.hauschel.arknet.adr.application.port.out.TermLookup adrTermLookup) {
        return new AdrService(repository, resourceIdFactory, adrRequirementLookup, adrBoundedContextLookup,
                adrTermLookup, Clock.systemDefaultZone());
    }

    /**
     * The corpus-wide, non-blocking consistency and quality check behind {@code adr_check}
     * (kogn-io/arknet#387). Reads the decisions through the ADR hexagon's own {@code ListAdrs}
     * in-port - the very {@link AdrService} bean above - rather than through a repository of its
     * own: it needs both supersession directions and the merged {@code relatedTo} view that
     * {@code AdrDetail} already carries, and a second read path would have to rebuild them.
     * Deliberately no borrowed port here at all: this check reads no neighbour hexagon's resources,
     * only the ADR corpus and the codes it names in its own prose.
     */
    @Bean
    AdrCheckService adrCheckService(final AdrService service) {
        return new AdrCheckService(service);
    }

    /**
     * The one reading ADR tool ({@code adr_check}), in a tools class of its own
     * because it writes nothing and renders a report rather than a record.
     * Takes the same {@link AdrService} bean a second time as its {@code CountSkippedAdrs} in-port,
     * so a check over a project with unreadable store-first records says so instead of reporting a
     * clean corpus (kogn-io/arknet#359).
     */
    @Bean
    AdrCheckMcpTools adrCheckMcpTools(
            final AdrCheckService adrCheckService, final AdrService service,
            final ProjectResolver projectResolver) {
        return new AdrCheckMcpTools(adrCheckService, service, projectResolver);
    }

    // --- Actor hexagon -----------------------------------------------------------

    /**
     * The shared {@link VersionedWriteFunnel} every write path of the actor hexagon runs through - both
     * {@link #actorRepository} and {@link #roleRepository} (ADR-37/kogn-io/arknet#405 Part B): a
     * {@code Role} shares {@code actor-shapes.ttl}/{@code arknet-actor.ttl} with {@code Actor}, so
     * this bean is built once and handed to both repositories rather than each building its own,
     * functionally identical one - mirrors {@link #requirementsWriteFunnel} exactly. Its gate
     * reasons over its axioms - {@code actshapes:ActorShape} targets the abstract
     * {@code arkact:Actor} while an instance is typed as one of the four concrete subclasses.
     */
    @Bean
    VersionedWriteFunnel actorWriteFunnel(final DatasetLifecycle datasetLifecycle, final DisplayLocale displayLocale) {
        return KognioRdfActorRepositoryFactory.buildFunnel(datasetLifecycle, displayLocale);
    }

    /**
     * Persists {@code arkact:Actor} resources of their own - not the actor facet the
     * ubiquitous-language hexagon sets on a {@code skos:Concept}, which is untouched by this
     * hexagon and keeps running as before. Acquires datasets from the same shared
     * {@link DatasetLifecycle} as every other model hexagon, so an actor lands in the same project
     * dataset as the requirements and use cases that will eventually refer to it.
     */
    @Bean
    ActorRepository actorRepository(final DatasetLifecycle datasetLifecycle, final DisplayLocale displayLocale,
            final VersionedWriteFunnel actorWriteFunnel) {
        return KognioRdfActorRepositoryFactory.over(datasetLifecycle, displayLocale, actorWriteFunnel);
    }

    @Bean
    ActorService actorService(final ActorRepository repository, final ResourceIdFactory resourceIdFactory) {
        return new ActorService(repository, resourceIdFactory);
    }

    /**
     * Persists {@code arkact:Role} resources - the second resource type of this hexagon
     * (ADR-37/kogn-io/arknet#405 Part B), sharing {@link #actorWriteFunnel} with
     * {@link #actorRepository} rather than getting a SHACL write-gate/write-funnel pair of its own
     * (see {@code KognioRdfRoleRepositoryFactory}'s javadoc).
     */
    @Bean
    RoleRepository roleRepository(final DatasetLifecycle datasetLifecycle, final DisplayLocale displayLocale,
            final VersionedWriteFunnel actorWriteFunnel) {
        return KognioRdfRoleRepositoryFactory.over(datasetLifecycle, displayLocale, actorWriteFunnel);
    }

    /**
     * {@code RoleService} depends on {@link ActorRepository} directly, not on a
     * {@code ActorLookup}-style driven port: {@code Role} and {@code Actor} are two resource types
     * of one Bounded Context, not two contexts, so ADR-008's gateway rule does not bind here (see
     * {@code RoleService}'s own class-level javadoc).
     */
    @Bean
    RoleService roleService(final RoleRepository repository, final ActorRepository actorRepository,
            final ResourceIdFactory resourceIdFactory) {
        return new RoleService(repository, actorRepository, resourceIdFactory);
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
    ProjectDatasets projectDatasets(final DatasetLifecycle datasetLifecycle, final ExportMetadata exportMetadata) {
        return new KognioRdfProjectDatasets(datasetLifecycle, exportMetadata);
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
     * and therefore cannot itself sit behind a routing answer.</p>
     *
     * <p>This bean implements the anchor registry resolver: every
     * tool call routes through anchor lookup instead of directory derivation. The old
     * workspace-based path has been removed; registry lookup is now the sole routing
     * mechanism for all project-scoped tool calls.</p>
     */
    @Bean
    ProjectMcpTools projectMcpTools(final ProjectService service,
            final StaleTranslationHint staleTranslationHint) {
        return new ProjectMcpTools(service, service, service, service, service, service, service, service,
                service, staleTranslationHint);
    }

    // --- Store read path: generic query, model-shaped report -------------------

    @Bean
    Prefixes storeReportPrefixes() {
        return Prefixes.defaults();
    }

    @Bean
    StoreReader storeReader(final DatasetLifecycle datasetLifecycle) {
        return new StoreReader(datasetLifecycle);
    }

    /**
     * The stale-translation signal every {@code *_update} tool that writes a multilingual field
     * appends to its answer (kogn-io/arknet#474) - one mechanism for all seven of them, wired here
     * rather than copied into each bounded context.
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
     * Assembles the HTML report's per-bounded-context sections by borrowing all six hexagons'
     * read In-Ports - the same In-Adapter-as-gateway role the Borrowed In-Port pattern grants
     * {@code UseCaseService} when it borrows {@link ResolveTerms}, here for the report. A use
     * case reconstructed from raw triples is not readable as a use case (its flow is a set of
     * opaque {@code arkreq:Step} subjects ordered by an {@code arknet:position} literal), so the
     * report asks the context that wrote it instead of re-deriving the answer here. The generic
     * snapshot still backs every card's raw triples and catches whatever no context claims -
     * see {@code arknet-app/CLAUDE.md} for the reasoning behind the per-bounded-context report.
     *
     * <p>The glossary arrives as {@code ListTerms} rather than {@link ResolveTerms}: besides
     * labelling references, the report marks the ubiquitous language up inside the other
     * contexts' prose, and telling a linked mention from an unlinked one needs every term, not
     * just the ones an edge already points at.</p>
     *
     * <p>{@link ActorCards} (issue #336) is the sixth: {@code actorService} is already wired, and {@link ActorService} implements {@code ListActors} too, so no
     * new bean is needed to read it a second time for the report.</p>
     *
     * <p>{@link ConstraintCards} (issue #390) reuses {@code constraintService} the same way:
     * {@link ConstraintService} already implements {@code ListConstraints}, so reading it a second time here needs no new bean either.</p>
     *
     * <p>{@link RoleCards} (ADR-37/kogn-io/arknet#405) mirrors {@link ActorCards} exactly:
     * {@code roleService} is already wired, and {@link RoleService}
     * implements {@code ListRoles} too, so no new bean is needed to read it a second time here.
     * {@link UseCaseCards} (ADR-37/kogn-io/arknet#405 Part C) borrows the very same
     * {@code roleService} bean a third time, as its {@code ResolveRoles} in-port, to resolve a
     * use case's {@code primaryRole}/{@code supportingRole} to a display name and business code
     * instead of the bare-IRI defect its former {@code Glossary}-based resolution carried.</p>
     */
    @Bean
    ModelViews modelViews(
            final UseCaseService useCases, final RequirementService requirements,
            final ConstraintService constraintService, final TermService terms,
            final BoundedContextService boundedContexts, final AdrService adrs, final ActorService actorService,
            final RoleService roleService, final ResolveRequirements resolveRequirements) {
        return new ModelViews(
                terms,
                new UseCaseCards(useCases, resolveRequirements, roleService),
                new RequirementCards(requirements),
                new ConstraintCards(constraintService),
                new BoundedContextCards(boundedContexts),
                new AdrCards(adrs, resolveRequirements, boundedContexts, adrs),
                new ActorCards(actorService),
                new RoleCards(roleService));
    }

    /**
     * The read-only store overview ({@code store_overview}). It reads the project dataset through
     * {@link StoreReader} - a single generic {@code SELECT ?s ?p ?o} - so no bounded context needs a
     * tool of its own. The agent's return value stays that domain-agnostic digest; the
     * human-facing HTML additionally groups the model per bounded context through
     * {@link ModelViews}, with the generic snapshot as its safety net. Single resources and their
     * history are read through {@link #resourceReadMcpTools}. The HTML report is
     * written into {@code arknet.report.dir} (default: the launched project root / working
     * directory). {@code arknet.report.host-dir} is the host-reachable equivalent of that
     * directory when it is a container-internal mount point the calling agent cannot reach
     * directly; unset on the non-containerized path, where {@code fallbackReportDir} is already
     * host-reachable.
     *
     * <p>{@code projectService} is passed as {@link de.hauschel.arknet.prj.application.port.in.FindProject},
     * not {@link ProjectRegistry} directly: the digest and HTML headers name the resolved
     * project's registered label instead of its raw id by borrowing the project
     * hexagon's driving port, the same gateway role the Borrowed In-Port pattern grants any other
     * in-adapter of a neighbour bounded context.</p>
     */
    @Bean
    StoreReportTools storeReportTools(
            final StoreReader storeReader, final Prefixes prefixes, final DisplayLocale displayLocale,
            final ModelViews modelViews, final ProjectResolver projectResolver, final ProjectService projectService,
            @Value("${arknet.report.dir:${user.dir}}") final Path fallbackReportDir,
            @Value("${arknet.report.host-dir:#{null}}") final Path reportHostDir) {
        return new StoreReportTools(
                storeReader, prefixes, displayLocale, new HtmlReportRenderer(prefixes),
                new SpecificationRenderer(), modelViews,
                projectResolver, projectService, fallbackReportDir, reportHostDir);
    }

    /**
     * A second, browser-reachable way to fetch the very same self-contained HTML
     * {@link #storeReportTools} renders: {@code GET /report?projectAnchor=...} returns it
     * directly as the HTTP response, instead of the file path a human would otherwise have to
     * open by hand (issue #391). Purely additive - {@code store_overview} keeps writing the file
     * exactly as before; this bean only registers a second, read-only consumer of the same
     * rendering, guarded by the same loopback allowlist as the MCP transport
     * ({@link LoopbackHostSecurity}).
     */
    @Bean
    StoreReportController storeReportController(final StoreReportTools storeReportTools) {
        return new StoreReportController(storeReportTools);
    }

    /**
     * The build this daemon runs, as one string three places state (issue #194): the MCP
     * {@code initialize} handshake, every backup dump's envelope, and the suffix on every failing
     * tool call.
     *
     * <p>Read from {@code arknet.version}, the very property {@code application.properties}
     * feeds into {@code spring.ai.mcp.server.version}, rather than derived here a second time -
     * an error suffix that could disagree with the version the client was handed at connect time
     * would be worse than no suffix at all. The build time comes from Spring Boot's
     * {@link BuildProperties}, present only when {@code build-info.properties} was produced by the
     * Maven build; without it the version degrades to {@link ServerVersion#UNKNOWN} and no build
     * time is claimed.</p>
     *
     * <p>A blank value is treated as no value at all rather than passed on: Spring reads a
     * present-but-empty {@code ARKNET_VERSION} env var as a real value, and a daemon that refused
     * to start over an empty version string would fail far more expensively than it would inform.</p>
     */
    @Bean
    ServerVersion serverVersion(
            @Value("${arknet.version:" + ServerVersion.UNKNOWN + "}") final String version,
            final ObjectProvider<BuildProperties> buildProperties) {
        return new ServerVersion(version.isBlank() ? ServerVersion.UNKNOWN : version,
                Optional.ofNullable(buildProperties.getIfAvailable()).map(BuildProperties::getTime));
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
     * Stamps the server version onto every failing tool call, across all seven hexagons at once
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
     * {@link ProjectService} (as its {@code ListProjects} in-port) reports as registered, in one call, and narrows to this call's own project - resolved through
     * {@code projectResolver} like every other tool's - when the caller passes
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
     * the very same {@link #storeReader}/{@link #storeReportPrefixes} beans the composition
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
     * The one checking tool ({@code store_check}, kogn-io/arknet#412), driving adapter of the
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
