// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package io.kogn.resourceengine.resource.application.port.in;

import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/**
 * One resource an accepted document changed, or created again without a change.
 *
 * @param kind  whether the resource was created, found unchanged, updated or deleted
 * @param iri   the resource's IRI; for a created resource the one the document named or the store minted
 * @param code  the resource's business code, {@code null} for a type without codes
 * @param texts the multilingual fields of an updated resource the document wrote; empty for every other
 *              kind, which has no earlier text a translation could belong to
 */
public record SubmittedChange(Kind kind, String iri, String code, List<WrittenText> texts) {

    /**
     * Checks the required fields and copies the list.
     *
     * @param kind  the kind of change
     * @param iri   the resource's IRI
     * @param code  the business code or {@code null}
     * @param texts the multilingual fields written
     */
    public SubmittedChange {
        Objects.requireNonNull(kind, "kind");
        Objects.requireNonNull(iri, "iri");
        texts = List.copyOf(Objects.requireNonNull(texts, "texts"));
    }

    /**
     * A change that wrote no multilingual field of a stored resource.
     *
     * @param kind the kind of change
     * @param iri  the resource's IRI
     * @param code the business code or {@code null}
     */
    public SubmittedChange(final Kind kind, final String iri, final String code) {
        this(kind, iri, code, List.of());
    }

    /** The kind of a change. */
    public enum Kind {
        /** The document created the resource. */
        CREATED,
        /** The document creates a resource that exists already with the same content; nothing was written. */
        UNCHANGED,
        /** The document changed fields or children of the resource. */
        UPDATED,
        /** The document deleted the resource; its history and its code stay. */
        DELETED
    }

    /**
     * The languages of one multilingual field the document wrote, against the state its transaction
     * read before the write. Facts only: whether a translation may be out of date is for the caller to
     * judge. Every language is a lower-case BCP-47 tag.
     *
     * @param child   the child of the resource that holds the field, empty for a field of the resource itself
     * @param field   the property IRI of the field
     * @param written the languages the document wrote, with a new text or the one already stored
     * @param changed the written languages whose text differs from the stored one
     * @param kept    the languages the field carried before the document and still carries after it
     */
    public record WrittenText(Optional<Child> child, String field, Set<String> written, Set<String> changed,
            Set<String> kept) {

        /**
         * Checks the components and copies the sets.
         */
        public WrittenText {
            Objects.requireNonNull(child, "child");
            Objects.requireNonNull(field, "field");
            written = Set.copyOf(written);
            changed = Set.copyOf(changed);
            kept = Set.copyOf(kept);
        }
    }

    /**
     * A child the document changed in place.
     *
     * @param field    the property IRI of the list that owns the child
     * @param position the position of the child after the document
     */
    public record Child(String field, int position) {

        /**
         * Checks the required field.
         */
        public Child {
            Objects.requireNonNull(field, "field");
        }
    }
}
