// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package de.hauschel.arknet.analysis.adapter.mcp;

import java.util.List;

import de.hauschel.arknet.analysis.domain.DecisionRecordCheck.Finding;
import de.hauschel.arknet.analysis.domain.DecisionRecordCheck.Report;
import de.hauschel.arknet.analysis.domain.SkippedDecision;

/**
 * Renders one {@code adr_check} report as text: a headline, the two severity classes as separate
 * blocks, and always the list of what was not checked - an empty result without that list reads as
 * "reviewed", which is the one misreading this tool must not invite (kogn-io/arknet#387).
 */
public final class AdrCheckRenderer {

    private static final String FACTS_CAPTION = "Facts (decidable as stated):";
    private static final String SUSPICIONS_CAPTION = "Suspicions (worth a look, a reader decides):";
    private static final String NOT_CHECKED_CAPTION = "Not checked here - these need a reader:";

    /**
     * The note appended whenever a recorded decision could not be read (kogn-io/arknet#359): such a
     * record is otherwise visible nowhere a caller of the tool looks. It names each skipped decision
     * with the reason the reader gave, and points to the server log for the detail.
     *
     * @param skipped the decisions left out, not empty
     * @return the note: a count line, then one line per skipped decision
     */
    static String skippedNote(final List<SkippedDecision> skipped) {
        final StringBuilder note = new StringBuilder("(").append(skipped.size())
                .append(skipped.size() == 1 ? " decision" : " decisions").append(" skipped - see server logs)");
        for (final SkippedDecision decision : skipped) {
            note.append("\n- ").append(decision.code()).append(": ").append(decision.reason());
        }
        return note.toString();
    }

    /**
     * @param report the report of one check run
     * @return the rendered text
     */
    public String render(final Report report) {
        final StringBuilder rendered = new StringBuilder(headline(report));
        if (!report.skipped().isEmpty()) {
            rendered.append("\n").append(skippedNote(report.skipped()));
        }
        appendFindings(rendered, FACTS_CAPTION, report.facts());
        appendFindings(rendered, SUSPICIONS_CAPTION, report.suspicions());
        rendered.append("\n\n").append(NOT_CHECKED_CAPTION);
        for (final String entry : report.notChecked()) {
            rendered.append("\n- ").append(entry);
        }
        return rendered.toString();
    }

    private static String headline(final Report report) {
        if (report.checkedCount() == 0) {
            return "adr_check: no decisions recorded.";
        }
        final String checked = report.checkedCount() + (report.checkedCount() == 1 ? " decision" : " decisions");
        if (report.findings().isEmpty()) {
            return "adr_check: " + checked + " checked, nothing found.";
        }
        return "adr_check: " + checked + " checked, " + report.facts().size() + " fact(s), "
                + report.suspicions().size() + " suspicion(s).";
    }

    private static void appendFindings(final StringBuilder rendered, final String caption,
            final List<Finding> findings) {
        if (findings.isEmpty()) {
            return;
        }
        rendered.append("\n\n").append(caption);
        for (final Finding finding : findings) {
            rendered.append("\n").append(line(finding));
        }
    }

    /**
     * One finding as one line: the decision, what was found, and - in brackets - where it sits and
     * the literal that triggered it, unrewritten so a reader can search for it.
     */
    private static String line(final Finding finding) {
        final StringBuilder line = new StringBuilder("- ").append(finding.code()).append(": ")
                .append(finding.rule().label());
        if (finding.field() == null && finding.evidence() == null) {
            return line.toString();
        }
        line.append(" (");
        if (finding.field() != null) {
            line.append(finding.field());
            if (finding.evidence() != null) {
                line.append(": ");
            }
        }
        if (finding.evidence() != null) {
            line.append(finding.evidence());
        }
        return line.append(")").toString();
    }
}
