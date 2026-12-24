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
import org.springframework.util.ClassUtils;

import io.kogn.rdf.dataset.hosting.DatasetId;
import io.kogn.rdf.dataset.hosting.DatasetLifecycle;

import de.hauschel.arknet.kernel.DisplayLocale;
import de.hauschel.arknet.kernel.ProjectId;
import de.hauschel.arknet.kernel.ResourceIdFactory;
import de.hauschel.arknet.kernel.UuidResourceIdFactory;
import de.hauschel.arknet.resource.adapter.kogniordf.KognioRdfResourceRepositoryFactory;
import de.hauschel.arknet.resource.application.port.in.ReadResources;
import de.hauschel.arknet.resource.application.port.in.RenderedResource;
import de.hauschel.arknet.resource.application.port.in.ResourceReading;
import de.hauschel.arknet.resource.application.port.in.SubmitDocument;

/**
 * The resource store starter on its own (ADR-73): it boots a store that writes and reads resources
 * while neither the project registry nor MCP nor model analysis is on the classpath, it steps back
 * where an application declares its own bean for one of its defaults, and it refuses to start
 * without a storage location.
 */
class ResourceStoreAutoConfigurationTest {

    private static final ProjectId PROJECT = new ProjectId("base-starter");

    private static final String TOPIC = "@prefix arkres: <https://w3id.org/arknet/resource#> .\n"
            + "@prefix top: <https://example.org/topics#> .\n"
            + "[] a arkres:Create ; arkres:object _:t .\n"
            + "_:t a top:Topic ; top:word \"Order\"@en ; top:meaning \"A request to buy.\"@en .\n";

    @TempDir
    Path storageDir;

    private final ApplicationContextRunner contextRunner = new ApplicationContextRunner()
            .withConfiguration(AutoConfigurations.of(ResourceStoreAutoConfiguration.class));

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
                        () -> KognioRdfResourceRepositoryFactory.persistentLifecycle(storageDir),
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
