// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package de.hauschel.arknet.report.application;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.Test;

import de.hauschel.arknet.report.application.port.in.StoreReport;
import de.hauschel.arknet.report.application.port.out.ProjectLabels;
import de.hauschel.arknet.report.application.port.out.ProjectLabels.ProjectLabel;
import de.hauschel.arknet.report.application.port.out.StoreSnapshots;
import de.hauschel.arknet.report.domain.Glossary;
import io.kogn.resourceengine.kernel.DisplayLocale;
import io.kogn.resourceengine.kernel.ProjectId;
import io.kogn.resourceengine.kernel.ResourceId;
import io.kogn.resourceengine.persistence.Prefixes;
import io.kogn.resourceengine.persistence.RdfNode;
import io.kogn.resourceengine.persistence.StoreSnapshot;
import io.kogn.resourceengine.persistence.Triple;

class StoreReportServiceTest {

    private static final ProjectId PROJECT = new ProjectId("sample-project");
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
    private final StoreSnapshots snapshots = projectId -> {
        snapshotReads.incrementAndGet();
        return PROJECT.equals(projectId) ? SNAPSHOT : StoreSnapshot.of("https://w3id.org/arknet/id/", List.of());
    };
    private static final ProjectLabels NO_LABELS = projectId -> Optional.empty();

    private StoreReportService service(final FakeModelSections sections, final ProjectLabels labels) {
        return new StoreReportService(snapshots, sections, labels, TestPrefixes.domain(), DisplayLocale.DEFAULT);
    }

    @Test
    void theDigestAndTheHtmlComeFromOneReadOfTheStore() {
        final StoreReport report = service(new FakeModelSections().with("requirements", "FR-1"), NO_LABELS)
                .render(PROJECT, null);

        assertThat(report.projectId()).isEqualTo(PROJECT);
        assertThat(report.digest()).contains("# Project sample-project --").contains("-> resource_get(\"TERM-1\")");
        assertThat(report.html()).startsWith("<!doctype html>").contains("arknet Store Report")
                .contains("id=\"sec-requirements\"").contains("FR-1");
        assertThat(report.specification().get()).startsWith("<!doctype html>").contains("</html>");
        assertThat(snapshotReads).hasValue(1);
    }

    /**
     * A project registered with a human-readable label shows it in both the digest and the HTML
     * header, with the raw id kept alongside rather than replaced.
     */
    @Test
    void namesTheRegisteredLabelInTheDigestAndTheHtmlHeader() {
        final ProjectLabels labels = projectId -> PROJECT.equals(projectId)
                ? Optional.of(new ProjectLabel("arknet-demo", null)) : Optional.empty();

        final StoreReport report = service(new FakeModelSections(), labels).render(PROJECT, null);

        assertThat(report.digest()).contains("# Project arknet-demo (id: sample-project) --");
        assertThat(report.html()).contains("<span class=\"ws\">project: arknet-demo (id: sample-project)</span>");
    }

    /**
     * Regression test for issue #276: the report honours the project's own default language rather
     * than the daemon's process-wide one - for the model sections it reads and for the language a
     * card shows first of the texts the store holds in several.
     */
    @Test
    void rendersInTheProjectsOwnDefaultLanguageNotTheDaemons() {
        final FakeModelSections sections = new FakeModelSections().terms(List.of(
                new Glossary.Entry(ResourceId.of(TERM), "TERM-1", "Anmeldung", "Der Nachweis der Identitaet.")));

        final StoreReport report = service(sections, NO_LABELS).render(PROJECT, "de");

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
        final StoreReport report = service(sections, NO_LABELS).render(PROJECT, null);
        final int reads = sections.requestedLanguages.size();

        report.specification().get();

        assertThat(sections.requestedLanguages).hasSize(reads);
    }
}
