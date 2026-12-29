// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package de.hauschel.arknet.report.application.port.out;

import java.util.Objects;
import java.util.Optional;

import io.kogn.resourceengine.kernel.ProjectId;

/**
 * The registered label and description of a project, which the digest and the page headers name
 * instead of the raw project id.
 */
public interface ProjectLabels {

    /**
     * @param projectId the project
     * @return its label, or empty if the project is not registered; the headers then fall back to
     *         the raw id
     */
    Optional<ProjectLabel> find(ProjectId projectId);

    /**
     * What the headers show of a project.
     *
     * @param label       the registered label
     * @param description the project's description, or {@code null} if it has none
     */
    record ProjectLabel(String label, String description) {

        /** Rejects a missing label. */
        public ProjectLabel {
            Objects.requireNonNull(label, "label");
        }
    }
}
