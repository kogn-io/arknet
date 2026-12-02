// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package de.hauschel.arknet.mcp;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.function.BiConsumer;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.mock.web.MockHttpServletRequest;

import de.hauschel.arknet.prj.application.ProjectService;
import de.hauschel.arknet.prj.domain.Anchor;
import de.hauschel.arknet.prj.domain.AnchorType;
import de.hauschel.arknet.report.adapter.web.StoreReportController;

/**
 * {@code GET /report} and {@code GET /specification} through the {@link StoreReportController} bean of
 * {@link ArknetMcpConfiguration}: the controller the composition root wires answers a foreign
 * {@code Host} with 421 and serves a loopback one. The controller takes its {@code Host}/{@code Origin}
 * check as a constructor argument, so its own tests run against a validator they build themselves;
 * only this test sees the one the root hands it, {@link LoopbackHostSecurity#hostValidator()}, and
 * with it the defense against DNS rebinding the pages rely on.
 */
class StoreReportControllerWiringTest {

    private static final String FOREIGN_HOST = "evil.example.com:47331";
    private static final String LOOPBACK_HOST = "127.0.0.1:47331";
    private static final int MISDIRECTED_REQUEST = 421;

    @TempDir
    Path storageDir;

    @TempDir
    Path workspace;

    private final ApplicationContextRunner contextRunner = new ApplicationContextRunner()
            .withUserConfiguration(ArknetMcpConfiguration.class);

    @Test
    void theWiredControllerRejectsAForeignHostOnBothPages() {
        onWiredController((controller, anchor) -> {
            // when
            ResponseEntity<String> report = controller.report(anchor, requestWithHost(FOREIGN_HOST));
            ResponseEntity<String> specification = controller.specification(anchor, requestWithHost(FOREIGN_HOST));

            // then
            assertThat(report.getStatusCode().value()).isEqualTo(MISDIRECTED_REQUEST);
            assertThat(specification.getStatusCode().value()).isEqualTo(MISDIRECTED_REQUEST);
        });
    }

    @Test
    void theWiredControllerServesALoopbackHost() {
        onWiredController((controller, anchor) -> {
            // when
            ResponseEntity<String> report = controller.report(anchor, requestWithHost(LOOPBACK_HOST));
            ResponseEntity<String> specification = controller.specification(anchor, requestWithHost(LOOPBACK_HOST));

            // then
            assertThat(report.getStatusCode()).isEqualTo(HttpStatus.OK);
            assertThat(report.getBody()).startsWith("<!doctype html>");
            assertThat(specification.getStatusCode()).isEqualTo(HttpStatus.OK);
            assertThat(specification.getBody()).startsWith("<!doctype html>");
        });
    }

    private void onWiredController(final BiConsumer<StoreReportController, String> body) {
        contextRunner
                .withPropertyValues("arknet.rdf.storage=" + storageDir,
                        "arknet.report.dir=" + workspace.resolve("reports"))
                .run(context -> {
                    assertThat(context).hasNotFailed();
                    body.accept(context.getBean(StoreReportController.class),
                            registered(context.getBean(ProjectService.class)));
                });
    }

    private String registered(final ProjectService projects) throws IOException {
        Path checkout = Files.createDirectories(workspace.resolve("report-wiring"));
        projects.register("report-wiring", new Anchor(checkout.toString(), AnchorType.PATH), null, null, "en", null);
        return checkout.toString();
    }

    private static MockHttpServletRequest requestWithHost(final String host) {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/report");
        request.addHeader("Host", host);
        return request;
    }
}
