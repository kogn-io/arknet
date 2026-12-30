// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package io.kogn.resourceengine.kernel;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import org.junit.jupiter.api.Test;

/**
 * Domain invariant tests for {@link DatasetKey}.
 *
 * <p>Pure, framework-free unit tests - they guard the value object's contract.</p>
 */
class DatasetKeyTest {

    @Test
    void holdsItsValue() {
        DatasetKey datasetKey = new DatasetKey("team-a");

        assertEquals("team-a", datasetKey.value());
    }

    @Test
    void rejectsNullValue() {
        assertThrows(NullPointerException.class, () -> new DatasetKey(null));
    }

    @Test
    void rejectsBlankValue() {
        assertThrows(IllegalArgumentException.class, () -> new DatasetKey(" "));
    }

    /**
     * Moved here from {@code DatasetServiceTest} along with the type itself: the reserved value is
     * an invariant of {@link DatasetKey}, so it belongs to the type's own test rather than to the
     * test of a service that happens to construct one.
     */
    @Test
    void rejectsTheReservedRegistryDatasetValue() {
        assertThrows(IllegalArgumentException.class, () -> new DatasetKey(DatasetKey.RESERVED_REGISTRY_DATASET));
    }
}
