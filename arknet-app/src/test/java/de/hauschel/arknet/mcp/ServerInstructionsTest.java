// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package de.hauschel.arknet.mcp;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.ConfigDataApplicationContextInitializer;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

/**
 * Pins what the server instructions of the application tell an agent about tools that cannot say it
 * themselves: the description of {@code text_search} belongs to the generic resource core, which
 * names no tool of the model analysis.
 *
 * <p>Loads only the real {@code application.properties}, without beans or web server.</p>
 */
class ServerInstructionsTest {

    private final ApplicationContextRunner contextRunner =
            new ApplicationContextRunner().withInitializer(new ConfigDataApplicationContextInitializer());

    @Test
    void theInstructionsSayThatTextSearchSeesMentionsImpactAnalysisCannot() {
        contextRunner.run(context -> {
            final String instructions =
                    context.getEnvironment().getProperty("spring.ai.mcp.server.instructions");

            // a sentence ends at a single period, not at the "..." of an elided list
            assertThat(instructions.split("(?<=[^.]\\.)\\s+"))
                    .anySatisfy(sentence -> assertThat(sentence).contains("impact_analysis", "text_search"));
        });
    }
}
