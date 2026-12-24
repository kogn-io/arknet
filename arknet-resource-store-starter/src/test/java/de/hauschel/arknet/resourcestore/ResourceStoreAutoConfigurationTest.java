// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package de.hauschel.arknet.resourcestore;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Path;
import java.util.List;
import java.util.Locale;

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
import io.kogn.rdf.dataset.hosting.DatasetId;
import io.kogn.rdf.dataset.hosting.DatasetLifecycle;
import io.kogn.rdf.rdf4j.dataset.GraphImportRdf4j;
import io.kogn.rdf.rdf4j.shacl.ShaclValidationRdf4j;
import io.kogn.rdf.shacl.ShaclValidation;

import de.hauschel.arknet.kernel.DisplayLocale;
import de.hauschel.arknet.kernel.ProjectId;
import de.hauschel.arknet.kernel.ResourceIdFactory;
import de.hauschel.arknet.kernel.UuidResourceIdFactory;
import de.hauschel.arknet.persistence.StorageBackend;
import de.hauschel.arknet.persistence.TurtlePrefixes;
import de.hauschel.arknet.resource.application.port.in.ReadResources;
import de.hauschel.arknet.resource.application.port.in.RenderedResource;
import de.hauschel.arknet.resource.application.port.in.ResourceReading;
import de.hauschel.arknet.resource.application.port.in.SubmitDocument;
import de.hauschel.arknet.resourcestore.SubstituteBackend.Port;
import de.hauschel.arknet.resourcestore.SubstituteBackend.Used;
import de.hauschel.arknet.storebackend.rdf4j.Rdf4jStorageBackend;
import de.hauschel.arknet.storebackend.rdf4j.Rdf4jStorageBackendAutoConfiguration;
import de.hauschel.arknet.storebackend.rdf4j.Rdf4jTurtlePrefixes;

/**
 * The resource store starter on its own (ADR-73): it boots a store that writes and reads resources
 * while neither the project registry nor MCP nor model analysis is on the classpath, it steps back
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

    /** The starter as it is shipped: it brings no storage backend. */
    private final ApplicationContextRunner withoutBackend = new ApplicationContextRunner()
            .withConfiguration(AutoConfigurations.of(ResourceStoreAutoConfiguration.class));

    /** The starter in an application that includes the RDF4J backend. */
    private final ApplicationContextRunner contextRunner = withoutBackend
            .withConfiguration(AutoConfigurations.of(Rdf4jStorageBackendAutoConfiguration.class));

    /** One class of each part this module leaves out; a dependency that brings one back turns red here. */
    @ParameterizedTest
    @ValueSource(strings = {
            "de.hauschel.arknet.prj.application.ProjectService",
            "de.hauschel.arknet.prj.adapter.kogniordf.KognioRdfProjectRepositoryFactory",
            "de.hauschel.arknet.mcpsupport.ProjectResolver",
            "de.hauschel.arknet.resource.adapter.mcp.ResourceAccessMcpTools",
            "org.springframework.ai.mcp.annotation.McpTool",
            "io.modelcontextprotocol.server.McpServer",
            "de.hauschel.arknet.modelanalysis.ArkreqVocabulary",
            "de.hauschel.arknet.analysis.application.ModelAnalysisService",
            "de.hauschel.arknet.report.application.StoreReportService"})
    void neitherProjectRegistryNorMcpNorModelAnalysisIsOnTheClasspath(final String className) {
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

        static final ResourceIdFactory IDS = new UuidResourceIdFactory();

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
