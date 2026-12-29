// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package de.hauschel.arknet.architecture;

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

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.FieldSource;
import org.springframework.util.ClassUtils;

import de.hauschel.arknet.architecture.support.ReactorModules;

/**
 * The tests of the resource store starters prove what a starter leaves out (ADR-73) by naming classes
 * that must not be on their classpath. A class that was renamed is not there either, so such a test
 * would stay green whatever the starter brings along, and it cannot notice: its own classpath must
 * not hold the class. This module's classpath holds all of them, so here every such name must be a class.
 */
class ClassesTheStartersLeaveOutExistTest {

    private static final String PRESENCE_CHECK = "ClassUtils.isPresent(";

    /** A string literal that is the qualified name of a class. */
    private static final Pattern CLASS_NAME = Pattern.compile("\"((?:[a-z]\\w*\\.)+[A-Z]\\w*)\"");

    @ParameterizedTest
    @FieldSource("de.hauschel.arknet.architecture.support.ReactorModules#STARTERS")
    void everyClassAStarterTestExpectsToBeAbsentExists(final String starter) {
        final Path tests = directoryOf(starter).resolve(Path.of("src", "test", "java"));
        final Set<String> names = ReactorModules.files(file -> file.startsWith(tests)).stream()
                .map(ClassesTheStartersLeaveOutExistTest::read)
                .filter(source -> source.contains(PRESENCE_CHECK))
                .flatMap(source -> CLASS_NAME.matcher(source).results().map(match -> match.group(1)))
                .collect(Collectors.toCollection(TreeSet::new));
        assertFalse(names.isEmpty(), "no test of " + starter + " names a class it checks with " + PRESENCE_CHECK);

        names.removeIf(name -> ClassUtils.isPresent(name, getClass().getClassLoader()));
        assertEquals(Set.of(), names, "the tests of " + starter + " expect classes to be absent that exist nowhere");
    }

    private static String read(final Path source) {
        try {
            return Files.readString(source);
        } catch (IOException e) {
            throw new UncheckedIOException("failed to read " + source, e);
        }
    }
}
