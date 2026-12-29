// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package de.hauschel.arknet.architecture;

import static de.hauschel.arknet.architecture.support.OntologyFixtures.parse;
import static de.hauschel.arknet.architecture.support.OntologyFixtures.shippedOntologyResources;
import static de.hauschel.arknet.architecture.support.ReactorModules.APPLICATION;
import static de.hauschel.arknet.architecture.support.ReactorModules.directoryOf;
import static de.hauschel.arknet.architecture.support.ReactorModules.mainResourcesOf;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.Reader;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.Objects;
import java.util.Properties;
import java.util.TreeMap;
import java.util.regex.Pattern;

import org.eclipse.rdf4j.model.Model;
import org.eclipse.rdf4j.model.Statement;
import org.eclipse.rdf4j.model.vocabulary.SHACL;
import org.eclipse.rdf4j.model.vocabulary.SKOS;
import org.junit.jupiter.api.Test;

/**
 * Holds every shipped {@code sh:pattern} that names an arknet IRI against {@code arknet.iri.resource-base} in the
 * {@code application.properties} of arknet-app, the base under which the daemon mints its resources.
 *
 * <p>The guards on {@code skos:exactMatch} and {@code skos:closeMatch} keep out every resource of an
 * arknet store by matching that base as a literal regex in the shapes. Nothing else ties the literal to
 * the setting: if the base changed, the pattern would no longer match a minted IRI and the guard would
 * open silently, with every other test still green. Hence an exact comparison, so a changed base or a
 * changed pattern breaks the build.</p>
 */
class InstanceBasePatternMatchesSettingsTest {

    private static final String SETTINGS = "application.properties";

    private static final String INSTANCE_BASE = configuredInstanceBase();

    /** The only arknet IRIs a shipped pattern may name: the instance base, anchored at the start. */
    private static final String EXPECTED = "^" + INSTANCE_BASE.replace(".", "\\.");

    @Test
    void everyPatternNamingAnArknetIriIsTheAnchoredInstanceBase() {
        Map<String, String> patterns = arknetPatterns();

        assertFalse(patterns.isEmpty(), "no shipped sh:pattern names an arknet IRI - the filter found nothing");
        patterns.forEach((where, pattern) -> assertEquals(EXPECTED, pattern, where));
    }

    @Test
    void theAnchoredInstanceBaseMatchesAMintedResourceAndNoOntologyClass() {
        Pattern guard = Pattern.compile(EXPECTED);

        assertTrue(guard.matcher(INSTANCE_BASE + "0f8e2c4a-1b3d-4e5f-8a9b-0c1d2e3f4a5b").find());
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

    /** Reads the source file: arknet-app is packaged as an executable jar and no dependency of this module. */
    private static String configuredInstanceBase() {
        Path file = mainResourcesOf(directoryOf(APPLICATION)).resolve(SETTINGS);
        Properties settings = new Properties();
        try (Reader in = Files.newBufferedReader(file)) {
            settings.load(in);
        } catch (IOException e) {
            throw new UncheckedIOException("failed to read " + file, e);
        }
        return Objects.requireNonNull(settings.getProperty("arknet.iri.resource-base"),
                "arknet.iri.resource-base is not set in " + file);
    }

    /**
     * Every {@code sh:pattern} of the shipped ontologies whose regex names {@code w3id.org/arknet}, keyed
     * by file, the path of the property shape holding it (directly or through {@code sh:not}) and the
     * pattern node.
     */
    private static Map<String, String> arknetPatterns() {
        Map<String, String> patterns = new TreeMap<>();
        for (String resource : shippedOntologyResources()) {
            Model model = parse(resource, InstanceBasePatternMatchesSettingsTest.class);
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
