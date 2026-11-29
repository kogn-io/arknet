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

import de.hauschel.arknet.persistence.SchemaMigrationStep;
import io.kogn.rdf.dataset.DatasetTx;
import io.kogn.rdf.rdf4j.dataset.GraphImportRdf4j;
import io.kogn.rdf.terms.Graph;
import io.kogn.rdf.terms.SimpleRdf;

class ContextRelationshipDuplicatesReportStepTest {

    private static final String PREFIXES = """
            @prefix ddd: <https://w3id.org/arknet/ddd#> .
            @prefix dct: <http://purl.org/dc/terms/> .
            @prefix bc:  <https://example.org/bc/> .
            @prefix cr:  <https://example.org/cr/> .
            bc:1 a ddd:BoundedContext ; dct:identifier "BC-1" .
            bc:2 a ddd:BoundedContext ; dct:identifier "BC-2" .
            """;

    private static String relationship(final int number, final String type) {
        return "cr:" + number + " a ddd:ContextRelationship ; ddd:upstream bc:1 ; ddd:downstream bc:2 ; "
                + "ddd:relationshipType ddd:" + type + " .\n";
    }

    @Test
    void aDuplicatePairIsReportedAndNothingChanges() {
        // given
        Graph content = parse(relationship(1, "CustomerSupplier") + relationship(2, "CustomerSupplier"));
        Set<String> before = lines(content);

        // when
        List<String> notes = apply(content);

        // then
        assertEquals(before, lines(content));
        assertEquals(List.of("left 2 context relationships BC-1 -> BC-2 (CustomerSupplier) in place: "
                + "https://example.org/cr/1, https://example.org/cr/2; bc_unlink_context removes all of them, "
                + "bc_link_context then creates one again"),
                notes);
    }

    @Test
    void threeDuplicatesAreReportedInOneLine() {
        // given
        Graph content = parse(relationship(1, "Conformist") + relationship(2, "Conformist")
                + relationship(3, "Conformist"));
        Set<String> before = lines(content);

        // when
        List<String> notes = apply(content);

        // then
        assertEquals(before, lines(content));
        assertEquals(1, notes.size());
        assertTrue(notes.getFirst().startsWith("left 3 context relationships BC-1 -> BC-2 (Conformist)"));
    }

    @Test
    void theSameContextsWithAnotherTypeAreNoDuplicate() {
        // given
        Graph content = parse(relationship(1, "CustomerSupplier") + relationship(2, "Conformist"));

        // when
        List<String> notes = apply(content);

        // then
        assertEquals(List.of(), notes);
    }

    private static List<String> apply(final Graph content) {
        List<String> notes = new ArrayList<>();
        new ContextRelationshipDuplicatesReportStep().apply(new SchemaMigrationStep.Work() {
            @Override
            public Graph content() {
                return content;
            }

            @Override
            public DatasetTx tx() {
                throw new UnsupportedOperationException("the step reads the content graph only");
            }

            @Override
            public Optional<String> defaultLanguage() {
                return Optional.empty();
            }

            @Override
            public void note(final String line) {
                notes.add(line);
            }
        });
        return notes;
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

    private static Set<String> lines(final Graph graph) {
        return graph.stream().map(triple -> triple.getSubject().ntriplesString() + " "
                + triple.getPredicate().ntriplesString() + " " + triple.getObject().ntriplesString())
                .collect(Collectors.toSet());
    }
}
