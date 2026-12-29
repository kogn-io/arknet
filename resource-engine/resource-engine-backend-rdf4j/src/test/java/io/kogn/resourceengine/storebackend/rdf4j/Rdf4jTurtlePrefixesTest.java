// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package io.kogn.resourceengine.storebackend.rdf4j;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.entry;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.SequencedMap;

import org.junit.jupiter.api.Test;

import io.kogn.rdf.dataset.RDFImportException;

/** What {@link Rdf4jTurtlePrefixes} promises beyond a parser: document order and a neutral failure. */
class Rdf4jTurtlePrefixesTest {

    @Test
    void theDeclaredPrefixesComeInDocumentOrderTheEmptyOneIncluded() throws IOException {
        assertThat(read("""
                @prefix zoo: <https://example.org/zoo#> .
                @prefix : <https://example.org/own#> .
                @prefix ant: <https://example.org/ant#> .
                zoo:a ant:b :c .
                """)).containsExactly(
                        entry("zoo", "https://example.org/zoo#"),
                        entry("", "https://example.org/own#"),
                        entry("ant", "https://example.org/ant#"));
    }

    @Test
    void aDocumentThatIsNoTurtleFailsWithTheLibrarysNeutralSignal() {
        assertThatThrownBy(() -> read("this is no turtle")).isInstanceOf(RDFImportException.class);
    }

    private static SequencedMap<String, String> read(final String turtle) throws IOException {
        return new Rdf4jTurtlePrefixes().read(new ByteArrayInputStream(turtle.getBytes(StandardCharsets.UTF_8)));
    }
}
