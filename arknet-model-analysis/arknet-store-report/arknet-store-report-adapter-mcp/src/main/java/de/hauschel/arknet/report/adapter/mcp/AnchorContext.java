// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package de.hauschel.arknet.report.adapter.mcp;

import java.util.Objects;

import org.springframework.ai.mcp.annotation.context.McpSyncRequestContext;

import io.modelcontextprotocol.common.McpTransportContext;

import io.kogn.resourceengine.mcpsupport.ProjectResolver;
import io.kogn.resourceengine.mcpsupport.ResolvedProject;

/**
 * Resolves the project an MCP tool call targets from its anchor: the explicit
 * {@code projectAnchor} argument if the caller supplied one, otherwise the anchor its transport
 * carried.
 */
final class AnchorContext {

    private AnchorContext() {
    }

    /**
     * <p><strong>An anchor, not an id.</strong> The argument is looked up like every other anchor
     * and rejected when it is not registered; a caller that names a plausible project id instead
     * does not read a stranger's model.</p>
     *
     * @param context       the per-call request context, may itself be {@code null}
     * @param projectAnchor the raw tool argument, may be {@code null} or blank
     * @param projects      the resolver that maps an anchor to its project
     * @return the resolved project, with its configured default display language
     * @throws io.kogn.resourceengine.mcpsupport.UnresolvedProjectAnchorException if neither path yielded a
     *                                                                   registered anchor
     */
    static ResolvedProject resolveResolvedProject(
            final McpSyncRequestContext context, final String projectAnchor, final ProjectResolver projects) {
        Objects.requireNonNull(projects, "projects");
        final String explicit = (projectAnchor == null || projectAnchor.isBlank()) ? null : projectAnchor;
        return projects.resolve(explicit != null ? explicit : contextAnchor(context));
    }

    /**
     * Extracts the calling client's project anchor from the per-call transport context.
     * Null-tolerant on every hop; a {@code null} result is a caller error at
     * {@link ProjectResolver}, never a route to a default.
     *
     * @param context the per-call request context, may itself be {@code null}
     * @return the anchor, or {@code null} if none was supplied
     */
    static String contextAnchor(final McpSyncRequestContext context) {
        if (context == null) {
            return null;
        }
        final McpTransportContext transport = context.transportContext();
        final Object anchor = transport == null ? null : transport.get(ProjectResolver.ANCHOR_KEY);
        return anchor == null ? null : anchor.toString();
    }
}
