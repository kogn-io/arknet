// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package io.kogn.resourceengine.persistence;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.List;

import org.junit.jupiter.api.Test;

class StoreIrisTest {

    /** The local names are part of every store; the base is the application's. */
    @Test
    void theGraphsLieUnderTheGraphBaseWithFixedLocalNames() {
        assertEquals(List.of("https://example.org/graph/content", "https://example.org/graph/retained-codes",
                        "https://example.org/graph/schema", "https://example.org/graph/export-metadata"),
                List.of(ExampleIris.STORE.contentGraph(), ExampleIris.STORE.retainedCodesGraph(),
                        ExampleIris.STORE.schemaGraph(), ExampleIris.STORE.exportMetadataGraph()));
    }

    @Test
    void refusesABaseLocalNamesCannotBeAppendedTo() {
        assertThrows(IllegalArgumentException.class,
                () -> new StoreIris("https://example.org/id#", "https://example.org/"));
        assertThrows(IllegalArgumentException.class,
                () -> new StoreIris("https://example.org/", "https://example.org/graph"));
    }


    /** Pins the set itself: a graph added to or dropped from it changes what the model leaves out. */
    @Test
    void theInfrastructureGraphsAreTheLibraryGraphsTheRetainedCodesAndTheSchemaState() {
        assertEquals(List.of(
                "https://w3id.org/kognio/rdf/versioning/graph/published",
                "https://w3id.org/kognio/rdf/versioning/graph/content-store",
                "https://w3id.org/kognio/rdf/versioning/graph/history",
                "https://w3id.org/kognio/rdf/versioning/graph/config",
                ExampleIris.STORE.retainedCodesGraph(),
                ExampleIris.STORE.schemaGraph()), ExampleIris.STORE.infrastructureGraphs());
    }

    @Test
    void theContentGraphIsNoInfrastructureGraph() {
        assertFalse(ExampleIris.STORE.infrastructureGraphs().contains(ExampleIris.STORE.contentGraph()));
    }
}
