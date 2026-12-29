// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package de.hauschel.arknet.report.application.port.out;

import java.util.List;

import de.hauschel.arknet.report.domain.Glossary;
import de.hauschel.arknet.report.domain.ModelSection;
import io.kogn.resourceengine.kernel.ProjectId;

/**
 * The model of a project as the cards of the report, one section per resource type. The report
 * reads the glossary first and hands it to every section that marks its prose up against it or
 * labels its term references with it.
 *
 * <p>Each method may throw: the report leaves a section that cannot be read out with a warning and
 * keeps the others, so an implementation needs no failure handling of its own.</p>
 */
public interface ModelSections {

    /**
     * @param projectId     the project to read
     * @param displayLocale the display language of the texts (BCP-47 tag), or {@code null} for the
     *                      project's default
     * @return every term of the project, in any order
     */
    List<Glossary.Entry> terms(ProjectId projectId, String displayLocale);

    /**
     * @param projectId     the project to read
     * @param displayLocale the display language of the texts, or {@code null} for the project's
     *                      default
     * @param glossary      the project's glossary
     * @return the bounded contexts with their relationships
     */
    ModelSection boundedContexts(ProjectId projectId, String displayLocale, Glossary glossary);

    /**
     * @param projectId     the project to read
     * @param displayLocale the display language of the texts, or {@code null}
     * @param glossary      the project's glossary
     * @return the requirements with their acceptance criteria
     */
    ModelSection requirements(ProjectId projectId, String displayLocale, Glossary glossary);

    /**
     * @param projectId     the project to read
     * @param displayLocale the display language of the texts, or {@code null}
     * @param glossary      the project's glossary
     * @return the constraints
     */
    ModelSection constraints(ProjectId projectId, String displayLocale, Glossary glossary);

    /**
     * @param projectId     the project to read
     * @param displayLocale the display language of the texts, or {@code null}
     * @param glossary      the project's glossary
     * @return the use cases with their flows
     */
    ModelSection useCases(ProjectId projectId, String displayLocale, Glossary glossary);

    /**
     * @param projectId     the project to read
     * @param displayLocale the display language of the texts, or {@code null}
     * @param glossary      the project's glossary
     * @return the architecture decisions
     */
    ModelSection decisions(ProjectId projectId, String displayLocale, Glossary glossary);

    /**
     * @param projectId     the project to read
     * @param displayLocale the display language of the texts, or {@code null}
     * @param glossary      the project's glossary
     * @return the actors
     */
    ModelSection actors(ProjectId projectId, String displayLocale, Glossary glossary);

    /**
     * @param projectId     the project to read
     * @param displayLocale the display language of the texts, or {@code null}
     * @param glossary      the project's glossary
     * @return the roles
     */
    ModelSection roles(ProjectId projectId, String displayLocale, Glossary glossary);
}
