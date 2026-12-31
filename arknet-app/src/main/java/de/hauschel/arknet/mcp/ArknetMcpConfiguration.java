// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package de.hauschel.arknet.mcp;

import java.nio.file.Path;
import java.time.Clock;
import java.util.Optional;

import org.springframework.ai.mcp.customizer.McpServerCustomizer;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.info.BuildProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.DependsOn;

import io.kogn.rdf.dataset.GraphImport;
import io.kogn.rdf.dataset.hosting.DatasetLifecycle;
import io.kogn.rdf.shacl.ShaclValidation;
import io.modelcontextprotocol.server.McpServer;

import de.hauschel.arknet.mcp.dataset.DaemonStorageLock;
import de.hauschel.arknet.mcp.dataset.LockConflictReportingDatasetLifecycle;
import de.hauschel.arknet.mcp.dataset.StoreStartup;
import de.hauschel.arknet.mcp.version.OntologyVersions;
import de.hauschel.arknet.mcp.version.ServerVersion;
import de.hauschel.arknet.mcp.version.ToolErrorVersionStamp;
import io.kogn.resourceengine.dataset.adapter.kogniordf.RegistryIris;
import io.kogn.resourceengine.kernel.DisplayLocale;
import io.kogn.resourceengine.persistence.ExportIris;
import io.kogn.resourceengine.persistence.ExportMetadata;
import io.kogn.resourceengine.persistence.LabelPredicates;
import io.kogn.resourceengine.persistence.Prefixes;
import io.kogn.resourceengine.persistence.StorageBackend;
import io.kogn.resourceengine.persistence.StoreIris;

/**
 * Daemon wiring of the arknet MCP composition root: what only the one long-running server needs on
 * top of the resource store and model analysis.
 *
 * <p><strong>How the daemon is composed.</strong> The resource store - generic resource access
 * (ADR-69) with its tools {@code describe}, {@code submit}, {@code resource_get},
 * {@code resource_history}, {@code resource_list}, {@code text_search}, and the dataset registry
 * with the {@code dataset_*} tools - comes from the auto-configurations of
 * {@code resource-engine-starter}, {@code resource-engine-rendering-starter} and
 * {@code resource-engine-dataset-starter} on top of it (ADR-73). Model analysis ({@code store_check}, {@code adr_check},
 * the traceability tools and the store report) is wired by {@link ModelAnalysisConfiguration}.
 * This class adds the daemon concerns: the storage lock, the startup migration, the version stamped
 * onto the handshake, every export and every failing tool call, and the namespaces of arknet's
 * bounded contexts. The HTTP transport is {@link AnchorHttpTransportConfiguration}'s.</p>
 *
 * <p><strong>The storage backend.</strong> The daemon runs on RDF4J because arknet-app includes the
 * module {@code resource-engine-backend-rdf4j} at runtime scope; its beans implement the ports
 * {@link StorageBackend}, {@link ShaclValidation}, {@link GraphImport},
 * {@link io.kogn.rdf.dataset.GraphExport} and
 * {@link io.kogn.resourceengine.persistence.TurtlePrefixes}, and the code here names only those
 * (ADR-75).</p>
 *
 * <p><strong>Replacing the starters' defaults.</strong> {@link #datasetLifecycle},
 * {@link #prefixes}, {@link #labelPredicates} and {@link #exportMetadata} take the place of the
 * starters' defaults of the same type, which step back when an application declares its own bean.</p>
 *
 * <p><strong>No model component is wired.</strong> The four model contexts contribute their
 * ontologies and shapes only; every resource type of theirs is read and written through generic
 * resource access, which takes the types from those shapes at runtime.</p>
 */
@Configuration(proxyBeanMethods = false)
public class ArknetMcpConfiguration {

    /**
     * The storage root of the one shared store, as a property placeholder. The single source for
     * {@link #daemonStorageLock} and {@link #datasetLifecycle}: the lock has to guard the very folder
     * the lifecycle opens. No default here: {@code application.properties} sets the location.
     */
    static final String STORAGE_DIR = "${arknet.rdf.storage}";

    // --- Shared store ----------------------------------------------------------

    /**
     * The daemon-wide guard against a second arknet process starting against the same storage
     * root (issue #139): an exclusive OS file lock over {@code storageDir}, acquired once here,
     * before {@link #datasetLifecycle} - and therefore the startup migration, the backup and
     * anything able to open a dataset - is even constructed. {@link DependsOn} on
     * {@link #datasetLifecycle} makes Spring build this bean first, so a losing second daemon
     * fails the whole application context at startup with {@code DaemonAlreadyRunningException}
     * instead of migrating and backing up the same storage folder at the same time as the winner -
     * see {@link DaemonStorageLock}. Released via {@code destroyMethod = "close"} when the context
     * shuts down, so a subsequent daemon start against the same root succeeds again.
     *
     * <p>It depends on the {@link ExportIris} bean, whose creation checks every {@code arknet.iri.*}
     * setting: a daemon that will not start for a wrong one must neither take the lock nor migrate a
     * dataset first.</p>
     */
    @Bean(destroyMethod = "close")
    @DependsOn("exportIris")
    DaemonStorageLock daemonStorageLock(@Value(STORAGE_DIR) final Path storageDir) {
        return DaemonStorageLock.acquire(storageDir);
    }

    /**
     * The single kognio-rdf dataset lifecycle shared by every store consumer: the generic
     * resource access, the dataset registry, the analysis and the store report.
     *
     * <p>One bean, so all consumers acquire datasets from the <em>same</em> persistent store under
     * {@code arknet.rdf.storage} instead of each factory building its own lifecycle over the same
     * directory, which would collide on the store's lock. {@link StoreStartup} opens it with the
     * {@link StorageBackend}, wraps it in
     * {@link LockConflictReportingDatasetLifecycle} (a lock conflict on {@code acquire} - a second
     * process holding the same store open - becomes a message naming the cause and its remedy),
     * runs the startup migration with its backup and returns the schema-checked lifecycle; this
     * composition root names no storage technology. Every migration step up to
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
            final StorageBackend storageBackend, final ShaclValidation shaclValidation,
            final GraphImport graphImport, final StoreIris storeIris, final RegistryIris registryIris,
            final DisplayLocale displayLocale, final ServerVersion serverVersion) {
        return StoreStartup.open(storageBackend, shaclValidation, graphImport, storageDir, storeIris,
                registryIris, displayLocale, serverVersion.version(), Clock.systemUTC());
    }

    /**
     * The namespace prefixes every type-agnostic read renders IRIs with: the store report, the
     * handle resolution of the analysis, the analysis tools and the export share this one bean: the
     * generic bindings plus the namespaces of arknet's bounded contexts, registered here at
     * composition.
     */
    @Bean
    Prefixes prefixes() {
        return Prefixes.generic().with(DomainPrefixes.bindings());
    }

    /**
     * The predicates every type-agnostic read takes a resource's label from: the generic ones, then
     * {@code arknet:name}, by which decisions, bounded contexts, actors and roles are named.
     */
    @Bean
    LabelPredicates labelPredicates() {
        return LabelPredicates.generic().with(DomainLabelPredicates.iris());
    }

    // --- Version -----------------------------------------------------------------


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
     * The metadata graph appended to every {@code dataset_export} dump. Reads the shipped ontology
     * modules' {@code owl:versionInfo} once, at wiring time: they are classpath resources of a
     * running server and cannot change under it. Handed over as finished values, so the dataset
     * registry's store adapter that appends the envelope names neither {@link ServerVersion} nor
     * any other context's ontology.
     */
    @Bean
    ExportMetadata exportMetadata(final ExportIris exportIris, final ServerVersion serverVersion) {
        return new ExportMetadata(exportIris, serverVersion.version(), serverVersion.buildTime(),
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
}
