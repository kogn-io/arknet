// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package de.hauschel.arknet.report.application;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

import de.hauschel.arknet.modelanalysis.ArkreqVocabulary;
import de.hauschel.arknet.report.domain.BusinessCodes;
import io.kogn.resourceengine.kernel.DisplayLocale;
import io.kogn.resourceengine.persistence.RdfNode;
import io.kogn.resourceengine.persistence.StoreResource;
import io.kogn.resourceengine.persistence.StoreSnapshot;
import io.kogn.resourceengine.persistence.Triple;

/**
 * The requirements no use case carries and the use cases that carry no requirement - what the
 * coverage chapter of the specification lists.
 *
 * <p><strong>What counts as carried.</strong> A use case carries a requirement it binds through
 * {@code oslc_rm:satisfies}, or one that a step of its main flow or of its extensions names through
 * {@code arkreq:realises}. An edge from a decision or a {@code dependsOn} edge between requirements
 * does not count. The requirement list draws the same line as {@code store_check ORPHAN}, so the
 * document and the tool name the same requirements.</p>
 *
 * <p><strong>Why the snapshot and not the cards.</strong> The cards are read page by page, and a
 * use case no card can be built of is left out of them; either would make a requirement look
 * uncovered that the store holds covered. The snapshot is one read of every statement.</p>
 *
 * @param requirements the requirements no use case carries, by business code
 * @param useCases     the use cases that carry no requirement, by business code
 */
record CoverageGaps(List<Requirement> requirements, List<UseCase> useCases) {

    /** No gap at all; the chapter is left out. */
    static final CoverageGaps NONE = new CoverageGaps(List.of(), List.of());

    CoverageGaps {
        requirements = List.copyOf(requirements);
        useCases = List.copyOf(useCases);
    }

    /**
     * A requirement no use case carries.
     *
     * @param iri      its subject IRI, the key to its place in the document
     * @param code     its business code, empty if it has none
     * @param title    its title in the display language
     * @param quality  whether it is a quality requirement rather than a functional one
     * @param priority the local name of its priority, such as {@code MustHave}, if it has one
     */
    record Requirement(String iri, String code, String title, boolean quality, Optional<String> priority) {
    }

    /**
     * A use case that carries no requirement.
     *
     * @param iri   its subject IRI, the key to its place in the document
     * @param code  its business code, empty if it has none
     * @param title its title in the display language
     */
    record UseCase(String iri, String code, String title) {
    }

    /**
     * @param snapshot      every statement of the dataset
     * @param displayLocale the display language of the titles
     * @return the gaps of the dataset
     */
    static CoverageGaps of(final StoreSnapshot snapshot, final DisplayLocale displayLocale) {
        Objects.requireNonNull(snapshot, "snapshot");
        Objects.requireNonNull(displayLocale, "displayLocale");
        final Map<String, Set<String>> realisedByStep = new HashMap<>();
        for (final StoreResource resource : snapshot.resources()) {
            final Set<String> realised = objects(resource, ArkreqVocabulary.STEP_REALISES);
            if (!realised.isEmpty()) {
                realisedByStep.put(resource.iri(), realised);
            }
        }
        final Map<String, Set<String>> carriedBy = new HashMap<>();
        final Set<String> carried = new HashSet<>();
        for (final StoreResource resource : snapshot.resources()) {
            final Set<String> targets = objects(resource, ArkreqVocabulary.SATISFIES);
            final Set<String> steps = objects(resource, ArkreqVocabulary.MAIN_STEP);
            steps.addAll(objects(resource, ArkreqVocabulary.EXTENSION_STEP));
            steps.forEach(step -> targets.addAll(realisedByStep.getOrDefault(step, Set.of())));
            carriedBy.put(resource.iri(), targets);
            carried.addAll(targets);
        }

        final List<Requirement> requirements = new ArrayList<>();
        final List<UseCase> useCases = new ArrayList<>();
        for (final StoreResource resource : snapshot.resources()) {
            final List<String> types = resource.types();
            final boolean quality = types.contains(ArkreqVocabulary.NON_FUNCTIONAL_REQUIREMENT_TYPE);
            if ((quality || types.contains(ArkreqVocabulary.FUNCTIONAL_REQUIREMENT_TYPE))
                    && !carried.contains(resource.iri())) {
                requirements.add(new Requirement(resource.iri(), code(resource), title(resource, displayLocale),
                        quality, resource.objectLocalName(ArkreqVocabulary.PRIORITY)));
            }
            if (types.contains(ArkreqVocabulary.USE_CASE_TYPE) && carriedBy.get(resource.iri()).isEmpty()) {
                useCases.add(new UseCase(resource.iri(), code(resource), title(resource, displayLocale)));
            }
        }
        requirements.sort(Comparator.comparing(Requirement::code, BusinessCodes.ORDER)
                .thenComparing(Requirement::iri));
        useCases.sort(Comparator.comparing(UseCase::code, BusinessCodes.ORDER).thenComparing(UseCase::iri));
        return new CoverageGaps(requirements, useCases);
    }

    /** @return {@code true} if every requirement is carried and every use case carries one */
    boolean isEmpty() {
        return requirements.isEmpty() && useCases.isEmpty();
    }

    private static Set<String> objects(final StoreResource resource, final String predicate) {
        final Set<String> objects = new HashSet<>();
        for (final Triple triple : resource.outgoing()) {
            if (predicate.equals(triple.predicate()) && triple.object() instanceof RdfNode.Resource object) {
                objects.add(object.iri());
            }
        }
        return objects;
    }

    private static String code(final StoreResource resource) {
        return resource.identifier().orElse("");
    }

    private static String title(final StoreResource resource, final DisplayLocale displayLocale) {
        return resource.label(displayLocale).orElse("");
    }
}
