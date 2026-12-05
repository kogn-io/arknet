// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package de.hauschel.arknet.analysis.domain;

import java.util.Objects;

/**
 * A recorded decision no reader could make sense of, and why.
 *
 * @param code   the business code of the decision
 * @param reason what made it unreadable, one phrase naming the data at fault
 */
public record SkippedDecision(String code, String reason) {

    public SkippedDecision {
        Objects.requireNonNull(code, "code");
        Objects.requireNonNull(reason, "reason");
    }
}
