// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package de.hauschel.arknet.mcp;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.LinkedHashMap;
import java.util.Map;

import org.junit.jupiter.api.Test;

import io.kogn.resourceengine.persistence.Prefixes;

/**
 * Pins the prefix set the app composes: it must stay exactly the set that every renderer and the
 * handle resolver bound before the domain prefixes became registrable.
 */
class DomainPrefixesTest {

    @Test
    void composedPrefixSetIsTheFormerDefaultSet() {
        final Map<String, String> expected = new LinkedHashMap<>();
        expected.put("req", "https://w3id.org/arknet/model/requirement/");
        expected.put("term", "https://w3id.org/arknet/model/term/");
        expected.put("act", "https://w3id.org/arknet/model/actor/");
        expected.put("arknet", "https://w3id.org/arknet/core#");
        expected.put("arkreq", "https://w3id.org/arknet/requirements#");
        expected.put("arkact", "https://w3id.org/arknet/actor#");
        expected.put("arkarch", "https://w3id.org/arknet/architecture#");
        expected.put("arkddd", "https://w3id.org/arknet/ddd#");
        expected.put("arkprj", "https://w3id.org/arknet/project#");
        expected.put("skos", "http://www.w3.org/2004/02/skos/core#");
        expected.put("dcterms", "http://purl.org/dc/terms/");
        expected.put("rdf", "http://www.w3.org/1999/02/22-rdf-syntax-ns#");
        expected.put("rdfs", "http://www.w3.org/2000/01/rdf-schema#");
        expected.put("xsd", "http://www.w3.org/2001/XMLSchema#");

        final Prefixes composed = Prefixes.generic().with(DomainPrefixes.bindings());

        final Map<String, String> actual = new LinkedHashMap<>();
        composed.bindings().forEach(binding -> actual.put(binding.prefix(), binding.namespace()));
        assertThat(actual).containsExactlyInAnyOrderEntriesOf(expected);
    }
}
