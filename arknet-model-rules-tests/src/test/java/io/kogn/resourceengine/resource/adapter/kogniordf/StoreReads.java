// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package io.kogn.resourceengine.resource.adapter.kogniordf;

import java.util.List;

import io.kogn.resourceengine.kernel.DatasetKey;
import io.kogn.resourceengine.persistence.RdfNode;
import io.kogn.resourceengine.persistence.StoreReader;
import io.kogn.resourceengine.persistence.StoreResource;
import io.kogn.resourceengine.persistence.Triple;
import io.kogn.resourceengine.persistence.VersionEntry;

/**
 * The per-resource reads these tests assert on, built from {@link StoreReader}'s production reads:
 * the statements of one subject, the statements pointing at it and its history. No production
 * caller needs them, so they live here rather than on {@link StoreReader}.
 *
 * <p>{@code resource-engine-access-adapter-kogniordf} carries a copy of this class, so a change here belongs there
 * too. The two are not shared through {@code resource-engine-persistence-test}: that module would
 * then depend on {@code resource-engine-persistence}, which already depends on it in test scope (a
 * Maven cycle), and it would put its example vocabulary on the classpath of the tests of the
 * shipped rules. The repository builds no {@code test-jar} either.
 */
final class StoreReads {

    private StoreReads() {
    }

    /**
     * The statements whose subject is {@code iri} in the dataset's content graph.
     *
     * @param reader  the reader over the test store
     * @param dataset the dataset to read
     * @param iri     the subject IRI, or a blank-node reference as {@link StoreReader} renders it
     * @return the outgoing statements; empty for an unknown subject
     */
    static List<Triple> outgoing(StoreReader reader, DatasetKey dataset, String iri) {
        return reader.readSnapshot(dataset).resources().stream()
                .filter(resource -> resource.iri().equals(iri))
                .findFirst()
                .map(StoreResource::outgoing)
                .orElse(List.of());
    }

    /**
     * The statements whose object is the resource {@code iri} in the dataset's content graph.
     *
     * @param reader  the reader over the test store
     * @param dataset the dataset to read
     * @param iri     the object IRI, or a blank-node reference as {@link StoreReader} renders it
     * @return the incoming statements
     */
    static List<Triple> incoming(StoreReader reader, DatasetKey dataset, String iri) {
        return reader.readSnapshot(dataset).resources().stream()
                .flatMap(resource -> resource.outgoing().stream())
                .filter(triple -> triple.object() instanceof RdfNode.Resource object && object.iri().equals(iri))
                .toList();
    }

    /**
     * The library history of one resource, oldest first, read in one read transaction.
     *
     * @param reader  the reader over the test store
     * @param dataset the dataset to read
     * @param iri     the resource's IRI
     * @return the history entries; empty for a blank-node reference
     */
    static List<VersionEntry> history(StoreReader reader, DatasetKey dataset, String iri) {
        return reader.read(dataset, tx -> reader.history(tx, iri));
    }
}
