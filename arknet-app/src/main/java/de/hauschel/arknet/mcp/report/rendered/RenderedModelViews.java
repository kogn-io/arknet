// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package de.hauschel.arknet.mcp.report.rendered;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.function.Supplier;

import de.hauschel.arknet.kernel.ProjectId;
import de.hauschel.arknet.mcp.report.CodeReferences;
import de.hauschel.arknet.mcp.report.Glossary;
import de.hauschel.arknet.mcp.report.ModelViews;
import de.hauschel.arknet.report.domain.ModelSection;
import de.hauschel.arknet.report.domain.ReportSections;
import de.hauschel.arknet.resource.application.port.in.ListResources;
import de.hauschel.arknet.resource.application.port.in.RenderedResource;
import de.hauschel.arknet.resource.application.port.in.ResourceListing;
import de.hauschel.arknet.resource.application.port.in.ResourceReading;

/**
 * Assembles the sections of the specification report from the generic read path: the cards of
 * every model resource type, built from {@link RenderedResource}s a {@link ListResources} hands
 * out, instead of from the domain objects of the component cores.
 *
 * <p>The sections, their order and the failure handling are those of {@link ModelViews}: a section
 * whose resources cannot be read or mapped is left out with a recorded failure, and the glossary is
 * read once for all of them.</p>
 *
 * <p>{@link ListResources} hands out at most {@link ListResources#FULL_LIMIT} resources per call, so
 * a type is read page by page; each page is its own read of the store, so a write between two pages
 * can show in one type's section but not in the page before it.</p>
 */
public final class RenderedModelViews {

    private final ListResources resources;

    /**
     * @param resources the generic listing the cards are read through
     */
    public RenderedModelViews(final ListResources resources) {
        this.resources = Objects.requireNonNull(resources, "resources");
    }

    /**
     * Reads every resource type and assembles its section.
     *
     * @param projectId     the project to read
     * @param displayLocale the display language (BCP-47 tag) of the texts, or {@code null} for the
     *                      project's default
     * @return the sections that could be read and carry at least one card, with the code references
     *         of their prose marked up, plus the failures
     */
    public ReportSections of(final ProjectId projectId, final String displayLocale) {
        final List<ModelSection> sections = new ArrayList<>();
        final List<String> failures = new ArrayList<>();
        final Glossary glossary = glossary(projectId, displayLocale, failures);
        collect(sections, failures, BoundedContextCardMapper.SECTION_TITLE, () -> BoundedContextCardMapper.section(
                all(projectId, ModelFields.BOUNDED_CONTEXT_CLASS, displayLocale),
                all(projectId, ModelFields.CONTEXT_RELATIONSHIP_CLASS, displayLocale), glossary));
        collect(sections, failures, RequirementCardMapper.SECTION_TITLE, () -> RequirementCardMapper.section(
                all(projectId, ModelFields.REQUIREMENT_CLASS, displayLocale), glossary));
        collect(sections, failures, ConstraintCardMapper.SECTION_TITLE, () -> ConstraintCardMapper.section(
                all(projectId, ModelFields.CONSTRAINT_CLASS, displayLocale)));
        collect(sections, failures, UseCaseCardMapper.SECTION_TITLE, () -> UseCaseCardMapper.section(
                all(projectId, ModelFields.USE_CASE_CLASS, displayLocale), glossary));
        collect(sections, failures, AdrCardMapper.SECTION_TITLE, () -> AdrCardMapper.section(
                all(projectId, ModelFields.ADR_CLASS, null), glossary));
        collect(sections, failures, ActorCardMapper.SECTION_TITLE, () -> ActorCardMapper.section(
                all(projectId, ModelFields.ACTOR_CLASS, displayLocale)));
        collect(sections, failures, RoleCardMapper.SECTION_TITLE, () -> RoleCardMapper.section(
                all(projectId, ModelFields.ROLE_CLASS, displayLocale)));
        collect(sections, failures, "Glossary", () -> GlossaryMapper.section(glossary));
        return new ReportSections(CodeReferences.markUp(sections), failures);
    }

    private Glossary glossary(final ProjectId projectId, final String displayLocale, final List<String> failures) {
        try {
            return GlossaryMapper.glossary(all(projectId, ModelFields.TERM_CLASS, displayLocale), displayLocale);
        } catch (final RuntimeException e) {
            failures.add("Glossary: could not be read (" + e.getClass().getSimpleName() + ": " + e.getMessage()
                    + ") - its terms appear under \"Other resources\" below, and references to them show as"
                    + " identities rather than labels.");
            return Glossary.empty();
        }
    }

    /** Every resource of the class {@code type}, read page by page. */
    private List<RenderedResource> all(final ProjectId projectId, final String type, final String displayLocale) {
        final List<RenderedResource> found = new ArrayList<>();
        int offset = 0;
        while (true) {
            final ResourceListing page = resources.list(projectId, type, null, displayLocale, true, offset);
            page.readings().stream()
                    .filter(ResourceReading.Found.class::isInstance)
                    .map(reading -> ((ResourceReading.Found) reading).resource())
                    .forEach(found::add);
            final var next = page.nextOffset();
            if (next.isEmpty() || page.resources().isEmpty()) {
                return found;
            }
            offset = next.get();
        }
    }

    private static void collect(final List<ModelSection> sections, final List<String> failures, final String name,
            final Supplier<ModelSection> builder) {
        final ModelSection section;
        try {
            section = builder.get();
        } catch (final RuntimeException e) {
            failures.add(name + ": could not be read (" + e.getClass().getSimpleName() + ": " + e.getMessage()
                    + ") - its resources appear under \"Other resources\" below.");
            return;
        }
        if (!section.isEmpty()) {
            sections.add(section);
        }
    }
}
