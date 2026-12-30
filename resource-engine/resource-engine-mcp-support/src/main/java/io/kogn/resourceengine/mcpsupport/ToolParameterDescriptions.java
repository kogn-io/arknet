// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package io.kogn.resourceengine.mcpsupport;

/**
 * Short {@code @McpToolParam} description texts for the two parameters nearly every
 * {@code *McpTools} class repeats: {@code datasetAnchor} and {@code displayLocale}.
 *
 * <p>Before kogn-io/arknet#522 every adapter module carried its own copy of these texts, several
 * with slightly diverging wording ({@code "to check"} vs. {@code "to analyse"} vs.
 * {@code "to search"} the dataset) - and the inlined {@code datasetAnchor} description alone made
 * up 19.7% of the whole server's {@code tools/list} payload, because Spring AI inlines every
 * parameter schema per tool rather than sharing a {@code $ref}. Centralising the texts here,
 * in the support module every {@code *-adapter-mcp} module and {@code arknet-app} depend on,
 * removes the duplication. They are tool wording, not model vocabulary, which is why they sit
 * beside {@link DatasetResolver} rather than in the shared kernel.</p>
 *
 * <p>The texts are deliberately short - just enough to say <em>when</em> a caller sets the
 * parameter. The fuller explanation ({@code datasetAnchor} overriding the
 * {@code X-Arknet-Dataset-Anchor} header, the dataset-default fallback {@code displayLocale}
 * uses) lives once in {@code arknet-app}'s
 * {@code spring.ai.mcp.server.instructions}, not repeated on every tool; the full
 * {@code displayLocale} fallback chain is documented on
 * {@link io.kogn.resourceengine.kernel.DisplayLocale#select}.</p>
 */
public final class ToolParameterDescriptions {

    /** Description for the {@code datasetAnchor} parameter nearly every tool accepts. */
    public static final String DATASET_ANCHOR_DESCRIPTION =
            "Optional: dataset anchor override. Omit unless your client cannot send the request header.";

    /** Description for the {@code displayLocale} parameter a reading tool accepts. */
    public static final String DISPLAY_LOCALE_DESCRIPTION =
            "Optional: BCP-47 language tag to display this call's text in, overriding the dataset default.";

    private ToolParameterDescriptions() {
    }
}
