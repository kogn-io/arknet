// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package de.hauschel.arknet.mcp;

import io.kogn.resourceengine.kernel.ProjectId;
import io.kogn.resourceengine.resource.application.port.in.SubmitResult;
import io.kogn.resourceengine.resource.application.port.in.SubmittedChange;

/**
 * Identity-returning short forms on top of {@link SubmitSeed}: a test that asserts on the IRI of a
 * seeded resource, not only on its business code, takes it from here. A later document names an
 * earlier resource by that IRI, as {@code <iri>}.
 */
public final class SeededResources {

    private SeededResources() {
    }

    /**
     * Creates one resource and returns its IRI. {@code properties} is the predicate-object list of
     * the new resource, for example {@code a skos:Concept ; skos:prefLabel "Term"@en}.
     *
     * @param seed       the seed writing the store
     * @param project    the project whose dataset is written
     * @param properties the predicate-object list, without subject and final dot
     * @return the IRI the store minted for the new resource
     */
    public static String create(final SubmitSeed seed, final ProjectId project, final String properties) {
        final SubmitResult result = seed.submit(project,
                "[] a arkres:Create ; arkres:object _:seeded .\n_:seeded " + properties + " .\n");
        return result.changes().stream().filter(change -> change.kind() == SubmittedChange.Kind.CREATED)
                .findFirst().orElseThrow().iri();
    }

    /**
     * The IRI of the resource a result created under a business code.
     *
     * @param result what a document changed
     * @param code   the business code the store assigned
     * @return the IRI of the created resource
     */
    public static String iriOf(final SubmitResult result, final String code) {
        return result.changes().stream().filter(change -> code.equals(change.code())).findFirst()
                .orElseThrow(() -> new IllegalArgumentException(code + " not created by " + result.changes()))
                .iri();
    }
}
