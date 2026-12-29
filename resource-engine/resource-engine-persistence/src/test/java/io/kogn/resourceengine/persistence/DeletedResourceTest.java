// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package io.kogn.resourceengine.persistence;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.Test;

class DeletedResourceTest {

    private static final String IRI = "https://example.org/req/1";
    private static final String IDENTIFIER = "http://purl.org/dc/terms/identifier";

    /** The code is the root's own identifier, never one a child of the slice carries. */
    @Test
    void theIdentifierIsTheRootsEvenIfAChildCarriesOne() {
        DeletedResource deleted = DeletedResource.fromTombstone(IRI, "2026-12-05T10:00:00Z", null, List.of(
                new Triple(IRI + "#ac-1", IDENTIFIER, new RdfNode.Literal("CHILD-1", null, null)),
                new Triple(IRI, IDENTIFIER, new RdfNode.Literal("FR-1", null, null))));

        assertEquals(Optional.of("FR-1"), deleted.identifier());
    }
}
