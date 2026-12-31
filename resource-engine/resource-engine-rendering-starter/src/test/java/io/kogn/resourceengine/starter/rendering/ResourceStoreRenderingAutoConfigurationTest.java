// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package io.kogn.resourceengine.starter.rendering;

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
import org.springframework.util.ClassUtils;

import io.kogn.resourceengine.kernel.DatasetKey;
import io.kogn.resourceengine.kernel.DisplayLocale;
import io.kogn.resourceengine.permission.User;
import io.kogn.resourceengine.resource.application.port.in.SubmitDocument;
import io.kogn.resourceengine.resource.rendering.application.port.in.FindText;
import io.kogn.resourceengine.resource.rendering.application.port.in.ListResources;
import io.kogn.resourceengine.resource.rendering.application.port.in.ReadResources;
import io.kogn.resourceengine.resource.rendering.application.port.in.RenderedResource;
import io.kogn.resourceengine.resource.rendering.application.port.in.RenderedValue;
import io.kogn.resourceengine.resource.rendering.application.port.in.ResourceHistory;
import io.kogn.resourceengine.resource.rendering.application.port.in.ResourceReading;
import io.kogn.resourceengine.starter.ResourceStoreAutoConfiguration;
import io.kogn.resourceengine.storebackend.rdf4j.Rdf4jStorageBackendAutoConfiguration;

/**
 * The rendering on top of the resource store starter: what is written through the base is read back rendered,
 * in the display language of the base, while neither the dataset registry nor MCP is on the classpath.
 */
class ResourceStoreRenderingAutoConfigurationTest {

    private static final DatasetKey DATASET = new DatasetKey("rendering-starter");

    private static final String TOPIC = "@prefix arkres: <https://w3id.org/arknet/resource#> .\n"
            + "@prefix top: <https://example.org/topics#> .\n"
            + "[] a arkres:Create ; arkres:object _:t .\n"
            + "_:t a top:Topic ; top:word \"Order\"@en ;"
            + " top:meaning \"A request to buy.\"@en, \"Ein Kaufwunsch.\"@de .\n";

    @TempDir
    Path storageDir;

    private ApplicationContextRunner contextRunner() {
        return new ApplicationContextRunner()
                .withConfiguration(AutoConfigurations.of(ResourceStoreRenderingAutoConfiguration.class,
                        ResourceStoreAutoConfiguration.class, Rdf4jStorageBackendAutoConfiguration.class))
                .withPropertyValues("arknet.rdf.storage=" + storageDir,
                        "arknet.iri.resource-base=https://example.org/id/",
                        "arknet.iri.graph-base=https://example.org/graph/");
    }

    @Test
    void aSubmittedResourceIsRenderedListedAndFound() {
        contextRunner().run(context -> {
            assertThat(context).hasNotFailed();
            String code = submitTopic(context);

            assertThat(render(context, code).label()).map(RenderedValue.Text::text).contains("Order");
            assertThat(context.getBean(ListResources.class)
                    .list(DATASET, User.NOT_NAMED, null, null, null, false, 0).total()).isEqualTo(1);
            assertThat(context.getBean(FindText.class).find(DATASET, User.NOT_NAMED, "request", null).hits())
                    .singleElement().satisfies(hit -> assertThat(hit.handle()).isEqualTo(code));
            assertThat(context.getBean(ResourceHistory.class).history(DATASET, User.NOT_NAMED, code, null)
                    .entries()).hasSize(1);
        });
    }

    @Test
    void theDisplayLanguageIsTheOneOfTheBase() {
        contextRunner().withBean(DisplayLocale.class, () -> new DisplayLocale(Locale.GERMAN, Locale.ENGLISH))
                .run(context -> assertThat(render(context, submitTopic(context)).fields())
                        .filteredOn(field -> field.name().equals("top:meaning")).singleElement()
                        .satisfies(field -> assertThat(field.values()).singleElement()
                                .extracting(value -> ((RenderedValue.Text) value).text())
                                .isEqualTo("Ein Kaufwunsch.")));
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "io.kogn.resourceengine.dataset.application.DatasetService",
            "io.kogn.resourceengine.mcpsupport.DatasetResolver",
            "io.kogn.resourceengine.resource.adapter.mcp.ResourceReadMcpTools",
            "org.springframework.ai.mcp.annotation.McpTool"})
    void neitherDatasetRegistryNorMcpIsOnTheClasspath(final String className) {
        assertThat(ClassUtils.isPresent(className, getClass().getClassLoader())).isFalse();
    }

    private static String submitTopic(final AssertableApplicationContext context) {
        return context.getBean(SubmitDocument.class).submit(DATASET, TOPIC).changes().getFirst().code();
    }

    private static RenderedResource render(final AssertableApplicationContext context, final String code) {
        ResourceReading reading = context.getBean(ReadResources.class)
                .read(DATASET, User.NOT_NAMED, List.of(code), null, false).getFirst();
        assertThat(reading).isInstanceOf(ResourceReading.Found.class);
        return ((ResourceReading.Found) reading).resource();
    }
}
