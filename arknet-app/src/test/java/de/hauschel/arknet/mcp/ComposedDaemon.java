// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package de.hauschel.arknet.mcp;

import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

import de.hauschel.arknet.resourcestore.ResourceStoreAutoConfiguration;

/**
 * The bean wiring of the daemon as {@link ArknetMcpApplication} composes it: the resource store
 * starter's auto-configuration, the daemon's own {@link ArknetMcpConfiguration} replacing the
 * starter's defaults, and {@link ModelAnalysisConfiguration}. Without the Spring AI MCP server
 * auto-configuration and its HTTP transport, which the context-runner tests leave out.
 */
public final class ComposedDaemon {

    private ComposedDaemon() {
    }

    /** @return a context runner over the daemon's wiring, to which a test adds its properties */
    public static ApplicationContextRunner contextRunner() {
        return new ApplicationContextRunner()
                .withConfiguration(AutoConfigurations.of(ResourceStoreAutoConfiguration.class))
                .withUserConfiguration(ArknetMcpConfiguration.class, ModelAnalysisConfiguration.class);
    }
}
