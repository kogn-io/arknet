// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package de.hauschel.arknet.mcp;

import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

import io.kogn.resourceengine.starter.ResourceStoreAutoConfiguration;
import io.kogn.resourceengine.starter.dataset.ResourceStoreDatasetAutoConfiguration;
import io.kogn.resourceengine.starter.rendering.ResourceStoreRenderingAutoConfiguration;
import io.kogn.resourceengine.storebackend.rdf4j.Rdf4jStorageBackendAutoConfiguration;

/**
 * The bean wiring of the daemon as {@link ArknetMcpApplication} composes it: the
 * auto-configurations of its storage backend and of the two resource store starters, the daemon's own
 * {@link ArknetMcpConfiguration} replacing their defaults, and {@link ModelAnalysisConfiguration}.
 * Without the Spring AI MCP server auto-configuration and its HTTP transport, which the context-runner tests leave out.
 */
public final class ComposedDaemon {

    private ComposedDaemon() {
    }

    /**
     * The export directory is set here because no starter has a default for it and a context runner does
     * not read {@code application.properties}; nothing is created there until {@code dataset_export}
     * runs, so a test that calls it sets its own. The IRIs are the ones of {@code application.properties}.
     *
     * @return a context runner over the daemon's wiring, to which a test adds its properties
     */
    public static ApplicationContextRunner contextRunner() {
        return withoutBackend()
                .withConfiguration(AutoConfigurations.of(Rdf4jStorageBackendAutoConfiguration.class));
    }

    /** @return the same wiring as if arknet-app had no storage backend among its dependencies */
    static ApplicationContextRunner withoutBackend() {
        return new ApplicationContextRunner()
                .withConfiguration(AutoConfigurations.of(ResourceStoreAutoConfiguration.class,
                        ResourceStoreRenderingAutoConfiguration.class, ResourceStoreDatasetAutoConfiguration.class))
                .withPropertyValues("arknet.export.dir=target/unused-export")
                .withPropertyValues(ArknetIris.properties())
                .withUserConfiguration(ArknetMcpConfiguration.class, ModelAnalysisConfiguration.class);
    }
}
