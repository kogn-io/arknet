// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package de.hauschel.arknet.actor.adapter.kogniordf.migration;

/**
 * The IRIs the migration steps of this adapter heal, frozen as release v0.12.0 stored them. A step
 * never reads an IRI from the live vocabulary: a later rename must not change what an old step
 * matches.
 */
final class V0_12_0Iris {

    private static final String ARKPROC = "https://w3id.org/arknet/process#";
    private static final String ARKNET = "https://w3id.org/arknet/core#";

    static final String ACTOR = ARKPROC + "Actor";
    static final String HUMAN_ACTOR = ARKPROC + "HumanActor";
    static final String SYSTEM_ACTOR = ARKPROC + "SystemActor";
    static final String LEGAL_ACTOR = ARKPROC + "LegalActor";
    static final String GROUP_ACTOR = ARKPROC + "GroupActor";
    static final String ROLE = ARKPROC + "Role";

    static final String NAME = ARKNET + "name";
    static final String DESCRIPTION = ARKNET + "description";

    private V0_12_0Iris() {
    }
}
