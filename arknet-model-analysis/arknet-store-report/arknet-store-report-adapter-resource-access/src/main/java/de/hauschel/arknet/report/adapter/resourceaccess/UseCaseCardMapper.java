// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package de.hauschel.arknet.report.adapter.resourceaccess;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

import de.hauschel.arknet.kernel.ResourceId;
import de.hauschel.arknet.report.domain.BusinessCodes;
import de.hauschel.arknet.report.domain.Glossary;
import de.hauschel.arknet.report.domain.UnmentionedTerms;
import de.hauschel.arknet.report.domain.Block;
import de.hauschel.arknet.report.domain.BulletItem;
import de.hauschel.arknet.report.domain.CardLabels;
import de.hauschel.arknet.report.domain.FlowStep;
import de.hauschel.arknet.report.domain.ModelCard;
import de.hauschel.arknet.report.domain.ModelSection;
import de.hauschel.arknet.report.domain.ProseMarkdown;
import de.hauschel.arknet.report.domain.Ref;
import de.hauschel.arknet.report.domain.SectionTitles;
import de.hauschel.arknet.resource.application.port.in.RenderedResource;
import de.hauschel.arknet.resource.application.port.in.RenderedValue;

/**
 * The use-case cards, built from rendered {@code arkreq:UseCase} resources.
 */
final class UseCaseCardMapper {

    static final String SECTION_TITLE = SectionTitles.USE_CASES;
    static final String EXTENSIONS_LABEL = "Extensions";

    /**
     * The primary role a use case without one on record is shown with - a record older than the
     * mandatory primary role. The identity the use-cases core reads such a record with; never a
     * stored role.
     */
    static final String LEGACY_PRIMARY_ROLE = "https://w3id.org/arknet/legacy#no-primary-role";

    private UseCaseCardMapper() {
    }

    /**
     * @param useCases the rendered use cases, in any order
     * @param glossary the project's glossary
     * @return the section, its cards ordered by business code; a resource
     *         no card can be built of is left out, as the component cores skip it
     */
    static ModelSection section(final List<RenderedResource> useCases, final Glossary glossary) {
        final List<ModelCard> cards = Fields.readable(useCases.stream()
                .sorted(Comparator.comparing(RenderedResource::handle, BusinessCodes.ORDER))
                .toList(), useCase -> card(useCase, glossary));
        return new ModelSection(SECTION_TITLE, "use-cases",
                "goal, roles and the ordered main flow - as authored, not as triples", cards);
    }

    /**
     * @param useCase  a rendered use case
     * @param glossary the project's glossary
     * @return its card
     */
    static ModelCard card(final RenderedResource useCase, final Glossary glossary) {
        final String goal = Fields.requiredText(useCase, ModelFields.GOAL);
        final String scope = Fields.optionalText(useCase.fields(), ModelFields.DESIGN_SCOPE);
        final String trigger = Fields.optionalText(useCase.fields(), ModelFields.TRIGGER);
        final String precondition = Fields.optionalText(useCase.fields(), ModelFields.PRECONDITION);
        final String postcondition = Fields.optionalText(useCase.fields(), ModelFields.POSTCONDITION);
        final Ref primaryRole = Fields.reference(useCase.fields(), ModelFields.PRIMARY_ROLE)
                .map(UseCaseCardMapper::roleRef)
                .orElseGet(() -> Ref.of(LEGACY_PRIMARY_ROLE, LEGACY_PRIMARY_ROLE));
        final List<RenderedValue.Reference> supportingRoles = Fields.referencesByCode(useCase.fields(),
                ModelFields.SUPPORTING_ROLE);
        final List<RenderedValue.Child> steps = Fields.children(useCase.fields(), ModelFields.MAIN_STEP).stream()
                .filter(step -> Fields.text(step.fields(), ModelFields.STEP_TEXT).isPresent())
                .toList();
        if (steps.isEmpty() || !Fields.consecutive(steps.stream().map(step -> step.position().orElse(-1)).toList())) {
            throw new Fields.UnreadableResource(useCase.handle() + " has no main flow of consecutive steps");
        }
        final List<String> extensions = Fields.children(useCase.fields(), ModelFields.EXTENSION_STEP).stream()
                .flatMap(extension -> Fields.text(extension.fields(), ModelFields.STEP_TEXT).stream())
                .toList();

        final Set<ResourceId> usesTerms = Fields.referencesByIri(useCase.fields(), ModelFields.USE_CASE_USES_TERM)
                .stream()
                .map(term -> ResourceId.of(term.iri()))
                .collect(Collectors.toCollection(LinkedHashSet::new));
        // a mention of the use case's own role is no unlinked mention: the relationship is recorded,
        // under primaryRole/supportingRole instead of usesTerm
        final Set<ResourceId> linked = new LinkedHashSet<>(usesTerms);
        linked.add(ResourceId.of(primaryRole.iri()));
        supportingRoles.forEach(role -> linked.add(ResourceId.of(role.iri())));

        final List<String> stepTexts = steps.stream()
                .map(step -> Fields.text(step.fields(), ModelFields.STEP_TEXT).orElse(""))
                .toList();
        final List<String> texts = new ArrayList<>();
        texts.add(goal);
        addIfNotBlank(texts, scope);
        addIfNotBlank(texts, trigger);
        addIfNotBlank(texts, precondition);
        addIfNotBlank(texts, postcondition);
        texts.addAll(stepTexts);
        texts.addAll(extensions);

        final List<Block> blocks = new ArrayList<>();
        blocks.add(ProseMarkdown.prose(CardLabels.GOAL, goal, text -> glossary.markUp(text, linked)));
        addIfPresent(blocks, CardLabels.SCOPE, scope, glossary, linked);
        addIfPresent(blocks, CardLabels.TRIGGER, trigger, glossary, linked);
        blocks.add(new Block.Refs(CardLabels.PRIMARY_ROLE, List.of(primaryRole)));
        if (!supportingRoles.isEmpty()) {
            blocks.add(new Block.Refs(CardLabels.SUPPORTING_ROLES,
                    supportingRoles.stream().map(UseCaseCardMapper::roleRef).toList()));
        }
        addIfPresent(blocks, CardLabels.PRECONDITION, precondition, glossary, linked);
        addIfPresent(blocks, CardLabels.POSTCONDITION, postcondition, glossary, linked);
        final List<FlowStep> flow = new ArrayList<>();
        for (int index = 0; index < steps.size(); index++) {
            flow.add(new FlowStep(Fields.position(steps.get(index), index),
                    ProseMarkdown.inline(stepTexts.get(index), text -> glossary.markUp(text, linked)),
                    Fields.referencesByCode(steps.get(index).fields(), ModelFields.STEP_REALISES).stream()
                            .map(requirement -> Ref.of(requirement.handle(), requirement.iri()))
                            .toList()));
        }
        blocks.add(new Block.Flow(CardLabels.MAIN_FLOW, flow));
        if (!extensions.isEmpty()) {
            final List<BulletItem> items = new ArrayList<>(extensions.size());
            for (int index = 0; index < extensions.size(); index++) {
                items.add(new BulletItem(index + 1,
                        ProseMarkdown.inline(extensions.get(index), text -> glossary.markUp(text, linked))));
            }
            blocks.add(new Block.Bullets(EXTENSIONS_LABEL, items));
        }
        UnmentionedTerms.addTo(blocks, usesTerms, glossary, texts, "Uses terms", "not named in the text");
        return new ModelCard(useCase.handle(), Fields.requiredText(useCase, ModelFields.TITLE), useCase.iri(),
                List.of(), blocks);
    }

    private static Ref roleRef(final RenderedValue.Reference role) {
        return new Ref(role.label(), role.handle(), role.iri());
    }

    private static void addIfPresent(final List<Block> blocks, final String label, final String value,
            final Glossary glossary, final Set<ResourceId> linked) {
        if (value != null && !value.isBlank()) {
            blocks.add(ProseMarkdown.prose(label, value, text -> glossary.markUp(text, linked)));
        }
    }

    private static void addIfNotBlank(final List<String> texts, final String value) {
        if (value != null && !value.isBlank()) {
            texts.add(value);
        }
    }
}
