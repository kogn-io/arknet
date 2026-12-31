// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package io.kogn.resourceengine.resource.application.port.in;

import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * Something a resource has at most once by the rules of its types, such as a label field. A single class
 * never offers two; a stored resource typed with several unrelated classes can. That is an answer, not an
 * error: a reader decides itself how it shows such a resource.
 *
 * @param candidates what the types offer: none, the one, or all that contradict each other, in a stable order
 * @param <T>        what is offered
 */
public record AtMostOne<T>(List<T> candidates) {

    /** Copies the candidates. */
    public AtMostOne {
        candidates = List.copyOf(Objects.requireNonNull(candidates, "candidates"));
    }

    /**
     * The one the types agree on.
     *
     * @return the one, empty if the types offer none or contradict each other
     */
    public Optional<T> agreed() {
        return candidates.size() == 1 ? Optional.of(candidates.getFirst()) : Optional.empty();
    }

    /**
     * Whether the types contradict each other.
     *
     * @return true for more than one candidate
     */
    public boolean ambiguous() {
        return candidates.size() > 1;
    }
}
