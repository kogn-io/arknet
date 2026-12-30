// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package de.hauschel.arknet.report.application;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import org.junit.jupiter.api.Test;

import de.hauschel.arknet.report.domain.Glossary;
import de.hauschel.arknet.report.domain.ModelCard;
import de.hauschel.arknet.report.domain.ModelSection;
import de.hauschel.arknet.report.domain.ReportSections;
import io.kogn.resourceengine.kernel.DatasetKey;
import io.kogn.resourceengine.kernel.ResourceId;

class ModelViewsTest {

    private static final DatasetKey DATASET = new DatasetKey("model-views-test");

    @Test
    void ordersTheSectionsFromStrategicToDetailedAndLeavesOutTheEmptyOnes() {
        final FakeModelSections sections = new FakeModelSections()
                .with("roles", "ROLE-1").with("contexts", "BC-1").with("decisions", "ADR-1")
                .with("requirements", "FR-1").with("use-cases", "UC-1").with("actors", "ACTOR-1")
                .terms(List.of(entry("TERM-1", "Order")));

        final ReportSections views = new ModelViews(sections).of(DATASET, "en");

        assertThat(views.failures()).isEmpty();
        assertThat(views.sections()).extracting(ModelSection::id)
                .containsExactly("contexts", "requirements", "use-cases", "decisions", "actors", "roles", "glossary");
    }

    @Test
    void readsTheGlossaryOnceAndHandsItToEverySectionInTheDatasetsLanguage() {
        final FakeModelSections sections = new FakeModelSections().terms(List.of(entry("TERM-1", "Order")));

        new ModelViews(sections).of(DATASET, "de");

        assertThat(sections.requestedLanguages).hasSize(8).containsOnly("de");
        assertThat(sections.glossaries).hasSize(7)
                .allSatisfy(glossary -> assertThat(glossary.terms()).extracting(Glossary.Entry::code)
                        .containsExactly("TERM-1"));
    }

    @Test
    void theGlossarySectionListsTheTermsByLabel() {
        final FakeModelSections sections = new FakeModelSections()
                .terms(List.of(entry("TERM-2", "Zebra"), entry("TERM-1", "apple")));

        final ModelSection glossary = new ModelViews(sections).of(DATASET, "en").sections().getFirst();

        assertThat(glossary.title()).isEqualTo("Glossary");
        assertThat(glossary.cards()).extracting(ModelCard::title).containsExactly("apple", "Zebra");
        assertThat(glossary.cards().getFirst().code()).isEqualTo("TERM-1");
    }

    @Test
    void dropsASectionThatCannotBeReadAndKeepsTheRest() {
        final FakeModelSections sections = new FakeModelSections()
                .with("requirements", "FR-1").failing("use-cases").with("actors", "ACTOR-1");

        final ReportSections views = new ModelViews(sections).of(DATASET, "en");

        assertThat(views.sections()).extracting(ModelSection::id).containsExactly("requirements", "actors");
        assertThat(views.failures()).containsExactly("Use Cases: could not be read (IllegalStateException:"
                + " use-cases is broken) - its resources appear under \"Other resources\" below.");
    }

    @Test
    void survivesAnUnreadableGlossaryAndSaysSo() {
        final FakeModelSections sections = new FakeModelSections().unreadableTerms().with("requirements", "FR-1");

        final ReportSections views = new ModelViews(sections).of(DATASET, "en");

        assertThat(views.sections()).extracting(ModelSection::id).containsExactly("requirements");
        assertThat(views.failures()).singleElement().asString()
                .startsWith("Glossary: could not be read (IllegalStateException: glossary is broken)")
                .contains("identities rather than labels");
        assertThat(sections.glossaries).allSatisfy(glossary -> assertThat(glossary.terms()).isEmpty());
    }

    private static Glossary.Entry entry(final String code, final String label) {
        return new Glossary.Entry(ResourceId.of("https://example.org/" + code), code, label, "About " + label + ".");
    }
}
