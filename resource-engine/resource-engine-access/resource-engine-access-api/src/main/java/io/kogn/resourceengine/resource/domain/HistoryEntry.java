// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package io.kogn.resourceengine.resource.domain;

import java.util.Objects;
import java.util.Optional;

import io.kogn.rdf.terms.IRI;

/**
 * One entry of a resource's history.
 *
 * @param sequence  its running number
 * @param tombstone whether it records a deletion rather than a published version
 * @param created   when it was recorded, ISO-8601
 * @param version   the content-addressed version it names, empty for a tombstone without one
 * @param comment   its comment, if any
 * @param creator   the agent its write named as creator, empty if the write named none
 */
public record HistoryEntry(long sequence, boolean tombstone, String created, Optional<String> version,
        Optional<String> comment, Optional<IRI> creator) {

    /** Checks the components. */
    public HistoryEntry {
        Objects.requireNonNull(created, "created");
        Objects.requireNonNull(version, "version");
        Objects.requireNonNull(comment, "comment");
        Objects.requireNonNull(creator, "creator");
    }
}
