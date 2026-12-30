// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package de.hauschel.arknet.report.application;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.Test;

import de.hauschel.arknet.report.application.port.in.StoreReport;
import de.hauschel.arknet.report.application.port.out.DatasetLabels;
import de.hauschel.arknet.report.application.port.out.DatasetLabels.DatasetLabel;
import de.hauschel.arknet.report.application.port.out.StoreSnapshots;
import de.hauschel.arknet.report.domain.Glossary;
import de.hauschel.arknet.modelanalysis.ArkreqVocabulary;
import io.kogn.resourceengine.kernel.DatasetKey;
import io.kogn.resourceengine.kernel.DisplayLocale;
import io.kogn.resourceengine.kernel.ResourceId;
import io.kogn.resourceengine.persistence.Prefixes;
import io.kogn.resourceengine.persistence.RdfNode;
import io.kogn.resourceengine.persistence.StoreSnapshot;
import io.kogn.resourceengine.persistence.Triple;

class StoreReportServiceTest {

    private static final DatasetKey DATASET = new DatasetKey("sample-project");
    private static final String TERM = "https://w3id.org/arknet/id/store-report-test-term-1";
    private static final String RDF_TYPE = "http://www.w3.org/1999/02/22-rdf-syntax-ns#type";
    private static final String SKOS = "http://www.w3.org/2004/02/skos/core#";
    private static final String LANG_STRING = "http://www.w3.org/1999/02/22-rdf-syntax-ns#langString";

    private static final StoreSnapshot SNAPSHOT = StoreSnapshot.of("https://w3id.org/arknet/id/", List.of(
            new Triple(TERM, RDF_TYPE, new RdfNode.Resource(SKOS + "Concept")),
            new Triple(TERM, "http://purl.org/dc/terms/identifier",
                    new RdfNode.Literal("TERM-1", "http://www.w3.org/2001/XMLSchema#string", null)),
            new Triple(TERM, SKOS + "prefLabel", new RdfNode.Literal("Anmeldung", LANG_STRING, "de")),
            new Triple(TERM, SKOS + "prefLabel", new RdfNode.Literal("Login", LANG_STRING, "en"))));

    private final AtomicInteger snapshotReads = new AtomicInteger();
    private final StoreSnapshots snapshots = datasetKey -> {
        snapshotReads.incrementAndGet();
        return DATASET.equals(datasetKey) ? SNAPSHOT : StoreSnapshot.of("https://w3id.org/arknet/id/", List.of());
    };
    private static final DatasetLabels NO_LABELS = datasetKey -> Optional.empty();

    private StoreReportService service(final FakeModelSections sections, final DatasetLabels labels) {
        return new StoreReportService(snapshots, sections, labels, TestPrefixes.domain(), DisplayLocale.DEFAULT);
    }

    @Test
    void theDigestAndTheHtmlComeFromOneReadOfTheStore() {
        final StoreReport report = service(new FakeModelSections().with("requirements", "FR-1"), NO_LABELS)
                .render(DATASET, null);

        assertThat(report.datasetKey()).isEqualTo(DATASET);
        assertThat(report.digest()).contains("# Dataset sample-project --").contains("-> resource_get(\"TERM-1\")");
        assertThat(report.html()).startsWith("<!doctype html>").contains("arknet Store Report")
                .contains("id=\"sec-requirements\"").contains("FR-1");
        assertThat(report.specification().get()).startsWith("<!doctype html>").contains("</html>");
        assertThat(snapshotReads).hasValue(1);
    }

    /**
     * A dataset registered with a human-readable label shows it in both the digest and the HTML
     * header, with the raw id kept alongside rather than replaced.
     */
    @Test
    void namesTheRegisteredLabelInTheDigestAndTheHtmlHeader() {
        final DatasetLabels labels = datasetKey -> DATASET.equals(datasetKey)
                ? Optional.of(new DatasetLabel("arknet-demo", null)) : Optional.empty();

        final StoreReport report = service(new FakeModelSections(), labels).render(DATASET, null);

        assertThat(report.digest()).contains("# Dataset arknet-demo (id: sample-project) --");
        assertThat(report.html()).contains("<span class=\"ws\">dataset: arknet-demo (id: sample-project)</span>");
    }

    /**
     * Regression test for issue #276: the report honours the dataset's own default language rather
     * than the daemon's process-wide one - for the model sections it reads and for the language a
     * card shows first of the texts the store holds in several.
     */
    @Test
    void rendersInTheDatasetsOwnDefaultLanguageNotTheDaemons() {
        final FakeModelSections sections = new FakeModelSections().terms(List.of(
                new Glossary.Entry(ResourceId.of(TERM), "TERM-1", "Anmeldung", "Der Nachweis der Identitaet.")));

        final StoreReport report = service(sections, NO_LABELS).render(DATASET, "de");

        assertThat(sections.requestedLanguages).containsOnly("de");
        assertThat(report.html())
                .contains("<span class=\"lang-group\" data-default-lang=\"de\">")
                .contains("<span class=\"lang-variant\" data-lang=\"de\">Anmeldung</span>")
                .contains("<span class=\"lang-variant\" data-lang=\"en\" hidden>Login</span>");
    }

    /** The specification is rendered only when asked for, from the sections already read. */
    @Test
    void theSpecificationReusesTheSectionsTheReportRead() {
        final FakeModelSections sections = new FakeModelSections().with("requirements", "FR-1");
        final StoreReport report = service(sections, NO_LABELS).render(DATASET, null);
        final int reads = sections.requestedLanguages.size();

        report.specification().get();

        assertThat(sections.requestedLanguages).hasSize(reads);
    }

    /**
     * The coverage chapter is fed by the snapshot: a use case missing among the cards - the reading of
     * its section failed, or no card could be built of it - does not make its requirement look uncovered.
     */
    @Test
    void aUseCaseWithoutACardStillCoversItsRequirement() {
        final String covered = "https://w3id.org/arknet/id/fr-1";
        final String uncovered = "https://w3id.org/arknet/id/fr-2";
        final String useCase = "https://w3id.org/arknet/id/uc-1";
        final StoreSnapshot snapshot = StoreSnapshot.of("https://w3id.org/arknet/id/", List.of(
                new Triple(covered, RDF_TYPE, new RdfNode.Resource(ArkreqVocabulary.FUNCTIONAL_REQUIREMENT_TYPE)),
                new Triple(covered, ArkreqVocabulary.TITLE, new RdfNode.Literal("In a flow", LANG_STRING, "en")),
                new Triple(uncovered, RDF_TYPE, new RdfNode.Resource(ArkreqVocabulary.FUNCTIONAL_REQUIREMENT_TYPE)),
                new Triple(uncovered, ArkreqVocabulary.TITLE, new RdfNode.Literal("In no flow", LANG_STRING, "en")),
                new Triple(useCase, RDF_TYPE, new RdfNode.Resource(ArkreqVocabulary.USE_CASE_TYPE)),
                new Triple(useCase, ArkreqVocabulary.SATISFIES, new RdfNode.Resource(covered))));

        final String specification = new StoreReportService(datasetKey -> snapshot, new FakeModelSections(),
                NO_LABELS, TestPrefixes.domain(), DisplayLocale.DEFAULT).render(DATASET, "en").specification().get();

        assertThat(specification).contains("<tr><td>In no flow</td>").doesNotContain("In a flow")
                .doesNotContain("Processes without a requirement</h3>");
    }
}
