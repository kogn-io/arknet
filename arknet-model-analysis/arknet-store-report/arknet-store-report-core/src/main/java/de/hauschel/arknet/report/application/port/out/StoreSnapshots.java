// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package de.hauschel.arknet.report.application.port.out;

import io.kogn.resourceengine.kernel.ProjectId;
import io.kogn.resourceengine.persistence.StoreSnapshot;

/**
 * Every statement of a project's model, read in one go. The digest and the raw view of the HTML
 * report are drawn from it, so a resource no model section claims is still shown.
 */
public interface StoreSnapshots {

    /**
     * @param projectId the project to read
     * @return the snapshot of the project's model
     */
    StoreSnapshot read(ProjectId projectId);
}
