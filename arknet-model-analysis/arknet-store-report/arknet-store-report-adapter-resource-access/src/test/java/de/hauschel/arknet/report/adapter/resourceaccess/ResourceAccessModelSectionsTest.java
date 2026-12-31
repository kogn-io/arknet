// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package de.hauschel.arknet.report.adapter.resourceaccess;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import org.junit.jupiter.api.Test;

import de.hauschel.arknet.modelanalysis.ArkactVocabulary;
import de.hauschel.arknet.modelanalysis.ArkreqVocabulary;
import de.hauschel.arknet.report.application.ModelViews;
import de.hauschel.arknet.report.domain.ModelCard;
import de.hauschel.arknet.report.domain.ModelSection;
import de.hauschel.arknet.report.domain.ReportSections;
import io.kogn.resourceengine.kernel.DatasetKey;
import io.kogn.resourceengine.permission.User;
import io.kogn.resourceengine.resource.rendering.application.port.in.ListResources;
import io.kogn.resourceengine.resource.rendering.application.port.in.ListedResource;
import io.kogn.resourceengine.resource.rendering.application.port.in.RenderedResource;
import io.kogn.resourceengine.resource.rendering.application.port.in.ResourceListing;
import io.kogn.resourceengine.resource.rendering.application.port.in.ResourceReading;

class ResourceAccessModelSectionsTest {

    private static final DatasetKey DATASET = new DatasetKey("rendered-views-test");
    private static final String TITLE = ModelFields.TITLE;
    private static final String DESCRIPTION = ModelFields.DESCRIPTION;
    private static final String NAME = ModelFields.NAME;

    @Test
    void readsATypeBeyondTheFirstPageAndAsksForTheFullRendering() {
        final FakeListing listing = new FakeListing();
        for (int number = 1; number <= 120; number++) {
            listing.add("arkreq:Requirement", requirement("FR-" + number));
        }

        final ReportSections views = views(listing).of(DATASET, "en");

        assertThat(views.failures()).isEmpty();
        assertThat(views.sections()).hasSize(1);
        assertThat(views.sections().getFirst().cards()).hasSize(120);
        assertThat(listing.offsets).containsExactly(0, ListResources.FULL_LIMIT, 2 * ListResources.FULL_LIMIT);
        assertThat(listing.full).isTrue();
    }

    @Test
    void assemblesTheSectionsInReadingOrderAndLeavesOutTheEmptyOnes() {
        final FakeListing listing = new FakeListing();
        listing.add("arkact:Actor", Rendered.resource("ACTOR-1", ArkactVocabulary.HUMAN_ACTOR_TYPE,
                Rendered.text(NAME, "Clerk")));
        listing.add("arkreq:Requirement", requirement("FR-1"));
        listing.add("skos:Concept", Rendered.resource("TERM-1", ArkreqVocabulary.CONCEPT_TYPE,
                Rendered.text(ModelFields.PREF_LABEL, "Order"), Rendered.text(ModelFields.DEFINITION, "A request.")));

        final ReportSections views = views(listing).of(DATASET, "en");

        assertThat(views.sections()).extracting(ModelSection::title)
                .containsExactly("Requirements", "Actors", "Glossary");
    }

    @Test
    void aResourceWithoutItsMandatoryTextCostsItsCardNotItsSection() {
        final FakeListing listing = new FakeListing();
        listing.add("arkreq:Requirement", requirement("FR-1"));
        listing.add("arkreq:Requirement", Rendered.resource("FR-2", ArkreqVocabulary.FUNCTIONAL_REQUIREMENT_TYPE,
                Rendered.text(TITLE, "no description")));

        final ReportSections views = views(listing).of(DATASET, "en");

        assertThat(views.failures()).isEmpty();
        assertThat(views.sections()).singleElement()
                .satisfies(section -> assertThat(section.cards()).extracting(ModelCard::code).containsExactly("FR-1"));
    }

    @Test
    void aSectionThatCannotBeReadIsDroppedWithAFailureAndTheRestStands() {
        final FakeListing listing = new FakeListing();
        listing.add("arkreq:Requirement", requirement("FR-1"));
        listing.failing.add("arkreq:Constraint");

        final ReportSections views = views(listing).of(DATASET, "en");

        assertThat(views.sections()).extracting(ModelSection::title).containsExactly("Requirements");
        assertThat(views.failures()).singleElement().asString().startsWith("Constraints: could not be read");
    }

    @Test
    void anUnreadableGlossaryLeavesTheOtherSectionsStanding() {
        final FakeListing listing = new FakeListing();
        listing.add("arkreq:Requirement", requirement("FR-1"));
        listing.failing.add("skos:Concept");

        final ReportSections views = views(listing).of(DATASET, "en");

        assertThat(views.sections()).extracting(ModelSection::title).containsExactly("Requirements");
        assertThat(views.failures()).singleElement().asString().startsWith("Glossary: could not be read");
    }

    /** The decisions follow the language of the report like every other section. */
    @Test
    void readsEverySectionInTheRequestedLanguage() {
        final FakeListing listing = new FakeListing();

        views(listing).of(DATASET, "de");

        assertThat(listing.languages).containsKeys("arkarch:ADR", "arkreq:Requirement", "arkreq:UseCase",
                "arkddd:BoundedContext", "skos:Concept");
        assertThat(listing.languages.values()).containsOnly("de");
    }

    /** The report knows no user and says so in every section. */
    @Test
    void readsEverySectionForAUserWhoIsNotNamed() {
        final FakeListing listing = new FakeListing();

        views(listing).of(DATASET, "en");

        assertThat(listing.users).containsExactly(User.NOT_NAMED);
    }

    private static RenderedResource requirement(final String handle) {
        return Rendered.resource(handle, ArkreqVocabulary.FUNCTIONAL_REQUIREMENT_TYPE, Rendered.text(TITLE, "t"),
                Rendered.text(DESCRIPTION, "d"));
    }

    private static final class FakeListing implements ListResources {

        private final Map<String, List<RenderedResource>> byType = new HashMap<>();
        private final List<Integer> offsets = new ArrayList<>();
        private final Map<String, String> languages = new HashMap<>();
        private final Set<User> users = new HashSet<>();
        private final Set<String> failing = new HashSet<>();
        private boolean full;

        void add(final String type, final RenderedResource resource) {
            byType.computeIfAbsent(type, ignored -> new ArrayList<>()).add(resource);
        }

        @Override
        public ResourceListing list(final DatasetKey datasetKey, final User user, final String type,
                final String status, final String displayLocale, final boolean full, final int offset) {
            languages.put(type, displayLocale);
            users.add(user);
            if (failing.contains(type)) {
                throw new IllegalStateException("the store cannot be read");
            }
            if ("arkreq:Requirement".equals(type)) {
                offsets.add(offset);
                this.full = full;
            }
            final List<RenderedResource> all = byType.getOrDefault(type, List.of());
            final List<RenderedResource> window = all.subList(Math.min(offset, all.size()),
                    Math.min(offset + FULL_LIMIT, all.size()));
            return new ResourceListing(all.size(), offset, FULL_LIMIT,
                    window.stream().map(resource -> new ListedResource(resource.iri(), resource.handle(), "Type",
                            Optional.empty(), Optional.empty())).toList(),
                    window.stream().<ResourceReading>map(resource -> new ResourceReading.Found(resource.handle(),
                            resource)).toList());
        }
    }

    /** The sections as the report assembles them from this adapter. */
    private static ModelViews views(final ListResources listing) {
        return new ModelViews(new ResourceAccessModelSections(listing));
    }
}
