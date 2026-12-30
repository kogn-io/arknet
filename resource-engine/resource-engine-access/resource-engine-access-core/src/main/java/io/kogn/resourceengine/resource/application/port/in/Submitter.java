// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package io.kogn.resourceengine.resource.application.port.in;

import java.util.Objects;
import java.util.Optional;

/**
 * Who a submitted document says it comes from, as the client reports it; nothing here is verified.
 *
 * @param actor  the business code of an actor in the dataset's actor register ({@code ACTOR-N}); the
 *               engine records the actor as the creator of every history entry the document adds, and
 *               rejects the document if the code names no actor of the dataset. Empty if the client
 *               named none: the document is still applied, its entries carry no creator
 * @param client the client software as it names itself, such as {@code "claude-code 2.1.0"}; recorded
 *               as the comment of the same entries, empty if unknown
 */
public record Submitter(Optional<String> actor, Optional<String> client) {

    /** A submitter that names neither an actor nor its software. */
    public static final Submitter UNNAMED = new Submitter(Optional.empty(), Optional.empty());

    /**
     * Checks the components; a blank actor or client counts as none.
     */
    public Submitter {
        actor = Objects.requireNonNull(actor, "actor").filter(value -> !value.isBlank()).map(String::strip);
        client = Objects.requireNonNull(client, "client").filter(value -> !value.isBlank()).map(String::strip);
    }
}
