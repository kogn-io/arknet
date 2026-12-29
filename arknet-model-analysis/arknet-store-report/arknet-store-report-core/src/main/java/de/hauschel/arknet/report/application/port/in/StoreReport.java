// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package de.hauschel.arknet.report.application.port.in;

import java.util.Objects;
import java.util.function.Supplier;

import io.kogn.resourceengine.kernel.ProjectId;

/**
 * The report of one project, from one read of the store.
 *
 * @param projectId     the project the report is about
 * @param digest        the domain-agnostic text digest an agent reads
 * @param html          the self-contained HTML report
 * @param specification the self-contained specification page for business readers; a supplier, so
 *                      it is rendered only for a caller that wants it, and a failure in it surfaces
 *                      where it is asked for
 */
public record StoreReport(ProjectId projectId, String digest, String html, Supplier<String> specification) {

    /** Rejects a missing part. */
    public StoreReport {
        Objects.requireNonNull(projectId, "projectId");
        Objects.requireNonNull(digest, "digest");
        Objects.requireNonNull(html, "html");
        Objects.requireNonNull(specification, "specification");
    }
}
