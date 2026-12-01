// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package de.hauschel.arknet.analysis.domain;

import java.time.LocalDate;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * One recorded architecture decision as this context reads it from the published language of the
 * decision context: the fields {@link DecisionRecordCheck} looks at, each multilingual one already
 * resolved to the one language variant the run reads.
 *
 * <p>Not the decision context's own aggregate and no copy of it. It carries no identity beyond the
 * business code, no lifecycle and no invariant beyond "the fields are there"; whatever the decision
 * context enforces on a write is that context's business. What a reader of the published language
 * cannot tell from the triples - which peer a {@code relatedTo} edge written on the other side
 * connects to - arrives already merged in {@link #linkedDecisions}.</p>
 *
 * @param code               the business code ({@code ADR-n})
 * @param name               the decision's title in the language variant read
 * @param status             the lifecycle status
 * @param decisionDate       the recorded decision date, or {@code null} when none is recorded
 * @param context            why the decision was necessary
 * @param decision           what was decided
 * @param consequences       the consequences in position order, possibly empty
 * @param consideredOptions  the considered options in position order, possibly empty
 * @param addressedRequirements the IRIs of the requirements the decision addresses
 * @param affectedContexts   the IRIs of the bounded contexts the decision affects
 * @param linkedDecisions    the codes of every peer decision this one is connected to by
 *                           supersession or cross-reference, in either direction
 */
public record DecisionRecord(String code, String name, Status status, LocalDate decisionDate, String context,
        String decision, List<Consequence> consequences, List<ConsideredOption> consideredOptions,
        List<String> addressedRequirements, List<String> affectedContexts, Set<String> linkedDecisions) {

    public DecisionRecord {
        Objects.requireNonNull(code, "code");
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(status, "status");
        Objects.requireNonNull(context, "context");
        Objects.requireNonNull(decision, "decision");
        consequences = consequences == null ? List.of() : List.copyOf(consequences);
        consideredOptions = consideredOptions == null ? List.of() : List.copyOf(consideredOptions);
        addressedRequirements = addressedRequirements == null ? List.of() : List.copyOf(addressedRequirements);
        affectedContexts = affectedContexts == null ? List.of() : List.copyOf(affectedContexts);
        linkedDecisions = linkedDecisions == null ? Set.of() : Set.copyOf(linkedDecisions);
    }

    /** The lifecycle status of a decision, as the decision context's ontology names them. */
    public enum Status {
        PROPOSED, ACCEPTED, REJECTED, DEPRECATED, SUPERSEDED;

        /**
         * Whether the decision has been taken at all. The three statuses beyond {@code ACCEPTED} are
         * only reachable from it, so each one means a choice was made once.
         *
         * @return {@code true} for {@code ACCEPTED}, {@code DEPRECATED} and {@code SUPERSEDED}
         */
        public boolean taken() {
            return this == ACCEPTED || this == DEPRECATED || this == SUPERSEDED;
        }
    }

    /**
     * One consequence of the decision.
     *
     * @param position  its position, starting at 1
     * @param statement its text in the language variant read
     */
    public record Consequence(int position, String statement) {

        public Consequence {
            Objects.requireNonNull(statement, "statement");
        }
    }

    /**
     * One considered option of the decision.
     *
     * @param position  its position, starting at 1
     * @param name      its short name in the language variant read
     * @param rationale why it was chosen or rejected, in the language variant read
     * @param chosen    whether it is the option the decision chose
     */
    public record ConsideredOption(int position, String name, String rationale, boolean chosen) {

        public ConsideredOption {
            Objects.requireNonNull(name, "name");
            Objects.requireNonNull(rationale, "rationale");
        }
    }
}
