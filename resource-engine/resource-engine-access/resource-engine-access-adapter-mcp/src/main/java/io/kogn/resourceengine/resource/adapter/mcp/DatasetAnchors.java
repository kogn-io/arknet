// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package io.kogn.resourceengine.resource.adapter.mcp;

import org.springframework.ai.mcp.annotation.context.McpSyncRequestContext;

import io.modelcontextprotocol.common.McpTransportContext;

import io.kogn.resourceengine.mcpsupport.DatasetResolver;
import io.kogn.resourceengine.mcpsupport.ResolvedDataset;

/** Resolves the dataset of a tool call from its explicit anchor or the anchor its transport carries. */
final class DatasetAnchors {

    private DatasetAnchors() {
    }

    /**
     * Resolves the dataset of a call.
     *
     * @param datasets      the resolver
     * @param context       the request context carrying the transport's anchor, may be {@code null}
     * @param datasetAnchor an explicit anchor overriding the context's, blank for none
     * @return the dataset
     */
    static ResolvedDataset resolve(final DatasetResolver datasets, final McpSyncRequestContext context,
            final String datasetAnchor) {
        String explicit = datasetAnchor == null || datasetAnchor.isBlank() ? null : datasetAnchor;
        return datasets.resolve(explicit != null ? explicit : contextAnchor(context));
    }

    private static String contextAnchor(final McpSyncRequestContext context) {
        if (context == null) {
            return null;
        }
        McpTransportContext transport = context.transportContext();
        Object anchor = transport == null ? null : transport.get(DatasetResolver.ANCHOR_KEY);
        return anchor == null ? null : anchor.toString();
    }
}
