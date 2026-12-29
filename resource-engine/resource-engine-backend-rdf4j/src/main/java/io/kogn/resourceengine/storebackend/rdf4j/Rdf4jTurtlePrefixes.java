// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package io.kogn.resourceengine.storebackend.rdf4j;

import java.io.IOException;
import java.io.InputStream;
import java.util.LinkedHashMap;
import java.util.Objects;
import java.util.SequencedMap;

import org.eclipse.rdf4j.rio.RDFFormat;
import org.eclipse.rdf4j.rio.RDFParseException;
import org.eclipse.rdf4j.rio.Rio;
import org.eclipse.rdf4j.rio.helpers.AbstractRDFHandler;

import io.kogn.rdf.dataset.RDFImportException;

import io.kogn.resourceengine.persistence.TurtlePrefixes;

/**
 * Reads the prefixes of a Turtle document with RDF4J's parser. It listens to the declarations as the
 * parser meets them: the namespaces of a parsed model come sorted by prefix, not in document order.
 */
public final class Rdf4jTurtlePrefixes implements TurtlePrefixes {

    @Override
    public SequencedMap<String, String> read(final InputStream turtle) throws IOException {
        Objects.requireNonNull(turtle, "turtle");
        SequencedMap<String, String> prefixes = new LinkedHashMap<>();
        try {
            Rio.createParser(RDFFormat.TURTLE)
                    .setRDFHandler(new AbstractRDFHandler() {
                        @Override
                        public void handleNamespace(final String prefix, final String namespace) {
                            prefixes.put(prefix, namespace);
                        }
                    })
                    .parse(turtle, "");
        } catch (RDFParseException e) {
            throw new RDFImportException("not valid Turtle: " + e.getMessage(), e);
        }
        return prefixes;
    }
}
