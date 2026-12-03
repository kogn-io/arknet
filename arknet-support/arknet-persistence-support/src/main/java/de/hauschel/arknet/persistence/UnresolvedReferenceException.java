// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package de.hauschel.arknet.persistence;

/**
 * Thrown when a cross-bounded-context reference cannot be resolved unambiguously against the
 * target project's store during strict resolve-before-write.
 *
 * <p><strong>Strict reference resolution.</strong> Several bounded contexts share one
 * per-project store. Before a candidate graph is written, every cross-BC reference it carries
 * is resolved against that store by looking up the referenced resource's stable identity. If the
 * identity matches no resource, or more than one, the write is aborted and nothing is persisted -
 * dangling cross-references are never created. The pattern covers edges such as a requirement's
 * {@code arkreq:usesTerm}, resolved by the term's {@code dcterms:identifier}.</p>
 *
 * <p>The message is deliberately didactic: it names the missing/ambiguous reference and points
 * at the resource that would have to be created or disambiguated, by its business code.</p>
 */
public class UnresolvedReferenceException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    public UnresolvedReferenceException(String message) {
        super(message);
    }
}
