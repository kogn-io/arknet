// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package de.hauschel.arknet.analysis.application;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;

import org.junit.jupiter.api.Test;

import de.hauschel.arknet.analysis.domain.DecisionCorpus;
import de.hauschel.arknet.analysis.domain.DecisionRecord;
import de.hauschel.arknet.analysis.domain.SkippedDecision;
import de.hauschel.arknet.analysis.domain.DecisionRecord.Consequence;
import de.hauschel.arknet.analysis.domain.DecisionRecord.ConsideredOption;
import de.hauschel.arknet.analysis.domain.DecisionRecordCheck.Report;
import de.hauschel.arknet.analysis.domain.DecisionRecordCheck.Rule;
import de.hauschel.arknet.analysis.domain.DecisionRecordCheck.Severity;
import io.kogn.resourceengine.kernel.DisplayLocale;
import io.kogn.resourceengine.kernel.DatasetKey;

/**
 * Rule-by-rule tests for the check behind {@code adr_check}: one per check it carries, one per
 * pattern it must deliberately stay silent about, plus the ordering and the two-class split the
 * report promises (kogn-io/arknet#387). Driven through a fake {@code DecisionRecords} out-port
 * handing over hand-built records, which is what lets a test say "this corpus" in three lines.
 */
class DecisionRecordCheckServiceTest {

    private static final DatasetKey DATASET = new DatasetKey("test-project");
    private static final DisplayLocale LOCALE = new DisplayLocale(Locale.ENGLISH, Locale.ENGLISH);
    private static final String FR_1 = "https://w3id.org/arknet/id/fr-1";
    private static final String BC_1 = "https://w3id.org/arknet/id/bc-1";

    private final List<DecisionRecord> corpus = new ArrayList<>();
    private final List<SkippedDecision> skipped = new ArrayList<>();
    private final DecisionRecordCheckService service = new DecisionRecordCheckService(
            (datasetKey, displayLocale) -> new DecisionCorpus(corpus, skipped));

    @Test
    void reportsADecisionDateOnAProposedDecisionAsAFact() {
        // given a PROPOSED record that nevertheless carries a decision date
        record(draft(1).addressing(FR_1).decidedOn(LocalDate.of(2026, 8, 24)));

        // when
        Report report = service.check(DATASET, LOCALE);

        // then
        assertTrue(has(report, "ADR-1", Rule.DECISION_DATE_WHILE_PROPOSED), report.findings().toString());
        assertEquals(Severity.FACT, Rule.DECISION_DATE_WHILE_PROPOSED.severity());
    }

    @Test
    void staysSilentAboutADecisionDateOnAnAcceptedDecision() {
        // given an ACCEPTED record - that transition is exactly where the date is written
        record(draft(1).accepted().addressing(FR_1).decidedOn(LocalDate.of(2026, 8, 24)));

        assertFalse(has(service.check(DATASET, LOCALE), "ADR-1", Rule.DECISION_DATE_WHILE_PROPOSED));
    }

    @Test
    void reportsMissingConsequencesAndOptionsInTheSameWordsTheWritingToolsUse() {
        // given a record with neither list populated
        record(draft(1).addressing(FR_1));

        Report report = service.check(DATASET, LOCALE);

        assertTrue(has(report, "ADR-1", Rule.NO_CONSEQUENCE), report.findings().toString());
        assertTrue(has(report, "ADR-1", Rule.NO_CONSIDERED_OPTION), report.findings().toString());
        // the wording the presentation shows unchanged
        assertEquals("no consequence recorded", Rule.NO_CONSEQUENCE.label());
        assertEquals("no considered option recorded", Rule.NO_CONSIDERED_OPTION.label());
    }

    @Test
    void reportsOptionsWithoutAChosenOneOnlyOnceTheDecisionWasTaken() {
        // given the same option space on a PROPOSED and on an ACCEPTED record
        record(draft(1).addressing(FR_1).options(rejectedOption()));
        record(draft(2).accepted().addressing(FR_1).options(rejectedOption()));

        Report report = service.check(DATASET, LOCALE);

        // then only the taken decision is missing a choice - PROPOSED means nothing is chosen yet
        assertFalse(has(report, "ADR-1", Rule.NO_CHOSEN_OPTION), report.findings().toString());
        assertTrue(has(report, "ADR-2", Rule.NO_CHOSEN_OPTION), report.findings().toString());
    }

    @Test
    void staysSilentAboutATakenDecisionWithNoOptionsAtAll() {
        // given an accepted record whose option space is empty - legitimate, and already reported
        // once as NO_CONSIDERED_OPTION; a second finding would count the same gap twice
        record(draft(1).accepted().addressing(FR_1));

        assertFalse(has(service.check(DATASET, LOCALE), "ADR-1", Rule.NO_CHOSEN_OPTION));
    }

    @Test
    void reportsADecisionThatHangsInTheModelByNothing() {
        // given a record with neither an addressesRequirement nor an affectsContext edge
        record(draft(1));

        assertTrue(has(service.check(DATASET, LOCALE), "ADR-1", Rule.NO_OUTWARD_EDGE));
    }

    @Test
    void staysSilentWhenEitherOutwardEdgeIsPresent() {
        record(draft(1).addressing(FR_1));
        record(draft(2).affecting(BC_1));

        Report report = service.check(DATASET, LOCALE);

        assertFalse(has(report, "ADR-1", Rule.NO_OUTWARD_EDGE), report.findings().toString());
        assertFalse(has(report, "ADR-2", Rule.NO_OUTWARD_EDGE), report.findings().toString());
    }

    @Test
    void reportsAProseReferenceToADecisionTheDatasetDoesNotHold() {
        // given prose naming a store code that does not exist and a file-record number that never will
        record(draft(1).addressing(FR_1).decision("Supersedes ADR-99 and refines ADR-098."));

        Report report = service.check(DATASET, LOCALE);

        assertTrue(hasEvidence(report, Rule.UNRESOLVED_DECISION_REFERENCE, "ADR-99"), report.findings().toString());
        assertTrue(hasEvidence(report, Rule.UNRESOLVED_DECISION_REFERENCE, "ADR-098"), report.findings().toString());
    }

    @Test
    void reportsProseAndGraphRunningApartButNotAnEdgeThatCarriesTheReference() {
        // given two records naming ADR-1 in their prose, only one of them linked to it
        record(draft(1).addressing(FR_1));
        record(draft(2).addressing(FR_1).context("Continues where ADR-1 left off."));
        record(draft(3).addressing(FR_1).context("Continues where ADR-1 left off.").relatedTo("ADR-1"));

        Report report = service.check(DATASET, LOCALE);

        assertTrue(has(report, "ADR-2", Rule.DECISION_REFERENCE_WITHOUT_EDGE), report.findings().toString());
        assertFalse(has(report, "ADR-3", Rule.DECISION_REFERENCE_WITHOUT_EDGE), report.findings().toString());
    }

    @Test
    void staysSilentAboutARecordNamingItsOwnCode() {
        record(draft(1).addressing(FR_1).decision("ADR-1 replaces the hand-written note."));

        Report report = service.check(DATASET, LOCALE);

        assertFalse(has(report, "ADR-1", Rule.DECISION_REFERENCE_WITHOUT_EDGE), report.findings().toString());
        assertFalse(has(report, "ADR-1", Rule.UNRESOLVED_DECISION_REFERENCE), report.findings().toString());
    }

    @Test
    void suspectsATrackerReferenceWhereverItStands() {
        record(draft(1).addressing(FR_1).context("Raised in #123.").decision("Closes kogn-io/arknet#456."));

        Report report = service.check(DATASET, LOCALE);

        assertTrue(hasEvidence(report, Rule.TRACKER_REFERENCE, "#123"), report.findings().toString());
        assertTrue(hasEvidence(report, Rule.TRACKER_REFERENCE, "#456"), report.findings().toString());
        assertEquals(Severity.SUSPICION, Rule.TRACKER_REFERENCE.severity());
    }

    @Test
    void suspectsAddressAndPortLiterals() {
        record(draft(1).addressing(FR_1)
                .context("Bound to 127.0.0.1 only.")
                .decision("Serve on localhost:47331, never on port 8080."));

        Report report = service.check(DATASET, LOCALE);

        assertTrue(hasEvidence(report, Rule.ADDRESS_LITERAL, "127.0.0.1"), report.findings().toString());
        assertTrue(hasEvidence(report, Rule.ADDRESS_LITERAL, "localhost:47331"), report.findings().toString());
        assertTrue(hasEvidence(report, Rule.ADDRESS_LITERAL, "port 8080"), report.findings().toString());
    }

    @Test
    void suspectsStatusProseInTheDecisionAndInAConsequenceButNotInTheContext() {
        // given "currently"/"so far" in all three places - legitimate in the context, which
        // describes the situation the decision was taken in (skill rule R4)
        record(draft(1).addressing(FR_1)
                .context("The store currently holds every decision.")
                .decision("The export is currently regenerated by hand.")
                .consequences(consequence("No importer exists so far.")));

        Report report = service.check(DATASET, LOCALE);

        assertTrue(hasField(report, Rule.STATUS_PROSE, "decision"), report.findings().toString());
        assertTrue(hasField(report, Rule.STATUS_PROSE, "consequence 1"), report.findings().toString());
        assertFalse(hasField(report, Rule.STATUS_PROSE, "context"), report.findings().toString());
    }

    @Test
    void suspectsGermanStatusProseAsWell() {
        record(draft(1).addressing(FR_1).decision("Der Export wird derzeit von Hand erzeugt."));

        assertTrue(hasEvidenceIgnoringCase(service.check(DATASET, LOCALE), Rule.STATUS_PROSE, "derzeit"));
    }

    @Test
    void suspectsTwoRecordsWithNearIdenticalTitlesOfBeingOneDecision() {
        record(draft(1).addressing(FR_1).name("Store the ADR export under docs"));
        record(draft(2).addressing(FR_1).name("Store the ADR export under docs/"));
        record(draft(3).addressing(FR_1).name("Use an embedded triple store"));

        Report report = service.check(DATASET, LOCALE);

        assertTrue(hasEvidence(report, Rule.POSSIBLE_DUPLICATE, "ADR-1"), report.findings().toString());
        // reported once, on the later record - not a second time in the other direction
        assertEquals(1, countOf(report, Rule.POSSIBLE_DUPLICATE), report.findings().toString());
        assertFalse(has(report, "ADR-3", Rule.POSSIBLE_DUPLICATE), report.findings().toString());
    }

    @Test
    void separatesFactsFromSuspicionsAndOrdersFindingsByRunningNumber() {
        record(draft(10).addressing(FR_1).decision("Raised in #7."));
        record(draft(2).addressing(FR_1));

        Report report = service.check(DATASET, LOCALE);

        assertEquals(2, report.checkedCount());
        // ADR-10 after ADR-2, not before it as string order would have it
        assertEquals(List.of("ADR-2", "ADR-2", "ADR-10", "ADR-10", "ADR-10"),
                report.findings().stream().map(finding -> finding.code()).toList());
        assertTrue(report.facts().stream().allMatch(finding -> finding.rule().severity() == Severity.FACT));
        assertEquals(1, report.suspicions().size(), report.suspicions().toString());
    }

    @Test
    void alwaysCarriesWhatItDidNotCheck() {
        // given a corpus with nothing to report - the case an empty result would be read as
        // "reviewed" if the boundary of the check did not travel with it
        record(draft(1).accepted().addressing(FR_1)
                .consequences(consequence("Reading a decision no longer needs the repository"))
                .options(new ConsideredOption(1, "Keep the files", "Two truths", false),
                        new ConsideredOption(2, "Move to the store", "One truth", true))
                .decidedOn(LocalDate.of(2026, 8, 24)));

        Report report = service.check(DATASET, LOCALE);

        assertEquals(List.of(), report.findings());
        assertFalse(report.notChecked().isEmpty());
        assertTrue(report.notChecked().stream().anyMatch(entry -> entry.contains("independence test")),
                report.notChecked().toString());
    }

    @Test
    void rejectsNullArguments() {
        assertThrows(NullPointerException.class, () -> service.check(null, LOCALE));
        assertThrows(NullPointerException.class, () -> new DecisionRecordCheckService(null));
    }

    @Test
    void carriesWhichRecordedDecisionsCouldNotBeReadAndWhy() {
        // given three recorded decisions of which only one could be read
        record(draft(1).addressing(FR_1));
        skipped.add(new SkippedDecision("ADR-2", "unrecognised or missing arkarch:status"));
        skipped.add(new SkippedDecision("ADR-3", "relatedTo names the record itself"));

        Report report = service.check(DATASET, LOCALE);

        assertEquals(1, report.checkedCount());
        assertEquals(2, report.skippedCount());
        assertEquals(skipped, report.skipped());
    }

    @Test
    void listsTheSkippedDecisionsByRunningNumberWhateverOrderTheStoreDelivers() {
        // given skipped decisions in an order the store happened to deliver
        skipped.add(new SkippedDecision("ADR-10", "relatedTo names the record itself"));
        skipped.add(new SkippedDecision("ADR-2", "unrecognised or missing arkarch:status"));
        skipped.add(new SkippedDecision("ADR-9", "relatedTo names the record itself"));

        Report report = service.check(DATASET, LOCALE);

        assertEquals(List.of("ADR-2", "ADR-9", "ADR-10"),
                report.skipped().stream().map(SkippedDecision::code).toList());
    }

    @Test
    void handsTheChosenLanguageToTheOutPort() {
        List<DisplayLocale> seen = new ArrayList<>();
        DecisionRecordCheckService recording = new DecisionRecordCheckService((datasetKey, displayLocale) -> {
            seen.add(displayLocale);
            return new DecisionCorpus(List.of(), List.of());
        });

        recording.check(DATASET, LOCALE);

        assertEquals(List.of(LOCALE), seen);
        assertThrows(NullPointerException.class, () -> recording.check(DATASET, null));
    }

    // --- fixtures ----------------------------------------------------------------

    private void record(Draft draft) {
        corpus.add(draft.build());
    }

    private static Draft draft(int number) {
        return new Draft(number);
    }

    private static Consequence consequence(String statement) {
        return new Consequence(1, statement);
    }

    private static ConsideredOption rejectedOption() {
        return new ConsideredOption(1, "Keep the files", "Two truths", false);
    }

    private static boolean has(Report report, String code, Rule rule) {
        return report.findings().stream()
                .anyMatch(finding -> finding.code().equals(code) && finding.rule() == rule);
    }

    private static boolean hasEvidence(Report report, Rule rule, String evidence) {
        return report.findings().stream()
                .anyMatch(finding -> finding.rule() == rule && evidence.equals(finding.evidence()));
    }

    private static boolean hasEvidenceIgnoringCase(Report report, Rule rule, String evidence) {
        return report.findings().stream().anyMatch(finding -> finding.rule() == rule
                && finding.evidence() != null && finding.evidence().equalsIgnoreCase(evidence));
    }

    private static boolean hasField(Report report, Rule rule, String field) {
        return report.findings().stream()
                .anyMatch(finding -> finding.rule() == rule && field.equals(finding.field()));
    }

    private static long countOf(Report report, Rule rule) {
        return report.findings().stream().filter(finding -> finding.rule() == rule).count();
    }

    /**
     * Builds one {@link DecisionRecord} for the corpus under test. A mutable builder rather than an
     * eleven-argument constructor call per case: every test here varies one or two fields and
     * would otherwise drown the rule it is about in defaults.
     */
    private static final class Draft {

        private final int number;
        private String name;
        private DecisionRecord.Status status = DecisionRecord.Status.PROPOSED;
        private String context;
        private String decision;
        private List<Consequence> consequences = List.of();
        private List<ConsideredOption> consideredOptions = List.of();
        private LocalDate decisionDate;
        private List<String> requirements = List.of();
        private List<String> contexts = List.of();
        private Set<String> linked = Set.of();

        private Draft(int number) {
            this.number = number;
            this.name = "Decision " + number;
            this.context = "Why decision " + number + " was needed";
            this.decision = "What decision " + number + " settles";
        }

        private Draft accepted() {
            status = DecisionRecord.Status.ACCEPTED;
            return this;
        }

        private Draft name(String value) {
            name = value;
            return this;
        }

        private Draft context(String value) {
            context = value;
            return this;
        }

        private Draft decision(String value) {
            decision = value;
            return this;
        }

        private Draft consequences(Consequence... values) {
            consequences = List.of(values);
            return this;
        }

        private Draft options(ConsideredOption... values) {
            consideredOptions = List.of(values);
            return this;
        }

        private Draft decidedOn(LocalDate value) {
            decisionDate = value;
            return this;
        }

        private Draft addressing(String... values) {
            requirements = List.of(values);
            return this;
        }

        private Draft affecting(String... values) {
            contexts = List.of(values);
            return this;
        }

        private Draft relatedTo(String... codes) {
            linked = Set.of(codes);
            return this;
        }

        private DecisionRecord build() {
            return new DecisionRecord("ADR-" + number, name, status, decisionDate, context, decision,
                    consequences, consideredOptions, requirements, contexts, linked);
        }
    }
}
