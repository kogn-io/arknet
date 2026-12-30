// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package io.kogn.resourceengine.resource.domain;

/** What a caller is told about naming the IRI of a new resource itself (ADR-77). */
public final class IriAdvice {

    /**
     * When a create names its IRI itself, as every text for a caller says it: advice, checked by nothing.
     * It ends without a full stop, so that a text can go on after it.
     */
    public static final String TEXT = "Choose an IRI only if you already have a stable key of your own for the"
            + " resource, so that the create can be repeated safely; otherwise write a blank node and let the store"
            + " assign the IRI. Do not invent a descriptive IRI, such as one ending in /login";

    private IriAdvice() {
    }
}
