// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package de.hauschel.arknet.architecture;

import static de.hauschel.arknet.architecture.support.OntologyFixtures.parse;
import static de.hauschel.arknet.architecture.support.OntologyFixtures.shippedOntologyResources;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Map;
import java.util.TreeMap;
import java.util.regex.Pattern;

import org.eclipse.rdf4j.model.Model;
import org.eclipse.rdf4j.model.Statement;
import org.eclipse.rdf4j.model.vocabulary.SHACL;
import org.eclipse.rdf4j.model.vocabulary.SKOS;
import org.junit.jupiter.api.Test;

import de.hauschel.arknet.persistence.Prefixes;

/**
 * Holds every shipped {@code sh:pattern} that names an arknet IRI against {@link Prefixes#INSTANCE_BASE},
 * the base under which every store mints its resources.
 *
 * <p>The guards on {@code skos:exactMatch} and {@code skos:closeMatch} keep out every resource of an
 * arknet store by matching that base as a literal regex in the shapes. Nothing else ties the literal to
 * the constant: if the base changed, the pattern would no longer match a minted IRI and the guard would
 * open silently, with every other test still green. Hence an exact comparison, so a changed base or a
 * changed pattern breaks the build.</p>
 */
class InstanceBasePatternMatchesPrefixesTest {

    /** The only arknet IRIs a shipped pattern may name: the instance base, anchored at the start. */
    private static final String EXPECTED = "^" + Prefixes.INSTANCE_BASE.replace(".", "\\.");

    @Test
    void everyPatternNamingAnArknetIriIsTheAnchoredInstanceBase() {
        Map<String, String> patterns = arknetPatterns();

        assertFalse(patterns.isEmpty(), "no shipped sh:pattern names an arknet IRI - the filter found nothing");
        patterns.forEach((where, pattern) -> assertEquals(EXPECTED, pattern, where));
    }

    @Test
    void theAnchoredInstanceBaseMatchesAMintedResourceAndNoOntologyClass() {
        Pattern guard = Pattern.compile(EXPECTED);

        assertTrue(guard.matcher(Prefixes.INSTANCE_BASE + "0f8e2c4a-1b3d-4e5f-8a9b-0c1d2e3f4a5b").find());
        assertFalse(guard.matcher("https://w3id.org/arknet/ddd#BoundedContext").find());
        assertFalse(guard.matcher("https://w3idXorg/arknet/id/x").find(), "the dots must be escaped");
    }

    @Test
    void bothExternalMappingEdgesCarryTheGuard() {
        Map<String, String> patterns = arknetPatterns();

        assertTrue(patterns.keySet().stream().anyMatch(where -> where.contains(SKOS.EXACT_MATCH.stringValue())),
                patterns.toString());
        assertTrue(patterns.keySet().stream().anyMatch(where -> where.contains(SKOS.CLOSE_MATCH.stringValue())),
                patterns.toString());
    }

    /**
     * Every {@code sh:pattern} of the shipped ontologies whose regex names {@code w3id.org/arknet}, keyed
     * by file, the path of the property shape holding it (directly or through {@code sh:not}) and the
     * pattern node.
     */
    private static Map<String, String> arknetPatterns() {
        Map<String, String> patterns = new TreeMap<>();
        for (String resource : shippedOntologyResources()) {
            Model model = parse(resource, InstanceBasePatternMatchesPrefixesTest.class);
            for (Statement statement : model.filter(null, SHACL.PATTERN, null)) {
                String pattern = statement.getObject().stringValue();
                if (pattern.replace("\\", "").contains("w3id.org/arknet")) {
                    patterns.put(resource + " " + pathOf(model, statement) + " " + statement.getSubject(), pattern);
                }
            }
        }
        return patterns;
    }

    private static String pathOf(final Model model, final Statement statement) {
        var holder = model.filter(null, SHACL.NOT, statement.getSubject()).subjects().stream().findFirst()
                .orElse(statement.getSubject());
        return model.filter(holder, SHACL.PATH, null).objects().stream().findFirst()
                .map(Object::toString).orElse("(no sh:path)");
    }
}
