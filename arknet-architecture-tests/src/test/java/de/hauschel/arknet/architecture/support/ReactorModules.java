// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package de.hauschel.arknet.architecture.support;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.function.Predicate;

/**
 * The Maven modules of the build as they lie in the source tree, and the one place of this module that
 * writes down a module name a test searches by. A module is named by its directory, which is named
 * like the artifactId.
 */
public final class ReactorModules {

    public static final String APPLICATION = "arknet-app";

    /** The two resource store starters (ADR-73). */
    public static final List<String> STARTERS =
            List.of("arknet-resource-store-starter", "arknet-resource-store-project-starter");

    /** What the name of every storage backend module starts with (ADR-75). */
    public static final String STORAGE_BACKEND_PREFIX = "arknet-resource-store-backend-";

    private static final Path MAIN_RESOURCES = Path.of("src", "main", "resources");

    private ReactorModules() {
    }

    /**
     * The directory of a module.
     *
     * @param name the name of the module
     * @return its absolute directory
     * @throws IllegalStateException if the build has no such module
     */
    public static Path directoryOf(final String name) {
        final Path directory = directories().get(name);
        if (directory == null) {
            throw new IllegalStateException("the build has no module " + name);
        }
        return directory;
    }

    /**
     * Every module of the build, the reactor root included.
     *
     * @return the absolute directory of each module by its name
     */
    public static Map<String, Path> directories() {
        final Map<String, Path> modules = new TreeMap<>();
        for (final Path pom : files(file -> file.endsWith("pom.xml"))) {
            modules.put(pom.getParent().getFileName().toString(), pom.getParent());
        }
        return modules;
    }

    /**
     * The main resource directory of a module, whether it exists or not.
     *
     * @param module the directory of the module
     * @return the absolute directory
     */
    public static Path mainResourcesOf(final Path module) {
        return module.resolve(MAIN_RESOURCES);
    }

    /**
     * The files of the source tree; build output and dot directories are left out.
     *
     * @param wanted which files to return
     * @return their absolute paths, sorted
     */
    public static List<Path> files(final Predicate<Path> wanted) {
        final Path root = OntologyFixtures.reactorRoot();
        final TreeSet<Path> found = new TreeSet<>();
        try {
            Files.walkFileTree(root, new SimpleFileVisitor<>() {
                @Override
                public FileVisitResult preVisitDirectory(final Path dir, final BasicFileAttributes attrs) {
                    final String name = String.valueOf(dir.getFileName());
                    return !dir.equals(root) && ("target".equals(name) || name.startsWith("."))
                            ? FileVisitResult.SKIP_SUBTREE
                            : FileVisitResult.CONTINUE;
                }

                @Override
                public FileVisitResult visitFile(final Path file, final BasicFileAttributes attrs) {
                    if (wanted.test(file)) {
                        found.add(file);
                    }
                    return FileVisitResult.CONTINUE;
                }
            });
        } catch (IOException e) {
            throw new UncheckedIOException("failed to walk " + root, e);
        }
        return List.copyOf(found);
    }
}
