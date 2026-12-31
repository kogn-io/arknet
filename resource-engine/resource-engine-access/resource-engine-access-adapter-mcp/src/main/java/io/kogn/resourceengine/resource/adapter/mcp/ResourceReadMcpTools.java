// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package io.kogn.resourceengine.resource.adapter.mcp;

import java.util.List;
import java.util.Objects;
import java.util.regex.MatchResult;
import java.util.regex.Pattern;

import org.springframework.ai.mcp.annotation.McpTool;
import org.springframework.ai.mcp.annotation.McpToolParam;
import org.springframework.ai.mcp.annotation.context.McpSyncRequestContext;

import io.kogn.resourceengine.mcpsupport.DatasetResolver;
import io.kogn.resourceengine.mcpsupport.ResolvedDataset;
import io.kogn.resourceengine.mcpsupport.ToolParameterDescriptions;
import io.kogn.resourceengine.resource.rendering.application.port.in.ReadResources;
import io.kogn.resourceengine.resource.rendering.application.port.in.ResourceHistory;

/**
 * The MCP read tools of generic resource access: {@code resource_get} reads one or more resources
 * by handle, {@code resource_history} the history of one (ADR-60).
 *
 * <p>Both render what the in-ports return and name no resource type: the fields, their order, the
 * owned children, the labels, the inverse fields and the merged inverse and symmetric edges come from
 * the shapes and the ontology through {@link ReadResources} and {@link ResourceHistory}.</p>
 *
 * <p>They write nothing.</p>
 */
public final class ResourceReadMcpTools {

    /** The most handles one {@code resource_get} call reads. */
    static final int MAX_HANDLES = 50;

    /**
     * One handle: an IRI in angle brackets; an IRI without them, which a comma ends only where white
     * space, the end or the next IRI follows; or anything else up to a comma or white space. The
     * possessive quantifiers keep the matching linear and free of recursion, however many commas follow.
     */
    private static final Pattern HANDLE = Pattern.compile(
            "<https://[^<>\\s]+>|https://[^,\\s]+(?:,++(?!<?https://|\\s|$)[^,\\s]+)*+|[^,\\s]+");

    private final ReadResources reader;
    private final ResourceHistory histories;
    private final DatasetResolver datasets;

    /**
     * Creates the tools.
     *
     * @param reader    the reading in-port
     * @param histories the history in-port
     * @param datasets  resolves each call's target dataset from its anchor
     */
    public ResourceReadMcpTools(final ReadResources reader, final ResourceHistory histories,
            final DatasetResolver datasets) {
        this.reader = Objects.requireNonNull(reader, "reader");
        this.histories = Objects.requireNonNull(histories, "histories");
        this.datasets = Objects.requireNonNull(datasets, "datasets");
    }

    /**
     * Reads one or more resources by handle.
     *
     * @param context       the request context carrying the anchor and the user
     * @param id            one or more handles, separated by commas or white space; an IRI may carry commas, so
     *                      only white space, or a comma before the next IRI, ends one without angle brackets
     * @param displayLocale the display language, blank for the dataset's default
     * @param allLanguages  whether a multilingual field shows every language instead of one
     * @param datasetAnchor an explicit anchor overriding the context's
     * @return the rendered resources
     */
    @McpTool(name = "resource_get",
            description = "Read one or more resources of any type in one call, rendered from their shapes:"
                    + " a heading with business code, type and label, the status, when the resource was"
                    + " created and last changed, its fields in the order describe lists them, the children"
                    + " it owns in their order with their own fields, every edge as the target's business"
                    + " code and label, statements outside the shapes, and the incoming edges grouped by"
                    + " property with the code and label of the resource they come from. An incoming edge"
                    + " whose property carries an inverse label in the ontology is a field of its own,"
                    + " named ^ and the property, right after that property's own field; other inverse and"
                    + " symmetric edges the ontology declares are merged into one field. A multilingual"
                    + " field shows one value in the display language, marked [fallback: tag] when it is"
                    + " not in that language. A deleted resource - or a code it kept, like ITEM-12 - answers"
                    + " with when it was deleted and the fields of its last version. A handle is a business"
                    + " code (ITEM-1), a full IRI, or a prefixed name over the prefixes describe lists; a"
                    + " handle that names nothing answers NOT FOUND with the reason and does not fail the"
                    + " others. Up to " + MAX_HANDLES + " handles per call.",
            annotations = @McpTool.McpAnnotations(readOnlyHint = true))
    public String resourceGet(
            final McpSyncRequestContext context,
            @McpToolParam(description = "One or more resource handles, separated by commas or spaces: business"
                    + " code (ITEM-1), full IRI, or prefixed name; at most " + MAX_HANDLES + ". An IRI may"
                    + " contain commas: angle brackets around it always delimit it exactly; a space after it is"
                    + " enough unless it ends in a comma or contains ,https://")
            final String id,
            @McpToolParam(description = ToolParameterDescriptions.DISPLAY_LOCALE_DESCRIPTION, required = false)
            final String displayLocale,
            @McpToolParam(description = "Optional: true shows every language of a multilingual field instead"
                    + " of one value in the display language", required = false)
            final Boolean allLanguages,
            @McpToolParam(description = ToolParameterDescriptions.DATASET_ANCHOR_DESCRIPTION, required = false)
            final String datasetAnchor) {
        List<String> handles = handles(id);
        ResolvedDataset dataset = DatasetAnchors.resolve(datasets, context, datasetAnchor);
        return ReadingRenderer.readings(reader.read(dataset.id(), CallingUser.of(context), handles,
                locale(displayLocale, dataset), Boolean.TRUE.equals(allLanguages)));
    }

    /**
     * Reads the history of one resource.
     *
     * @param context       the request context carrying the anchor and the user
     * @param id            the handle
     * @param displayLocale the display language of a deleted resource's last version
     * @param datasetAnchor an explicit anchor overriding the context's
     * @return the rendered history
     */
    @McpTool(name = "resource_history",
            description = "History of ONE resource of any type: its publish state, when it was created and"
                    + " last changed, and every entry the versioning recorded for it, oldest first - a"
                    + " publish naming a content-addressed version, or the tombstone of a delete. Each entry"
                    + " names the actor its write named as creator (\"actor not given\" if none) and its"
                    + " comment in quotes; a write through submit records its client software there. Both are"
                    + " self-reported, not verified. A deleted"
                    + " resource (or a code it kept, like ITEM-12) shows when it was deleted and the fields"
                    + " of its last version; for a deletion from before versioning only that it was deleted,"
                    + " with no entries. Every write publishes a version at once; there is no separate"
                    + " publish step. A resource written past the tools has an empty history - not an"
                    + " error. The handle is a business code (ITEM-1), a full IRI, or a prefixed name over"
                    + " the prefixes describe lists.",
            annotations = @McpTool.McpAnnotations(readOnlyHint = true))
    public String resourceHistory(
            final McpSyncRequestContext context,
            @McpToolParam(description = "Resource handle: business code (ITEM-1), full IRI, or prefixed name")
            final String id,
            @McpToolParam(description = ToolParameterDescriptions.DISPLAY_LOCALE_DESCRIPTION, required = false)
            final String displayLocale,
            @McpToolParam(description = ToolParameterDescriptions.DATASET_ANCHOR_DESCRIPTION, required = false)
            final String datasetAnchor) {
        ResolvedDataset dataset = DatasetAnchors.resolve(datasets, context, datasetAnchor);
        return ReadingRenderer.history(histories.history(dataset.id(), CallingUser.of(context),
                id == null ? "" : id, locale(displayLocale, dataset)));
    }

    /**
     * Splits the {@code id} argument into handles. A create may choose an IRI with a comma, so a comma
     * inside an IRI belongs to it.
     *
     * @param id the argument
     * @return the handles, in their order
     * @throws IllegalArgumentException if it names no handle or more than {@value #MAX_HANDLES}
     */
    static List<String> handles(final String id) {
        List<String> handles = id == null ? List.of()
                : HANDLE.matcher(id).results().map(MatchResult::group).toList();
        if (handles.isEmpty()) {
            throw new IllegalArgumentException("Pass at least one handle: a business code such as ITEM-1, a full IRI"
                    + " or a prefixed name.");
        }
        if (handles.size() > MAX_HANDLES) {
            throw new IllegalArgumentException("At most " + MAX_HANDLES + " handles per call, got " + handles.size()
                    + "; split the handles over several calls.");
        }
        return handles;
    }

    static String locale(final String displayLocale, final ResolvedDataset dataset) {
        return displayLocale != null && !displayLocale.isBlank() ? displayLocale : dataset.defaultLanguage();
    }
}
