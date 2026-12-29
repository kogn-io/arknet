// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package io.kogn.resourceengine.resource.application.port.out;

import java.util.Objects;
import java.util.Optional;

import io.kogn.rdf.terms.IRI;

/**
 * What every history entry of one write records about its origin.
 *
 * @param creator the agent the write names as its creator, empty for none
 * @param comment free text recorded with each entry, empty for none
 */
public record Authorship(Optional<IRI> creator, Optional<String> comment) {

    /** An entry without creator and comment. */
    public static final Authorship NONE = new Authorship(Optional.empty(), Optional.empty());

    /** Checks the components. */
    public Authorship {
        Objects.requireNonNull(creator, "creator");
        Objects.requireNonNull(comment, "comment");
    }
}
