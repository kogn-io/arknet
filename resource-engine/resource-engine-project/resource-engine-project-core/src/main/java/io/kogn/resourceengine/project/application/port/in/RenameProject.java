// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package io.kogn.resourceengine.project.application.port.in;

import io.kogn.resourceengine.project.domain.DuplicateProjectLabelException;
import io.kogn.resourceengine.project.domain.Project;
import io.kogn.resourceengine.kernel.ProjectId;
import io.kogn.resourceengine.project.domain.ProjectNotFoundException;
import io.kogn.resourceengine.project.domain.StaleProjectException;

/**
 * Driving port: change a project's human-readable label.
 *
 * <p>Backs the tool {@code project_rename}. Renaming never touches the project's identity or its
 * anchors (identity and label are deliberately separate) - it only replaces
 * the label a human reads and types. Renaming to the label the project already has is idempotent
 * and performs no write.</p>
 */
public interface RenameProject {

    /**
     * Renames the project identified by {@code projectId}.
     *
     * @param projectId the project to rename
     * @param newLabel  the new label
     * @return the project with the new label (or unchanged, if {@code newLabel} equals the
     *         current one)
     * @throws ProjectNotFoundException       if no project is registered under {@code projectId}
     * @throws DuplicateProjectLabelException if {@code newLabel} already labels a different
     *                                        project
     * @throws StaleProjectException          if the underlying read-modify-write keeps losing
     *                                        the compare-and-set race against a concurrent writer
     *                                        across every retry attempt
     */
    Project rename(ProjectId projectId, String newLabel);
}
