// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package io.kogn.resourceengine.resource.adapter.kogniordf;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;

import io.kogn.resourceengine.kernel.DatasetKey;
import io.kogn.resourceengine.resource.application.port.in.SubmitResult;
import io.kogn.resourceengine.resource.application.port.in.SubmittedChange;

/** What the tests of the model arknet ships share. */
final class ShippedModelFixtures {

    static final DatasetKey DATASET = new DatasetKey("test-project");

    static final Clock CLOCK = Clock.fixed(Instant.parse("2026-11-24T10:00:00Z"), ZoneOffset.UTC);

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

    static String created(final SubmitResult result) {
        return result.changes().stream().filter(change -> change.kind() == SubmittedChange.Kind.CREATED)
                .findFirst().orElseThrow().iri();
    }
}
