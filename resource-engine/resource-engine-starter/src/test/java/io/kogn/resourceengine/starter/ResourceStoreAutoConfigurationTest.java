// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package io.kogn.resourceengine.starter;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.test.context.assertj.AssertableApplicationContext;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;
import org.springframework.util.ClassUtils;

import io.kogn.rdf.dataset.GraphImport;
import io.kogn.rdf.dataset.RdfFormat;
import io.kogn.rdf.dataset.hosting.DatasetHandle;
import io.kogn.rdf.dataset.hosting.DatasetId;
import io.kogn.rdf.dataset.hosting.DatasetLifecycle;
import io.kogn.rdf.rdf4j.dataset.GraphImportRdf4j;
import io.kogn.rdf.rdf4j.shacl.ShaclValidationRdf4j;
import io.kogn.rdf.shacl.ShaclValidation;

import io.kogn.resourceengine.kernel.DisplayLocale;
import io.kogn.resourceengine.kernel.ProjectId;
import io.kogn.resourceengine.kernel.ResourceIdFactory;
import io.kogn.resourceengine.kernel.UuidResourceIdFactory;
import io.kogn.resourceengine.persistence.StorageBackend;
import io.kogn.resourceengine.persistence.TurtlePrefixes;
import io.kogn.resourceengine.resource.application.port.in.ReadResources;
import io.kogn.resourceengine.resource.application.port.in.RenderedResource;
import io.kogn.resourceengine.resource.application.port.in.ResourceReading;
import io.kogn.resourceengine.resource.application.port.in.SubmitDocument;
import io.kogn.resourceengine.starter.SubstituteBackend.Port;
import io.kogn.resourceengine.starter.SubstituteBackend.Used;
import io.kogn.resourceengine.storebackend.rdf4j.Rdf4jStorageBackend;
import io.kogn.resourceengine.storebackend.rdf4j.Rdf4jStorageBackendAutoConfiguration;
import io.kogn.resourceengine.storebackend.rdf4j.Rdf4jTurtlePrefixes;

/**
 * The resource store starter on its own (ADR-73): it boots a store that writes and reads resources
 * while neither the project registry nor MCP is on the classpath, it steps back
 * where an application declares its own bean for one of its defaults, it runs on whatever implements
 * the ports of a storage backend, and it refuses to start without a storage location, without a
 * storage backend and with two.
 */
class ResourceStoreAutoConfigurationTest {

    private static final ProjectId PROJECT = new ProjectId("base-starter");

    private static final String TOPIC = "@prefix arkres: <https://w3id.org/arknet/resource#> .\n"
            + "@prefix top: <https://example.org/topics#> .\n"
            + "[] a arkres:Create ; arkres:object _:t .\n"
            + "_:t a top:Topic ; top:word \"Order\"@en ; top:meaning \"A request to buy.\"@en .\n";

    @TempDir
    Path storageDir;

    private static final String RESOURCE_BASE = "arknet.iri.resource-base";
    private static final String GRAPH_BASE = "arknet.iri.graph-base";

    private static final Map<String, String> BASES = Map.of(RESOURCE_BASE, "https://example.org/id/",
            GRAPH_BASE, "https://example.org/graph/");

    /** The starter as it is shipped: it brings no storage backend, and no base for any IRI. */
    private final ApplicationContextRunner withoutSettings = new ApplicationContextRunner()
            .withConfiguration(AutoConfigurations.of(ResourceStoreAutoConfiguration.class));

    /** The starter in an application that names its IRIs. */
    private final ApplicationContextRunner withoutBackend = withoutSettings.withPropertyValues(pairs(BASES));

    /** The starter in an application that includes the RDF4J backend. */
    private final ApplicationContextRunner contextRunner = withoutBackend
            .withConfiguration(AutoConfigurations.of(Rdf4jStorageBackendAutoConfiguration.class));

    /** One class of each part this module leaves out; a dependency that brings one back turns red here. */
    @ParameterizedTest
    @ValueSource(strings = {
            "io.kogn.resourceengine.project.application.ProjectService",
            "io.kogn.resourceengine.project.adapter.kogniordf.KognioRdfProjectRepositoryFactory",
            "io.kogn.resourceengine.mcpsupport.ProjectResolver",
            "io.kogn.resourceengine.resource.adapter.mcp.ResourceAccessMcpTools",
            "org.springframework.ai.mcp.annotation.McpTool",
            "io.modelcontextprotocol.server.McpServer"})
    void neitherProjectRegistryNorMcpIsOnTheClasspath(final String className) {
        assertThat(ClassUtils.isPresent(className, getClass().getClassLoader())).isFalse();
    }

    @Test
    void aSubmittedResourceIsReadBack() {
        contextRunner
                .withPropertyValues("arknet.rdf.storage=" + storageDir)
                .run(context -> {
                    assertThat(context).hasNotFailed();
                    assertThat(readBack(context, submitTopic(context)).label())
                            .hasValueSatisfying(label -> assertThat(label.toString()).contains("Order"));
                });
    }

    @Test
    void theApplicationsOwnStoreOpeningReplacesTheDefault() {
        contextRunner
                .withBean(DatasetLifecycle.class,
                        () -> new Rdf4jStorageBackend().open(storageDir),
                        definition -> definition.setDestroyMethodName("shutDownAll"))
                .run(context -> {
                    assertThat(context).hasNotFailed();
                    assertThat(context).hasSingleBean(DatasetLifecycle.class);
                    submitTopic(context);
                    assertThat(context.getBean(DatasetLifecycle.class).list())
                            .containsExactly(new DatasetId(PROJECT.value()));
                });
    }

    @Test
    void theApplicationsOwnIdentifierFactoryAndDisplayLanguageReplaceTheDefaults() {
        contextRunner
                .withPropertyValues("arknet.rdf.storage=" + storageDir)
                .withUserConfiguration(ApplicationDefaults.class)
                .run(context -> {
                    assertThat(context).hasNotFailed();
                    assertThat(context).hasSingleBean(ResourceIdFactory.class);
                    assertThat(context.getBean(ResourceIdFactory.class)).isSameAs(ApplicationDefaults.IDS);
                    assertThat(context).hasSingleBean(DisplayLocale.class);
                    assertThat(context.getBean(DisplayLocale.class)).isSameAs(ApplicationDefaults.LANGUAGE);
                });
    }

    /** The base an IRI is chosen under is the setting, also when the application mints the other IRIs elsewhere. */
    @Test
    void aCreateMayNameAnIriUnderTheConfiguredBase() {
        contextRunner
                .withPropertyValues("arknet.rdf.storage=" + storageDir)
                .withUserConfiguration(ApplicationDefaults.class)
                .run(context -> {
                    SubmitDocument submit = context.getBean(SubmitDocument.class);
                    assertThat(submit.submit(PROJECT, TOPIC.replace("_:t ", "<https://example.org/id/order> "))
                            .changes().getFirst().iri()).isEqualTo("https://example.org/id/order");
                    assertThatThrownBy(() -> submit.submit(PROJECT,
                            TOPIC.replace("_:t ", "<https://example.org/own/order> ")))
                            .hasMessageContaining("it does not start with <https://example.org/id/>");
                });
    }

    /** Creating and deleting a resource touches every graph of a dataset; none may carry a name of arknet. */
    @Test
    void everythingWrittenLiesUnderTheBasesOfTheApplication() {
        contextRunner
                .withPropertyValues("arknet.rdf.storage=" + storageDir)
                .run(context -> {
                    // given
                    String iri = context.getBean(SubmitDocument.class).submit(PROJECT, TOPIC)
                            .changes().getFirst().iri();
                    assertThat(iri).startsWith("https://example.org/id/");

                    // when
                    context.getBean(SubmitDocument.class).submit(PROJECT,
                            "@prefix arkres: <https://w3id.org/arknet/resource#> .\n"
                                    + "[] a arkres:Delete ; arkres:object <" + iri + "> .\n");
                    submitTopic(context);

                    // then
                    assertThat(dump(context))
                            .contains("https://example.org/id/", "https://example.org/graph/content",
                                    "https://example.org/graph/retained-codes")
                            .doesNotContain("w3id.org/arknet/");
                });
    }

    @ParameterizedTest
    @ValueSource(strings = {RESOURCE_BASE, GRAPH_BASE})
    void refusesToStartWithoutABase(final String setting) {
        Map<String, String> others = new HashMap<>(BASES);
        others.remove(setting);

        withoutSettings
                .withConfiguration(AutoConfigurations.of(Rdf4jStorageBackendAutoConfiguration.class))
                .withPropertyValues("arknet.rdf.storage=" + storageDir)
                .withPropertyValues(pairs(others))
                .run(context -> assertThat(context).getFailure().rootCause()
                        .isInstanceOf(IllegalStateException.class)
                        .hasMessageContaining(setting + " is not set")
                        .hasMessageContaining("https://example.org/id/"));
    }

    @ParameterizedTest
    @ValueSource(strings = {RESOURCE_BASE, GRAPH_BASE})
    void aBlankBaseCountsAsNotSet(final String setting) {
        contextRunner.withPropertyValues("arknet.rdf.storage=" + storageDir, setting + "=")
                .run(context -> assertThat(context).getFailure().rootCause()
                        .hasMessageContaining(setting + " is not set"));
    }

    @ParameterizedTest
    @ValueSource(strings = {RESOURCE_BASE, GRAPH_BASE})
    void refusesToStartWithABaseThatIsNone(final String setting) {
        contextRunner.withPropertyValues("arknet.rdf.storage=" + storageDir, setting + "=https://example.org/id#")
                .run(context -> assertThat(context).getFailure()
                        .hasStackTraceContaining(setting + " is invalid: \"https://example.org/id#\"")
                        .hasStackTraceContaining("an absolute https IRI that ends in \"/\""));
    }

    /** The base is needed beyond minting, so an identifier factory of the application does not replace it. */
    @Test
    void refusesToStartWithoutAResourceBaseAlsoWhenTheApplicationMintsTheIdentifiers() {
        contextRunner.withPropertyValues("arknet.rdf.storage=" + storageDir, RESOURCE_BASE + "=")
                .withUserConfiguration(ApplicationDefaults.class)
                .run(context -> assertThat(context).getFailure().rootCause()
                        .hasMessageContaining(RESOURCE_BASE + " is not set"));
    }

    @Test
    void refusesToStartWithoutAStorageLocation() {
        contextRunner.run(context -> assertThat(context).getFailure().rootCause()
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("arknet.rdf.storage is not set"));
    }

    @Test
    void aBlankStorageLocationCountsAsNotSet() {
        contextRunner.withPropertyValues("arknet.rdf.storage=")
                .run(context -> assertThat(context).getFailure().rootCause()
                        .hasMessageContaining("arknet.rdf.storage is not set"));
    }

    /** Writing and reading go through every port, and through no backend the context does not hold. */
    @Test
    void theWiringRunsOnASubstituteForEachPort() {
        withoutBackend
                .withPropertyValues("arknet.rdf.storage=" + storageDir)
                .withUserConfiguration(SubstituteBackend.class)
                .run(context -> {
                    assertThat(context).hasNotFailed();
                    assertThat(readBack(context, submitTopic(context)).label()).isPresent();
                    assertThat(context.getBean(Used.class).ports()).containsExactlyInAnyOrder(Port.values());
                });
    }

    @Test
    void refusesToStartWithoutAStorageBackend() {
        withoutBackend
                .withPropertyValues("arknet.rdf.storage=" + storageDir)
                .run(context -> assertThat(context).getFailure()
                        .isInstanceOf(IllegalStateException.class)
                        .hasMessageContaining("No complete storage backend")
                        .hasMessageContainingAll("StorageBackend", "ShaclValidation", "GraphImport", "TurtlePrefixes")
                        .hasMessageContaining("Add the module of one storage backend to the dependencies"));
    }

    /** Validating and reading Turtle come from the backend too, so an own store opening does not replace it. */
    @Test
    void refusesToStartWithoutAStorageBackendAlsoWhenTheApplicationOpensTheStore() {
        withoutBackend
                .withBean(DatasetLifecycle.class, () -> new Rdf4jStorageBackend().open(storageDir),
                        definition -> definition.setDestroyMethodName("shutDownAll"))
                .run(context -> assertThat(context).getFailure()
                        .hasMessageContaining("No complete storage backend"));
    }

    @Test
    void namesThePortAnIncompleteBackendLacks() {
        withoutBackend
                .withPropertyValues("arknet.rdf.storage=" + storageDir)
                .withBean(StorageBackend.class, Rdf4jStorageBackend::new)
                .withBean(ShaclValidation.class, ShaclValidationRdf4j::new)
                .withBean(GraphImport.class, GraphImportRdf4j::new)
                .run(context -> assertThat(context).getFailure()
                        .hasMessageContaining("no bean for TurtlePrefixes."));
    }

    /**
     * The second backend names its beans like the parameters they are injected into and marks them
     * primary: Spring would pick them without a word.
     */
    @Test
    void refusesToStartWithTwoStorageBackends() {
        contextRunner
                .withPropertyValues("arknet.rdf.storage=" + storageDir)
                .withUserConfiguration(SecondBackend.class)
                .run(context -> {
                    assertThat(context).getFailure()
                            .isInstanceOf(IllegalStateException.class)
                            .hasMessageContaining("More than one storage backend")
                            .hasMessageContainingAll("rdf4jStorageBackend", "storageBackend", "rdf4jShaclValidation",
                                    "rdf4jGraphImport", "rdf4jTurtlePrefixes")
                            .hasMessageContaining("remove the other one");
                    assertThat(storageDir).isEmptyDirectory();
                });
    }

    @Test
    void refusesASecondBeanForASinglePort() {
        contextRunner
                .withPropertyValues("arknet.rdf.storage=" + storageDir)
                .withBean("shaclValidation", ShaclValidation.class, ShaclValidationRdf4j::new)
                .run(context -> assertThat(context).getFailure()
                        .hasMessageContaining("several beans for ShaclValidation [")
                        .hasMessageNotContaining("GraphImport"));
    }

    private static String[] pairs(final Map<String, String> settings) {
        return settings.entrySet().stream().map(setting -> setting.getKey() + "=" + setting.getValue())
                .toArray(String[]::new);
    }

    /** Every graph of the project's dataset as TriG. */
    private static String dump(final AssertableApplicationContext context) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (DatasetHandle handle = context.getBean(DatasetLifecycle.class).acquire(new DatasetId(PROJECT.value()))) {
            handle.datasetExport().export(out, RdfFormat.TRIG);
        }
        return out.toString(StandardCharsets.UTF_8);
    }

    private static String submitTopic(final AssertableApplicationContext context) {
        return context.getBean(SubmitDocument.class).submit(PROJECT, TOPIC).changes().getFirst().code();
    }

    private static RenderedResource readBack(
            final AssertableApplicationContext context, final String code) {
        ResourceReading reading = context.getBean(ReadResources.class)
                .read(PROJECT, List.of(code), null, false).getFirst();
        assertThat(reading).isInstanceOf(ResourceReading.Found.class);
        return ((ResourceReading.Found) reading).resource();
    }

    /** Another backend module on the classpath, in the form that is hardest to notice. */
    @Configuration(proxyBeanMethods = false)
    static class SecondBackend {

        @Bean
        @Primary
        StorageBackend storageBackend() {
            return new Rdf4jStorageBackend();
        }

        @Bean
        @Primary
        ShaclValidation shaclValidation() {
            return new ShaclValidationRdf4j();
        }

        @Bean
        @Primary
        GraphImport graphImport() {
            return new GraphImportRdf4j();
        }

        @Bean
        @Primary
        TurtlePrefixes turtlePrefixes() {
            return new Rdf4jTurtlePrefixes();
        }
    }

    /** An application that mints identifiers and picks the display language itself. */
    @Configuration(proxyBeanMethods = false)
    static class ApplicationDefaults {

        static final ResourceIdFactory IDS = new UuidResourceIdFactory("https://example.org/own/");

        static final DisplayLocale LANGUAGE = new DisplayLocale(Locale.GERMAN, Locale.ENGLISH);

        @Bean
        ResourceIdFactory ids() {
            return IDS;
        }

        @Bean
        DisplayLocale language() {
            return LANGUAGE;
        }
    }
}
