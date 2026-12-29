// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package de.hauschel.arknet.report.adapter.web;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Function;

import jakarta.servlet.http.HttpServletRequest;

import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import io.modelcontextprotocol.server.transport.ServerTransportSecurityException;
import io.modelcontextprotocol.server.transport.ServerTransportSecurityValidator;

import de.hauschel.arknet.report.application.port.in.RenderStoreReport;
import de.hauschel.arknet.report.application.port.in.StoreReport;
import io.kogn.resourceengine.mcpsupport.ProjectResolver;
import io.kogn.resourceengine.mcpsupport.ResolvedProject;
import io.kogn.resourceengine.mcpsupport.UnresolvedProjectAnchorException;

/**
 * A second, browser-reachable way to fetch the very same self-contained HTML report
 * {@code store_overview} renders (issue #391): {@code GET /report} returns it directly as the
 * response body, instead of a filesystem path a human has to open by hand ({@code file://...}),
 * and {@code GET /specification} does the same for the specification page. Both render through
 * the same {@link RenderStoreReport} the tool uses, and neither writes a file: a GET a person
 * triggers by navigating to a URL should not have the side effect of a file write.
 *
 * <p><strong>Project selection.</strong> A browser navigating to a plain URL cannot set the
 * {@code X-Arknet-Project-Anchor} header every MCP tool call carries
 * ({@code AnchorHttpTransportConfiguration}), so this endpoint takes the project's anchor as a
 * query parameter instead - the same anchor a client registers via {@code project_add}/
 * {@code project_adopt}, resolved through the identical {@link
 * io.kogn.resourceengine.mcpsupport.ProjectResolver} every tool call uses. There is no transport-context
 * anchor to fall back to here, unlike the MCP tools' optional {@code projectAnchor} parameter.</p>
 *
 * <p><strong>Same loopback boundary as the MCP endpoint.</strong> Spring AI
 * MCP's DNS-rebinding defense lives on the {@code WebMvcStreamableServerTransportProvider} bean
 * alone; a plain {@code @RestController} added beside it would not inherit that protection and
 * would hand a rebound page a readable copy of the whole project model. This endpoint therefore
 * validates the request's {@code Host}/{@code Origin} headers itself, with the validator the
 * composition root builds from the transport's own allowlist rather than a second, independently
 * maintained copy of it.</p>
 */
@RestController
public final class StoreReportController {

    private final RenderStoreReport report;
    private final ProjectResolver projects;
    private final ServerTransportSecurityValidator hostValidator;

    /**
     * @param report        renders the pages of a project
     * @param projects      resolves the {@code projectAnchor} query parameter to its project
     * @param hostValidator the {@code Host}/{@code Origin} check of the MCP transport
     */
    public StoreReportController(final RenderStoreReport report, final ProjectResolver projects,
            final ServerTransportSecurityValidator hostValidator) {
        this.report = Objects.requireNonNull(report, "report");
        this.projects = Objects.requireNonNull(projects, "projects");
        this.hostValidator = Objects.requireNonNull(hostValidator, "hostValidator");
    }

    @GetMapping(value = "/report", produces = MediaType.TEXT_HTML_VALUE)
    public ResponseEntity<String> report(
            @RequestParam(name = "projectAnchor", required = false) final String projectAnchor,
            final HttpServletRequest request) {
        return serve("/report", projectAnchor, request, StoreReport::html);
    }

    /**
     * The business-reader specification of the same project ({@code GET /specification}), with
     * the same project selection and loopback boundary as {@link #report}.
     */
    @GetMapping(value = "/specification", produces = MediaType.TEXT_HTML_VALUE)
    public ResponseEntity<String> specification(
            @RequestParam(name = "projectAnchor", required = false) final String projectAnchor,
            final HttpServletRequest request) {
        return serve("/specification", projectAnchor, request,
                rendered -> rendered.specification().get());
    }

    private ResponseEntity<String> serve(
            final String endpoint, final String projectAnchor, final HttpServletRequest request,
            final Function<StoreReport, String> page) {
        try {
            hostValidator.validateHeaders(headersOf(request));
        } catch (final ServerTransportSecurityException rejected) {
            return textResponse(HttpStatus.valueOf(rejected.getStatusCode()), rejected.getMessage());
        }
        try {
            return ResponseEntity.ok(page.apply(render(projectAnchor)));
        } catch (final UnresolvedProjectAnchorException unresolved) {
            return textResponse(HttpStatus.BAD_REQUEST, browserRemedyFor(endpoint, unresolved));
        }
    }

    /**
     * Resolves {@code projectAnchor} the way {@code store_overview}'s explicit parameter is resolved,
     * minus the transport-context fallback: a plain HTTP GET carries no
     * {@code X-Arknet-Project-Anchor} header, so the query parameter is the only way a browser
     * names its project.
     *
     * @throws UnresolvedProjectAnchorException if {@code projectAnchor} is blank or unregistered
     */
    private StoreReport render(final String projectAnchor) {
        final ResolvedProject resolved =
                projects.resolve(projectAnchor == null || projectAnchor.isBlank() ? null : projectAnchor);
        return report.render(resolved.id(), resolved.defaultLanguage());
    }

    /**
     * A browser-actionable remedy for {@link UnresolvedProjectAnchorException}, deliberately not
     * {@code unresolved.getMessage()}: that message is composed by {@code
     * RegisteredAnchorProjectResolver} for MCP tool callers and names {@code project_list}/
     * {@code project_add}/{@code project_adopt} - tools a browser opening this URL cannot invoke
     * without an agent, exactly the audience this endpoint exists for (issue #391 review
     * follow-up). {@link UnresolvedProjectAnchorException#anchor()} tells the two cases apart the
     * same way the kernel exception's javadoc does: {@code null} for a call that carried no anchor
     * at all, a value for one nobody registered.
     */
    private static String browserRemedyFor(final String endpoint, final UnresolvedProjectAnchorException unresolved) {
        return unresolved.anchor() == null
                ? "GET " + endpoint + " needs a registered project - add ?projectAnchor=<anchor> to the URL. "
                        + "An MCP client can see the registered anchors via the project_list tool."
                : "No project is registered for anchor '" + unresolved.anchor() + "'. Check the "
                        + "?projectAnchor=<anchor> value in the URL, or ask an MCP client to register "
                        + "it via project_add or project_adopt.";
    }

    private static ResponseEntity<String> textResponse(final HttpStatus status, final String message) {
        return ResponseEntity.status(status).contentType(MediaType.TEXT_PLAIN).body(message);
    }

    /** Lifts just the two headers {@link ServerTransportSecurityValidator} cares about. */
    private static Map<String, List<String>> headersOf(final HttpServletRequest request) {
        final Map<String, List<String>> headers = new LinkedHashMap<>();
        final String host = request.getHeader("Host");
        if (host != null) {
            headers.put("Host", List.of(host));
        }
        final String origin = request.getHeader("Origin");
        if (origin != null) {
            headers.put("Origin", List.of(origin));
        }
        return headers;
    }
}
