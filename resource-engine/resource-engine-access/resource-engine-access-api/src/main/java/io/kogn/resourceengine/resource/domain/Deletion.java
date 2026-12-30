// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package io.kogn.resourceengine.resource.domain;

import java.util.Objects;
import java.util.Optional;

import io.kogn.rdf.terms.IRI;
import io.kogn.rdf.terms.ReadableGraph;

/**
 * A deleted resource.
 *
 * @param resource    its IRI
 * @param deletedAt   when it was deleted, ISO-8601; empty for a deletion from before versioning
 * @param comment     the comment of the deletion, if any
 * @param code        the business code it kept, if any
 * @param lastVersion its last version under its own IRI - its statements, those of the children it owned
 *                    and of the blank nodes reachable from them -, empty if not recorded
 */
public record Deletion(IRI resource, Optional<String> deletedAt, Optional<String> comment, Optional<String> code,
        ReadableGraph lastVersion) {

    /** Checks the components. */
    public Deletion {
        Objects.requireNonNull(resource, "resource");
        Objects.requireNonNull(deletedAt, "deletedAt");
        Objects.requireNonNull(comment, "comment");
        Objects.requireNonNull(code, "code");
        Objects.requireNonNull(lastVersion, "lastVersion");
    }
}
