// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package de.hauschel.arknet.analysis.adapter.mcp;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.lang.reflect.Method;
import java.lang.reflect.Parameter;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

import org.junit.jupiter.api.Test;
import org.springframework.ai.mcp.annotation.McpTool;
import org.springframework.ai.mcp.annotation.McpToolParam;
import org.springframework.ai.mcp.annotation.context.McpSyncRequestContext;

import de.hauschel.arknet.analysis.application.port.in.CheckDecisionRecords;
import de.hauschel.arknet.analysis.domain.DecisionRecordCheck;
import de.hauschel.arknet.analysis.domain.DecisionRecordCheck.Finding;
import de.hauschel.arknet.analysis.domain.DecisionRecordCheck.Report;
import de.hauschel.arknet.analysis.domain.DecisionRecordCheck.Rule;
import de.hauschel.arknet.analysis.domain.SkippedDecision;
import io.kogn.resourceengine.kernel.DatasetKey;
import io.kogn.resourceengine.kernel.DisplayLocale;
import io.kogn.resourceengine.mcpsupport.DatasetResolver;
import io.kogn.resourceengine.mcpsupport.ResolvedDataset;
import io.kogn.resourceengine.mcpsupport.UnresolvedDatasetAnchorException;

/**
 * Scaffold- and presentation-level tests for {@link AdrCheckMcpTools} and {@link AdrCheckRenderer}
 * (kogn-io/arknet#387): that it declares {@code adr_check} and nothing else, guards its
 * collaborators, routes by anchor like every other tool, and renders a report the way the issue asks
 * for - two separated classes, and the boundary of the check in the output even when there is
 * nothing to report. The full-text cases pin the output byte for byte, since agents and the plugin
 * read it.
 */
class AdrCheckMcpToolsTest {

    private static final DatasetKey DATASET = new DatasetKey("test-project");
    private static final String ANCHOR = "/home/dev/projects/test-project";
    private static final DisplayLocale DAEMON_LOCALE = new DisplayLocale(Locale.ENGLISH, Locale.ENGLISH);

    private static final DatasetResolver DATASETS = anchor -> {
        if (ANCHOR.equals(anchor)) {
            return new ResolvedDataset(DATASET, "en");
        }
        throw new UnresolvedDatasetAnchorException(anchor, "no dataset registered for '" + anchor + "'");
    };

    private final Stub stub = new Stub();
    private final AdrCheckMcpTools adapter = new AdrCheckMcpTools(stub, DATASETS, DAEMON_LOCALE);

    @Test
    void declaresTheOneCheckTool() {
        List<String> names = Arrays.stream(adapter.getClass().getDeclaredMethods())
                .map(method -> method.getAnnotation(McpTool.class))
                .filter(annotation -> annotation != null)
                .map(McpTool::name)
                .toList();

        assertEquals(List.of("adr_check"), names);
    }

    @Test
    void declaresItselfReadOnly() {
        McpTool tool = Arrays.stream(adapter.getClass().getDeclaredMethods())
                .map(method -> method.getAnnotation(McpTool.class))
                .filter(annotation -> annotation != null)
                .findFirst()
                .orElseThrow();

        assertTrue(tool.annotations().readOnlyHint());
    }

    @Test
    void keepsTheDescriptionsOfToolAndParametersWordForWord() throws NoSuchMethodException {
        // the published contract: agents and the plugin read these texts, and the plugin's
        // compatibility hook compares only names and parameters, never the wording
        Method check = AdrCheckMcpTools.class.getMethod("check", McpSyncRequestContext.class, String.class,
                String.class);

        assertEquals("Check every recorded architecture decision of this "
                + "dataset for what a machine can decide, and report it in two separated classes. Facts: "
                + "a decision date on a decision that has not been taken, no consequence or no considered "
                + "option recorded, an option space with nothing CHOSEN on a decision that was taken, a "
                + "decision that addresses no requirement and affects no bounded context, and an ADR-n "
                + "named in the prose that this dataset does not hold or that no "
                + "supersedes/supersededBy/relatedTo edge backs. Suspicions, each a hint and not a "
                + "defect: tracker references (#123), address and port literals, status prose ('today', "
                + "'currently', 'not yet') in the decision or a consequence, and two decisions with "
                + "near-identical titles. Reads only - "
                + "it changes nothing, sets no status and refuses nothing. What it cannot decide is named "
                + "in its own output and stays with the reviewer.",
                check.getAnnotation(McpTool.class).description());
        Parameter[] parameters = check.getParameters();
        assertEquals("displayLocale", parameters[1].getName());
        assertEquals("BCP-47 language tag choosing which candidate of a "
                + "multilingual field is checked; falls back to the dataset's configured default "
                + "language. A pattern present only in a variant this run did not read is not "
                + "found - check the other language separately.",
                parameters[1].getAnnotation(McpToolParam.class).description());
        assertFalse(parameters[1].getAnnotation(McpToolParam.class).required());
        assertEquals("datasetAnchor", parameters[2].getName());
        assertEquals("Optional: dataset anchor override. Omit unless your client cannot send the request header.",
                parameters[2].getAnnotation(McpToolParam.class).description());
        assertFalse(parameters[2].getAnnotation(McpToolParam.class).required());
    }

    @Test
    void rejectsNullCollaborators() {
        assertThrows(NullPointerException.class, () -> new AdrCheckMcpTools(null, DATASETS, DAEMON_LOCALE));
        assertThrows(NullPointerException.class, () -> new AdrCheckMcpTools(stub, null, DAEMON_LOCALE));
        assertThrows(NullPointerException.class, () -> new AdrCheckMcpTools(stub, DATASETS, null));
    }

    @Test
    void routesByTheExplicitAnchorParameterWhenTheTransportCarriesNone() {
        adapter.check(null, null, ANCHOR);

        assertEquals(DATASET, stub.lastDatasetKey);
    }

    @Test
    void rejectsACallThatCarriesNoAnchorAtAll() {
        assertThrows(UnresolvedDatasetAnchorException.class, () -> adapter.check(null, null, null));
    }

    @Test
    void passesTheCallersDisplayLocaleThroughAndFallsBackToTheDatasetDefault() {
        adapter.check(null, "de", ANCHOR);
        assertEquals(Locale.forLanguageTag("de"), stub.lastDisplayLocale.requested());
        assertEquals(Locale.ENGLISH, stub.lastDisplayLocale.systemDefault());

        adapter.check(null, " ", ANCHOR);
        assertEquals(Locale.forLanguageTag("en"), stub.lastDisplayLocale.requested());
    }

    @Test
    void keepsTheDaemonPreferenceWhenNeitherCallerNorDatasetNamesALanguage() {
        AdrCheckMcpTools withoutDefault = new AdrCheckMcpTools(stub,
                anchor -> new ResolvedDataset(DATASET, null), DAEMON_LOCALE);

        withoutDefault.check(null, null, ANCHOR);

        assertEquals(DAEMON_LOCALE, stub.lastDisplayLocale);
    }

    @Test
    void keepsFactsAndSuspicionsInSeparateBlocks() {
        // given one finding of each class
        stub.report = new Report(2, List.of(), List.of(
                new Finding("ADR-1", Rule.NO_CONSEQUENCE, null, null),
                new Finding("ADR-2", Rule.TRACKER_REFERENCE, "decision", "#123")));

        // when
        String rendered = adapter.check(null, null, ANCHOR);

        // then
        assertTrue(rendered.contains("2 decisions checked, 1 fact(s), 1 suspicion(s)."), rendered);
        assertTrue(rendered.contains("- ADR-1: no consequence recorded"), rendered);
        assertTrue(rendered.contains("- ADR-2: tracker reference (decision: #123)"), rendered);
        assertTrue(rendered.indexOf("Facts") < rendered.indexOf("Suspicions"), rendered);
    }

    @Test
    void namesWhatItDidNotCheckEvenWhenItFoundNothing() {
        stub.report = new Report(17, List.of(), List.of());

        String rendered = adapter.check(null, null, ANCHOR);

        assertTrue(rendered.contains("17 decisions checked, nothing found."), rendered);
        for (String entry : DecisionRecordCheck.NOT_CHECKED) {
            assertTrue(rendered.contains(entry), rendered);
        }
    }

    @Test
    void rendersAFullReportByteForByte() {
        stub.report = new Report(3, List.of(
                new SkippedDecision("ADR-8", "unrecognised or missing arkarch:status"),
                new SkippedDecision("ADR-9", "consequence positions do not run 1..2")), List.of(
                new Finding("ADR-1", Rule.NO_CONSEQUENCE, null, null),
                new Finding("ADR-1", Rule.POSSIBLE_DUPLICATE, null, "ADR-0"),
                new Finding("ADR-2", Rule.UNRESOLVED_DECISION_REFERENCE, "context", "ADR-99"),
                new Finding("ADR-3", Rule.STATUS_PROSE, "consequence 1", "currently")));

        String rendered = adapter.check(null, null, ANCHOR);

        assertEquals("""
                adr_check: 3 decisions checked, 2 fact(s), 2 suspicion(s).
                (2 decisions skipped - see server logs)
                - ADR-8: unrecognised or missing arkarch:status
                - ADR-9: consequence positions do not run 1..2

                Facts (decidable as stated):
                - ADR-1: no consequence recorded
                - ADR-2: names a decision this dataset does not hold (context: ADR-99)

                Suspicions (worth a look, a reader decides):
                - ADR-1: near-identical title to another decision (ADR-0)
                - ADR-3: status prose - true when written, silently false later (consequence 1: currently)

                Not checked here - these need a reader:
                - whether a record carries more than one decision - the independence test
                - whether two records contradict one another
                - whether a consequence is substantial or merely dutiful
                - whether the other language variant carries the same pattern - this run read one""",
                rendered);
    }

    @Test
    void rendersAnEmptyCorpusAndASingleSkippedDecisionByteForByte() {
        stub.report = new Report(0, List.of(new SkippedDecision("ADR-4", "relatedTo names the record itself")), List.of());

        String rendered = adapter.check(null, null, ANCHOR);

        assertEquals("""
                adr_check: no decisions recorded.
                (1 decision skipped - see server logs)
                - ADR-4: relatedTo names the record itself

                Not checked here - these need a reader:
                - whether a record carries more than one decision - the independence test
                - whether two records contradict one another
                - whether a consequence is substantial or merely dutiful
                - whether the other language variant carries the same pattern - this run read one""",
                rendered);
    }

    @Test
    void saysOneDecisionInTheSingular() {
        stub.report = new Report(1, List.of(), List.of());

        assertTrue(adapter.check(null, null, ANCHOR).startsWith("adr_check: 1 decision checked, nothing found.\n"));
    }

    /** Stub of the check in-port, recording what it was asked. */
    private static final class Stub implements CheckDecisionRecords {

        private Report report = new Report(0, List.of(), List.of());
        private DatasetKey lastDatasetKey;
        private DisplayLocale lastDisplayLocale;

        @Override
        public Report check(final DatasetKey datasetKey, final DisplayLocale displayLocale) {
            lastDatasetKey = datasetKey;
            lastDisplayLocale = displayLocale;
            return report;
        }
    }
}
