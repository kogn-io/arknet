// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package de.hauschel.arknet.mcp;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.ConfigDataApplicationContextInitializer;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

/**
 * Pins where an installation without any configuration of its own keeps its store and its exports.
 * The resource store starters have no default for either directory, so {@code application.properties}
 * is the only thing between an existing installation and a failed start or an empty store.
 *
 * <p>Loads only the real {@code application.properties}: no beans, and nothing is created in the home
 * directory.</p>
 */
class StoreLocationPropertiesTest {

    @Test
    void anUnconfiguredDaemonKeepsStoreAndExportsInTheHomeDirectory() {
        new ApplicationContextRunner()
                .withInitializer(new ConfigDataApplicationContextInitializer())
                .withSystemProperties("user.home=/home/somebody")
                .run(context -> {
                    assertThat(context.getEnvironment().getProperty("arknet.rdf.storage"))
                            .isEqualTo("/home/somebody/.arknet/rdf");
                    assertThat(context.getEnvironment().getProperty("arknet.export.dir"))
                            .isEqualTo("/home/somebody/.arknet/export");
                });
    }
}
