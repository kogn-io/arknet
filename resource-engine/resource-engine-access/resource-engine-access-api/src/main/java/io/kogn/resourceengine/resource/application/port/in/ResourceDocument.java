// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package io.kogn.resourceengine.resource.application.port.in;

import java.util.Arrays;
import java.util.Objects;

/**
 * A resource as a serialized RDF document. Bytes, not text, so that a binary format fits as well; a text
 * format is encoded as UTF-8.
 *
 * @param mediaType the format, as the storage backend names it
 * @param bytes     the document
 */
public record ResourceDocument(String mediaType, byte[] bytes) {

    /**
     * Checks the components and copies the bytes.
     *
     * @param mediaType the format
     * @param bytes     the document
     */
    public ResourceDocument {
        Objects.requireNonNull(mediaType, "mediaType");
        bytes = Objects.requireNonNull(bytes, "bytes").clone();
    }

    /**
     * The document.
     *
     * @return a copy of the bytes
     */
    @Override
    public byte[] bytes() {
        return bytes.clone();
    }

    @Override
    public boolean equals(final Object other) {
        return other instanceof ResourceDocument document && mediaType.equals(document.mediaType)
                && Arrays.equals(bytes, document.bytes);
    }

    @Override
    public int hashCode() {
        return 31 * mediaType.hashCode() + Arrays.hashCode(bytes);
    }

    @Override
    public String toString() {
        return "ResourceDocument[mediaType=" + mediaType + ", " + bytes.length + " bytes]";
    }
}
