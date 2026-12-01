// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package de.hauschel.arknet.mcp.report.rendered;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.junit.jupiter.api.Test;

import de.hauschel.arknet.kernel.ProjectId;
import de.hauschel.arknet.mcp.report.ModelSection;
import de.hauschel.arknet.mcp.report.ModelViews;
import de.hauschel.arknet.resource.application.port.in.ListResources;
import de.hauschel.arknet.resource.application.port.in.ListedResource;
import de.hauschel.arknet.resource.application.port.in.RenderedResource;
import de.hauschel.arknet.resource.application.port.in.ResourceListing;
import de.hauschel.arknet.resource.application.port.in.ResourceReading;

class RenderedModelViewsTest {

    private static final ProjectId PROJECT = new ProjectId("rendered-views-test");
    private static final String TITLE = "http://purl.org/dc/terms/title";
    private static final String DESCRIPTION = "http://purl.org/dc/terms/description";
    private static final String NAME = "https://w3id.org/arknet/core#name";

    @Test
    void readsATypeBeyondTheFirstPageAndAsksForTheFullRendering() {
        final FakeListing listing = new FakeListing();
        for (int number = 1; number <= 120; number++) {
            listing.add("arkreq:Requirement", requirement("FR-" + number));
        }

        final ModelViews.Views views = new RenderedModelViews(listing).of(PROJECT, "en");

        assertThat(views.failures()).isEmpty();
        assertThat(views.sections()).hasSize(1);
        assertThat(views.sections().getFirst().cards()).hasSize(120);
        assertThat(listing.offsets).containsExactly(0, ListResources.FULL_LIMIT, 2 * ListResources.FULL_LIMIT);
        assertThat(listing.full).isTrue();
    }

    @Test
    void assemblesTheSectionsInReadingOrderAndLeavesOutTheEmptyOnes() {
        final FakeListing listing = new FakeListing();
        listing.add("arkact:Actor", Rendered.resource("ACTOR-1", Rendered.ACTOR + "HumanActor",
                Rendered.text(NAME, "Clerk")));
        listing.add("arkreq:Requirement", requirement("FR-1"));
        listing.add("skos:Concept", Rendered.resource("TERM-1", "http://www.w3.org/2004/02/skos/core#Concept",
                Rendered.text("http://www.w3.org/2004/02/skos/core#prefLabel", "Order")));

        final ModelViews.Views views = new RenderedModelViews(listing).of(PROJECT, "en");

        assertThat(views.sections()).extracting(ModelSection::title)
                .containsExactly("Requirements", "Actors", "Glossary");
    }

    @Test
    void aSectionThatCannotBeReadIsDroppedWithAFailureAndTheRestStands() {
        final FakeListing listing = new FakeListing();
        listing.add("arkreq:Requirement", requirement("FR-1"));
        listing.add("arkreq:Constraint", Rendered.resource("TCON-1", Rendered.REQ + "TechnicalConstraint",
                Rendered.text(TITLE, "no statement")));

        final ModelViews.Views views = new RenderedModelViews(listing).of(PROJECT, "en");

        assertThat(views.sections()).extracting(ModelSection::title).containsExactly("Requirements");
        assertThat(views.failures()).singleElement().asString().startsWith("Constraints: could not be read");
    }

    @Test
    void anUnreadableGlossaryLeavesTheOtherSectionsStanding() {
        final FakeListing listing = new FakeListing();
        listing.add("arkreq:Requirement", requirement("FR-1"));
        listing.add("skos:Concept", Rendered.resource("TERM-1", "http://www.w3.org/2004/02/skos/core#Concept"));

        final ModelViews.Views views = new RenderedModelViews(listing).of(PROJECT, "en");

        assertThat(views.sections()).extracting(ModelSection::title).containsExactly("Requirements");
        assertThat(views.failures()).singleElement().asString().startsWith("Glossary: could not be read");
    }

    private static RenderedResource requirement(final String handle) {
        return Rendered.resource(handle, Rendered.REQ + "FunctionalRequirement", Rendered.text(TITLE, "t"),
                Rendered.text(DESCRIPTION, "d"));
    }

    private static final class FakeListing implements ListResources {

        private final Map<String, List<RenderedResource>> byType = new HashMap<>();
        private final List<Integer> offsets = new ArrayList<>();
        private boolean full;

        void add(final String type, final RenderedResource resource) {
            byType.computeIfAbsent(type, ignored -> new ArrayList<>()).add(resource);
        }

        @Override
        public ResourceListing list(final ProjectId projectId, final String type, final String status,
                final String displayLocale, final boolean full, final int offset) {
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
}
