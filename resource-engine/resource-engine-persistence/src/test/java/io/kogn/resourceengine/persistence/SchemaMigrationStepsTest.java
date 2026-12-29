// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package io.kogn.resourceengine.persistence;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import io.kogn.rdf.terms.Graph;
import io.kogn.rdf.terms.IRI;
import io.kogn.rdf.terms.RDF;
import io.kogn.rdf.terms.SimpleRdf;

/** The step registry and the table step. */
class SchemaMigrationStepsTest {

    private final RDF rdf = new SimpleRdf();

    @TempDir
    Path root;

    @Test
    void theTestClasspathIndexNamesATableAJavaStepAndARetiredId() {
        SchemaMigrationSteps steps = SchemaMigrationSteps.fromClasspath(getClass().getClassLoader());

        assertEquals(List.of("0001-fixture-rename", FixtureDefaultStatusStep.ID), steps.ids());
        assertEquals(Set.of("0000-fixture-retired"), steps.retired());
        assertEquals(Map.of("https://example.org/fixture-old#Thing", "https://example.org/fixture#Thing",
                        "https://example.org/fixture-old#title", "https://example.org/fixture#title"),
                ((MappingTableStep) steps.steps().get(0)).renames());
    }

    @Test
    void theOrderFollowsTheIdsNotTheOrderOfTheIndicesOnTheClasspath() throws IOException {
        // given - the module with the later step comes first on the classpath
        Path rename = module("rename", "0200-generic-rename table rename.tsv",
                "https://example.org/old#p https://example.org/new#p");
        Path heal = module("heal", "0100-heal-in-adapter table heal.tsv",
                "https://example.org/old#q https://example.org/new#q");
        Files.move(rename.resolve("table.tsv"), rename.resolve("rename.tsv"));
        Files.move(heal.resolve("table.tsv"), heal.resolve("heal.tsv"));

        try (URLClassLoader loader = new URLClassLoader(new URL[] {rename.toUri().toURL(), heal.toUri().toURL()},
                null)) {
            assertEquals(2, java.util.Collections.list(loader.getResources(SchemaMigrationSteps.INDEX)).size());

            // then - the heal step runs first
            assertEquals(List.of("0100-heal-in-adapter", "0200-generic-rename"),
                    SchemaMigrationSteps.fromClasspath(loader).ids());
        }
    }

    @Test
    void anIdNamedTwiceAcrossIndicesFailsTheStart() throws IOException {
        Path first = module("first", "0100-same retired", "");
        Path second = module("second", "0100-same retired", "");

        try (URLClassLoader loader = new URLClassLoader(new URL[] {first.toUri().toURL(), second.toUri().toURL()},
                null)) {
            IllegalStateException failure = assertThrows(IllegalStateException.class,
                    () -> SchemaMigrationSteps.fromClasspath(loader));
            assertTrue(failure.getMessage().contains("0100-same"), failure.getMessage());
        }
    }

    @Test
    void twoIdsWithTheSameSequenceNumberFailTheStart() throws IOException {
        Path first = module("first", "0100-heal retired", "");
        Path second = module("second", "0100-rename retired", "");

        try (URLClassLoader loader = new URLClassLoader(new URL[] {first.toUri().toURL(), second.toUri().toURL()},
                null)) {
            IllegalStateException failure = assertThrows(IllegalStateException.class,
                    () -> SchemaMigrationSteps.fromClasspath(loader));
            assertTrue(failure.getMessage().contains("0100-heal") && failure.getMessage().contains("0100-rename"),
                    failure.getMessage());
        }
    }

    @Test
    void anIdWithoutASequenceNumberOrALineOfAnotherFormFailsTheStart() throws IOException {
        Path unnumbered = module("unnumbered", "rename retired", "");
        Path malformed = module("malformed", "0100-x sparql update.ru", "");

        for (Path module : List.of(unnumbered, malformed)) {
            try (URLClassLoader loader = new URLClassLoader(new URL[] {module.toUri().toURL()}, null)) {
                assertThrows(IllegalStateException.class, () -> SchemaMigrationSteps.fromClasspath(loader));
            }
        }
    }

    @Test
    void aTableRenamesPredicatesAndObjectsButNoSubject() {
        MappingTableStep step = new MappingTableStep("0100-t", Map.of("https://example.org/old#p",
                "https://example.org/new#p", "https://example.org/old#C", "https://example.org/new#C"));
        Graph content = rdf.createGraph();
        IRI subject = rdf.createIRI("https://example.org/old#C");
        content.add(subject, rdf.createIRI("https://example.org/old#p"), rdf.createIRI("https://example.org/old#C"));

        step.apply(work(content));

        assertEquals(1, content.size());
        assertEquals(1, content.stream(subject, rdf.createIRI("https://example.org/new#p"),
                rdf.createIRI("https://example.org/new#C")).count());
    }

    @Test
    void aTableThatRenamesTheTargetOfAnotherRenameIsRejected() {
        assertThrows(IllegalArgumentException.class, () -> new MappingTableStep("0100-t", Map.of(
                "https://example.org/a", "https://example.org/b", "https://example.org/b", "https://example.org/c")));
    }

    private Path module(String name, String indexLine, String tableLine) throws IOException {
        Path module = root.resolve(name);
        Path index = module.resolve(SchemaMigrationSteps.INDEX);
        Files.createDirectories(index.getParent());
        Files.writeString(index, "# test index\n" + indexLine + "\n", StandardCharsets.UTF_8);
        Files.writeString(module.resolve("table.tsv"), tableLine + "\n", StandardCharsets.UTF_8);
        return module;
    }

    private static SchemaMigrationStep.Work work(Graph content) {
        return new SchemaMigrationStep.Work() {
            @Override
            public Graph content() {
                return content;
            }

            @Override
            public io.kogn.rdf.dataset.DatasetTx tx() {
                throw new UnsupportedOperationException();
            }

            @Override
            public java.util.Optional<String> defaultLanguage() {
                return java.util.Optional.empty();
            }

            @Override
            public void note(String line) {
            }
        };
    }
}
