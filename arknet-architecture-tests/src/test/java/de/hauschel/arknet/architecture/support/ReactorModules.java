// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package de.hauschel.arknet.architecture.support;

import java.io.File;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.List;
import java.util.Map;
import java.util.Set;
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

    /** The parent of the generic core; every module of the core lies below its directory. */
    public static final String CORE = "resource-engine";

    /** The test support of the core, a module with production sources that is used in tests alone. */
    public static final String PERSISTENCE_TEST = CORE + "-persistence-test";

    /** The base of the resource store starters. */
    public static final String BASE_STARTER = CORE + "-starter";

    /** The in-ports of generic resource access, for callers outside the component. */
    public static final String ACCESS_API = CORE + "-access-api";

    /** The inside of generic resource access. */
    public static final String ACCESS_CORE = CORE + "-access-core";

    /** What connects generic resource access to the store. */
    public static final String ACCESS_STORE_ADAPTER = CORE + "-access-adapter-kogniordf";

    /** The in-ports and objects of the rendering, for callers outside the component (ADR-83). */
    public static final String RENDERING_API = CORE + "-access-rendering-api";

    /** The mapping of the rendering. */
    public static final String RENDERING = CORE + "-access-rendering";

    /** The resource store starter that adds the rendering to the base. */
    public static final String RENDERING_STARTER = CORE + "-rendering-starter";

    /** The resource store starters (ADR-73). */
    public static final List<String> STARTERS =
            List.of(BASE_STARTER, RENDERING_STARTER, CORE + "-dataset-starter");

    /** What the name of every storage backend module starts with (ADR-75). */
    public static final String STORAGE_BACKEND_PREFIX = CORE + "-backend-";

    private static final Path MAIN_SOURCES = Path.of("src", "main", "java");

    private static final Path MAIN_CLASSES = Path.of("target", "classes");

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
     * The reactor root.
     *
     * @return its absolute directory
     */
    public static Path root() {
        return OntologyFixtures.reactorRoot();
    }

    /**
     * The packages each module has production sources in, read off the source tree: a module that is not
     * on the classpath of this one is in it too.
     *
     * @return the package names by the absolute directory of the module; a module without any is left out
     */
    public static Map<Path, Set<String>> productionPackages() {
        final Map<Path, Set<String>> packages = new TreeMap<>();
        final List<Path> sources = files(file -> file.toString().endsWith(".java"));
        for (final Path module : directories().values()) {
            final Path root = module.resolve(MAIN_SOURCES);
            sources.stream()
                    .filter(file -> file.startsWith(root))
                    .map(file -> root.relativize(file.getParent()).toString().replace(File.separatorChar, '.'))
                    .forEach(name -> packages.computeIfAbsent(module, key -> new TreeSet<>()).add(name));
        }
        return packages;
    }

    /**
     * The build directory of the production classes of a module. It is up to date if the module is built
     * before this one, which takes a dependency in the POM.
     *
     * @param name the name of the module
     * @return the absolute directory, whether it exists or not
     */
    public static Path classesOf(final String name) {
        return directoryOf(name).resolve(MAIN_CLASSES);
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
