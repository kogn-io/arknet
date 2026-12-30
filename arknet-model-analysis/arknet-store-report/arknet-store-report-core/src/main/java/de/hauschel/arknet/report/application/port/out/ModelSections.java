// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package de.hauschel.arknet.report.application.port.out;

import java.util.List;

import de.hauschel.arknet.report.domain.Glossary;
import de.hauschel.arknet.report.domain.ModelSection;
import io.kogn.resourceengine.kernel.DatasetKey;

/**
 * The model of a dataset as the cards of the report, one section per resource type. The report
 * reads the glossary first and hands it to every section that marks its prose up against it or
 * labels its term references with it.
 *
 * <p>Each method may throw: the report leaves a section that cannot be read out with a warning and
 * keeps the others, so an implementation needs no failure handling of its own.</p>
 */
public interface ModelSections {

    /**
     * @param datasetKey    the dataset to read
     * @param displayLocale the display language of the texts (BCP-47 tag), or {@code null} for the
     *                      dataset's default
     * @return every term of the dataset, in any order
     */
    List<Glossary.Entry> terms(DatasetKey datasetKey, String displayLocale);

    /**
     * @param datasetKey    the dataset to read
     * @param displayLocale the display language of the texts, or {@code null} for the dataset's
     *                      default
     * @param glossary      the dataset's glossary
     * @return the bounded contexts with their relationships
     */
    ModelSection boundedContexts(DatasetKey datasetKey, String displayLocale, Glossary glossary);

    /**
     * @param datasetKey    the dataset to read
     * @param displayLocale the display language of the texts, or {@code null}
     * @param glossary      the dataset's glossary
     * @return the requirements with their acceptance criteria
     */
    ModelSection requirements(DatasetKey datasetKey, String displayLocale, Glossary glossary);

    /**
     * @param datasetKey    the dataset to read
     * @param displayLocale the display language of the texts, or {@code null}
     * @param glossary      the dataset's glossary
     * @return the constraints
     */
    ModelSection constraints(DatasetKey datasetKey, String displayLocale, Glossary glossary);

    /**
     * @param datasetKey    the dataset to read
     * @param displayLocale the display language of the texts, or {@code null}
     * @param glossary      the dataset's glossary
     * @return the use cases with their flows
     */
    ModelSection useCases(DatasetKey datasetKey, String displayLocale, Glossary glossary);

    /**
     * @param datasetKey    the dataset to read
     * @param displayLocale the display language of the texts, or {@code null}
     * @param glossary      the dataset's glossary
     * @return the architecture decisions
     */
    ModelSection decisions(DatasetKey datasetKey, String displayLocale, Glossary glossary);

    /**
     * @param datasetKey    the dataset to read
     * @param displayLocale the display language of the texts, or {@code null}
     * @param glossary      the dataset's glossary
     * @return the actors
     */
    ModelSection actors(DatasetKey datasetKey, String displayLocale, Glossary glossary);

    /**
     * @param datasetKey    the dataset to read
     * @param displayLocale the display language of the texts, or {@code null}
     * @param glossary      the dataset's glossary
     * @return the roles
     */
    ModelSection roles(DatasetKey datasetKey, String displayLocale, Glossary glossary);
}
