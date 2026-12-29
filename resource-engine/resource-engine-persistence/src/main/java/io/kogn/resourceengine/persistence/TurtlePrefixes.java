// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package io.kogn.resourceengine.persistence;

import java.io.IOException;
import java.io.InputStream;
import java.util.SequencedMap;

import io.kogn.rdf.dataset.RDFImportException;

/**
 * Reads the prefixes a Turtle document declares.
 *
 * <p>The RDF library's {@code io.kogn.rdf.dataset.GraphImport} returns the triples of a document and
 * drops its prefixes. This port covers that gap; a storage backend implements it next to the ports of
 * the library (see {@link StorageBackend}).</p>
 */
@FunctionalInterface
public interface TurtlePrefixes {

    /**
     * Reads the declared prefixes, the empty one included, in the order the document declares them.
     *
     * @param turtle the document; the caller closes it
     * @return the namespace of each prefix, in document order
     * @throws IOException        if the document cannot be read
     * @throws RDFImportException if the document is not valid Turtle
     */
    SequencedMap<String, String> read(InputStream turtle) throws IOException;
}
