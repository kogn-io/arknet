// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package io.kogn.resourceengine.resource.domain;

import java.util.Objects;
import java.util.Optional;
import java.util.regex.Pattern;

import io.kogn.resourceengine.kernel.ResourceId;
import io.kogn.resourceengine.kernel.UuidResourceIdFactory;

/**
 * The base of the application every resource IRI lies under, and the check of an IRI a create names
 * itself against it (ADR-77).
 *
 * <p>An IRI lies under the base if it starts with it, character by character, and goes on. What a
 * client that normalises IRIs would move out of the base - a path segment {@code .} or {@code ..},
 * percent-encoded or not - does not lie under it, and a fragment belongs to the children of a
 * resource (ADR-64).</p>
 *
 * @param value the base, of the form {@link UuidResourceIdFactory#requireBase} accepts
 */
public record ResourceIriBase(String value) {

    /**
     * When a create names its IRI itself, as every text for a caller says it: advice, checked by nothing.
     * It ends without a full stop, so that a text can go on after it.
     */
    public static final String ADVICE = "Choose an IRI only if you already have a stable key of your own for the"
            + " resource, so that the create can be repeated safely; otherwise write a blank node and let the store"
            + " assign the IRI. Do not invent a descriptive IRI, such as one ending in /login";

    /** {@code .} and {@code ..} as a path segment, each dot also as {@code %2e}. */
    private static final Pattern DOT_SEGMENT = Pattern.compile("(?i)(?:^|/)(?:\\.|%2e){1,2}(?:/|$)");
    private static final char FRAGMENT = '#';
    private static final char QUERY = '?';

    /**
     * Checks the base.
     *
     * @param value the base
     * @throws IllegalArgumentException if it is not of the required form
     */
    public ResourceIriBase {
        UuidResourceIdFactory.requireBase(value);
    }

    /**
     * Why a create may not name {@code iri} as the IRI of its new resource.
     *
     * @param iri the IRI a document names
     * @return the reason, empty if the create may name it
     */
    public Optional<String> refusal(final String iri) {
        Objects.requireNonNull(iri, "iri");
        if (iri.indexOf(FRAGMENT) >= 0) {
            return Optional.of("it carries a '#', which belongs to the children of a resource");
        }
        if (!iri.startsWith(value)) {
            return Optional.of("it does not start with <" + value + ">");
        }
        String rest = iri.substring(value.length());
        if (rest.isEmpty()) {
            return Optional.of("it is the base itself, with nothing after it");
        }
        int query = rest.indexOf(QUERY);
        if (DOT_SEGMENT.matcher(query < 0 ? rest : rest.substring(0, query)).find()) {
            return Optional.of("it has a path segment \".\" or \"..\", which leads out of the IRI as written");
        }
        try {
            ResourceId.of(iri);
        } catch (IllegalArgumentException e) {
            return Optional.of("it is no valid IRI: " + e.getMessage());
        }
        return Optional.empty();
    }
}
