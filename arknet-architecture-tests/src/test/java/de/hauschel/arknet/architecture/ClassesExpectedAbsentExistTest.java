// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package de.hauschel.arknet.architecture;

import static de.hauschel.arknet.architecture.support.ReactorModules.ACCESS_API;
import static de.hauschel.arknet.architecture.support.ReactorModules.BASE_STARTER;
import static de.hauschel.arknet.architecture.support.ReactorModules.RENDERING_STARTER;
import static de.hauschel.arknet.architecture.support.ReactorModules.directoryOf;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.util.ClassUtils;

import de.hauschel.arknet.architecture.support.ReactorModules;

/**
 * Three modules prove what they leave out by naming classes that must not be on their classpath: the base
 * starter and the rendering starter (ADR-73), and the in-ports of generic resource access (ADR-82). A class
 * that was renamed is not there either, so such a test would stay green whatever the module brings along,
 * and it cannot notice: its own classpath must not hold the class. This module's classpath holds all of
 * them, so here every such name must be a class.
 *
 * <p>That no starter brings a module of model analysis is not proved by names:
 * {@link CoreDependsOnNoArknetModuleTest} keeps every module of the core off every arknet module.</p>
 */
class ClassesExpectedAbsentExistTest {

    /** How a test looks for a class by its name. */
    private static final List<String> PRESENCE_CHECKS = List.of("ClassUtils.isPresent(", "Class.forName(");

    /** A string literal that is the qualified name of a class. */
    private static final Pattern CLASS_NAME = Pattern.compile("\"((?:[a-z]\\w*\\.)+[A-Z]\\w*)\"");

    @ParameterizedTest
    @ValueSource(strings = {BASE_STARTER, RENDERING_STARTER, ACCESS_API})
    void everyClassTheTestsOfTheModuleExpectToBeAbsentExists(final String module) {
        final Path tests = directoryOf(module).resolve(Path.of("src", "test", "java"));
        final Set<String> names = ReactorModules.files(file -> file.startsWith(tests)).stream()
                .map(ClassesExpectedAbsentExistTest::read)
                .filter(source -> PRESENCE_CHECKS.stream().anyMatch(source::contains))
                .flatMap(source -> CLASS_NAME.matcher(source).results().map(match -> match.group(1)))
                .collect(Collectors.toCollection(TreeSet::new));
        assertFalse(names.isEmpty(), "no test of " + module + " names a class it checks with " + PRESENCE_CHECKS);

        names.removeIf(name -> ClassUtils.isPresent(name, getClass().getClassLoader()));
        assertEquals(Set.of(), names, "the tests of " + module + " expect classes to be absent that exist nowhere");
    }

    private static String read(final Path source) {
        try {
            return Files.readString(source);
        } catch (IOException e) {
            throw new UncheckedIOException("failed to read " + source, e);
        }
    }
}
