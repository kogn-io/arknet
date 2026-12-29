// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package de.hauschel.arknet.architecture;

import static de.hauschel.arknet.architecture.support.ReactorModules.BASE_STARTER;
import static de.hauschel.arknet.architecture.support.ReactorModules.directoryOf;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import org.junit.jupiter.api.Test;
import org.springframework.util.ClassUtils;

import de.hauschel.arknet.architecture.support.ReactorModules;

/**
 * The test of the base starter proves what it leaves out of the core (ADR-73) by naming classes that must
 * not be on its classpath. A class that was renamed is not there either, so such a test would stay green
 * whatever the starter brings along, and it cannot notice: its own classpath must not hold the class.
 * This module's classpath holds all of them, so here every such name must be a class.
 *
 * <p>That neither starter brings a module of model analysis is not proved by names:
 * {@link CoreDependsOnNoArknetModuleTest} keeps every module of the core off every arknet module.</p>
 */
class ClassesTheBaseStarterLeavesOutExistTest {

    private static final String PRESENCE_CHECK = "ClassUtils.isPresent(";

    /** A string literal that is the qualified name of a class. */
    private static final Pattern CLASS_NAME = Pattern.compile("\"((?:[a-z]\\w*\\.)+[A-Z]\\w*)\"");

    @Test
    void everyClassTheTestOfTheBaseStarterExpectsToBeAbsentExists() {
        final Path tests = directoryOf(BASE_STARTER).resolve(Path.of("src", "test", "java"));
        final Set<String> names = ReactorModules.files(file -> file.startsWith(tests)).stream()
                .map(ClassesTheBaseStarterLeavesOutExistTest::read)
                .filter(source -> source.contains(PRESENCE_CHECK))
                .flatMap(source -> CLASS_NAME.matcher(source).results().map(match -> match.group(1)))
                .collect(Collectors.toCollection(TreeSet::new));
        assertFalse(names.isEmpty(), "no test of " + BASE_STARTER + " names a class it checks with " + PRESENCE_CHECK);

        names.removeIf(name -> ClassUtils.isPresent(name, getClass().getClassLoader()));
        assertEquals(Set.of(), names, "the tests of " + BASE_STARTER + " expect classes to be absent that exist nowhere");
    }

    private static String read(final Path source) {
        try {
            return Files.readString(source);
        } catch (IOException e) {
            throw new UncheckedIOException("failed to read " + source, e);
        }
    }
}
