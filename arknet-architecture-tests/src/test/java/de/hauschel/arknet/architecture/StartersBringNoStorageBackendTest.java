// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package de.hauschel.arknet.architecture;

import static de.hauschel.arknet.architecture.support.ReactorModules.STORAGE_BACKEND_PREFIX;
import static de.hauschel.arknet.architecture.support.ReactorModules.directories;
import static de.hauschel.arknet.architecture.support.ReactorModules.directoryOf;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

import javax.xml.parsers.DocumentBuilderFactory;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.FieldSource;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;

/**
 * Neither resource store starter brings a storage backend along (ADR-75): its POM names a backend
 * module, or RDF4J itself, at test scope only. {@link DependencyRulesTest} cannot see this, because it
 * reads class files: a backend at compile or runtime scope that no class names would reach every
 * application using the starter while all rules stay green.
 *
 * <p>Only what a starter declares itself is read, not what its dependencies bring along.</p>
 */
class StartersBringNoStorageBackendTest {

    private static final String RDF4J = "rdf4j";

    @ParameterizedTest
    @FieldSource("de.hauschel.arknet.architecture.support.ReactorModules#STARTERS")
    void aStarterNamesAStorageBackendAtTestScopeOnly(final String starter) throws Exception {
        Map<String, String> scopes = backendScopes(directoryOf(starter).resolve("pom.xml"));

        assertTrue(scopes.keySet().stream().anyMatch(artifact -> artifact.startsWith(STORAGE_BACKEND_PREFIX)),
                starter + " runs its tests on a backend, so its POM must name a module "
                        + STORAGE_BACKEND_PREFIX + "*; none found means this test no longer recognises it: " + scopes);
        scopes.forEach((artifact, scope) -> assertEquals("test", scope, starter + " brings " + artifact
                + " along; the application includes its storage backend itself (ADR-75)"));
    }

    /**
     * Both marks of a storage backend are the names of something: a module of the build, and an artifact
     * a backend module depends on. A mark that names nothing would let a backend pass unseen.
     */
    @Test
    void bothMarksOfAStorageBackendNameRealArtifacts() throws Exception {
        List<String> backends = directories().keySet().stream()
                .filter(module -> module.startsWith(STORAGE_BACKEND_PREFIX)).toList();
        assertFalse(backends.isEmpty(), "the build has no module " + STORAGE_BACKEND_PREFIX + "*");

        Set<String> artifacts = new TreeSet<>();
        for (String backend : backends) {
            artifacts.addAll(backendScopes(directoryOf(backend).resolve("pom.xml")).keySet());
        }
        assertTrue(artifacts.stream().anyMatch(artifact -> artifact.contains(RDF4J)),
                "no storage backend depends on an artifact named *" + RDF4J + "*: " + artifacts);
    }

    /** The scope of every dependency on a storage backend or on RDF4J, by artifact id. */
    private static Map<String, String> backendScopes(final Path pom) throws Exception {
        NodeList dependencies = DocumentBuilderFactory.newDefaultInstance().newDocumentBuilder()
                .parse(pom.toFile()).getElementsByTagName("dependency");
        Map<String, String> scopes = new LinkedHashMap<>();
        for (int i = 0; i < dependencies.getLength(); i++) {
            Element dependency = (Element) dependencies.item(i);
            String artifact = text(dependency, "artifactId", "");
            if (artifact.startsWith(STORAGE_BACKEND_PREFIX) || artifact.contains(RDF4J)) {
                scopes.put(artifact, text(dependency, "scope", "compile"));
            }
        }
        return scopes;
    }

    private static String text(final Element parent, final String tag, final String absent) {
        NodeList found = parent.getElementsByTagName(tag);
        return found.getLength() == 0 ? absent : found.item(0).getTextContent().strip();
    }
}
