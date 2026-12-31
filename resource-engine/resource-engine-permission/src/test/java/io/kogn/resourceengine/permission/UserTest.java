// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package io.kogn.resourceengine.permission;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.Optional;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class UserTest {

    @Test
    void keepsTheIdentifierAsItIs() {
        assertEquals(Optional.of(" Kim@Example "), User.of(" Kim@Example ").id());
    }

    @Test
    void notNamedCarriesNoIdentifier() {
        assertEquals(Optional.empty(), User.NOT_NAMED.id());
    }

    /** A lost identifier must not turn into the user that is left out on purpose. */
    @ParameterizedTest
    @ValueSource(strings = {"", " ", "\t"})
    void refusesABlankIdentifier(final String id) {
        assertThrows(IllegalArgumentException.class, () -> User.of(id));
    }

    @Test
    void refusesNull() {
        assertThrows(NullPointerException.class, () -> User.of(null));
        assertThrows(NullPointerException.class, () -> new User(null));
    }
}
