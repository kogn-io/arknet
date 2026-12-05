// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package de.hauschel.arknet.mcp.version;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Optional;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.ConfigDataApplicationContextInitializer;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.core.env.Environment;

/**
 * Pins the property chain behind the one {@link ServerVersion} the daemon names itself by (issue
 * #194): the MCP handshake, the export envelope and the suffix on a failed tool call all take the
 * {@link ServerVersion} bean, and that bean reads {@code arknet.version}.
 *
 * <p>The handshake is the consumer that could drift: Spring AI reads its own
 * {@code spring.ai.mcp.server.version} property unless the composition root sets the server info
 * from the bean. {@code application.properties} therefore sets no such property, and this test
 * keeps it that way; {@code ActorHeaderEndToEndTest} checks what the running handshake reports.</p>
 *
 * <p>Loads only the real {@code application.properties} through
 * {@link ConfigDataApplicationContextInitializer} - no beans, no web server, no
 * {@code @SpringBootTest} and therefore no context-cache entry.</p>
 */
class ServerVersionPropertyChainTest {

    private final ApplicationContextRunner contextRunner =
            new ApplicationContextRunner().withInitializer(new ConfigDataApplicationContextInitializer());

    @Test
    void theHandshakeVersionIsNoSecondPropertyBesideArknetVersion() {
        contextRunner.run(context ->
                assertThat(context.getEnvironment().getProperty("spring.ai.mcp.server.version")).isNull());
    }

    /**
     * With no {@code ARKNET_VERSION} baked in (the bare-jar and reactor case), the version is the
     * Maven {@code ${revision}} the {@code build-info} goal wrote - never blank, and never the
     * {@code unknown} placeholder as long as the module was actually built.
     */
    @Test
    void withoutAnImageVersionTheMavenBuildVersionWins() {
        contextRunner.run(context -> {
            final Environment environment = context.getEnvironment();
            final String buildVersion = environment.getProperty("build.version");

            assertThat(buildVersion)
                    .describedAs("build-info.properties must be on the test classpath - "
                            + "spring-boot-maven-plugin:build-info runs at generate-resources")
                    .isNotBlank();
            assertThat(environment.getProperty("arknet.version")).isEqualTo(buildVersion);
        });
    }

    /** An explicit image version overrides the jar's own, which is what the Docker build relies on. */
    @Test
    void anExplicitImageVersionOverridesTheBuildVersion() {
        contextRunner.withPropertyValues("ARKNET_VERSION=v9.9.9").run(context ->
                assertThat(context.getEnvironment().getProperty("arknet.version")).isEqualTo("v9.9.9"));
    }

    /**
     * A present but empty {@code ARKNET_VERSION} (a plain jar start with the variable set to
     * nothing) is a value to Spring, so {@code arknet.version} comes out empty. The bean turns it
     * into {@link ServerVersion#UNKNOWN}, and since every consumer takes the bean, none of them
     * reports an empty version.
     */
    @Test
    void anEmptyImageVersionIsReportedAsUnknown() {
        contextRunner.withPropertyValues("ARKNET_VERSION=").run(context -> {
            final String configured = context.getEnvironment().getProperty("arknet.version");

            assertThat(configured).isEmpty();
            assertThat(ServerVersion.of(configured, Optional.empty()).version()).isEqualTo(ServerVersion.UNKNOWN);
        });
    }
}
