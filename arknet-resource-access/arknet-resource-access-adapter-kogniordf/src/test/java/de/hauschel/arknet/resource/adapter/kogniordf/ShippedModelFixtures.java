// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package de.hauschel.arknet.resource.adapter.kogniordf;

import de.hauschel.arknet.kernel.ProjectId;
import de.hauschel.arknet.resource.application.port.in.SubmitResult;

/**
 * What the tests of the model arknet ships share. They carry {@link #TAG} and run in a surefire
 * execution of their own, with the ontologies of the bounded contexts on the classpath and without
 * the example vocabulary the engine tests use.
 */
final class ShippedModelFixtures {

    /** Marks a test of the ontologies and shapes arknet ships; the POM of this module selects by it. */
    static final String TAG = "shipped-model";

    static final ProjectId PROJECT = new ProjectId("test-project");

    static final String PREFIXES = """
            @prefix arkres:  <https://w3id.org/arknet/resource#> .
            @prefix arknet:  <https://w3id.org/arknet/core#> .
            @prefix arkreq:  <https://w3id.org/arknet/requirements#> .
            @prefix arkarch: <https://w3id.org/arknet/architecture#> .
            @prefix arkddd:  <https://w3id.org/arknet/ddd#> .
            @prefix arkact: <https://w3id.org/arknet/actor#> .
            @prefix oslc_rm: <http://open-services.net/ns/rm#> .
            @prefix skos:    <http://www.w3.org/2004/02/skos/core#> .
            @prefix dcterms: <http://purl.org/dc/terms/> .
            """;

    private ShippedModelFixtures() {
    }

    static String iriOf(final SubmitResult result, final String code) {
        return result.changes().stream().filter(change -> code.equals(change.code())).findFirst().orElseThrow().iri();
    }
}
