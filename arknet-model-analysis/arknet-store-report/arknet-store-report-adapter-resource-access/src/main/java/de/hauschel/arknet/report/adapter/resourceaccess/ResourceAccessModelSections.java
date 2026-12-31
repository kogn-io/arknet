// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package de.hauschel.arknet.report.adapter.resourceaccess;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

import de.hauschel.arknet.report.application.port.out.ModelSections;
import de.hauschel.arknet.report.domain.Glossary;
import de.hauschel.arknet.report.domain.ModelSection;
import io.kogn.resourceengine.kernel.DatasetKey;
import io.kogn.resourceengine.permission.User;
import io.kogn.resourceengine.resource.rendering.application.port.in.ListResources;
import io.kogn.resourceengine.resource.rendering.application.port.in.RenderedResource;
import io.kogn.resourceengine.resource.rendering.application.port.in.ResourceListing;
import io.kogn.resourceengine.resource.rendering.application.port.in.ResourceReading;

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
    public List<Glossary.Entry> terms(final DatasetKey datasetKey, final String displayLocale) {
        return GlossaryMapper.entries(all(datasetKey, ModelFields.TERM_CLASS, displayLocale));
    }

    @Override
    public ModelSection boundedContexts(final DatasetKey datasetKey, final String displayLocale,
            final Glossary glossary) {
        return BoundedContextCardMapper.section(all(datasetKey, ModelFields.BOUNDED_CONTEXT_CLASS, displayLocale),
                all(datasetKey, ModelFields.CONTEXT_RELATIONSHIP_CLASS, displayLocale), glossary);
    }

    @Override
    public ModelSection requirements(final DatasetKey datasetKey, final String displayLocale,
            final Glossary glossary) {
        return RequirementCardMapper.section(all(datasetKey, ModelFields.REQUIREMENT_CLASS, displayLocale), glossary);
    }

    @Override
    public ModelSection constraints(final DatasetKey datasetKey, final String displayLocale,
            final Glossary glossary) {
        return ConstraintCardMapper.section(all(datasetKey, ModelFields.CONSTRAINT_CLASS, displayLocale));
    }

    @Override
    public ModelSection useCases(final DatasetKey datasetKey, final String displayLocale, final Glossary glossary) {
        return UseCaseCardMapper.section(all(datasetKey, ModelFields.USE_CASE_CLASS, displayLocale), glossary);
    }

    @Override
    public ModelSection decisions(final DatasetKey datasetKey, final String displayLocale, final Glossary glossary) {
        return AdrCardMapper.section(all(datasetKey, ModelFields.ADR_CLASS, displayLocale), glossary);
    }

    @Override
    public ModelSection actors(final DatasetKey datasetKey, final String displayLocale, final Glossary glossary) {
        return ActorCardMapper.section(all(datasetKey, ModelFields.ACTOR_CLASS, displayLocale));
    }

    @Override
    public ModelSection roles(final DatasetKey datasetKey, final String displayLocale, final Glossary glossary) {
        return RoleCardMapper.section(all(datasetKey, ModelFields.ROLE_CLASS, displayLocale));
    }

    /** Every resource of the class {@code type}, read page by page. */
    private List<RenderedResource> all(final DatasetKey datasetKey, final String type, final String displayLocale) {
        final List<RenderedResource> found = new ArrayList<>();
        int offset = 0;
        while (true) {
            final ResourceListing page = resources.list(datasetKey, User.NOT_NAMED, type, null, displayLocale,
                    true, offset);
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
