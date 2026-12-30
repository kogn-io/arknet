// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package io.kogn.resourceengine.resource.application.port.in;

import java.util.Objects;
import java.util.Optional;

/** What {@link ReadResourceDocument} found for a handle. */
public sealed interface DocumentReading
        permits DocumentReading.Found, DocumentReading.Deleted, DocumentReading.Unresolved {

    /**
     * The handle as the caller wrote it.
     *
     * @return the handle
     */
    String handle();

    /**
     * A living resource.
     *
     * @param handle   the handle as written
     * @param iri      the resource's IRI
     * @param document the resource
     */
    record Found(String handle, String iri, ResourceDocument document) implements DocumentReading {

        /** Checks the components. */
        public Found {
            Objects.requireNonNull(handle, "handle");
            Objects.requireNonNull(iri, "iri");
            Objects.requireNonNull(document, "document");
        }
    }

    /**
     * A deleted resource, or the code it kept.
     *
     * @param handle      the handle as written
     * @param iri         the IRI of the deleted resource
     * @param deletedAt   when it was deleted, ISO-8601; empty for a deletion from before versioning
     * @param comment     the comment of the deletion, if any
     * @param code        the business code it kept, if any
     * @param lastVersion its last version, empty if none is recorded
     */
    record Deleted(String handle, String iri, Optional<String> deletedAt, Optional<String> comment,
            Optional<String> code, Optional<ResourceDocument> lastVersion) implements DocumentReading {

        /** Checks the components. */
        public Deleted {
            Objects.requireNonNull(handle, "handle");
            Objects.requireNonNull(iri, "iri");
            Objects.requireNonNull(deletedAt, "deletedAt");
            Objects.requireNonNull(comment, "comment");
            Objects.requireNonNull(code, "code");
            Objects.requireNonNull(lastVersion, "lastVersion");
        }
    }

    /**
     * A handle that names no resource, or more than one.
     *
     * @param handle the handle as written
     * @param reason why it names no single resource
     */
    record Unresolved(String handle, String reason) implements DocumentReading {

        /** Checks the components. */
        public Unresolved {
            Objects.requireNonNull(handle, "handle");
            Objects.requireNonNull(reason, "reason");
        }
    }
}
