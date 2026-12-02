// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package de.hauschel.arknet.mcp.report;

import java.util.List;
import java.util.Objects;

import de.hauschel.arknet.kernel.ProjectId;
import de.hauschel.arknet.report.application.port.out.ModelSections;
import de.hauschel.arknet.report.domain.Glossary;
import de.hauschel.arknet.report.domain.ModelSection;
import de.hauschel.arknet.ul.application.port.in.ListTerms;

/**
 * The model sections as the component cores read them, through their own read in-ports - the
 * source the report had before it read the model through generic resource access. Kept in the
 * tests only, as the reference {@code SpecificationMapperComparisonTest} compares the generic read
 * path against; it goes with the cores (kogn-io/arknet#747).
 */
public final class CoreModelSections implements ModelSections {

    private final ListTerms terms;
    private final UseCaseCards useCases;
    private final RequirementCards requirements;
    private final ConstraintCards constraints;
    private final BoundedContextCards boundedContexts;
    private final AdrCards adrs;
    private final ActorCards actors;
    private final RoleCards roles;

    /**
     * @param terms           the ubiquitous-language context's list in-port
     * @param useCases        builds the use-case section
     * @param requirements    builds the requirements section
     * @param constraints     builds the constraint section
     * @param boundedContexts builds the bounded-context section
     * @param adrs            builds the architecture-decisions section
     * @param actors          builds the actor section
     * @param roles           builds the role section
     */
    public CoreModelSections(
            final ListTerms terms,
            final UseCaseCards useCases,
            final RequirementCards requirements,
            final ConstraintCards constraints,
            final BoundedContextCards boundedContexts,
            final AdrCards adrs,
            final ActorCards actors,
            final RoleCards roles) {
        this.terms = Objects.requireNonNull(terms, "terms");
        this.useCases = Objects.requireNonNull(useCases, "useCases");
        this.requirements = Objects.requireNonNull(requirements, "requirements");
        this.constraints = Objects.requireNonNull(constraints, "constraints");
        this.boundedContexts = Objects.requireNonNull(boundedContexts, "boundedContexts");
        this.adrs = Objects.requireNonNull(adrs, "adrs");
        this.actors = Objects.requireNonNull(actors, "actors");
        this.roles = Objects.requireNonNull(roles, "roles");
    }

    @Override
    public List<Glossary.Entry> terms(final ProjectId projectId, final String displayLocale) {
        return TermGlossaries.entries(terms.list(projectId, displayLocale));
    }

    @Override
    public ModelSection boundedContexts(final ProjectId projectId, final String displayLocale,
            final Glossary glossary) {
        return boundedContexts.section(projectId, displayLocale, glossary);
    }

    @Override
    public ModelSection requirements(final ProjectId projectId, final String displayLocale,
            final Glossary glossary) {
        return requirements.section(projectId, displayLocale, glossary);
    }

    @Override
    public ModelSection constraints(final ProjectId projectId, final String displayLocale,
            final Glossary glossary) {
        return constraints.section(projectId, displayLocale);
    }

    @Override
    public ModelSection useCases(final ProjectId projectId, final String displayLocale, final Glossary glossary) {
        return useCases.section(projectId, displayLocale, glossary);
    }

    @Override
    public ModelSection decisions(final ProjectId projectId, final String displayLocale, final Glossary glossary) {
        return adrs.section(projectId, glossary);
    }

    @Override
    public ModelSection actors(final ProjectId projectId, final String displayLocale, final Glossary glossary) {
        return actors.section(projectId, displayLocale);
    }

    @Override
    public ModelSection roles(final ProjectId projectId, final String displayLocale, final Glossary glossary) {
        return roles.section(projectId, displayLocale);
    }
}
