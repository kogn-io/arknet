// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package de.hauschel.arknet.report.adapter.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.List;

import org.junit.jupiter.api.Test;

import jakarta.servlet.http.HttpServletRequest;

import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import io.modelcontextprotocol.server.transport.DefaultServerTransportSecurityValidator;

import de.hauschel.arknet.report.application.port.in.RenderStoreReport;
import de.hauschel.arknet.report.application.port.in.StoreReport;
import io.kogn.resourceengine.kernel.DatasetKey;
import io.kogn.resourceengine.mcpsupport.DatasetResolver;
import io.kogn.resourceengine.mcpsupport.ResolvedDataset;
import io.kogn.resourceengine.mcpsupport.UnresolvedDatasetAnchorException;

/**
 * Pins {@code GET /report} (issue #391): the loopback Host check the endpoint must not skip
 * (the same DNS-rebinding defense {@code AnchorHttpTransportConfiguration}
 * enforces for the MCP transport), and the fall-through to {@link RenderStoreReport} for a
 * request that passes it.
 */
class StoreReportControllerTest {

    private static final String ANCHOR = "/home/dev/projects/sample-project";
    private static final DatasetKey DATASET = new DatasetKey("sample-project");

    private final RenderStoreReport report = mock(RenderStoreReport.class);

    /** One registered anchor; a missing or any other anchor fails the way the registry does. */
    private static ResolvedDataset resolve(final String anchor) {
        if (ANCHOR.equals(anchor)) {
            return new ResolvedDataset(DATASET, null);
        }
        throw new UnresolvedDatasetAnchorException(anchor,
                anchor == null ? "no anchor was sent" : "no dataset registered for '" + anchor + "'");
    }

    /** The controller with the allowlist of the MCP transport: any port on 127.0.0.1 and localhost. */
    private StoreReportController controller() {
        final DatasetResolver datasets = StoreReportControllerTest::resolve;
        return new StoreReportController(report, datasets, DefaultServerTransportSecurityValidator.builder()
                .allowedHosts(List.of("127.0.0.1:*", "localhost:*")).build());
    }

    private static StoreReport pages(final String html, final String specification) {
        return new StoreReport(DATASET, "digest", html, () -> specification);
    }

    @Test
    void returnsTheRenderedHtmlForAnAllowedLoopbackHost() {
        when(report.render(DATASET, null)).thenReturn(pages("<!doctype html><html></html>", "spec"));
        final StoreReportController controller = controller();

        final ResponseEntity<String> response = controller.report(ANCHOR, requestWithHost("127.0.0.1:47331"));

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getBody()).isEqualTo("<!doctype html><html></html>");
    }

    @Test
    void acceptsTheLocalhostSpellingToo() {
        when(report.render(DATASET, null)).thenReturn(pages("<!doctype html><html></html>", "spec"));
        final StoreReportController controller = controller();

        final ResponseEntity<String> response = controller.report(ANCHOR, requestWithHost("localhost:47331"));

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
    }

    /**
     * The regression this test exists to prevent: a plain {@code @RestController} added beside
     * the MCP transport does not automatically inherit that transport's own
     * {@code DefaultServerTransportSecurityValidator} - without this check, a page a browser
     * rebinds to {@code evil.example.com} becomes same-origin with the daemon and could read the
     * whole dataset model. Rejected with 421, the same status the MCP transport's own validator
     * uses, and {@link RenderStoreReport} is never even asked to render.
     */
    @Test
    void rejectsAForeignHostHeaderBeforeRenderingAnything() {
        final StoreReportController controller = controller();

        final ResponseEntity<String> response =
                controller.report(ANCHOR, requestWithHost("evil.example.com:47331"));

        assertThat(response.getStatusCode().value()).isEqualTo(421);
        verifyNoInteractions(report);
    }

    /**
     * A request carrying no {@code Host} header at all - not the ordinary case for a real HTTP/1.1
     * client, but still a rejection rather than a silent pass-through, matching
     * {@code DefaultServerTransportSecurityValidator}'s own "missing Host is invalid" rule.
     */
    @Test
    void rejectsAMissingHostHeader() {
        final StoreReportController controller = controller();

        final ResponseEntity<String> response = controller.report(ANCHOR, requestWithHost(null));

        assertThat(response.getStatusCode().value()).isEqualTo(421);
        verifyNoInteractions(report);
    }

    /**
     * No anchor at all - the expected first contact for a browser opening {@code /report} cold -
     * gets a remedy a browser user can actually act on (add the query parameter), not {@code
     * unresolved.getMessage()} verbatim: that message is composed for MCP tool callers and names
     * {@code dataset_list}/{@code dataset_add}, tools unreachable from a browser tab (issue #391
     * review follow-up).
     */
    @Test
    void reportsAMissingAnchorAsABadRequestTellingTheBrowserToAddTheQueryParameter() {
        final StoreReportController controller = controller();

        final ResponseEntity<String> response = controller.report(null, requestWithHost("127.0.0.1:47331"));

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(response.getBody()).contains("?datasetAnchor=");
        assertThat(response.getBody()).doesNotContain("no anchor was sent");
    }

    /**
     * An anchor nobody registered - the caller did send something, unlike the case above - names
     * that anchor back in the response rather than reading as if nothing had arrived, the same
     * distinction {@code RegisteredAnchorDatasetResolver} draws between its two remedy messages.
     */
    @Test
    void reportsAnUnregisteredAnchorAsABadRequestNamingTheAnchor() {
        final StoreReportController controller = controller();

        final String unregistered = "/home/dev/projects/unregistered";
        final ResponseEntity<String> response = controller.report(unregistered, requestWithHost("127.0.0.1:47331"));

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(response.getBody()).contains(unregistered).contains("?datasetAnchor=");
    }

    /**
     * The happy path proven through actual Spring MVC dispatch rather than a direct method call -
     * exercising the {@code @GetMapping}/{@code produces} routing and the query-parameter binding
     * the unit tests above never touch (issue #391 review follow-up).
     */
    @Test
    void dispatchesGetReportThroughRealSpringMvcRoutingAndReturnsTheHtmlBody() throws Exception {
        when(report.render(DATASET, null)).thenReturn(pages("<!doctype html><html></html>", "spec"));
        final MockMvc mockMvc = MockMvcBuilders.standaloneSetup(controller()).build();

        mockMvc.perform(get("/report").param("datasetAnchor", ANCHOR).header("Host", "127.0.0.1:47331"))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(MediaType.TEXT_HTML))
                .andExpect(content().string("<!doctype html><html></html>"));
    }

    /**
     * The same rejection {@link #rejectsAForeignHostHeaderBeforeRenderingAnything()} pins via a
     * direct method call, now proven through real Spring MVC dispatch - the actual route the DNS
     * rebinding defense has to survive in production, not a hand-stubbed {@link
     * HttpServletRequest}.
     */
    @Test
    void dispatchesRejectsAForeignHostHeaderThroughRealSpringMvcRouting() throws Exception {
        final MockMvc mockMvc = MockMvcBuilders.standaloneSetup(controller()).build();

        mockMvc.perform(get("/report").param("datasetAnchor", ANCHOR).header("Host", "evil.example.com:47331"))
                .andExpect(status().is(421));

        verifyNoInteractions(report);
    }

    /**
     * Documents a quirk real dispatch surfaced that the direct-call tests above could not: an
     * {@code Accept: application/json} request is rejected with 406 by Spring's content
     * negotiation - matching this endpoint's {@code produces = TEXT_HTML_VALUE} - BEFORE the
     * controller method, and therefore the Host check inside it, ever runs. A malicious {@code
     * Host} header combined with this {@code Accept} header therefore gets 406 instead of the 421
     * the Host check would otherwise return. Not a data leak - 406 carries no report content, and
     * {@code report} is never invoked either way - but a silent bypass of the documented 421
     * path for this one request shape, pinned here so a future change is not surprised by it
     * (issue #391 review follow-up).
     */
    @Test
    void dispatchesAnAcceptJsonRequestGets406BeforeTheHostCheckEvenWithAForeignHost() throws Exception {
        final MockMvc mockMvc = MockMvcBuilders.standaloneSetup(controller()).build();

        mockMvc.perform(get("/report").param("datasetAnchor", ANCHOR)
                        .header("Host", "evil.example.com:47331")
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isNotAcceptable());

        verifyNoInteractions(report);
    }

    @Test
    void dispatchesGetSpecificationThroughRealSpringMvcRoutingAndReturnsTheHtmlBody() throws Exception {
        when(report.render(DATASET, null)).thenReturn(pages("report", "<!doctype html><html>spec</html>"));
        final MockMvc mockMvc = MockMvcBuilders.standaloneSetup(controller()).build();

        mockMvc.perform(get("/specification").param("datasetAnchor", ANCHOR).header("Host", "127.0.0.1:47331"))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(MediaType.TEXT_HTML))
                .andExpect(content().string("<!doctype html><html>spec</html>"));
    }

    @Test
    void specificationRejectsAForeignHostHeaderBeforeRenderingAnything() throws Exception {
        final MockMvc mockMvc = MockMvcBuilders.standaloneSetup(controller()).build();

        mockMvc.perform(get("/specification").param("datasetAnchor", ANCHOR)
                        .header("Host", "evil.example.com:47331"))
                .andExpect(status().is(421));

        verifyNoInteractions(report);
    }

    @Test
    void specificationAnswers400WithTheBrowserRemedyForAnUnregisteredAnchor() throws Exception {
        final MockMvc mockMvc = MockMvcBuilders.standaloneSetup(controller()).build();

        mockMvc.perform(get("/specification").param("datasetAnchor", "/unknown")
                        .header("Host", "127.0.0.1:47331"))
                .andExpect(status().isBadRequest())
                .andExpect(content().string(org.hamcrest.Matchers.containsString("/unknown")));
    }

    private static HttpServletRequest requestWithHost(final String host) {
        final HttpServletRequest request = mock(HttpServletRequest.class);
        when(request.getHeader("Host")).thenReturn(host);
        return request;
    }
}
