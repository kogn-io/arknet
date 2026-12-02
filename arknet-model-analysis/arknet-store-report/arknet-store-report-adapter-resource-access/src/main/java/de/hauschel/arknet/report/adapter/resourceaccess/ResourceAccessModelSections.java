// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package de.hauschel.arknet.report.adapter.resourceaccess;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

import de.hauschel.arknet.kernel.ProjectId;
import de.hauschel.arknet.report.application.port.out.ModelSections;
import de.hauschel.arknet.report.domain.Glossary;
import de.hauschel.arknet.report.domain.ModelSection;
import de.hauschel.arknet.resource.application.port.in.ListResources;
import de.hauschel.arknet.resource.application.port.in.RenderedResource;
import de.hauschel.arknet.resource.application.port.in.ResourceListing;
import de.hauschel.arknet.resource.application.port.in.ResourceReading;

/**
 * Serves the model sections of the report from the generic read path: the cards of every model
 * resource type, built from the {@link RenderedResource}s {@link ListResources} hands out, the
 * in-port of generic resource access. The report names no module of the contexts it shows; what it
 * knows of a resource type is the published language - the class and field IRIs in
 * {@link ModelFields} - and the engine renders the resources of that language for it.
 *
 * <p>{@link ListResources} hands out at most {@link ListResources#FULL_LIMIT} resources per call, so
 * a type is read page by page; each page is its own read of the store, so a write between two pages
 * can show in one type's section but not in the page before it.</p>
 */
public final class ResourceAccessModelSections implements ModelSections {

    private final ListResources resources;

    /**
     * @param resources the generic listing the cards are read through
     */
    public ResourceAccessModelSections(final ListResources resources) {
        this.resources = Objects.requireNonNull(resources, "resources");
    }

    @Override
    public List<Glossary.Entry> terms(final ProjectId projectId, final String displayLocale) {
        return GlossaryMapper.entries(all(projectId, ModelFields.TERM_CLASS, displayLocale));
    }

    @Override
    public ModelSection boundedContexts(final ProjectId projectId, final String displayLocale,
            final Glossary glossary) {
        return BoundedContextCardMapper.section(all(projectId, ModelFields.BOUNDED_CONTEXT_CLASS, displayLocale),
                all(projectId, ModelFields.CONTEXT_RELATIONSHIP_CLASS, displayLocale), glossary);
    }

    @Override
    public ModelSection requirements(final ProjectId projectId, final String displayLocale,
            final Glossary glossary) {
        return RequirementCardMapper.section(all(projectId, ModelFields.REQUIREMENT_CLASS, displayLocale), glossary);
    }

    @Override
    public ModelSection constraints(final ProjectId projectId, final String displayLocale,
            final Glossary glossary) {
        return ConstraintCardMapper.section(all(projectId, ModelFields.CONSTRAINT_CLASS, displayLocale));
    }

    @Override
    public ModelSection useCases(final ProjectId projectId, final String displayLocale, final Glossary glossary) {
        return UseCaseCardMapper.section(all(projectId, ModelFields.USE_CASE_CLASS, displayLocale), glossary);
    }

    /**
     * The decisions are read in the project's default language whatever {@code displayLocale}
     * says, as the decision core reads them.
     */
    @Override
    public ModelSection decisions(final ProjectId projectId, final String displayLocale, final Glossary glossary) {
        return AdrCardMapper.section(all(projectId, ModelFields.ADR_CLASS, null), glossary);
    }

    @Override
    public ModelSection actors(final ProjectId projectId, final String displayLocale, final Glossary glossary) {
        return ActorCardMapper.section(all(projectId, ModelFields.ACTOR_CLASS, displayLocale));
    }

    @Override
    public ModelSection roles(final ProjectId projectId, final String displayLocale, final Glossary glossary) {
        return RoleCardMapper.section(all(projectId, ModelFields.ROLE_CLASS, displayLocale));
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
}
