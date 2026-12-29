// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package de.hauschel.arknet.architecture;

import static de.hauschel.arknet.architecture.support.OntologyFixtures.ONTOLOGY_INDEX;
import static de.hauschel.arknet.architecture.support.OntologyFixtures.ontologyModules;
import static de.hauschel.arknet.architecture.support.OntologyFixtures.rootTurtleFiles;
import static de.hauschel.arknet.architecture.support.ReactorModules.directories;
import static de.hauschel.arknet.architecture.support.ReactorModules.mainResourcesOf;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

import java.io.File;
import java.net.URISyntaxException;
import java.net.URL;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.function.Predicate;
import java.util.stream.Collectors;

import org.junit.jupiter.api.Test;

import de.hauschel.arknet.architecture.support.OntologyFixtures;
import de.hauschel.arknet.architecture.support.ReactorModules;
import io.kogn.resourceengine.persistence.SchemaMigrationSteps;

/**
 * Every ontology module -- {@code arknet-ontology}, {@code resource-engine-ontology} and the ontology
 * module of each bounded context -- names its live files in {@value OntologyFixtures#ONTOLOGY_INDEX}, and generic resource access finds
 * the files of the bounded contexts only through these indices (ADR-69, consequence 8). A file a
 * module ships but its index forgets would silently stay outside the one gate of generic access and
 * outside every ontology cross-check; a file two modules ship would be loaded from whichever comes
 * first on the classpath. Every cross-check of this module reads the ontology modules off its test
 * classpath, so one missing there would leave every such check one module short and still green.
 */
class OntologyIndexListsEveryShippedFileTest {

    @Test
    void everyIndexNamesExactlyTheLiveFilesItsModuleShips() {
        ontologyModules().forEach((index, listed) -> assertEquals(rootTurtleFiles(index), listed,
                "the index at " + index + " must name every .ttl at the root of its module, and nothing else"));
    }

    @Test
    void noFileIsShippedByTwoOntologyModules() {
        Map<String, Set<URL>> shippedBy = new TreeMap<>();
        ontologyModules().forEach((index, listed) -> listed
                .forEach(name -> shippedBy.computeIfAbsent(name, key -> new TreeSet<>(
                        Comparator.comparing(URL::toString))).add(index)));
        shippedBy.forEach((name, indices) -> assertEquals(1, indices.size(),
                name + " is shipped by more than one ontology module: " + indices));
    }

    /**
     * Every ontology module of the build -- found as an index in the source tree of the reactor, not
     * listed -- is on this module's test classpath, and nothing else is. Both sides are compared as
     * module names: the directory holding {@code src} in the source tree, and on the classpath the
     * module directory above {@code target/classes} or the artifact directory above a jar's version
     * directory (module directory and artifactId are the same by the naming rule).
     */
    @Test
    void everyOntologyModuleOfTheBuildIsOnTheTestClasspath() {
        Set<String> onClasspath = ontologyModules().keySet().stream()
                .map(OntologyIndexListsEveryShippedFileTest::moduleOf)
                .collect(Collectors.toCollection(TreeSet::new));
        assertEquals(modulesWithAnIndex(), onClasspath,
                "every ontology module of the build, and only those, must be on the test classpath of "
                        + "arknet-architecture-tests");
    }

    /**
     * Every module that ships a {@code .ttl} at the root of its resources has an index under the name this
     * test looks for. Without this, a module whose index moved to another place would drop out of
     * the source tree side and the classpath side at once, and out of every cross-check with them.
     */
    @Test
    void everyModuleThatShipsAnOntologyHasAnIndex() {
        Set<String> shipping = modulesWith(module -> {
            File[] files = mainResourcesOf(module).toFile().listFiles();
            return files != null && Arrays.stream(files).anyMatch(file -> file.getName().endsWith(".ttl"));
        });
        assertFalse(shipping.isEmpty(), "no module ships a .ttl at the root of its resources");
        assertEquals(shipping, modulesWithAnIndex(),
                "every module that ships a .ttl must list it in " + ONTOLOGY_INDEX);
    }

    /**
     * Every index of the build, of ontologies and of schema migration steps alike, lies where its reader
     * looks. An index elsewhere is no error at runtime: its files or steps are just not there.
     */
    @Test
    void everyIndexOfTheBuildLiesWhereItsReaderLooks() {
        for (final String index : Set.of(ONTOLOGY_INDEX, SchemaMigrationSteps.INDEX)) {
            final Path place = Path.of(index);
            final List<Path> found = ReactorModules.files(file -> file.getFileName().equals(place.getFileName()));
            assertFalse(found.isEmpty(), "the build has no " + place.getFileName());
            assertEquals(List.of(), found.stream().filter(file -> !file.endsWith(place)).toList(),
                    "no reader finds these, it looks for " + index);
        }
    }

    private static Set<String> modulesWithAnIndex() {
        return modulesWith(module -> Files.isRegularFile(mainResourcesOf(module).resolve(ONTOLOGY_INDEX)));
    }

    private static Set<String> modulesWith(final Predicate<Path> property) {
        return directories().entrySet().stream()
                .filter(module -> property.test(module.getValue()))
                .map(Map.Entry::getKey)
                .collect(Collectors.toCollection(TreeSet::new));
    }

    private static String moduleOf(final URL index) {
        String path = index.getPath();
        if ("jar".equals(index.getProtocol())) {
            Path jar = Path.of(path.substring("file:".length(), path.indexOf('!')));
            return jar.getParent().getParent().getFileName().toString();
        }
        try {
            return Path.of(index.toURI()).getParent().getParent().getParent().getParent().getParent().getFileName()
                    .toString();
        } catch (URISyntaxException e) {
            throw new IllegalStateException("not a file location: " + index, e);
        }
    }
}
