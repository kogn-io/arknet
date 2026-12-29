// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package io.kogn.resourceengine.kernel;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * Tests for {@link UuidResourceIdFactory}: every minted identity is a flat, opaque
 * {@code https://} IRI under the given base, and no two calls ever collide.
 */
class UuidResourceIdFactoryTest {

    private static final String BASE = "https://example.org/id/";

    private final UuidResourceIdFactory factory = new UuidResourceIdFactory(BASE);

    @Test
    void mintsAFlatOpaqueHttpsIri() {
        ResourceId id = factory.newId();

        assertTrue(id.value().matches("https://example\\.org/id/[0-9a-f-]{36}"), id.value());
    }

    @Test
    void mintsADifferentIdentityEveryTime() {
        assertNotEquals(factory.newId(), factory.newId());
    }

    @ParameterizedTest
    @ValueSource(strings = {"https://example.org/", "https://example.org/id/", "https://example.org:8443/a/b/"})
    void acceptsABaseEndingInASlash(final String base) {
        assertEquals(base, UuidResourceIdFactory.requireBase(base));
    }

    @ParameterizedTest
    @ValueSource(strings = {"", " ", "id/", "/id/", "urn:example:id/", "http://example.org/id/", "https://",
            "https:///id/", "https://example.org", "https://example.org/id", "https://example.org/id#",
            "https://example.org/id#a/", "https://example.org/id?", "https://example.org/id?a=/",
            "https://example.org/a b/", " https://example.org/id/", "https://example.org/id/ ",
            "https://example.org/id/\n", "https://example.org/<id>/", "https://example.org/{id}/"})
    void refusesEverythingElse(final String base) {
        assertThrows(IllegalArgumentException.class, () -> new UuidResourceIdFactory(base));
    }
}
