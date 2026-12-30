// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package io.kogn.resourceengine.permission;

import java.util.Objects;
import java.util.Optional;

/**
 * The user on whose behalf an application calls the resource engine.
 *
 * <p>Who the users are and how one proves to be one is the application's business; the engine takes the
 * identifier as it is given (ADR-79). It is not the actor recorded as the creator of a change: that one
 * the client reports itself, so nothing a user may do can follow from it.</p>
 *
 * @param id the identifier the application knows the user by, empty if the call names no user; see
 *           {@link #NOT_NAMED}
 */
public record User(Optional<String> id) {

    /** The call names no user. An explicit value, so that nobody leaves the user out unnoticed. */
    public static final User NOT_NAMED = new User(Optional.empty());

    /**
     * Checks the identifier.
     *
     * @throws IllegalArgumentException if the identifier is blank: an application that lost its user must
     *                                  not pass for one that names none on purpose
     */
    public User {
        Objects.requireNonNull(id, "id");
        if (id.filter(String::isBlank).isPresent()) {
            throw new IllegalArgumentException("the identifier of a user is blank; a call without a user passes"
                    + " User.NOT_NAMED");
        }
    }

    /**
     * A named user.
     *
     * @param id the identifier the application knows the user by, taken as it is
     * @return the user
     * @throws IllegalArgumentException if the identifier is blank
     */
    public static User of(final String id) {
        return new User(Optional.of(id));
    }
}
