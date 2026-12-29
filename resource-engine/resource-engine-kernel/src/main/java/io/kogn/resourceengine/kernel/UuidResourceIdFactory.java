// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package io.kogn.resourceengine.kernel;

import java.util.Objects;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * Default {@link ResourceIdFactory}: mints a flat, opaque {@link ResourceId} under the single
 * base IRI the application names (ADR-76).
 *
 * <p>The UUID minting scheme is the "kernel secret" {@link ResourceId}'s Javadoc refers to - no
 * bounded-context or resource-type segment appears in the IRI; the type of a resource lives in
 * {@code rdf:type}, not in its identity string. There is no default base: a forgotten one would
 * write lasting data into the namespace of another application.</p>
 */
public final class UuidResourceIdFactory implements ResourceIdFactory {

    /** The form {@link #requireBase} accepts, in words - for the message of whoever reads a setting. */
    public static final String BASE_FORM = "an absolute https IRI that ends in \"/\" and contains neither \"#\" nor"
            + " \"?\", for example https://example.org/id/";

    /** {@code https://<host>/}, optionally followed by path segments, ending in {@code /}. */
    private static final Pattern BASE = Pattern.compile("^https://[^/?#]+/(?:[^?#]*/)?$");

    private final String base;

    /**
     * @param base the base every minted IRI starts with, see {@link #requireBase}
     * @throws IllegalArgumentException if {@code base} is not of that form
     */
    public UuidResourceIdFactory(String base) {
        this.base = requireBase(base);
    }

    /**
     * Checks that local names can be appended to {@code base}. A base ending in {@code #} is refused
     * because a child resource is a fragment of its parent's IRI (ADR-64), which leaves the fragment
     * to the children.
     *
     * @param base the candidate base
     * @return {@code base}, unchanged
     * @throws IllegalArgumentException if {@code base} is not {@linkplain #BASE_FORM of this form} or
     *                                  contains a character {@link ResourceId#of} refuses
     */
    public static String requireBase(String base) {
        Objects.requireNonNull(base, "base");
        if (!BASE.matcher(base).matches()) {
            throw new IllegalArgumentException("not a base for IRIs: \"" + base + "\" - expected " + BASE_FORM);
        }
        return ResourceId.of(base).value();
    }

    @Override
    public ResourceId newId() {
        return ResourceId.of(base + UUID.randomUUID());
    }
}
