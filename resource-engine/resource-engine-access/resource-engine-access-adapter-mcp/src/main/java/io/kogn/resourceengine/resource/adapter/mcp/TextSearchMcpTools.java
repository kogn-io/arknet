// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package io.kogn.resourceengine.resource.adapter.mcp;

import java.util.Objects;

import org.springframework.ai.mcp.annotation.McpTool;
import org.springframework.ai.mcp.annotation.McpToolParam;
import org.springframework.ai.mcp.annotation.context.McpSyncRequestContext;

import io.kogn.resourceengine.mcpsupport.DatasetResolver;
import io.kogn.resourceengine.mcpsupport.ResolvedDataset;
import io.kogn.resourceengine.mcpsupport.ToolParameterDescriptions;
import io.kogn.resourceengine.resource.rendering.application.port.in.FindText;

/**
 * The MCP search tool of generic resource access: {@code text_search} finds a text in every literal
 * of a dataset and names the resource each match belongs to.
 *
 * <p>It renders what {@link FindText} returns and names no resource type. It writes
 * nothing.</p>
 */
public final class TextSearchMcpTools {

    private final FindText finder;
    private final DatasetResolver datasets;

    /**
     * Creates the tool.
     *
     * @param finder   the search in-port
     * @param datasets resolves each call's target dataset from its anchor
     */
    public TextSearchMcpTools(final FindText finder, final DatasetResolver datasets) {
        this.finder = Objects.requireNonNull(finder, "finder");
        this.datasets = Objects.requireNonNull(datasets, "datasets");
    }

    /**
     * Searches a dataset's literals.
     *
     * @param context       the request context carrying the anchor and the user
     * @param query         the substring to find
     * @param type          a resource class by prefixed name or label, blank for every resource
     * @param datasetAnchor an explicit anchor overriding the context's
     * @return the matches grouped by resource
     */
    @McpTool(name = "text_search", description = "Free-text search over every literal of this "
            + "dataset - every field, every language tag, substring match, case-insensitive. "
            + "Finds a mention that no edge records: a resource that names another only in its "
            + "text is found here, although following edges would never reach it. Each hit names the resource it was found under as the handle "
            + "resource_get reads (its business code; the IRI if more than one resource carries "
            + "that code; a prefixed name or the IRI if it has none), the matched field, and a "
            + "short snippet. A node no resource owns shows as stored, a blank node as _:..., "
            + "which is no handle resource_get accepts. A "
            + "hit on a child that a resource owns is reported under its owning resource instead, "
            + "with the field it was reached through. Hits are "
            + "grouped by resource; at most " + FindText.LIMIT + " matches are shown and the rest "
            + "is counted, never cut silently - narrow the query or pass a type. Empty query is "
            + "rejected.",
            annotations = @McpTool.McpAnnotations(readOnlyHint = true))
    public String textSearch(
            final McpSyncRequestContext context,
            @McpToolParam(description = "The substring to search for. Case-insensitive, matched "
                    + "against every literal regardless of language tag. Must not be blank.")
            final String query,
            @McpToolParam(description = "Optional: only matches in resources of this resource class, as "
                    + "prefixed name or label (describe lists them); omit for every resource",
                    required = false)
            final String type,
            @McpToolParam(description = ToolParameterDescriptions.DATASET_ANCHOR_DESCRIPTION, required = false)
            final String datasetAnchor) {
        ResolvedDataset dataset = DatasetAnchors.resolve(datasets, context, datasetAnchor);
        return TextSearchRenderer.render(finder.find(dataset.id(), CallingUser.of(context), query, type));
    }
}
