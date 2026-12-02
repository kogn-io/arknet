// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package de.hauschel.arknet.report.domain;

import java.util.List;

/**
 * The assembled sections of the report plus whatever went wrong assembling them - what both
 * renderers draw the model part of their page from.
 *
 * @param sections the non-empty sections, in reading order; never {@code null}
 * @param failures one human-readable line per section that could not be read; never
 *                 {@code null}, and rendered as a visible warning rather than swallowed -
 *                 a silently missing section would read as "the store is empty"
 */
public record ReportSections(List<ModelSection> sections, List<String> failures) {
    public ReportSections {
        sections = sections == null ? List.of() : List.copyOf(sections);
        failures = failures == null ? List.of() : List.copyOf(failures);
    }
}
