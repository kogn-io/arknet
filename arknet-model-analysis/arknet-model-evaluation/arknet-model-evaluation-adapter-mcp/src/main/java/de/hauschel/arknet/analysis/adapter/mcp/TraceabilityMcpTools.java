// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package de.hauschel.arknet.analysis.adapter.mcp;

import java.util.Objects;

import org.springframework.ai.mcp.annotation.McpTool;
import org.springframework.ai.mcp.annotation.McpToolParam;
import org.springframework.ai.mcp.annotation.context.McpSyncRequestContext;

import io.modelcontextprotocol.common.McpTransportContext;

import de.hauschel.arknet.analysis.application.port.in.ReadTraceabilityGraph;
import de.hauschel.arknet.analysis.application.port.in.ResolveResourceHandle;
import de.hauschel.arknet.analysis.domain.OrphanCheck;
import de.hauschel.arknet.analysis.domain.TraceabilityGraph;
import io.kogn.resourceengine.kernel.DisplayLocale;
import io.kogn.resourceengine.mcpsupport.DatasetResolver;
import io.kogn.resourceengine.mcpsupport.ResolvedDataset;
import io.kogn.resourceengine.mcpsupport.ToolParameterDescriptions;
import io.kogn.resourceengine.persistence.Prefixes;

/**
 * Read-only traceability reporting tools exposed over MCP: {@code trace_matrix}, the deprecated
 * {@code orphan_check} alias (kogn-io/arknet#473 folded its check into {@code store_check
 * ORPHAN}; this class keeps the alias, rendered through the very same {@link StoreCheckRenderer}),
 * {@code impact_analysis}, {@code role_usecase_matrix} (ADR-37/kogn-io/arknet#405
 * Part C, formerly {@code actor_usecase_matrix}) and {@code
 * term_cooccurrence} (issue #108, raw strategic-design read tools - no bounded-context
 * clustering or verdict, just the data for a human or agent to draw that boundary).
 *
 * <p>This is the driving adapter of the model-analysis hexagon (ADR-54): it reads nothing
 * itself, but calls {@link ReadTraceabilityGraph} and {@link ResolveResourceHandle}, which the
 * component's own store adapter serves over the published language of every other context. It
 * differs from {@code store_overview} (which stays in the composition root as its type-agnostic
 * exception, ADR-55) and from {@code resource_get} (component resource-engine-access) by
 * traversing a graph rather than digesting a snapshot or fetching single resources. Query logic and rendering live in the isolated,
 * unit-testable {@link TraceabilityGraph}/{@link TraceabilityRenderer}; this class only
 * orchestrates them and declares the {@code @McpTool} surface.</p>
 */
public final class TraceabilityMcpTools {

    private final ReadTraceabilityGraph graphs;
    private final ResolveResourceHandle handles;
    private final TraceabilityRenderer renderer;
    private final StoreCheckRenderer storeCheckRenderer;
    private final DatasetResolver datasets;
    private final DisplayLocale displayLocale;

    /**
     * @param graphs        the in-port that reads the traced model of one dataset
     * @param handles       the in-port that resolves a caller's resource handle
     * @param prefixes      the CURIE / IRI resolver
     * @param datasets      resolves each call's target dataset from its anchor
     * @param displayLocale the process-wide display-language fallback, shared with {@code
     *                      store_overview}'s read path (issue #141) - this class merges the
     *                      resolved dataset's own default language into it per call before
     *                      reading labels ({@link #readGraph}, issue #274), the same merge {@code
     *                      store_overview}/{@code resource_get} apply since issue #276, so the two
     *                      no longer disagree on a term's label for a dataset whose configured
     *                      default differs from this daemon's
     */
    public TraceabilityMcpTools(
            final ReadTraceabilityGraph graphs, final ResolveResourceHandle handles,
            final Prefixes prefixes, final DatasetResolver datasets,
            final DisplayLocale displayLocale) {
        this.graphs = Objects.requireNonNull(graphs, "graphs");
        this.handles = Objects.requireNonNull(handles, "handles");
        Objects.requireNonNull(prefixes, "prefixes");
        this.renderer = new TraceabilityRenderer(prefixes);
        this.storeCheckRenderer = new StoreCheckRenderer(prefixes);
        this.datasets = Objects.requireNonNull(datasets, "datasets");
        this.displayLocale = Objects.requireNonNull(displayLocale, "displayLocale");
    }

    @McpTool(name = "trace_matrix",
            description = "Traceability matrix: for every requirement (FR and NFR) in the dataset, which"
                    + " glossary terms it uses (arkreq:usesTerm) and which use case(s) realise it (via their"
                    + " step flow's arkreq:realises). One block per requirement, headed by its business"
                    + " code and title, codes not IRIs. Reports edges only, not whether a listed term or use"
                    + " case covers the requirement's content; the output says so. On a large dataset the"
                    + " term lists are about half of the answer: withTerms=false drops them when only the"
                    + " realising use cases matter.",
            annotations = @McpTool.McpAnnotations(readOnlyHint = true))
    public String traceMatrix(
            final McpSyncRequestContext context,
            @McpToolParam(description = "Whether each requirement lists the glossary terms it uses. false"
                    + " leaves out those lines and says so in the output; the realising use cases stay."
                    + " Default true.", required = false)
            final Boolean withTerms,
            @McpToolParam(description = ToolParameterDescriptions.DATASET_ANCHOR_DESCRIPTION, required = false)
            final String datasetAnchor) {
        final ResolvedDataset dataset = resolveDataset(context, datasetAnchor);
        return renderer.traceMatrix(dataset.id(), readGraph(dataset), !Boolean.FALSE.equals(withTerms));
    }

    @McpTool(name = "orphan_check",
            description = "Deprecated: use store_check with checks=[ORPHAN]. Kept as an alias so existing"
                    + " callers keep working; will be removed in a future release. Finds orphaned artifacts:"
                    + " requirements no use case satisfies (oslc_rm:satisfies) or realises (arkreq:realises), glossary terms never referenced (neither used by a"
                    + " requirement, a use case or an architecture decision (arkarch:usesTerm), a bounded"
                    + " context's ubiquitous language or delimited term, nor another term's skos:broader or skos:related),"
                    + " mentions"
                    + " without a backing edge - a requirement's, use case's, bounded context's or architecture"
                    + " decision's text naming a term without the matching"
                    + " usesTerm/primaryRole/supportingRole/ubiquitousLanguageTerm/delimitsTerm edge - and constraints no"
                    + " requirement or use case is bound by via constrainedBy; mentions only in an acceptance"
                    + " criterion or next to a covering reference are listed as uncounted hints. Same answer"
                    + " store_check returns"
                    + " for checks=[ORPHAN], plus this notice.",
            annotations = @McpTool.McpAnnotations(readOnlyHint = true))
    public String orphanCheck(
            final McpSyncRequestContext context,
            @McpToolParam(description = ToolParameterDescriptions.DATASET_ANCHOR_DESCRIPTION, required = false)
            final String datasetAnchor) {
        final ResolvedDataset dataset = resolveDataset(context, datasetAnchor);
        final OrphanCheck.Result result = OrphanCheck.run(readGraph(dataset));
        return storeCheckRenderer.orphanSection(result)
                + "\n\nDeprecated: use store_check with checks=[ORPHAN] instead of orphan_check; this tool"
                + " will be removed in a future release.";
    }

    @McpTool(name = "impact_analysis",
            description = "What is transitively affected if the given resource changes: follows"
                    + " arkreq:usesTerm/primaryRole/supportingRole/realises, oslc_rm:constrainedBy,"
                    + " arkddd:ubiquitousLanguageTerm/delimitsTerm/upstream/downstream and"
                    + " arkarch:addressesRequirement/affectsContext/usesTerm backwards (who references this)"
                    + " and arkarch:supersededBy forwards (from a superseded decision to its"
                    + " successor) to every reachable requirement, term, use case, constraint,"
                    + " bounded context, context relationship or architecture decision. The id is a CURIE"
                    + " (e.g. req:FR-1) or a full IRI; as a convenience a bare business id (e.g. FR-1) is"
                    + " resolved via dcterms:identifier.",
            annotations = @McpTool.McpAnnotations(readOnlyHint = true))
    public String impactAnalysis(
            final McpSyncRequestContext context,
            @McpToolParam(description = "Resource handle: CURIE (req:FR-1), full IRI, or bare id (FR-1)")
            final String id,
            @McpToolParam(description = "true: only direct (one-hop) dependents instead of the full"
                    + " transitive closure. Default false.", required = false)
            final Boolean directOnly,
            @McpToolParam(description = ToolParameterDescriptions.DATASET_ANCHOR_DESCRIPTION, required = false)
            final String datasetAnchor) {
        final ResolvedDataset dataset = resolveDataset(context, datasetAnchor);
        final String targetIri = handles.resolve(dataset.id(), id);
        return renderer.impactAnalysis(dataset.id(), readGraph(dataset), targetIri,
                Boolean.TRUE.equals(directOnly));
    }

    @McpTool(name = "role_usecase_matrix",
            description = "Raw bipartite view of role/use-case involvement: for every role, which use"
                    + " case(s) reference it via arkreq:primaryRole/supportingRole; for every use case, its"
                    + " full role set; for every actor, which role(s) occupy it via arkact:filledBy. No"
                    + " clustering, no bounded-context judgement - a shared role across"
                    + " many use cases does not by itself mean they belong to the same context."
                    + " (ADR-37/kogn-io/arknet#405 Part C, formerly actor_usecase_matrix.)",
            annotations = @McpTool.McpAnnotations(readOnlyHint = true))
    public String roleUseCaseMatrix(
            final McpSyncRequestContext context,
            @McpToolParam(description = ToolParameterDescriptions.DATASET_ANCHOR_DESCRIPTION, required = false)
            final String datasetAnchor) {
        final ResolvedDataset dataset = resolveDataset(context, datasetAnchor);
        return renderer.roleUseCaseMatrix(dataset.id(), readGraph(dataset));
    }

    @McpTool(name = "term_cooccurrence",
            description = "Which glossary terms are named together in the same requirement or use-case"
                    + " text - literal text co-occurrence only (whole-word, a hyphen is part of the word, a capitalised"
                    + " single-word term is case-aware in German-tagged text), not a model-edge comparison. Raw data for"
                    + " deciding whether two contexts use the same term the same way or a homonym with two"
                    + " meanings; draws no conclusion itself.",
            annotations = @McpTool.McpAnnotations(readOnlyHint = true))
    public String termCooccurrence(
            final McpSyncRequestContext context,
            @McpToolParam(description = ToolParameterDescriptions.DATASET_ANCHOR_DESCRIPTION, required = false)
            final String datasetAnchor) {
        final ResolvedDataset dataset = resolveDataset(context, datasetAnchor);
        return renderer.termCooccurrence(dataset.id(), readGraph(dataset));
    }

    /**
     * Reads the graph for {@code dataset}, resolving labels under the requesting dataset's own
     * configured default language rather than this class's process-wide, per-daemon {@link
     * #displayLocale} - the same merge the generic read tools apply (issue #274). Without this, a dataset
     * whose default language differs from the daemon's ({@code arknet.locale.requested}, "en"
     * unless configured) would have its multi-language terms/requirements matched against the
     * wrong language variant throughout {@code orphan_check}/{@code trace_matrix}/{@code
     * term_cooccurrence} - a label mismatch, not a missing edge, silently read as "no mention
     * here".
     */
    private TraceabilityGraph readGraph(final ResolvedDataset dataset) {
        final DisplayLocale effective = displayLocale.withRequestedOverride(dataset.defaultLanguage());
        return graphs.read(dataset.id(), effective);
    }

    /**
     * Extracts the calling client's dataset anchor from the per-call transport context.
     * Null-tolerant on every hop; a {@code null} result is a caller error at {@link
     * DatasetResolver}, never a route to a default - the same shape every driving adapter of a
     * bounded context carries.
     */
    private static String contextAnchor(final McpSyncRequestContext context) {
        if (context == null) {
            return null;
        }
        final McpTransportContext transport = context.transportContext();
        final Object anchor = transport == null ? null : transport.get(DatasetResolver.ANCHOR_KEY);
        return anchor == null ? null : anchor.toString();
    }

    /**
     * Resolves the dataset a call targets: the explicit {@code datasetAnchor} argument if the
     * caller supplied one, otherwise the anchor its transport carried. Both delivery paths are
     * open to every MCP client.
     */
    private ResolvedDataset resolveDataset(final McpSyncRequestContext context, final String datasetAnchor) {
        final String explicit = datasetAnchor == null || datasetAnchor.isBlank() ? null : datasetAnchor;
        return datasets.resolve(explicit != null ? explicit : contextAnchor(context));
    }
}
