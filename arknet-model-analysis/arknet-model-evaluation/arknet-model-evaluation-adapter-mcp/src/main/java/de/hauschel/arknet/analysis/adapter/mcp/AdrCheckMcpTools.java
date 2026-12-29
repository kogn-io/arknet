// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package de.hauschel.arknet.analysis.adapter.mcp;

import java.util.Objects;

import org.springframework.ai.mcp.annotation.McpTool;
import org.springframework.ai.mcp.annotation.McpToolParam;
import org.springframework.ai.mcp.annotation.context.McpSyncRequestContext;

import io.modelcontextprotocol.common.McpTransportContext;

import de.hauschel.arknet.analysis.application.port.in.CheckDecisionRecords;
import io.kogn.resourceengine.kernel.DisplayLocale;
import io.kogn.resourceengine.mcpsupport.ProjectResolver;
import io.kogn.resourceengine.mcpsupport.ResolvedProject;
import io.kogn.resourceengine.mcpsupport.ToolParameterDescriptions;

/**
 * Driving adapter of the model-analysis hexagon for {@code adr_check} (kogn-io/arknet#387), the
 * non-blocking consistency and quality pass over a whole project's decisions.
 *
 * <p><strong>Nothing here writes.</strong> No status is set, no record is touched, nothing is
 * refused. A finding is something to read; what follows from it stays with the user, which is also
 * why the tool is declared {@code readOnlyHint}. The presentation lives in
 * {@link AdrCheckRenderer}.</p>
 */
public final class AdrCheckMcpTools {

    private final CheckDecisionRecords checkDecisionRecords;
    private final ProjectResolver projects;
    private final DisplayLocale displayLocale;
    private final AdrCheckRenderer renderer = new AdrCheckRenderer();

    /**
     * @param checkDecisionRecords in-port backing {@code adr_check}
     * @param projects             resolves each call's target project from its anchor
     * @param displayLocale        the daemon's display preference, overridden per call by the
     *                             explicit {@code displayLocale} argument or else the project's own
     *                             default language
     */
    public AdrCheckMcpTools(final CheckDecisionRecords checkDecisionRecords, final ProjectResolver projects,
            final DisplayLocale displayLocale) {
        this.checkDecisionRecords = Objects.requireNonNull(checkDecisionRecords, "checkDecisionRecords");
        this.projects = Objects.requireNonNull(projects, "projects");
        this.displayLocale = Objects.requireNonNull(displayLocale, "displayLocale");
    }

    @McpTool(name = "adr_check", description = "Check every recorded architecture decision of this "
            + "project for what a machine can decide, and report it in two separated classes. Facts: "
            + "a decision date on a decision that has not been taken, no consequence or no considered "
            + "option recorded, an option space with nothing CHOSEN on a decision that was taken, a "
            + "decision that addresses no requirement and affects no bounded context, and an ADR-n "
            + "named in the prose that this project does not hold or that no "
            + "supersedes/supersededBy/relatedTo edge backs. Suspicions, each a hint and not a "
            + "defect: tracker references (#123), address and port literals, status prose ('today', "
            + "'currently', 'not yet') in the decision or a consequence, and two decisions with "
            + "near-identical titles. Reads only - "
            + "it changes nothing, sets no status and refuses nothing. What it cannot decide is named "
            + "in its own output and stays with the reviewer.",
            annotations = @McpTool.McpAnnotations(readOnlyHint = true))
    public String check(
            final McpSyncRequestContext context,
            @McpToolParam(description = "BCP-47 language tag choosing which candidate of a "
                    + "multilingual field is checked; falls back to the project's configured default "
                    + "language. A pattern present only in a variant this run did not read is not "
                    + "found - check the other language separately.", required = false)
            final String displayLocale,
            @McpToolParam(description = ToolParameterDescriptions.PROJECT_ANCHOR_DESCRIPTION, required = false)
            final String projectAnchor) {
        final ResolvedProject project = resolveProject(context, projectAnchor);
        return renderer.render(checkDecisionRecords.check(project.id(), effectiveLocale(project, displayLocale)));
    }

    /**
     * The explicit argument if the caller gave a non-blank one, otherwise the project's own default
     * language, otherwise the daemon's display preference unchanged.
     */
    private DisplayLocale effectiveLocale(final ResolvedProject project, final String explicit) {
        final String requested = explicit != null && !explicit.isBlank() ? explicit : project.defaultLanguage();
        return displayLocale.withRequestedOverride(requested);
    }

    /** Null-tolerant on every hop, the same shape every driving adapter carries. */
    private static String contextAnchor(final McpSyncRequestContext context) {
        if (context == null) {
            return null;
        }
        final McpTransportContext transport = context.transportContext();
        final Object anchor = transport == null ? null : transport.get(ProjectResolver.ANCHOR_KEY);
        return anchor == null ? null : anchor.toString();
    }

    /** The explicit {@code projectAnchor} argument first, the transport's anchor second. */
    private ResolvedProject resolveProject(final McpSyncRequestContext context, final String projectAnchor) {
        final String explicit = projectAnchor == null || projectAnchor.isBlank() ? null : projectAnchor;
        return projects.resolve(explicit != null ? explicit : contextAnchor(context));
    }
}
