// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package de.hauschel.arknet.report.adapter.resourceaccess;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

import de.hauschel.arknet.report.domain.Badge;
import de.hauschel.arknet.report.domain.Block;
import de.hauschel.arknet.report.domain.BusinessCodes;
import de.hauschel.arknet.report.domain.Glossary;
import de.hauschel.arknet.report.domain.ModelCard;
import de.hauschel.arknet.report.domain.ModelSection;
import de.hauschel.arknet.report.domain.ProseMarkdown;
import de.hauschel.arknet.report.domain.Ref;
import de.hauschel.arknet.report.domain.SectionTitles;
import de.hauschel.arknet.report.domain.UnmentionedTerms;
import io.kogn.resourceengine.kernel.ResourceId;
import io.kogn.resourceengine.resource.rendering.application.port.in.RenderedResource;
import io.kogn.resourceengine.resource.rendering.application.port.in.RenderedValue;

/**
 * The bounded-context cards, built from rendered {@code arkddd:BoundedContext} resources and the
 * rendered {@code arkddd:ContextRelationship} resources that tie them together.
 */
final class BoundedContextCardMapper {

    static final String SECTION_TITLE = SectionTitles.BOUNDED_CONTEXTS;
    static final String CONTEXT_MAP_LABEL = "Context map";

    private BoundedContextCardMapper() {
    }

    /**
     * @param contexts      the rendered bounded contexts, in any order
     * @param relationships every rendered context relationship of the dataset
     * @param glossary      the dataset's glossary
     * @return the section, its cards ordered by business code; a resource
     *         no card can be built of is left out
     */
    static ModelSection section(final List<RenderedResource> contexts,
            final List<RenderedResource> relationships, final Glossary glossary) {
        final List<ModelCard> cards = Fields.readable(contexts.stream()
                .sorted(Comparator.comparing(RenderedResource::handle, BusinessCodes.ORDER))
                .toList(), context -> card(context, relationships, glossary));
        return new ModelSection(SECTION_TITLE, "bounded-contexts",
                "the strategic model boundaries and the language inside each", cards);
    }

    /**
     * @param context       a rendered bounded context
     * @param relationships every rendered context relationship of the dataset; those that do not name
     *                      {@code context} on either side are left out
     * @param glossary      the dataset's glossary
     * @return its card
     */
    static ModelCard card(final RenderedResource context, final List<RenderedResource> relationships,
            final Glossary glossary) {
        final String vision = Fields.requiredText(context, ModelFields.DOMAIN_VISION);
        final List<Badge> badges = new ArrayList<>();
        Fields.reference(context.fields(), ModelFields.SUBDOMAIN_TYPE).ifPresent(subdomain -> badges.add(
                new Badge(Badge.Kind.Known.SUBDOMAIN, Fields.humanise(subdomain))));
        final Set<ResourceId> language = terms(context, ModelFields.UBIQUITOUS_LANGUAGE_TERM);
        // a term the context draws its boundary against is no unlinked mention in the vision, but it is
        // no part of the context's language either
        final Set<ResourceId> linked = new LinkedHashSet<>(language);
        linked.addAll(terms(context, ModelFields.DELIMITS_TERM));
        final List<Block> blocks = new ArrayList<>();
        blocks.add(ProseMarkdown.prose("Domain vision", vision, text -> glossary.markUp(text, linked)));
        final String ownedBy = Fields.optionalText(context.fields(), ModelFields.OWNED_BY);
        if (ownedBy != null) {
            blocks.add(Block.Prose.plain("Owned by", ownedBy));
        }
        final List<Neighbour> neighbours = neighbours(context, relationships);
        if (!neighbours.isEmpty()) {
            blocks.add(new Block.Refs(CONTEXT_MAP_LABEL, neighbours.stream()
                    .sorted(Comparator.comparing(neighbour -> neighbour.peer().handle(), BusinessCodes.ORDER))
                    .map(BoundedContextCardMapper::relationshipRef)
                    .toList()));
        }
        UnmentionedTerms.addTo(blocks, language, glossary, List.of(vision), "Ubiquitous language",
                "not named in the vision");
        return new ModelCard(context.handle(), Fields.requiredText(context, ModelFields.NAME), context.iri(),
                badges, blocks);
    }

    private static Set<ResourceId> terms(final RenderedResource context, final String edge) {
        return Fields.referencesByIri(context.fields(), edge).stream()
                .map(term -> ResourceId.of(term.iri()))
                .collect(Collectors.toCollection(LinkedHashSet::new));
    }

    private static List<Neighbour> neighbours(final RenderedResource context,
            final List<RenderedResource> relationships) {
        final List<Neighbour> neighbours = new ArrayList<>();
        for (final RenderedResource relationship : relationships) {
            final var upstream = Fields.reference(relationship.fields(), ModelFields.UPSTREAM);
            final var downstream = Fields.reference(relationship.fields(), ModelFields.DOWNSTREAM);
            final var type = Fields.reference(relationship.fields(), ModelFields.RELATIONSHIP_TYPE);
            if (upstream.isEmpty() || downstream.isEmpty() || type.isEmpty()) {
                continue;
            }
            if (upstream.get().iri().equals(context.iri())) {
                neighbours.add(new Neighbour("upstream of", downstream.get(), Fields.humanise(type.get())));
            } else if (downstream.get().iri().equals(context.iri())) {
                neighbours.add(new Neighbour("downstream of", upstream.get(), Fields.humanise(type.get())));
            }
        }
        return neighbours;
    }

    private static Ref relationshipRef(final Neighbour neighbour) {
        return Ref.of(neighbour.direction() + " " + neighbour.peer().handle() + " (" + neighbour.type() + ")",
                neighbour.peer().iri());
    }

    private record Neighbour(String direction, RenderedValue.Reference peer, String type) {
    }
}
