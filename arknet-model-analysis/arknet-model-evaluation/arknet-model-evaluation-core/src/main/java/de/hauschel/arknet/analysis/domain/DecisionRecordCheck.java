// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package de.hauschel.arknet.analysis.domain;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import io.kogn.resourceengine.kernel.CodeCounter;

/**
 * The mechanical check of a dataset's decision corpus behind {@code adr_check}: reports what is
 * decidable about the recorded decisions without a reader (kogn-io/arknet#387).
 *
 * <p><strong>Reading only, never a gate.</strong> Nothing here writes, rejects or advances a status.
 * The SHACL write gate already checks a record's structure at write time; this checks whether the
 * corpus holds together afterwards, and a corpus-wide rule cannot be a write gate without refusing
 * a record for something a <em>neighbour</em> record does. A finding is a statement, not a
 * transition: what follows from it stays a decision of the user.</p>
 *
 * <p><strong>Two classes, never merged.</strong> A {@link Severity#FACT} is decidable without
 * judgement - a date on a decision that has not been taken, a missing consequence, a code in the
 * prose the dataset does not hold. A {@link Severity#SUSPICION} is a pattern worth a look whose
 * verdict needs a reader - a tracker number may be the subject of the decision, an address literal
 * may be the thing decided about. Presenting the second as the first is what makes a check tool
 * distrusted after its first false positive, which is why {@link Report} keeps them apart rather
 * than handing out one ranked list.</p>
 *
 * <p><strong>{@link #NOT_CHECKED} is part of the answer, not a footnote.</strong> The rules this
 * check cannot carry are exactly the ones that cost the most (bundling: a record carrying two
 * decisions cannot be half-superseded later), so an empty result read as "reviewed" would cover up
 * precisely the gap it does not close. {@link Report#notChecked()} therefore travels with every
 * report, findings or not, and every presentation of one is expected to show it.</p>
 *
 * <p>Like the other checks of this context it reads the decision context over its published
 * language ({@link DecisionCorpus}), never over one of its modules (ADR-54).</p>
 */
public final class DecisionRecordCheck {

    /**
     * What this check deliberately leaves to a human reviewer - each entry a rule of the ADR skill's
     * review no amount of pattern matching decides.
     *
     * <p>Held here rather than in the presenting adapter so that a second presentation (a report, a
     * second transport) cannot quietly ship without it.</p>
     */
    public static final List<String> NOT_CHECKED = List.of(
            "whether a record carries more than one decision - the independence test",
            "whether two records contradict one another",
            "whether a consequence is substantial or merely dutiful",
            "whether the other language variant carries the same pattern - this run read one");

    private static final String CODE_PREFIX = "ADR-";

    /** An issue, PR or commit number, in either the bare {@code #123} or the {@code repo#123} form. */
    private static final Pattern TRACKER_REFERENCE = Pattern.compile("#\\d+");

    /**
     * A decision code named in running text. Matched literally rather than by running number, so a
     * zero-padded {@code ADR-099} - another numbering space, not this one - is reported as unheld
     * instead of silently reading as {@code ADR-99}.
     */
    private static final Pattern DECISION_REFERENCE = Pattern.compile("\\bADR-\\d+\\b");

    /**
     * A host, address or port literal: an IPv4 address with an optional port, {@code localhost} with
     * an optional port, an explicit port inside a URL authority, or the words "port 8080". Narrow on
     * purpose - a bare four-digit number is a year as often as a port, and a suspicion nobody
     * believes is worse than none.
     */
    private static final Pattern ADDRESS_LITERAL = Pattern.compile(
            "\\b\\d{1,3}(?:\\.\\d{1,3}){3}(?::\\d{1,5})?\\b"
                    + "|\\blocalhost(?::\\d{1,5})?\\b"
                    + "|://[^\\s/]+:\\d{1,5}"
                    + "|\\bport\\s+\\d{2,5}\\b",
            Pattern.CASE_INSENSITIVE);

    /**
     * Status prose in english and german - the skill's own R4 list in both languages a decision here
     * is written in. Deliberately not extended with near-synonyms: every word added widens a
     * suspicion class that is already the most easily dismissed one.
     */
    private static final Pattern STATUS_PROSE = Pattern.compile(
            "\\b(?:today|currently|not\\s+yet|so\\s+far|heute|derzeit|bisher|noch\\s+nicht)\\b",
            Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);

    /** Splits a title into words: everything that is neither a letter nor a digit separates. */
    private static final Pattern TITLE_SEPARATOR = Pattern.compile("[^\\p{L}\\p{N}]+");

    /**
     * Words that carry no subject and would let two unrelated titles look alike. Function words
     * only, english and german, plus the two verbs nearly every decision title starts with.
     */
    private static final Set<String> TITLE_NOISE_WORDS = Set.of(
            "the", "and", "for", "with", "without", "from", "into", "this", "that", "its", "not",
            "all", "any", "one", "two", "use", "uses", "using", "keep", "per", "via",
            "der", "die", "das", "den", "dem", "des", "ein", "eine", "einen", "einem", "eines",
            "und", "oder", "fuer", "für", "von", "vom", "mit", "ohne", "als", "aus", "auf",
            "nicht", "kein", "keine", "statt", "über", "ueber");

    /** A word this short is a preposition or an article in both languages this scans. */
    private static final int TITLE_NOISE_WORD_LENGTH = 2;

    /**
     * How much of two titles' subject words must coincide before the pair is worth a look, as a
     * Jaccard ratio. Two thirds would already miss "... under docs" against "... under docs/";
     * anything much lower pairs up every title that mentions the store.
     */
    private static final double DUPLICATE_TITLE_SIMILARITY = 0.6;

    /** One shared word is a coincidence in a corpus about one system; two is a subject. */
    private static final int DUPLICATE_MIN_SHARED_WORDS = 2;

    /**
     * Report order: by decision (running number, so {@code ADR-10} follows {@code ADR-2} rather than
     * preceding it as string order would have it), then by rule, then by where in the record it sits.
     * Deterministic down to the last tie so that two runs over an unchanged corpus produce the same
     * text and a diff of two reports shows what actually changed.
     */
    private static final Comparator<Finding> REPORT_ORDER =
            Comparator.<Finding>comparingInt(finding -> CodeCounter.runningNumber(CODE_PREFIX, finding.code()))
                    .thenComparing(Finding::code)
                    .thenComparing(finding -> finding.rule().ordinal())
                    .thenComparing(Finding::field, Comparator.nullsFirst(Comparator.naturalOrder()))
                    .thenComparing(Finding::evidence, Comparator.nullsFirst(Comparator.naturalOrder()));

    /** Skipped decisions in the order of their running number, like the findings. */
    private static final Comparator<SkippedDecision> SKIPPED_ORDER =
            Comparator.<SkippedDecision>comparingInt(skipped -> CodeCounter.runningNumber(CODE_PREFIX, skipped.code()))
                    .thenComparing(SkippedDecision::code)
                    .thenComparing(SkippedDecision::reason);

    private DecisionRecordCheck() {
    }

    /** Whether a finding is decidable on its own or needs a reader to rule on it. */
    public enum Severity {

        /** Decidable without judgement; true as stated. */
        FACT,

        /** A pattern worth looking at, whose verdict belongs to a reader. */
        SUSPICION
    }

    /**
     * The individual checks, each with the severity class it reports under and the sentence naming
     * it. The label lives on the rule, not in the adapter, so that every presentation says the same
     * sentence for the same defect.
     */
    public enum Rule {

        /** A day recorded on a decision that has expressly not been taken (skill rule R8). */
        DECISION_DATE_WHILE_PROPOSED(Severity.FACT, "decisionDate set while the decision is PROPOSED"),

        /** Nothing recorded about what the decision costs or buys (skill rule R5). */
        NO_CONSEQUENCE(Severity.FACT, "no consequence recorded"),

        /** No option space recorded at all - "no alternative" is a claim that needs saying. */
        NO_CONSIDERED_OPTION(Severity.FACT, "no considered option recorded"),

        /**
         * Options are recorded but none is marked chosen, on a decision that has been taken.
         * Reported from {@code ACCEPTED} on only: {@code PROPOSED} means precisely that nothing has
         * been chosen yet (kogn-io/arknet#427).
         */
        NO_CHOSEN_OPTION(Severity.FACT, "an option was never chosen, though the decision was taken"),

        /**
         * The decision hangs in the model by nothing: no requirement it addresses, no bounded
         * context it affects. Nobody changing either will ever be pointed at it.
         */
        NO_OUTWARD_EDGE(Severity.FACT, "neither addressesRequirement nor affectsContext"),

        /**
         * The prose names an {@code ADR-n} the dataset does not hold - a reference to a deleted
         * record, to another numbering space (such as zero-padded file records) or a typo (skill rule
         * R6).
         */
        UNRESOLVED_DECISION_REFERENCE(Severity.FACT, "names a decision this dataset does not hold"),

        /**
         * The prose names a peer decision the graph does not connect to. Prose and graph disagree,
         * and only the graph is followable (skill rule R7).
         */
        DECISION_REFERENCE_WITHOUT_EDGE(Severity.FACT,
                "names a decision it has no supersedes/supersededBy/relatedTo edge to"),

        /**
         * An issue, PR or commit number in the text. Sometimes the subject of the decision, usually
         * a reference that ages worse than the decision does (skill rule R3).
         */
        TRACKER_REFERENCE(Severity.SUSPICION, "tracker reference"),

        /**
         * A host, address or port literal. Sometimes the thing decided, usually an implementation
         * detail that will be wrong before the decision is (skill rule R2).
         */
        ADDRESS_LITERAL(Severity.SUSPICION, "address or port literal"),

        /**
         * "today", "currently", "not yet", "so far" and their german counterparts in {@code decision}
         * or a consequence: true the day it was written, quietly false later. Legitimate in
         * {@code context}, which describes the situation the decision was taken in, and therefore
         * not looked for there (skill rule R4).
         */
        STATUS_PROSE(Severity.SUSPICION, "status prose - true when written, silently false later"),

        /**
         * Two records whose titles name near enough the same subject. Whether they are one decision
         * recorded twice, two facets of one subject that merely fail to reference each other, or
         * genuinely separate is a reading, never a match count.
         */
        POSSIBLE_DUPLICATE(Severity.SUSPICION, "near-identical title to another decision");

        private final Severity severity;
        private final String label;

        Rule(Severity severity, String label) {
            this.severity = severity;
            this.label = label;
        }

        /** @return the class this rule reports under */
        public Severity severity() {
            return severity;
        }

        /** @return the sentence naming this rule, as a presentation shows it */
        public String label() {
            return label;
        }
    }

    /**
     * One thing found on one decision.
     *
     * @param code     the business code of the decision the finding is about
     * @param rule     which check produced it
     * @param field    where in the record it sits ({@code "context"}, {@code "decision"},
     *                 {@code "consequence 2"}, {@code "considered option 1"}), or {@code null} for a
     *                 finding about the record as a whole
     * @param evidence the literal that triggered it (the matched text, or a peer decision's code),
     *                 or {@code null} where the rule's own label already says everything - the raw
     *                 match rather than a rewritten one, so a reader can search for it
     */
    public record Finding(String code, Rule rule, String field, String evidence) {

        public Finding {
            Objects.requireNonNull(code, "code");
            Objects.requireNonNull(rule, "rule");
        }
    }

    /**
     * The outcome of one check run.
     *
     * @param checkedCount how many decisions were actually read - the denominator every finding
     *                     count is to be read against
     * @param skipped      the recorded decisions that could not be read, each with its reason, and
     *                     are therefore not part of the run - not empty means the corpus was not
     *                     fully visible
     * @param findings     every finding of both severities, ordered by decision and rule; empty when
     *                     there is nothing to report
     */
    public record Report(int checkedCount, List<SkippedDecision> skipped, List<Finding> findings) {

        public Report {
            if (checkedCount < 0) {
                throw new IllegalArgumentException("checkedCount must not be negative: " + checkedCount);
            }
            skipped = skipped == null ? List.of() : List.copyOf(skipped);
            findings = findings == null ? List.of() : List.copyOf(findings);
        }

        /** @return how many recorded decisions could not be read; never negative */
        public int skippedCount() {
            return skipped.size();
        }

        /** @return the findings decidable without judgement, in report order */
        public List<Finding> facts() {
            return bySeverity(Severity.FACT);
        }

        /** @return the findings a reader has to rule on, in report order */
        public List<Finding> suspicions() {
            return bySeverity(Severity.SUSPICION);
        }

        /**
         * What this run did not look at - {@link DecisionRecordCheck#NOT_CHECKED}, carried on the
         * report so that a presentation showing findings has the boundary of the check in the same
         * hand.
         *
         * @return the rules left to a human reviewer, never empty
         */
        public List<String> notChecked() {
            return NOT_CHECKED;
        }

        private List<Finding> bySeverity(Severity severity) {
            List<Finding> selected = new ArrayList<>();
            for (Finding finding : findings) {
                if (finding.rule().severity() == severity) {
                    selected.add(finding);
                }
            }
            return List.copyOf(selected);
        }
    }

    /**
     * Checks every readable decision of the corpus and returns the findings, grouped by severity
     * but never filtered.
     *
     * @param corpus the decisions of one dataset, read in one language variant per field
     * @return the report, never {@code null}; empty of findings for a corpus with nothing to say
     */
    public static Report run(final DecisionCorpus corpus) {
        Objects.requireNonNull(corpus, "corpus");
        List<DecisionRecord> records = corpus.records();
        Set<String> heldCodes = new LinkedHashSet<>();
        records.forEach(record -> heldCodes.add(record.code()));
        // A LinkedHashSet, not a list: the same pattern twice in one field is one finding, and a
        // reader who has already been told about it is not told again.
        Set<Finding> findings = new LinkedHashSet<>();
        records.forEach(record -> findings.addAll(checkRecord(record, heldCodes)));
        findings.addAll(duplicateTitleSuspicions(records));
        List<Finding> ordered = new ArrayList<>(findings);
        ordered.sort(REPORT_ORDER);
        List<SkippedDecision> skipped = new ArrayList<>(corpus.skipped());
        skipped.sort(SKIPPED_ORDER);
        return new Report(records.size(), skipped, ordered);
    }

    /** Every finding about one decision: the record-level facts first, then its prose. */
    private static List<Finding> checkRecord(DecisionRecord record, Set<String> heldCodes) {
        List<Finding> findings = new ArrayList<>();
        if (record.status() == DecisionRecord.Status.PROPOSED && record.decisionDate() != null) {
            findings.add(new Finding(record.code(), Rule.DECISION_DATE_WHILE_PROPOSED, null, null));
        }
        if (record.consequences().isEmpty()) {
            findings.add(new Finding(record.code(), Rule.NO_CONSEQUENCE, null, null));
        }
        if (record.consideredOptions().isEmpty()) {
            findings.add(new Finding(record.code(), Rule.NO_CONSIDERED_OPTION, null, null));
        } else if (record.status().taken()
                && record.consideredOptions().stream().noneMatch(DecisionRecord.ConsideredOption::chosen)) {
            // Only from ACCEPTED on (kogn-io/arknet#427): PROPOSED means precisely that nothing has
            // been chosen yet, and a record with no options at all is already reported above - saying
            // it twice would make one gap look like two.
            findings.add(new Finding(record.code(), Rule.NO_CHOSEN_OPTION, null, null));
        }
        if (record.addressedRequirements().isEmpty() && record.affectedContexts().isEmpty()) {
            findings.add(new Finding(record.code(), Rule.NO_OUTWARD_EDGE, null, null));
        }
        for (ProseField field : proseFields(record)) {
            findings.addAll(scanProse(record.code(), field, heldCodes, record.linkedDecisions()));
        }
        return findings;
    }

    /**
     * The record's readable text, field by field, each labelled the way the record names it so that
     * a finding can be walked to without counting.
     */
    private static List<ProseField> proseFields(DecisionRecord record) {
        List<ProseField> fields = new ArrayList<>();
        fields.add(new ProseField("name", record.name(), false));
        fields.add(new ProseField("context", record.context(), false));
        fields.add(new ProseField("decision", record.decision(), true));
        for (DecisionRecord.Consequence consequence : record.consequences()) {
            fields.add(new ProseField("consequence " + consequence.position(), consequence.statement(), true));
        }
        for (DecisionRecord.ConsideredOption option : record.consideredOptions()) {
            fields.add(new ProseField("considered option " + option.position(), option.name(), false));
            fields.add(new ProseField("considered option " + option.position() + " rationale",
                    option.rationale(), false));
        }
        return fields;
    }

    /** Everything one text field has to say, in the fixed order the report renders it in. */
    private static List<Finding> scanProse(String code, ProseField field, Set<String> heldCodes,
            Set<String> linkedCodes) {
        List<Finding> findings = new ArrayList<>();
        for (String named : matches(DECISION_REFERENCE, field.text())) {
            if (named.equals(code)) {
                // A record naming its own code is telling a reader which record they are in, not
                // pointing anywhere - there is no edge for it and none is missing.
                continue;
            }
            if (!heldCodes.contains(named)) {
                findings.add(new Finding(code, Rule.UNRESOLVED_DECISION_REFERENCE, field.name(), named));
            } else if (!linkedCodes.contains(named)) {
                findings.add(new Finding(code, Rule.DECISION_REFERENCE_WITHOUT_EDGE, field.name(), named));
            }
        }
        for (String tracker : matches(TRACKER_REFERENCE, field.text())) {
            findings.add(new Finding(code, Rule.TRACKER_REFERENCE, field.name(), tracker));
        }
        for (String literal : matches(ADDRESS_LITERAL, field.text())) {
            findings.add(new Finding(code, Rule.ADDRESS_LITERAL, field.name(), literal));
        }
        if (field.statusProseMatters()) {
            for (String adverb : matches(STATUS_PROSE, field.text())) {
                findings.add(new Finding(code, Rule.STATUS_PROSE, field.name(), adverb));
            }
        }
        return findings;
    }

    /**
     * Pairs of decisions whose titles name near enough the same subject, reported once - on the later
     * of the two, naming the earlier. The later one is the one a reader would fold away, and
     * reporting the pair from both ends would double a corpus-wide count that is a hint to begin
     * with.
     */
    private static List<Finding> duplicateTitleSuspicions(List<DecisionRecord> records) {
        List<DecisionRecord> byNumber = records.stream()
                .sorted(Comparator.<DecisionRecord>comparingInt(
                                record -> CodeCounter.runningNumber(CODE_PREFIX, record.code()))
                        .thenComparing(DecisionRecord::code))
                .toList();
        List<Set<String>> titleWords = byNumber.stream().map(record -> subjectWords(record.name())).toList();
        List<Finding> findings = new ArrayList<>();
        for (int later = 1; later < byNumber.size(); later++) {
            for (int earlier = 0; earlier < later; earlier++) {
                if (nameTheSameSubject(titleWords.get(later), titleWords.get(earlier))) {
                    findings.add(new Finding(byNumber.get(later).code(), Rule.POSSIBLE_DUPLICATE, null,
                            byNumber.get(earlier).code()));
                }
            }
        }
        return findings;
    }

    /** The subject-carrying words of a title: lowercased, function words and two-letter words gone. */
    private static Set<String> subjectWords(String title) {
        Set<String> words = new LinkedHashSet<>();
        for (String word : TITLE_SEPARATOR.split(title.toLowerCase(Locale.ROOT))) {
            if (word.length() > TITLE_NOISE_WORD_LENGTH && !TITLE_NOISE_WORDS.contains(word)) {
                words.add(word);
            }
        }
        return words;
    }

    private static boolean nameTheSameSubject(Set<String> left, Set<String> right) {
        Set<String> shared = new LinkedHashSet<>(left);
        shared.retainAll(right);
        if (shared.size() < DUPLICATE_MIN_SHARED_WORDS) {
            return false;
        }
        Set<String> union = new LinkedHashSet<>(left);
        union.addAll(right);
        return (double) shared.size() / union.size() >= DUPLICATE_TITLE_SIMILARITY;
    }

    private static List<String> matches(Pattern pattern, String text) {
        List<String> found = new ArrayList<>();
        Matcher matcher = pattern.matcher(text);
        while (matcher.find()) {
            found.add(matcher.group());
        }
        return found;
    }

    /**
     * One readable text field of a record.
     *
     * @param name               the field's name as the record names it
     * @param text               its content in the language variant this run read
     * @param statusProseMatters whether "today"/"currently" is a smell here - true for the decision
     *                           and its consequences, false for the context, which legitimately
     *                           describes the situation at the time (skill rule R4)
     */
    private record ProseField(String name, String text, boolean statusProseMatters) {
    }
}
