// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package io.kogn.resourceengine.resource.domain;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Optional;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

/** Which IRIs lie under the base of the application and may name a new resource. */
class ResourceIriBaseTest {

    private final ResourceIriBase base = new ResourceIriBase("https://example.org/id/");

    @ParameterizedTest
    @ValueSource(strings = {"x", "FR-12", "books/9780142437247", "a.b", "...", ".x", "x..", "books//x", "x?of=/../y",
            "b%C3%BCcher", "b\u00fccher"})
    void whateverFollowsTheBaseMayBeChosen(final String rest) {
        assertEquals(Optional.empty(), base.refusal(base.value() + rest));
    }

    @ParameterizedTest
    @CsvSource(quoteCharacter = '\'', value = {
            "https://example.org/id/,             the base itself",
            "https://example.org/id,              does not start with",
            "https://example.org/idx/x,           does not start with",
            "https://EXAMPLE.org/id/x,            does not start with",
            "https://example.com/id/x,            does not start with",
            "'https://example.org/id/x#y',        '#'",
            "https://example.org/id/..,           path segment",
            "https://example.org/id/.,            path segment",
            "https://example.org/id/../x,         path segment",
            "https://example.org/id/a/../../x,    path segment",
            "https://example.org/id/a/%2e%2E/x,   path segment",
            "https://example.org/id/.%2e/x,       path segment",
            "https://example.org/id/..?x,         path segment",
            "'https://example.org/id/a b',        no valid IRI",
            "'https://example.org/id/a|b',        no valid IRI"})
    void whatDoesNotLieUnderTheBaseIsRefused(final String iri, final String reason) {
        String refusal = base.refusal(iri).orElseThrow();
        assertTrue(refusal.contains(reason), refusal);
    }

    @Test
    void aBaseNoLocalNameCanFollowIsNone() {
        assertThrows(IllegalArgumentException.class, () -> new ResourceIriBase("https://example.org/id"));
    }
}
