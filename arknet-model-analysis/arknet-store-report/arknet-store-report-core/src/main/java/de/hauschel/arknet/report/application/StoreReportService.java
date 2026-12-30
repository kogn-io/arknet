// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package de.hauschel.arknet.report.application;

import java.util.Objects;
import java.util.Optional;

import de.hauschel.arknet.report.application.port.in.RenderStoreReport;
import de.hauschel.arknet.report.application.port.in.StoreReport;
import de.hauschel.arknet.report.application.port.out.DatasetLabels;
import de.hauschel.arknet.report.application.port.out.DatasetLabels.DatasetLabel;
import de.hauschel.arknet.report.application.port.out.ModelSections;
import de.hauschel.arknet.report.application.port.out.StoreSnapshots;
import de.hauschel.arknet.report.domain.ReportSections;
import io.kogn.resourceengine.kernel.DatasetKey;
import io.kogn.resourceengine.kernel.DisplayLocale;
import io.kogn.resourceengine.persistence.Prefixes;
import io.kogn.resourceengine.persistence.StoreSnapshot;

/**
 * Renders the store report of a dataset from one read pass: the snapshot of every statement for
 * the digest, the raw view and the coverage chapter, the model sections for the cards of the HTML report and the
 * specification, and the registered label for the headers.
 *
 * <p><strong>Two audiences, two shapes.</strong> The digest - what an agent reads - is built from
 * the snapshot alone and stays domain-agnostic. The HTML report and the specification - what a
 * human reads - show the model as cards ({@link ModelViews}), with the snapshot as the safety net
 * for everything no section claims.</p>
 */
public final class StoreReportService implements RenderStoreReport {

    private final StoreSnapshots snapshots;
    private final ModelViews modelViews;
    private final DatasetLabels labels;
    private final DisplayLocale displayLocale;
    private final DigestRenderer digestRenderer;
    private final HtmlReportRenderer htmlRenderer;
    private final SpecificationRenderer specificationRenderer;

    /**
     * @param snapshots     reads the snapshot of a dataset's model
     * @param sections      reads the model sections of a dataset
     * @param labels        looks up a dataset's registered label for the headers
     * @param prefixes      the CURIE bindings the digest and the raw view name resources with
     * @param displayLocale the process-wide display language, merged per call with the dataset's own
     *                      default language - the same fallback chain the model analysis tools apply,
     *                      so the two agree on the label of the same term
     */
    public StoreReportService(
            final StoreSnapshots snapshots,
            final ModelSections sections,
            final DatasetLabels labels,
            final Prefixes prefixes,
            final DisplayLocale displayLocale) {
        this.snapshots = Objects.requireNonNull(snapshots, "snapshots");
        this.modelViews = new ModelViews(Objects.requireNonNull(sections, "sections"));
        this.labels = Objects.requireNonNull(labels, "labels");
        this.displayLocale = Objects.requireNonNull(displayLocale, "displayLocale");
        Objects.requireNonNull(prefixes, "prefixes");
        this.digestRenderer = new DigestRenderer(prefixes);
        this.htmlRenderer = new HtmlReportRenderer(prefixes);
        this.specificationRenderer = new SpecificationRenderer();
    }

    @Override
    public StoreReport render(final DatasetKey datasetKey, final String datasetLanguage) {
        Objects.requireNonNull(datasetKey, "datasetKey");
        final DisplayLocale effective = displayLocale.withRequestedOverride(datasetLanguage);
        final Optional<DatasetLabel> dataset = labels.find(datasetKey);
        final Optional<String> label = dataset.map(DatasetLabel::label);
        final Optional<String> description = dataset.map(DatasetLabel::description).filter(Objects::nonNull);

        final StoreSnapshot snapshot = snapshots.read(datasetKey);
        final String digest = digestRenderer.render(datasetKey, label, description, snapshot, effective);
        final ReportSections views = modelViews.of(datasetKey, datasetLanguage);
        final String html = htmlRenderer.render(datasetKey, label, description, snapshot, digest, views, effective);
        return new StoreReport(datasetKey, digest, html,
                () -> specificationRenderer.render(label, description, views,
                        CoverageGaps.of(snapshot, effective), effective));
    }
}
