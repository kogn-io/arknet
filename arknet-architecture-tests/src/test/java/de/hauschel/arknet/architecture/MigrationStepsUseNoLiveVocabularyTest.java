// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package de.hauschel.arknet.architecture;

import static de.hauschel.arknet.architecture.support.OntologyFixtures.reactorRoot;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Guards that no schema-migration step reads an IRI from a live {@code Ark*Vocabulary} class.
 *
 * <p>A step heals stored data written under an older vocabulary, so it must name the IRIs of that
 * older form (the frozen {@code V0_12_0Iris} of its adapter), not the current ones: once a
 * vocabulary constant is renamed, a step that reads it would silently look for the new name in data
 * that still carries the old one.</p>
 *
 * <p><strong>Why the source is read.</strong> The vocabulary constants are {@code static final
 * String}, so javac substitutes their value at the use site and the class file carries no reference
 * to the vocabulary class. An ArchUnit rule on type dependencies therefore cannot see the use; only
 * the source text can. The scan covers every {@code *.java} in a {@code migration} directory under
 * {@code src/main/java} of every {@code *-adapter-kogniordf} module and rejects the simple name
 * {@code Ark<Name>Vocabulary} as well as an import from {@code de.hauschel.arknet.persistence.Ark*}.
 * Comments are blanked first, so a Javadoc that explains why a step does not read the live class is
 * not a violation; a self-test pins that and the detection of real uses.</p>
 */
class MigrationStepsUseNoLiveVocabularyTest {

    private static final Pattern LIVE_VOCABULARY =
            Pattern.compile("\\bArk[A-Za-z]*Vocabulary\\b|de\\.hauschel\\.arknet\\.persistence\\.Ark");

    /**
     * What cannot carry a live reference: text blocks, strings, char literals, comments. Strings come
     * before the comments in one alternation, so a {@code //} inside an IRI literal is not a comment.
     */
    private static final Pattern COMMENT = Pattern.compile(
            "\"\"\".*?\"\"\"|\"(?:\\\\.|[^\"\\\\\\n])*\"|'(?:\\\\.|[^'\\\\\\n])+'|/\\*.*?\\*/|//[^\\n]*",
            Pattern.DOTALL);

    @Test
    void noMigrationStepNamesALiveVocabulary() {
        assertEquals(List.of(), violations(reactorRoot()),
                "migration steps must use their frozen V0_12_0Iris, never a live Ark*Vocabulary");
    }

    @Test
    void theGuardSeesAVocabularyInAMigrationSource(@TempDir final Path root) throws IOException {
        Path migration = Files.createDirectories(root.resolve(
                "arknet-x/arknet-x-adapter-kogniordf/src/main/java/de/hauschel/arknet/x/migration"));
        Files.writeString(migration.resolve("Leaky.java"),
                "package de.hauschel.arknet.x.migration;\n"
                        + "class Leaky { String p = ArkreqVocabulary.USES_TERM; }\n");
        Files.writeString(migration.resolve("LeakyImport.java"),
                "package de.hauschel.arknet.x.migration;\n"
                        + "import de.hauschel.arknet.persistence.ArkreqVocabulary;\n"
                        + "class LeakyImport { }\n");
        Files.writeString(migration.resolve("Clean.java"),
                "package de.hauschel.arknet.x.migration;\n/** Not the live {@code ArkreqVocabulary}. */\n"
                        + "// ArkreqVocabulary is frozen out\nclass Clean { }\n");
        Path outside = Files.createDirectories(root.resolve(
                "arknet-x/arknet-x-adapter-kogniordf/src/main/java/de/hauschel/arknet/x/other"));
        Files.writeString(migration.resolve("Mixed.java"),
                "package de.hauschel.arknet.x.migration;\n"
                        + "class Mixed { String p = \"https://w3id.org/x#a\" + ArkreqVocabulary.USES_TERM; }\n");
        Path hidden = Files.createDirectories(root.resolve(
                ".claude/worktrees/w/arknet-x/arknet-x-adapter-kogniordf/src/main/java/de/hauschel/arknet/x/migration"));
        Files.writeString(hidden.resolve("Foreign.java"), "class Foreign { String p = ArkreqVocabulary.USES_TERM; }\n");
        Files.writeString(outside.resolve("Other.java"), "class Other { String p = ArkreqVocabulary.USES_TERM; }\n");

        List<String> found = violations(root);

        assertEquals(3, found.size(), found.toString());
        assertFalse(found.stream().anyMatch(line -> line.contains("Clean") || line.contains("Other") || line.contains("Foreign")),
                found.toString());
    }

    private static List<String> violations(final Path root) {
        try (Stream<Path> files = Files.walk(root)) {
            return files
                    .filter(Files::isRegularFile)
                    .filter(path -> path.toString().endsWith(".java"))
                    .filter(path -> !isInHiddenDirectory(root.relativize(path)))
                    .filter(MigrationStepsUseNoLiveVocabularyTest::isAdapterMigrationSource)
                    .flatMap(path -> offending(root, path))
                    .sorted()
                    .collect(Collectors.toList());
        } catch (IOException e) {
            throw new UncheckedIOException("failed to scan " + root, e);
        }
    }

    private static boolean isInHiddenDirectory(final Path relative) {
        for (Path segment : relative) {
            if (segment.toString().startsWith(".")) {
                return true;
            }
        }
        return false;
    }

    private static boolean isAdapterMigrationSource(final Path path) {
        String name = path.toString().replace('\\', '/');
        return name.contains("-adapter-kogniordf/src/main/java/") && name.contains("/migration/")
                && !name.contains("/target/");
    }

    /** Blanks strings and comments but keeps every newline, so a reported line number stays the line in the file. */
    private static String withoutNonCode(final String source) {
        Matcher comment = COMMENT.matcher(source);
        StringBuilder result = new StringBuilder();
        while (comment.find()) {
            comment.appendReplacement(result, Matcher.quoteReplacement(comment.group().replaceAll("[^\\n]", " ")));
        }
        comment.appendTail(result);
        return result.toString();
    }

    private static Stream<String> offending(final Path root, final Path file) {
        try {
            List<String> lines = withoutNonCode(Files.readString(file)).lines().toList();
            return IntStream.range(0, lines.size())
                    .filter(i -> LIVE_VOCABULARY.matcher(lines.get(i)).find())
                    .mapToObj(i -> root.relativize(file) + ":" + (i + 1) + ": " + lines.get(i).strip());
        } catch (IOException e) {
            throw new UncheckedIOException("failed to read " + file, e);
        }
    }
}
