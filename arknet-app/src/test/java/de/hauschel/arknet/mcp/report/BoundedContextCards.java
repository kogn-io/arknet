// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package de.hauschel.arknet.mcp.report;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

import de.hauschel.arknet.bc.application.port.in.BoundedContextDetail;
import de.hauschel.arknet.bc.application.port.in.ListBoundedContexts;
import de.hauschel.arknet.bc.application.port.in.RelatedContext;
import de.hauschel.arknet.bc.domain.BoundedContext;
import de.hauschel.arknet.kernel.ProjectId;
import de.hauschel.arknet.kernel.ResourceId;
import de.hauschel.arknet.report.domain.Badge;
import de.hauschel.arknet.report.domain.Block;
import de.hauschel.arknet.report.domain.ModelCard;
import de.hauschel.arknet.report.domain.ModelSection;
import de.hauschel.arknet.report.domain.ProseMarkdown;
import de.hauschel.arknet.report.domain.Ref;
import de.hauschel.arknet.report.domain.SectionTitles;
import de.hauschel.arknet.report.domain.Glossary;
import de.hauschel.arknet.report.domain.BusinessCodes;
import de.hauschel.arknet.report.domain.UnmentionedTerms;

/**
 * Builds the report's bounded-context cards from the bounded-context context's read in-port.
 *
 * <p>Shows the domain vision statement as prose and the strategic classification (core /
 * supporting / generic) as a badge. The context's ubiquitous language is marked up inside the
 * vision statement itself through {@link Glossary} - a term the context links to reads as a
 * link where it is used, a glossary word the vision names without an
 * {@code arkddd:ubiquitousLanguageTerm} edge as a gap. Only linked terms the vision never names
 * remain as chips; see {@link RequirementCards} for the same reasoning at length.</p>
 *
 * <p><strong>Context map (issue #570).</strong> {@link BoundedContextDetail#relationships()}
 * (issue #565) already carries every {@code arkddd:ContextRelationship} this context takes part
 * in, from this context's own point of view - direction, peer context and DDD relationship type,
 * peer already resolved to its business code. This class turns each into one {@link Ref} chip
 * (the same {@code Block.Refs} shape {@code AdrCards} uses for "Affects contexts"), so a reader
 * sees e.g. {@code upstream of BC-1 (Published language)} instead of the relationship's opaque
 * subject IRI. {@code HtmlReportRenderer} suppresses the underlying {@code
 * arkddd:ContextRelationship} resources from "Other resources" once they are carried by a carded
 * context this way, mirroring the use-case-step/acceptance-criterion/ADR-consequence suppression
 * (issue #142 and its successors).</p>
 */
public final class BoundedContextCards {

    /** The context-map block's label, shared with tests. */
    public static final String CONTEXT_MAP_LABEL = "Context map";

    /** The section title, as {@link CoreModelSections} reads it. */
    public static final String SECTION_TITLE = SectionTitles.BOUNDED_CONTEXTS;

    private final ListBoundedContexts contexts;

    /**
     * @param contexts the bounded-context context's list in-port
     */
    public BoundedContextCards(final ListBoundedContexts contexts) {
        this.contexts = Objects.requireNonNull(contexts, "contexts");
    }

    /**
     * @param projectId     the project to read
     * @param displayLocale the resolved project's own configured default display language (BCP-47
     *                      tag), or {@code null} if it has none - passed straight through to
     *                      {@code bc_list}'s own port (kogn-io/arknet#520), mirroring
     *                      {@link RoleCards}
     * @param glossary    the project's glossary, for labelling and marking up references
     * @return the bounded-context section, ordered by business code
     */
    public ModelSection section(final ProjectId projectId, final String displayLocale, final Glossary glossary) {
        Objects.requireNonNull(glossary, "glossary");
        final List<ModelCard> cards = contexts.list(projectId, displayLocale).stream()
                .sorted(Comparator.comparing(
                        detail -> detail.context().code().value(), BusinessCodes.ORDER))
                .map(detail -> card(detail.context(), detail.relationships(), glossary))
                .toList();
        return new ModelSection(SECTION_TITLE, "bounded-contexts",
                "the strategic model boundaries and the language inside each", cards);
    }

    private static ModelCard card(
            final BoundedContext context, final List<RelatedContext> relationships, final Glossary glossary) {
        final List<Badge> badges = new ArrayList<>();
        if (context.subdomain() != null) {
            badges.add(new Badge(Badge.Kind.Known.SUBDOMAIN, Labels.humanise(context.subdomain().name())));
        }

        final Set<ResourceId> linked = new LinkedHashSet<>(context.usesTerms());

        final List<Block> blocks = new ArrayList<>();
        blocks.add(ProseMarkdown.prose("Domain vision", context.domainVision(),
                text -> glossary.markUp(text, linked)));
        if (context.ownedBy() != null) {
            blocks.add(Block.Prose.plain("Owned by", context.ownedBy()));
        }
        if (!relationships.isEmpty()) {
            blocks.add(new Block.Refs(CONTEXT_MAP_LABEL, relationships.stream()
                    .sorted(Comparator.comparing(
                            relationship -> relationship.peerCode().value(), BusinessCodes.ORDER))
                    .map(BoundedContextCards::relationshipRef)
                    .toList()));
        }
        UnmentionedTerms.addTo(blocks, linked, glossary, List.of(context.domainVision()),
                "Ubiquitous language", "not named in the vision");
        return new ModelCard(context.code().value(), context.name(), context.id().value().value(), badges, blocks);
    }

    private static Ref relationshipRef(final RelatedContext relationship) {
        final String direction = relationship.direction() == RelatedContext.Direction.UPSTREAM_OF
                ? "upstream of" : "downstream of";
        final String label = direction + " " + relationship.peerCode().value() + " ("
                + Labels.humanise(relationship.relationshipType().name()) + ")";
        return Ref.of(label, relationship.peerId().value().value());
    }
}
