// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package de.hauschel.arknet.mcp;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Map;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.ConfigDataApplicationContextInitializer;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.core.env.StandardEnvironment;
import org.springframework.core.env.SystemEnvironmentPropertySource;

/**
 * Pins where an installation without any configuration of its own keeps its store and its exports.
 * The resource store starters have no default for either directory, so {@code application.properties}
 * is the only thing between an existing installation and a failed start or an empty store. The Docker
 * image moves both onto its mounted volumes with environment variables, whose names Spring derives
 * from the property names.
 *
 * <p>Loads only the real {@code application.properties}: no beans, and nothing is created in the home
 * directory.</p>
 */
class StoreLocationPropertiesTest {

    @Test
    void anUnconfiguredDaemonKeepsStoreAndExportsInTheHomeDirectory() {
        contextRunner(Map.of())
                .withSystemProperties("user.home=/home/somebody")
                .run(context -> {
                    assertThat(context.getEnvironment().getProperty("arknet.rdf.storage"))
                            .isEqualTo("/home/somebody/.arknet/rdf");
                    assertThat(context.getEnvironment().getProperty("arknet.export.dir"))
                            .isEqualTo("/home/somebody/.arknet/export");
                });
    }

    @Test
    void theEnvironmentVariablesOfTheDockerImageOverrideBothLocations() {
        contextRunner(Map.of("ARKNET_RDF_STORAGE", "/data/rdf", "ARKNET_EXPORT_DIR", "/data/export"))
                .run(context -> {
                    assertThat(context.getEnvironment().getProperty("arknet.rdf.storage")).isEqualTo("/data/rdf");
                    assertThat(context.getEnvironment().getProperty("arknet.export.dir")).isEqualTo("/data/export");
                });
    }

    /** Reads {@code application.properties} under exactly these environment variables, not the machine's own. */
    private static ApplicationContextRunner contextRunner(final Map<String, Object> environmentVariables) {
        String source = StandardEnvironment.SYSTEM_ENVIRONMENT_PROPERTY_SOURCE_NAME;
        return new ApplicationContextRunner()
                .withInitializer(context -> context.getEnvironment().getPropertySources()
                        .replace(source, new SystemEnvironmentPropertySource(source, environmentVariables)))
                .withInitializer(new ConfigDataApplicationContextInitializer());
    }
}
