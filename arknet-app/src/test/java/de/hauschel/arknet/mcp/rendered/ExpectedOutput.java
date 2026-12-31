// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package de.hauschel.arknet.mcp.rendered;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import java.util.stream.Stream;

/**
 * The checked-in answers under {@code src/test/resources/rendered-output/expected}. A run compares against them;
 * only a run with {@code -Darknet.rendered-output.write=true} writes them.
 */
final class ExpectedOutput {

    static final String WRITE_PROPERTY = "arknet.rendered-output.write";

    private static final Path ROOT = Path.of("src", "test", "resources", "rendered-output", "expected");

    private static final int CONTEXT = 4;

    private ExpectedOutput() {
    }

    /**
     * Compares the files of one directory, or writes them if the run asks for it.
     *
     * @param directory the directory below the root
     * @param actual    the content by file name
     */
    static void check(final String directory, final Map<String, String> actual) {
        final Path expected = ROOT.resolve(directory);
        if (Boolean.getBoolean(WRITE_PROPERTY)) {
            actual.forEach((name, content) -> write(expected.resolve(name), content));
            return;
        }
        final Map<String, String> differences = new TreeMap<>();
        actual.forEach((name, content) -> firstDifference(read(expected.resolve(name)), content)
                .ifPresent(difference -> differences.put(name, difference)));
        if (!differences.isEmpty()) {
            throw new AssertionError("The output differs from " + expected + " in " + differences.keySet()
                    + ".\n" + differences.entrySet().stream()
                            .map(entry -> "--- " + entry.getKey() + ", " + entry.getValue())
                            .reduce("", String::concat));
        }
    }

    /**
     * The first line two texts differ in, with the call it belongs to and the lines before it.
     *
     * @param expected the text that is right
     * @param actual   the text to compare
     * @return the difference, empty for equal texts
     */
    static Optional<String> firstDifference(final String expected, final String actual) {
        if (expected.equals(actual)) {
            return Optional.empty();
        }
        final List<String> wanted = List.of(expected.split("\n", -1));
        final List<String> found = List.of(actual.split("\n", -1));
        int line = 0;
        while (line < wanted.size() && line < found.size() && wanted.get(line).equals(found.get(line))) {
            line++;
        }
        final String call = wanted.subList(0, Math.min(line + 1, wanted.size())).stream()
                .filter(text -> text.startsWith(Transcript.CALL)).reduce((first, second) -> second).orElse("");
        final StringBuilder out = new StringBuilder("line ").append(line + 1).append(":\n").append(call).append('\n');
        wanted.subList(Math.max(0, line - CONTEXT), line).forEach(text -> out.append("    ").append(text).append('\n'));
        return Optional.of(out.append("expected: ").append(at(wanted, line)).append('\n')
                .append("actual:   ").append(at(found, line)).append('\n').toString());
    }

    private static String at(final List<String> lines, final int line) {
        return line < lines.size() ? lines.get(line) : "(end of the text)";
    }

    /** @return the checked-in files of a directory, named relative to it */
    static List<String> names(final String directory) {
        final Path expected = ROOT.resolve(directory);
        try (Stream<Path> files = Files.walk(expected)) {
            return files.filter(Files::isRegularFile)
                    .map(file -> expected.relativize(file).toString().replace('\\', '/')).sorted().toList();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static String read(final Path file) {
        try {
            return Files.exists(file) ? Files.readString(file, StandardCharsets.UTF_8)
                    : "(no file " + file + "; write it with -D" + WRITE_PROPERTY + "=true)";
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static void write(final Path file, final String content) {
        try {
            Files.createDirectories(file.getParent());
            Files.writeString(file, content, StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
