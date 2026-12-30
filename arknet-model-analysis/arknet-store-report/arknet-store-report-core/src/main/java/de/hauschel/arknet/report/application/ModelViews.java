// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package de.hauschel.arknet.report.application;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.function.Supplier;

import de.hauschel.arknet.report.application.port.out.ModelSections;
import de.hauschel.arknet.report.domain.Glossary;
import de.hauschel.arknet.report.domain.ModelSection;
import de.hauschel.arknet.report.domain.ReportSections;
import de.hauschel.arknet.report.domain.SectionTitles;
import io.kogn.resourceengine.kernel.DatasetKey;

/**
 * Assembles the model sections of the report, in reading order from strategic to detailed:
 * bounded contexts, requirements, constraints, use cases, decisions, actors, roles, glossary.
 *
 * <p><strong>Why the report has model sections at all.</strong> A use case read as triples is
 * unreadable as a use case: its flow is {@code n} opaque {@code arkreq:Step} subjects ordered by
 * an {@code arknet:position} literal, its actors and realised requirements further opaque IRIs.
 * The sections show each resource type as the cards a reader expects; the raw view of the store
 * snapshot keeps every resource no section claims.</p>
 *
 * <p><strong>Never fails the report.</strong> {@code store_overview} is the very tool a user
 * reaches for when they suspect something is wrong with the store. A section that cannot be read
 * is therefore dropped with a recorded failure instead of taking the whole response down - and
 * because the raw view covers every resource no card was built for, the dropped section's
 * resources still appear, just unstyled.</p>
 */
public final class ModelViews {

    private final ModelSections sections;

    /**
     * @param sections the source of the model sections
     */
    public ModelViews(final ModelSections sections) {
        this.sections = Objects.requireNonNull(sections, "sections");
    }

    /**
     * Reads every section.
     *
     * @param datasetKey    the dataset to read
     * @param displayLocale the dataset's own default display language (BCP-47 tag), or {@code null}
     *                      if it has none
     * @return the sections that could be read and carry at least one card - with cross-section
     *         code references in their prose marked up ({@link CodeReferences}, which needs every
     *         section in hand and therefore runs here rather than in a section source) - plus the
     *         failures
     */
    public ReportSections of(final DatasetKey datasetKey, final String displayLocale) {
        final List<ModelSection> found = new ArrayList<>();
        final List<String> failures = new ArrayList<>();
        final Glossary glossary = glossary(datasetKey, displayLocale, failures);
        collect(found, failures, SectionTitles.BOUNDED_CONTEXTS,
                () -> sections.boundedContexts(datasetKey, displayLocale, glossary));
        collect(found, failures, SectionTitles.REQUIREMENTS,
                () -> sections.requirements(datasetKey, displayLocale, glossary));
        collect(found, failures, SectionTitles.CONSTRAINTS,
                () -> sections.constraints(datasetKey, displayLocale, glossary));
        collect(found, failures, SectionTitles.USE_CASES,
                () -> sections.useCases(datasetKey, displayLocale, glossary));
        collect(found, failures, SectionTitles.ARCHITECTURE_DECISIONS,
                () -> sections.decisions(datasetKey, displayLocale, glossary));
        collect(found, failures, SectionTitles.ACTORS, () -> sections.actors(datasetKey, displayLocale, glossary));
        collect(found, failures, SectionTitles.ROLES, () -> sections.roles(datasetKey, displayLocale, glossary));
        collect(found, failures, TermCards.SECTION_TITLE, () -> TermCards.section(glossary));
        return new ReportSections(CodeReferences.markUp(found), failures);
    }

    /**
     * Reads the glossary once for the whole report: it is the glossary section, the label behind
     * every term chip, and what the other sections' prose is matched against.
     *
     * <p>Being one read makes it a single point of failure, so it fails the same way a section
     * does - loudly, and only for itself. An unreadable glossary leaves every other section
     * standing, with chips falling back to bare identities and no prose marked up; the warning
     * says so, because chips that suddenly read as IRIs would otherwise look like a modelling
     * mistake rather than a read error.</p>
     */
    private Glossary glossary(final DatasetKey datasetKey, final String displayLocale, final List<String> failures) {
        try {
            return Glossary.ofEntries(sections.terms(datasetKey, displayLocale), displayLocale);
        } catch (final RuntimeException e) {
            failures.add("Glossary: could not be read (" + e.getClass().getSimpleName() + ": " + e.getMessage()
                    + ") - its terms appear under \"Other resources\" below, and references to them show as"
                    + " identities rather than labels.");
            return Glossary.empty();
        }
    }

    private static void collect(
            final List<ModelSection> found,
            final List<String> failures,
            final String name,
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
            found.add(section);
        }
    }
}
