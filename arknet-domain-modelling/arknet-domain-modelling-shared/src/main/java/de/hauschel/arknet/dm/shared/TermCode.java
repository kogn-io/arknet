// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package de.hauschel.arknet.dm.shared;

import java.util.Objects;

/**
 * Human-readable business label of a {@code Term}, e.g. {@code TERM-1}.
 *
 * <p>Value object wrapping the business identifier. Generation of the running number is a
 * policy concern of the application layer, not of this type. This is deliberately separate
 * from {@code TermId}: the code is what a human types (as the object of a {@code submit} activity) and what
 * {@code dcterms:identifier} carries in the store - it is also how sibling bounded contexts
 * reference a term ({@code arkreq:usesTerm} resolves by {@code dcterms:identifier}). It
 * may in principle be relabelled without touching the term's underlying identity.</p>
 *
 * @param value the non-blank code string
 */
public record TermCode(String value) {

    public TermCode {
        Objects.requireNonNull(value, "value");
        if (value.isBlank()) {
            throw new IllegalArgumentException("TermCode must not be blank");
        }
    }
}
