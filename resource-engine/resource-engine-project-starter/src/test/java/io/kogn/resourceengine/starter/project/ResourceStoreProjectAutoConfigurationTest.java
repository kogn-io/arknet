// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package io.kogn.resourceengine.starter.project;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.ai.mcp.annotation.McpTool;
import org.springframework.ai.mcp.annotation.provider.tool.SyncMcpToolProvider;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.test.context.assertj.AssertableApplicationContext;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.util.ClassUtils;

import io.kogn.rdf.dataset.RdfFormat;
import io.kogn.rdf.dataset.hosting.DatasetHandle;
import io.kogn.rdf.dataset.hosting.DatasetId;
import io.kogn.rdf.dataset.hosting.DatasetLifecycle;

import io.kogn.resourceengine.kernel.ProjectId;
import io.kogn.resourceengine.persistence.ExportIris;
import io.kogn.resourceengine.persistence.ExportMetadata;
import io.kogn.resourceengine.persistence.LabelPredicates;
import io.kogn.resourceengine.persistence.Prefixes;
import io.kogn.resourceengine.persistence.Prefixes.Prefix;
import io.kogn.resourceengine.persistence.StoreReader;
import io.kogn.resourceengine.persistence.StoreSnapshot;
import io.kogn.resourceengine.project.application.ProjectService;
import io.kogn.resourceengine.project.application.port.out.ProjectDatasets;
import io.kogn.resourceengine.project.domain.Anchor;
import io.kogn.resourceengine.project.domain.AnchorType;
import io.kogn.resourceengine.resource.adapter.mcp.ResourceAccessMcpTools;
import io.kogn.resourceengine.resource.adapter.mcp.ResourceReadMcpTools;
import io.kogn.resourceengine.resource.application.port.in.SubmitDocument;
import io.kogn.resourceengine.starter.ResourceStoreAutoConfiguration;
import io.kogn.resourceengine.starter.project.SubstituteBackend.Port;
import io.kogn.resourceengine.starter.project.SubstituteBackend.Used;
import io.kogn.resourceengine.storebackend.rdf4j.Rdf4jStorageBackend;
import io.kogn.resourceengine.storebackend.rdf4j.Rdf4jStorageBackendAutoConfiguration;

/**
 * The second resource store starter on top of the base: the two boot a working store with its MCP
 * tools while no module of model analysis is on the classpath, they step back where an application
 * declares its own bean for one of their defaults, they run on whatever implements the ports of a
 * storage backend, and they refuse to start without one and without the directories they have no
 * default for.
 *
 * <p>Uses {@link ApplicationContextRunner} rather than a Spring Boot test, so no context is cached
 * and the Spring AI MCP server with its HTTP transport stays out; the tool names are taken from the
 * same annotation scanner the server uses.</p>
 */
class ResourceStoreProjectAutoConfigurationTest {

    /** Everything the starter offers: generic resource access and the project registry, nothing else. */
    private static final List<String> TOOL_SURFACE = List.of(
            "describe", "submit",
            "resource_get", "resource_history", "resource_list", "text_search",
            "project_export",
            "project_add", "project_adopt", "project_attach_anchor", "project_delete", "project_list",
            "project_rename", "project_update");

    /** One class of each module of model analysis: its vocabulary, the evaluation and the store report. */
    private static final List<String> MODEL_ANALYSIS_CLASSES = List.of(
            "de.hauschel.arknet.modelanalysis.ArkreqVocabulary",
            "de.hauschel.arknet.analysis.application.ModelAnalysisService",
            "de.hauschel.arknet.report.application.StoreReportService");

    private static final String TOPIC = "@prefix arkres: <https://w3id.org/arknet/resource#> .\n"
            + "@prefix top: <https://example.org/topics#> .\n"
            + "[] a arkres:Create ; arkres:object _:t .\n"
            + "_:t a top:Topic ; top:word \"Order\"@en ; top:meaning \"A request to buy.\"@en .\n";

    /** An IRI below arknet's namespace that is no vocabulary term such as {@code arkprj:Project}. */
    private static final Pattern ARKNET_INSTANCE = Pattern.compile("https://w3id\\.org/arknet/(?![a-z]+#)");

    /** SHA-256 of {@code /home/test/project}. */
    private static final String ANCHOR_DIGEST = "aaf5a165cf1a324660a2eadef9c6d95138459b8bf70cfcc6109129c89bf96433";

    @TempDir
    Path storageDir;

    @TempDir
    Path exportDir;

    /** Where the registered project's anchor lives - apart from {@link #storageDir}, which the store lists. */
    @TempDir
    Path workspace;

    private static final String REGISTRY_BASE = "arknet.iri.registry-base";
    private static final String SERVER_AGENT = "arknet.iri.server-agent";

    /** Both starters as they are shipped: no storage backend; the settings of this starter are missing. */
    private final ApplicationContextRunner withoutSettings = new ApplicationContextRunner()
            .withConfiguration(AutoConfigurations.of(ResourceStoreAutoConfiguration.class,
                    ResourceStoreProjectAutoConfiguration.class))
            .withPropertyValues("arknet.iri.resource-base=https://example.org/id/",
                    "arknet.iri.graph-base=https://example.org/graph/");

    /** Both starters in an application that names its IRIs. */
    private final ApplicationContextRunner withoutBackend = withoutSettings
            .withPropertyValues(REGISTRY_BASE + "=https://example.org/registry/",
                    SERVER_AGENT + "=https://example.org/agent/example");

    /** Both starters in an application that includes the RDF4J backend. */
    private final ApplicationContextRunner contextRunner = withoutBackend
            .withConfiguration(AutoConfigurations.of(Rdf4jStorageBackendAutoConfiguration.class));

    @Test
    void noModuleOfModelAnalysisIsOnTheClasspath() {
        assertThat(MODEL_ANALYSIS_CLASSES)
                .as("the starters must boot without model analysis, so this test must not see it either")
                .noneMatch(name -> ClassUtils.isPresent(name, getClass().getClassLoader()));
    }

    @Test
    void offersExactlyTheToolsOfGenericResourceAccessAndTheProjectRegistry() {
        contextRunner
                .withPropertyValues("arknet.rdf.storage=" + storageDir, "arknet.export.dir=" + exportDir)
                .run(context -> {
                    assertThat(context).hasNotFailed();
                    assertThat(toolNames(context)).containsExactlyInAnyOrderElementsOf(TOOL_SURFACE);
                });
    }

    @Test
    void aResourceSubmittedToARegisteredProjectIsReadBack() {
        contextRunner
                .withPropertyValues("arknet.rdf.storage=" + storageDir, "arknet.export.dir=" + exportDir)
                .run(context -> {
                    // given
                    assertThat(context).hasNotFailed();
                    String anchor = Files.createDirectories(workspace.resolve("checkout")).toString();
                    context.getBean(ProjectService.class).register("starter", new Anchor(anchor, AnchorType.PATH),
                            null, null, "en", null);

                    // when
                    String submitted = context.getBean(ResourceAccessMcpTools.class).submit(null, TOPIC, anchor, null);

                    // then
                    String code = code(submitted, "TOPIC");
                    assertThat(context.getBean(ResourceReadMcpTools.class).resourceGet(null, code, null, null, anchor))
                            .contains(code, "Order");
                });
    }

    @Test
    void theApplicationsOwnBeansReplaceTheDefaults() {
        contextRunner
                .withPropertyValues("arknet.rdf.storage=" + storageDir, "arknet.export.dir=" + exportDir)
                .withUserConfiguration(ApplicationDefaults.class)
                .run(context -> {
                    assertThat(context).hasNotFailed();
                    assertThat(context).hasSingleBean(Prefixes.class);
                    assertThat(context.getBean(Prefixes.class)).isSameAs(ApplicationDefaults.PREFIXES);
                    assertThat(context).hasSingleBean(LabelPredicates.class);
                    assertThat(context.getBean(LabelPredicates.class)).isSameAs(ApplicationDefaults.LABEL_PREDICATES);
                    assertThat(context).hasSingleBean(ExportMetadata.class);
                    assertThat(context.getBean(ExportMetadata.class)).isSameAs(ApplicationDefaults.EXPORT_METADATA);
                });
    }

    /** The registry record and the resource both land in the store the application opened itself. */
    @Test
    void theApplicationsOwnStoreOpeningServesTheRegistryAndResourceAccess() {
        contextRunner
                .withPropertyValues("arknet.export.dir=" + exportDir)
                .withBean(DatasetLifecycle.class,
                        () -> new Rdf4jStorageBackend().open(storageDir),
                        definition -> definition.setDestroyMethodName("shutDownAll"))
                .run(context -> {
                    // given
                    assertThat(context).hasNotFailed();
                    assertThat(context).hasSingleBean(DatasetLifecycle.class);
                    String anchor = Files.createDirectories(workspace.resolve("checkout")).toString();
                    ProjectId project = context.getBean(ProjectService.class)
                            .register("own-store", new Anchor(anchor, AnchorType.PATH), null, null, "en", null).id();

                    // when
                    String submitted = context.getBean(ResourceAccessMcpTools.class).submit(null, TOPIC, anchor, null);

                    // then
                    assertThat(code(submitted, "TOPIC")).isNotBlank();
                    assertThat(context.getBean(DatasetLifecycle.class).list())
                            .containsExactlyInAnyOrder(new DatasetId(ProjectId.RESERVED_SYSTEM_DATASET),
                                    new DatasetId(project.value()));
                });
    }

    /** Registering a project and writing into it go through every port, and through no other backend. */
    @Test
    void theWiringRunsOnASubstituteForEachPort() {
        withoutBackend
                .withPropertyValues("arknet.rdf.storage=" + storageDir, "arknet.export.dir=" + exportDir)
                .withUserConfiguration(SubstituteBackend.class)
                .run(context -> {
                    // given
                    assertThat(context).hasNotFailed();
                    Used used = context.getBean(Used.class);
                    String anchor = Files.createDirectories(workspace.resolve("checkout")).toString();

                    // when the registry writes, the write is validated by the substitute
                    assertThat(used.ports()).doesNotContain(Port.SHACL_VALIDATION);
                    context.getBean(ProjectService.class).register("substitute", new Anchor(anchor, AnchorType.PATH),
                            null, null, "en", null);
                    assertThat(used.ports()).contains(Port.SHACL_VALIDATION);

                    // then
                    assertThat(code(context.getBean(ResourceAccessMcpTools.class).submit(null, TOPIC, anchor, null),
                            "TOPIC")).isNotBlank();
                    assertThat(used.ports()).containsExactlyInAnyOrder(Port.values());
                });
    }

    @Test
    void refusesToStartWithoutAStorageBackend() {
        withoutBackend
                .withPropertyValues("arknet.rdf.storage=" + storageDir, "arknet.export.dir=" + exportDir)
                .run(context -> assertThat(context).getFailure()
                        .hasMessageContaining("No complete storage backend"));
    }

    @Test
    void refusesToStartWithoutAStorageLocation() {
        contextRunner.withPropertyValues("arknet.export.dir=" + exportDir)
                .run(context -> assertThat(context).getFailure().rootCause()
                        .hasMessageContaining("arknet.rdf.storage is not set"));
    }

    @Test
    void refusesToStartWithoutAnExportDirectory() {
        contextRunner.withPropertyValues("arknet.rdf.storage=" + storageDir)
                .run(context -> assertThat(context).getFailure().rootCause()
                        .hasMessageContaining("arknet.export.dir is not set"));
    }

    /** Registry, model, deletion and export of an application that is not arknet: no name of arknet anywhere. */
    @Test
    void everythingWrittenLiesUnderTheBasesOfTheApplication() {
        contextRunner
                .withPropertyValues("arknet.rdf.storage=" + storageDir, "arknet.export.dir=" + exportDir)
                .run(context -> {
                    // given
                    ProjectId project = context.getBean(ProjectService.class).register("example",
                            new Anchor("/home/test/project", AnchorType.PATH), "An example", "en", "en", null).id();
                    SubmitDocument submit = context.getBean(SubmitDocument.class);
                    String iri = submit.submit(project, TOPIC).changes().getFirst().iri();

                    // when
                    submit.submit(project, "@prefix arkres: <https://w3id.org/arknet/resource#> .\n"
                            + "[] a arkres:Delete ; arkres:object <" + iri + "> .\n");
                    submit.submit(project, TOPIC);

                    // then
                    ByteArrayOutputStream export = new ByteArrayOutputStream();
                    context.getBean(ProjectDatasets.class).export(project, export);
                    assertThat(export.toString(StandardCharsets.UTF_8))
                            .contains("https://example.org/graph/content", "https://example.org/graph/project-identity",
                                    "https://example.org/graph/export-metadata", "https://example.org/registry/export/",
                                    "https://example.org/registry/project/" + project.value(),
                                    "https://example.org/registry/anchor/" + ANCHOR_DIGEST,
                                    "https://example.org/agent/example")
                            .doesNotContainPattern(ARKNET_INSTANCE);
                    assertThat(dump(context, ProjectId.RESERVED_SYSTEM_DATASET))
                            .contains("https://example.org/graph/project-registry",
                                    "https://example.org/registry/project/" + project.value())
                            .doesNotContainPattern(ARKNET_INSTANCE);
                });
    }

    /** The reference is written past {@code submit}, which refuses it. */
    @Test
    void aReferenceBelowTheBaseOfTheApplicationThatLeadsNowhereIsReported() {
        contextRunner
                .withPropertyValues("arknet.rdf.storage=" + storageDir, "arknet.export.dir=" + exportDir)
                .run(context -> {
                    // given
                    ProjectId project = new ProjectId("dangling");
                    try (DatasetHandle handle = context.getBean(DatasetLifecycle.class)
                            .acquire(new DatasetId(project.value()))) {
                        handle.transactor().inTransaction(tx -> {
                            tx.update("INSERT DATA { GRAPH <https://example.org/graph/content> {"
                                    + " <https://example.org/id/a> <https://example.org/topics#next>"
                                    + " <https://example.org/id/gone> , <https://example.org/elsewhere/gone> } }");
                            return null;
                        });
                    }

                    // when
                    StoreSnapshot snapshot = context.getBean(StoreReader.class).readSnapshot(project);

                    // then
                    assertThat(snapshot.danglingReferences()).extracting(StoreSnapshot.DanglingRef::target)
                            .containsExactly("https://example.org/id/gone");
                });
    }

    @Test
    void refusesToStartWithoutARegistryBase() {
        withoutSettings
                .withConfiguration(AutoConfigurations.of(Rdf4jStorageBackendAutoConfiguration.class))
                .withPropertyValues("arknet.rdf.storage=" + storageDir, "arknet.export.dir=" + exportDir,
                        SERVER_AGENT + "=https://example.org/agent/example")
                .run(context -> assertThat(context).getFailure().rootCause()
                        .hasMessageContaining(REGISTRY_BASE + " is not set")
                        .hasMessageContaining("an absolute https IRI that ends in \"/\""));
    }

    @Test
    void refusesToStartWithoutAServerAgent() {
        withoutSettings
                .withConfiguration(AutoConfigurations.of(Rdf4jStorageBackendAutoConfiguration.class))
                .withPropertyValues("arknet.rdf.storage=" + storageDir, "arknet.export.dir=" + exportDir,
                        REGISTRY_BASE + "=https://example.org/registry/")
                .run(context -> assertThat(context).getFailure().rootCause()
                        .hasMessageContaining(SERVER_AGENT + " is not set")
                        .hasMessageContaining("an absolute https IRI"));
    }

    @ParameterizedTest
    @CsvSource({REGISTRY_BASE + ",https://example.org/registry#", REGISTRY_BASE + ",https://example.org/registry",
            SERVER_AGENT + ",urn:example:agent", SERVER_AGENT + ",https://example.org/<agent>"})
    void refusesToStartWithAnInvalidSetting(final String setting, final String value) {
        contextRunner
                .withPropertyValues("arknet.rdf.storage=" + storageDir, "arknet.export.dir=" + exportDir,
                        setting + "=" + value)
                .run(context -> assertThat(context).getFailure()
                        .hasStackTraceContaining(setting + " is invalid: \"" + value + "\". Set it to an absolute"
                                + " https IRI"));
    }

    /** An application that registers its own namespaces and label predicate and states its own build. */
    @Configuration(proxyBeanMethods = false)
    static class ApplicationDefaults {

        static final Prefixes PREFIXES =
                Prefixes.generic().with(List.of(new Prefix("app", "https://example.org/app#")));

        static final LabelPredicates LABEL_PREDICATES =
                LabelPredicates.generic().with(List.of("https://example.org/app#name"));

        static final ExportMetadata EXPORT_METADATA =
                new ExportMetadata(new ExportIris("https://example.org/graph/export-metadata",
                        "https://example.org/registry/export/", "https://example.org/agent/own"), "1.2.3",
                        Optional.empty(), Map.of(), Clock.systemUTC());

        @Bean
        Prefixes prefixes() {
            return PREFIXES;
        }

        @Bean
        LabelPredicates labelPredicates() {
            return LABEL_PREDICATES;
        }

        @Bean
        ExportMetadata exportMetadata() {
            return EXPORT_METADATA;
        }
    }

    /** The tool names the Spring AI annotation scanner would publish for the beans of this context. */
    private static List<String> toolNames(final AssertableApplicationContext context) {
        List<Object> toolBeans = context.getBeansOfType(Object.class).values().stream()
                .filter(bean -> Arrays.stream(bean.getClass().getMethods())
                        .anyMatch(method -> method.isAnnotationPresent(McpTool.class)))
                .toList();
        return new SyncMcpToolProvider(toolBeans).getToolSpecifications().stream()
                .map(specification -> specification.tool().name())
                .toList();
    }

    private static String dump(final AssertableApplicationContext context, final String dataset) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (DatasetHandle handle = context.getBean(DatasetLifecycle.class).acquire(new DatasetId(dataset))) {
            handle.datasetExport().export(out, RdfFormat.TRIG);
        }
        return out.toString(StandardCharsets.UTF_8);
    }

    private static String code(final String submitted, final String prefix) {
        Matcher matcher = Pattern.compile("\\b" + prefix + "-\\d+\\b").matcher(submitted);
        assertThat(matcher.find()).as("submit names a %s code:\n%s", prefix, submitted).isTrue();
        return matcher.group();
    }
}
