// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package de.hauschel.arknet.bc.adapter.kogniordf.migration;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

import org.junit.jupiter.api.Test;

import de.hauschel.arknet.kernel.DisplayLocale;
import de.hauschel.arknet.persistence.SchemaMigrationStep;
import de.hauschel.arknet.persistence.SchemaMigrationSteps;
import de.hauschel.arknet.persistence.ShaclWriteGate;
import io.kogn.rdf.dataset.DatasetTx;
import io.kogn.rdf.rdf4j.dataset.GraphImportRdf4j;
import io.kogn.rdf.rdf4j.shacl.ShaclValidationRdf4j;
import io.kogn.rdf.shacl.ValidationOptions;
import io.kogn.rdf.terms.Graph;
import io.kogn.rdf.terms.ReadableGraph;
import io.kogn.rdf.terms.SimpleRdf;

/**
 * The migration step {@code 0250-bounded-context-language-tags} on a bounded context as releases
 * before kogn-io/arknet#520 stored it: name and domain vision without a language tag. IRIs are
 * spelled out as v0.12.0 stored them, never read from the live vocabulary.
 */
class BoundedContextLanguageTagsStepTest {

    private static final String PREFIXES = """
            @prefix ddd:    <https://w3id.org/arknet/ddd#> .
            @prefix arknet: <https://w3id.org/arknet/core#> .
            @prefix dct:    <http://purl.org/dc/terms/> .
            @prefix bc:     <https://example.org/bc/> .
            """;

    private static final String BC_1 = "<https://example.org/bc/1>";
    private static final String NAME = " <https://w3id.org/arknet/core#name> ";
    private static final String VISION = " <https://w3id.org/arknet/ddd#domainVision> ";
    private static final String NAME_TEXT = "Billing";
    private static final String VISION_TEXT = "Bills every customer once a month.";

    private final BoundedContextLanguageTagsStep step = new BoundedContextLanguageTagsStep();

    private static String legacyContext(final String more) {
        return "bc:1 a ddd:BoundedContext ; dct:identifier \"BC-1\" ; arknet:name \"" + NAME_TEXT
                + "\" ; ddd:domainVision \"" + VISION_TEXT + "\"" + more + " .\n";
    }

    @Test
    void theStepHasItsReservedId() {
        assertEquals("0250-bounded-context-language-tags", step.id());
    }

    @Test
    void theStepIsRegisteredInTheMigrationIndexOfThisAdapter() {
        assertTrue(SchemaMigrationSteps.fromClasspath(getClass().getClassLoader()).ids().contains(step.id()),
                "META-INF/arknet/migration.index must list " + step.id());
    }

    @Test
    void withADefaultLanguageNameAndVisionGetItsTag() {
        // given
        Graph content = parse(legacyContext(""));

        // when
        List<String> notes = apply(content, Optional.of("de"));

        // then
        assertTrue(lines(content).contains(BC_1 + NAME + "\"" + NAME_TEXT + "\"@de"), lines(content)::toString);
        assertTrue(lines(content).contains(BC_1 + VISION + "\"" + VISION_TEXT + "\"@de"), lines(content)::toString);
        assertEquals(List.of("tagged 2 literal(s) with @de"), notes);
    }

    @Test
    void withoutADefaultLanguageTheTextsStayUntaggedAndAreReported() {
        // given
        Graph content = parse(legacyContext(""));
        Set<String> before = lines(content);

        // when
        List<String> notes = apply(content, Optional.empty());

        // then
        assertEquals(before, lines(content));
        assertEquals(2, notes.size());
        assertTrue(notes.stream().allMatch(note -> note.startsWith("left untagged")), notes::toString);
    }

    @Test
    void aTextAlreadyTaggedIsLeftAlone() {
        // given
        Graph content = parse("bc:1 a ddd:BoundedContext ; arknet:name \"Billing\"@en .\n");
        Set<String> before = lines(content);

        // when
        List<String> notes = apply(content, Optional.of("de"));

        // then
        assertEquals(before, lines(content));
        assertEquals(List.of(), notes);
    }

    @Test
    void anUntaggedNameBesideOneUnderTheDefaultLanguageIsDroppedAndReported() {
        // given
        Graph content = parse(legacyContext(" ; arknet:name \"Abrechnung\"@de"));

        // when
        List<String> notes = apply(content, Optional.of("de"));

        // then
        Set<String> names = lines(content).stream().filter(line -> line.startsWith(BC_1 + NAME))
                .collect(Collectors.toSet());
        assertEquals(Set.of(BC_1 + NAME + "\"Abrechnung\"@de"), names);
        assertTrue(notes.stream().anyMatch(note -> note.startsWith("dropped") && note.contains(NAME_TEXT)),
                notes::toString);
    }

    @Test
    void theHealedFormMeetsTheShapes() {
        // given
        Graph content = parse(legacyContext(""));

        // when
        apply(content, Optional.of("de"));

        // then
        assertEquals(List.of(), violations(content));
    }

    @Test
    void aSecondRunChangesNothing() {
        // given
        Graph content = parse(legacyContext(""));
        apply(content, Optional.of("de"));
        Set<String> healed = lines(content);

        // when
        List<String> notes = apply(content, Optional.of("de"));

        // then
        assertEquals(healed, lines(content));
        assertEquals(List.of(), notes);
    }

    private List<String> apply(final Graph content, final Optional<String> defaultLanguage) {
        List<String> notes = new ArrayList<>();
        step.apply(new SchemaMigrationStep.Work() {
            @Override
            public Graph content() {
                return content;
            }

            @Override
            public DatasetTx tx() {
                throw new UnsupportedOperationException("a bounded-context step works on the content graph only");
            }

            @Override
            public Optional<String> defaultLanguage() {
                return defaultLanguage;
            }

            @Override
            public void note(final String line) {
                notes.add(line);
            }
        });
        return notes;
    }

    private static List<String> violations(final Graph content) {
        ReadableGraph shapes;
        try (InputStream in = BoundedContextLanguageTagsStepTest.class.getResourceAsStream("/arknet-shapes.ttl")) {
            shapes = new GraphImportRdf4j().readTurtle(in);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        ShaclWriteGate gate = new ShaclWriteGate(new ShaclValidationRdf4j(), shapes, new SimpleRdf().createGraph(),
                ValidationOptions.defaults(), DisplayLocale.DEFAULT);
        return gate.violations(content, new SimpleRdf().createGraph());
    }

    private static Set<String> lines(final ReadableGraph graph) {
        return graph.stream()
                .map(triple -> triple.getSubject().ntriplesString() + " " + triple.getPredicate().ntriplesString()
                        + " " + triple.getObject().ntriplesString())
                .collect(Collectors.toSet());
    }

    private static Graph parse(final String turtle) {
        Graph content = new SimpleRdf().createGraph();
        try (InputStream in = new ByteArrayInputStream((PREFIXES + turtle).getBytes(StandardCharsets.UTF_8))) {
            new GraphImportRdf4j().readTurtle(in).stream().forEach(content::add);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        return content;
    }
}
