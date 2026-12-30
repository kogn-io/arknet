// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package io.kogn.resourceengine.mcpsupport;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;

import org.junit.jupiter.api.Test;

/**
 * Domain invariant tests for {@link UnresolvedDatasetAnchorException}.
 *
 * <p>Round-trips {@code anchor()} for both constructors: nothing else in the repository calls or
 * asserts it, so an accidental swap of the constructor's two {@code String} parameters (anchor,
 * message) would otherwise compile cleanly and go unnoticed.</p>
 */
class UnresolvedDatasetAnchorExceptionTest {

    @Test
    void twoArgConstructorRoundTripsANonNullAnchor() {
        UnresolvedDatasetAnchorException e = new UnresolvedDatasetAnchorException("/home/a/arknet", "no dataset");

        assertEquals("/home/a/arknet", e.anchor());
        assertEquals("no dataset", e.getMessage());
    }

    @Test
    void twoArgConstructorRoundTripsANullAnchor() {
        UnresolvedDatasetAnchorException e = new UnresolvedDatasetAnchorException(null, "no anchor at all");

        assertNull(e.anchor());
        assertEquals("no anchor at all", e.getMessage());
    }

    @Test
    void threeArgConstructorRoundTripsANonNullAnchor() {
        RuntimeException cause = new RuntimeException("unknown anchor");

        UnresolvedDatasetAnchorException e =
                new UnresolvedDatasetAnchorException("/home/a/arknet", "no dataset", cause);

        assertEquals("/home/a/arknet", e.anchor());
        assertEquals("no dataset", e.getMessage());
        assertSame(cause, e.getCause());
    }

    @Test
    void threeArgConstructorRoundTripsANullAnchor() {
        RuntimeException cause = new RuntimeException("unknown anchor");

        UnresolvedDatasetAnchorException e = new UnresolvedDatasetAnchorException(null, "no anchor at all", cause);

        assertNull(e.anchor());
        assertEquals("no anchor at all", e.getMessage());
        assertSame(cause, e.getCause());
    }

    @Test
    void rejectsANullMessage() {
        assertThrows(NullPointerException.class,
                () -> new UnresolvedDatasetAnchorException("/home/a/arknet", null));
    }

    @Test
    void rejectsANullMessageWithACause() {
        assertThrows(NullPointerException.class,
                () -> new UnresolvedDatasetAnchorException("/home/a/arknet", null, new RuntimeException()));
    }
}
