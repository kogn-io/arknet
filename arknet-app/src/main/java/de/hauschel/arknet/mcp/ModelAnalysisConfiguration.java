// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package de.hauschel.arknet.mcp;

import java.nio.file.Path;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import de.hauschel.arknet.analysis.adapter.kogniordf.KognioRdfDecisionRecords;
import de.hauschel.arknet.analysis.adapter.kogniordf.KognioRdfModelSnapshots;
import de.hauschel.arknet.analysis.adapter.kogniordf.KognioRdfResourceHandleLookup;
import de.hauschel.arknet.analysis.adapter.mcp.AdrCheckMcpTools;
import de.hauschel.arknet.analysis.adapter.mcp.StoreCheckMcpTools;
import de.hauschel.arknet.analysis.adapter.mcp.TraceabilityMcpTools;
import de.hauschel.arknet.analysis.application.DecisionRecordCheckService;
import de.hauschel.arknet.analysis.application.ModelAnalysisService;
import de.hauschel.arknet.analysis.application.port.out.DecisionRecords;
import de.hauschel.arknet.analysis.application.port.out.ModelSnapshots;
import de.hauschel.arknet.analysis.application.port.out.ResourceHandleLookup;
import de.hauschel.arknet.report.adapter.kogniordf.KognioRdfStoreSnapshots;
import de.hauschel.arknet.report.adapter.mcp.StoreReportTools;
import de.hauschel.arknet.report.adapter.resourceaccess.ResourceAccessModelSections;
import de.hauschel.arknet.report.adapter.web.StoreReportController;
import de.hauschel.arknet.report.application.StoreReportService;
import de.hauschel.arknet.report.application.port.in.RenderStoreReport;
import de.hauschel.arknet.report.application.port.out.DatasetLabels.DatasetLabel;
import io.kogn.resourceengine.dataset.application.DatasetService;
import io.kogn.resourceengine.kernel.DisplayLocale;
import io.kogn.resourceengine.mcpsupport.DatasetResolver;
import io.kogn.resourceengine.persistence.HandleResolver;
import io.kogn.resourceengine.persistence.Prefixes;
import io.kogn.resourceengine.persistence.StoreReader;
import io.kogn.resourceengine.resource.rendering.application.port.in.ListResources;

/**
 * Bean wiring of model analysis (BC-6) inside the arknet daemon: the model evaluation
 * ({@code store_check}, {@code adr_check} and the traceability tools) and the store report
 * ({@code store_overview}, {@code /report}, {@code /specification}).
 *
 * <p>Kept apart from the resource store so that the resource store starters boot without any
 * module of model analysis. It stays in the composition root because it wires across contexts:
 * the store report reads its model sections through generic resource access
 * ({@link ResourceAccessModelSections}) and the registered label of a dataset through the dataset
 * registry ({@link DatasetService}), and only the composition root may name both. Every bean it
 * builds on - {@link StoreReader}, {@link Prefixes}, {@link DatasetResolver}, {@link DisplayLocale},
 * {@link ListResources} - comes from the resource store starters or, where the daemon replaces a
 * default, from {@link ArknetMcpConfiguration}.</p>
 */
@Configuration(proxyBeanMethods = false)
public class ModelAnalysisConfiguration {

    /**
     * The store report (BC-6, the second component of model analysis): the digest, the HTML report
     * and the specification of a dataset. Its model sections come from generic resource access -
     * {@link ResourceAccessModelSections} reads every model resource type through
     * {@link ListResources} and maps it onto the cards; the snapshot behind the digest and the raw
     * view is the generic {@code SELECT ?s ?p ?o} of {@link StoreReader}.
     *
     * <p>The registered label of the dataset is read through {@code datasetService} as
     * {@link io.kogn.resourceengine.dataset.application.port.in.FindDataset}: the dataset registry is a
     * neighbour context the report names no module of, so the lookup is wired here, as the
     * report's {@code DatasetLabels} out-port.</p>
     */
    @Bean
    RenderStoreReport storeReport(
            final StoreReader storeReader, final ListResources resourceLister, final DatasetService datasetService,
            final Prefixes prefixes, final DisplayLocale displayLocale) {
        return new StoreReportService(
                new KognioRdfStoreSnapshots(storeReader),
                new ResourceAccessModelSections(resourceLister),
                datasetKey -> datasetService.findById(datasetKey)
                        .map(dataset -> new DatasetLabel(dataset.label(), dataset.description())),
                prefixes, displayLocale);
    }

    /**
     * The read-only store overview ({@code store_overview}): returns the digest and writes the HTML
     * report and the specification into {@code arknet.report.dir} (default: the working
     * directory). {@code arknet.report.host-dir} is the host-reachable equivalent of that
     * directory when it is a container-internal mount point the calling agent cannot reach
     * directly; unset on the non-containerized path, where {@code fallbackReportDir} is already
     * host-reachable.
     */
    @Bean
    StoreReportTools storeReportTools(
            final RenderStoreReport storeReport, final DatasetResolver datasetResolver,
            @Value("${arknet.report.dir:${user.dir}}") final Path fallbackReportDir,
            @Value("${arknet.report.host-dir:#{null}}") final Path reportHostDir) {
        return new StoreReportTools(storeReport, datasetResolver, fallbackReportDir, reportHostDir);
    }

    /**
     * The browser-reachable pages of the same report: {@code GET /report?datasetAnchor=...} and
     * {@code GET /specification?datasetAnchor=...} return them directly as the HTTP response
     * (issue #391), guarded by the same loopback allowlist as the MCP transport
     * ({@link LoopbackHostSecurity}).
     */
    @Bean
    StoreReportController storeReportController(final RenderStoreReport storeReport,
            final DatasetResolver datasetResolver) {
        return new StoreReportController(storeReport, datasetResolver, LoopbackHostSecurity.hostValidator());
    }

    /**
     * The out-adapters of the model-analysis hexagon (ADR-54): both serve their out-port out of
     * the very same {@link StoreReader}/{@link Prefixes} beans the resource
     * store's own type-agnostic tools use, rather than opening a second read path over the same
     * dataset. That the component reads every other context over its published language and
     * names no module of it is what makes it a bounded context of its own; the architecture
     * rules pin it.
     */
    @Bean
    ModelSnapshots modelSnapshots(final StoreReader storeReader) {
        return new KognioRdfModelSnapshots(storeReader);
    }

    @Bean
    ResourceHandleLookup resourceHandleLookup(final StoreReader storeReader, final Prefixes prefixes) {
        return new KognioRdfResourceHandleLookup(new HandleResolver(storeReader, prefixes));
    }

    /** The application service behind the five traceability tools and {@code store_check}. */
    @Bean
    ModelAnalysisService modelAnalysisService(
            final ModelSnapshots modelSnapshots, final ResourceHandleLookup resourceHandleLookup) {
        return new ModelAnalysisService(modelSnapshots, resourceHandleLookup);
    }

    /**
     * The checking tool over the whole model ({@code store_check}, kogn-io/arknet#412), driving adapter of the
     * model-analysis hexagon. Takes a {@link DisplayLocale} only for ORPHAN (kogn-io/arknet#473):
     * LANGUAGE, ROLE_TERM_DUPLICATE and STEP_ACCEPTANCE stay on the raw snapshot, since a language
     * check that resolved each field to one display language would only ever see the language it
     * resolved to, which is precisely the language it must not assume - but ORPHAN's text-mention
     * matching needs the very same dataset-language merge {@code trace_matrix} already applies.
     */
    @Bean
    StoreCheckMcpTools storeCheckMcpTools(
            final ModelAnalysisService modelAnalysisService, final Prefixes prefixes,
            final DatasetResolver datasetResolver, final DisplayLocale displayLocale) {
        return new StoreCheckMcpTools(modelAnalysisService, modelAnalysisService, prefixes, datasetResolver,
                displayLocale);
    }

    /**
     * The out-adapter that reads the recorded decisions for {@code adr_check}: the decision
     * context's published language, read from the same {@link StoreReader} the snapshot adapter
     * above reads (ADR-54).
     */
    @Bean
    DecisionRecords decisionRecords(final StoreReader storeReader) {
        return new KognioRdfDecisionRecords(storeReader);
    }

    /** The application service behind {@code adr_check} (kogn-io/arknet#387). */
    @Bean
    DecisionRecordCheckService decisionRecordCheckService(final DecisionRecords decisionRecords) {
        return new DecisionRecordCheckService(decisionRecords);
    }

    /**
     * The check of the decision corpus ({@code adr_check}), driving adapter of the model-analysis
     * hexagon. It reads one language variant per field: the caller's, else the dataset's default,
     * else the daemon's {@link DisplayLocale}.
     */
    @Bean
    AdrCheckMcpTools adrCheckMcpTools(
            final DecisionRecordCheckService decisionRecordCheckService, final DatasetResolver datasetResolver,
            final DisplayLocale displayLocale) {
        return new AdrCheckMcpTools(decisionRecordCheckService, datasetResolver, displayLocale);
    }

    /**
     * The five traceability reporting tools ({@code trace_matrix}, the deprecated {@code
     * orphan_check} alias for {@code store_check ORPHAN} (kogn-io/arknet#473), {@code
     * impact_analysis}, {@code role_usecase_matrix}, {@code term_cooccurrence}), driving
     * adapter of the same hexagon: one graph read per call, five questions asked of it.
     */
    @Bean
    TraceabilityMcpTools traceabilityMcpTools(
            final ModelAnalysisService modelAnalysisService, final Prefixes prefixes,
            final DatasetResolver datasetResolver, final DisplayLocale displayLocale) {
        return new TraceabilityMcpTools(modelAnalysisService, modelAnalysisService, prefixes,
                datasetResolver, displayLocale);
    }
}
