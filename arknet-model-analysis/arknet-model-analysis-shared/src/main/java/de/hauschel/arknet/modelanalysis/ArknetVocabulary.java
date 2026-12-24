// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package de.hauschel.arknet.modelanalysis;

/**
 * The absolute IRIs of the {@code arknet:} core vocabulary ({@code arknet-core.ttl}) that more than
 * one bounded context writes, as Java {@code String} constants.
 *
 * <p>A property enters the core namespace only by an individual decision (ADR-68): it means the same
 * in several bounded contexts and refers to no resource of one. Each such property is named here
 * once, never as a constant of every context's vocabulary with the same value - two constants with
 * one value break every {@code Set.of}/{@code Map.of} that names both.</p>
 */
public final class ArknetVocabulary {

    /** The namespace itself - the prefix every term below is built on, not a term of its own. */
    public static final String NAMESPACE = "https://w3id.org/arknet/core#";

    /**
     * {@code arknet:position} - the 1-based, gap-free place of a child resource in its parent's list:
     * a step or acceptance criterion of BC-1, a consequence or considered option of BC-3
     * (kogn-io/arknet#357, #745).
     */
    public static final String POSITION = NAMESPACE + "position";

    /**
     * {@code arknet:name} - the human-readable name of a resource, multilingual (an ADR, a considered
     * option, a bounded context, an actor, a role).
     */
    public static final String NAME = NAMESPACE + "name";

    /** {@code arknet:description} - the free-text description of a resource, multilingual (an actor, a role). */
    public static final String DESCRIPTION = NAMESPACE + "description";

    private ArknetVocabulary() {
    }
}
