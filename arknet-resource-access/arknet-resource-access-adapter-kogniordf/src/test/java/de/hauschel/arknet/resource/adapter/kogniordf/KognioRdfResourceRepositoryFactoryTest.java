// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package de.hauschel.arknet.resource.adapter.kogniordf;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.net.JarURLConnection;
import java.net.URISyntaxException;
import java.net.URL;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collections;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.Predicate;
import java.util.jar.JarFile;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;

import de.hauschel.arknet.resource.adapter.kogniordf.KognioRdfResourceRepositoryFactory.IndexEntry;

/**
 * The factory finds the shape and ontology files through the index every ontology module ships. This
 * compares what it finds with the files the modules on this classpath carry: {@code arknet-ontology}
 * and the example vocabulary. The ontology modules of the bounded contexts are not on it; that their
 * indices name every file they ship is pinned by {@code OntologyIndexListsEveryShippedFileTest} in
 * {@code arknet-architecture-tests}, which of the shipped files are marked as outside generic access
 * by {@code ShippedResourceTypesRealStoreTest}.
 */
class KognioRdfResourceRepositoryFactoryTest {

    @Test
    void theFactoryFindsEveryShapesFileOnTheClasspath() throws Exception {
        Set<String> shipped = shipped(name -> name.endsWith(KognioRdfResourceRepositoryFactory.SHAPES_SUFFIX));
        assertFalse(shipped.isEmpty(), "no ontology module on the test classpath ships a shapes file");
        assertEquals(shipped, new TreeSet<>(KognioRdfResourceRepositoryFactory.shapeResources()));
    }

    @Test
    void theFactoryFindsEveryModelOntologyOnTheClasspath() throws Exception {
        assertEquals(shipped(name -> !name.endsWith(KognioRdfResourceRepositoryFactory.SHAPES_SUFFIX)
                && !KognioRdfResourceRepositoryFactory.RESOURCE_ONTOLOGY.equals(name)),
                new TreeSet<>(KognioRdfResourceRepositoryFactory.ontologyResources()));
    }

    /**
     * The files their modules mark as outside generic access: no gate reasons over the provenance
     * vocabulary, and the example vocabulary carries a shapes file marked for this test.
     */
    @Test
    void theMarkedFilesAreLeftOutOfGenericAccess() {
        assertEquals(Set.of("/arknet-provenance.ttl", "/example-catalogue-shapes.ttl"), leftOut());
    }

    @Test
    void theOntologyTheFactoryNamesIsStillIndexed() {
        assertTrue(KognioRdfResourceRepositoryFactory.indexedFiles()
                .contains(new IndexEntry(KognioRdfResourceRepositoryFactory.RESOURCE_ONTOLOGY, false)),
                KognioRdfResourceRepositoryFactory.RESOURCE_ONTOLOGY + " is named by the factory, but no index lists it");
    }

    @Test
    void anUnknownMarkInAnIndexIsRefused() {
        assertThrows(IllegalStateException.class, () -> IndexEntry.parse("/a-shapes.ttl outside-generic-acces"));
    }

    private static Set<String> leftOut() {
        return KognioRdfResourceRepositoryFactory.indexedFiles().stream()
                .filter(IndexEntry::outsideGenericAccess)
                .map(IndexEntry::name)
                .collect(Collectors.toSet());
    }

    /**
     * The root {@code .ttl} files of every module that ships an index, read off the jar or the
     * {@code target/classes} directory the index sits in -- not off the index itself.
     */
    private static Set<String> shipped(final Predicate<String> kind) throws IOException, URISyntaxException {
        Set<String> names = new TreeSet<>();
        for (URL index : Collections.list(KognioRdfResourceRepositoryFactoryTest.class.getClassLoader()
                .getResources(KognioRdfResourceRepositoryFactory.ONTOLOGY_INDEX))) {
            names.addAll(rootTurtleFiles(index));
        }
        names.removeAll(leftOut());
        return names.stream()
                .filter(kind)
                .collect(Collectors.toCollection(TreeSet::new));
    }

    private static Set<String> rootTurtleFiles(final URL index) throws IOException, URISyntaxException {
        Stream<String> names;
        if ("jar".equals(index.getProtocol())) {
            JarURLConnection connection = (JarURLConnection) index.openConnection();
            connection.setUseCaches(false);
            try (JarFile jar = connection.getJarFile()) {
                names = jar.stream().map(entry -> "/" + entry.getName()).toList().stream();
            }
        } else {
            Path root = Path.of(index.toURI()).getParent().getParent().getParent();
            try (Stream<Path> files = Files.list(root)) {
                names = files.map(file -> "/" + file.getFileName()).toList().stream();
            }
        }
        return names.filter(name -> name.lastIndexOf('/') == 0 && name.endsWith(".ttl"))
                .collect(Collectors.toCollection(TreeSet::new));
    }
}
