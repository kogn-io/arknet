// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package io.kogn.resourceengine.persistence;

import java.util.Objects;

import io.kogn.resourceengine.kernel.ResourceId;
import io.kogn.resourceengine.kernel.UuidResourceIdFactory;

/**
 * The IRIs of the export envelope ({@link ExportMetadata}) that belong to the application.
 *
 * @param graph       the named graph the envelope lives in, {@link StoreIris#exportMetadataGraph()} -
 *                    named like the internal graphs of a dataset even though it is never stored
 * @param exportBase  the base of the opaque IRI minted for each export activity: every export is its
 *                    own event, so two dumps never claim to be the same one
 * @param serverAgent the exporting software itself - one stable IRI, not minted per export: which
 *                    build of it ran is said by its {@code owl:versionInfo}, not by a fresh identity
 */
public record ExportIris(String graph, String exportBase, String serverAgent) {

    /**
     * @throws IllegalArgumentException if {@code exportBase} is no base for IRIs or
     *                                  {@code serverAgent} no absolute https IRI
     */
    public ExportIris {
        Objects.requireNonNull(graph, "graph");
        UuidResourceIdFactory.requireBase(exportBase);
        ResourceId.of(serverAgent);
    }
}
