// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package de.hauschel.arknet.adr.adapter.kogniordf.migration;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

import io.kogn.rdf.dataset.DatasetTx;
import io.kogn.rdf.rdf4j.dataset.GraphImportRdf4j;
import io.kogn.rdf.rdf4j.shacl.ShaclValidationRdf4j;
import io.kogn.rdf.shacl.ValidationOptions;
import io.kogn.rdf.terms.Graph;
import io.kogn.rdf.terms.ReadableGraph;
import io.kogn.rdf.terms.SimpleRdf;
import io.kogn.rdf.terms.Triple;

import de.hauschel.arknet.kernel.DisplayLocale;
import de.hauschel.arknet.persistence.SchemaMigrationStep;
import de.hauschel.arknet.persistence.ShaclWriteGate;
import de.hauschel.arknet.persistence.MappingTableStep;

/**
 * Runs one migration step as a pure transformation: a content graph written as Turtle goes in, the
 * changed graph and the step's report lines come out, without a store. The write gate over the
 * shipped architecture shapes checks the result the way the schema migration checks a changed
 * resource.
 */
final class StepFixture {

    /** The prefixes every fixture document starts with. */
    static final String PREFIXES = """
            @prefix arkarch: <https://w3id.org/arknet/architecture#> .
            @prefix arknet:  <https://w3id.org/arknet/core#> .
            @prefix dcterms: <http://purl.org/dc/terms/> .
            @prefix xsd:     <http://www.w3.org/2001/XMLSchema#> .
            @prefix adr:     <https://example.org/project/adr/> .
            """;

    private static final String SHAPES_RESOURCE = "/architecture-shapes.ttl";

    /** Step 0900 with this context's part of the rename table. */
    private static final SchemaMigrationStep VOCABULARY_RENAMES = MappingTableStep.read("0900-vocabulary-renames",
            StepFixture.class.getClassLoader(), "META-INF/arknet/0900-vocabulary-renames-architecture-decisions.tsv");

    private StepFixture() {
    }

    /**
     * A minimal decision record in Turtle, as every release wrote it: type, code, name, context,
     * decision, status.
     *
     * @param code   the record's code, which is also its local name under {@code adr:}
     * @param status the local name of its status individual
     * @return the Turtle statements, without prefixes
     */
    static String record(String code, String status) {
        return "adr:" + code + " a arkarch:ArchitectureDecisionRecord ; dcterms:identifier \"" + code + "\" ;"
                + " arknet:name \"Decision " + code + "\"@en ; arkarch:adrContext \"Context.\"@en ;"
                + " arkarch:adrDecision \"Decision.\"@en ; arkarch:adrStatus arkarch:" + status + " .\n";
    }

    /**
     * Parses a fixture document.
     *
     * @param turtle the statements, without prefixes
     * @return a mutable graph holding them
     */
    static Graph graph(String turtle) {
        ReadableGraph parsed = new GraphImportRdf4j()
                .readTurtle(new ByteArrayInputStream((PREFIXES + turtle).getBytes(StandardCharsets.UTF_8)));
        Graph graph = new SimpleRdf().createGraph();
        parsed.stream().forEach(graph::add);
        return graph;
    }

    /**
     * Applies {@code step} to {@code content} in place.
     *
     * @param step    the step
     * @param content the working copy
     * @return the report lines the step wrote
     */
    static List<String> run(SchemaMigrationStep step, Graph content) {
        return run(step, content, Optional.of("en"));
    }

    /**
     * Applies {@code step} to {@code content} in place, in a project with the given default language.
     *
     * @param step            the step
     * @param content         the working copy
     * @param defaultLanguage the project's default language, if it has one
     * @return the report lines the step wrote
     */
    static List<String> run(SchemaMigrationStep step, Graph content, Optional<String> defaultLanguage) {
        List<String> notes = new ArrayList<>();
        step.apply(new SchemaMigrationStep.Work() {
            @Override
            public Graph content() {
                return content;
            }

            @Override
            public DatasetTx tx() {
                throw new UnsupportedOperationException("an ADR step reads only the content graph");
            }

            @Override
            public Optional<String> defaultLanguage() {
                return defaultLanguage;
            }

            @Override
            public void note(String line) {
                notes.add(line);
            }
        });
        return notes;
    }

    /**
     * The triples of a graph as N-Triples lines, for comparing two graphs.
     *
     * @param graph the graph
     * @return its triples
     */
    static Set<String> triples(ReadableGraph graph) {
        return graph.stream().map(Triple::toString).collect(Collectors.toSet());
    }

    /**
     * The violations the write gate over the shipped architecture shapes finds in {@code graph}, after
     * step 0900 renamed a copy of it to the target vocabulary: the fixtures spell out the IRIs of
     * v0.12.0, and the migration runs every step of this adapter before the renames.
     *
     * @param graph the graph
     * @return the violation descriptions, empty if it conforms
     */
    static List<String> violations(ReadableGraph graph) {
        Graph renamed = new SimpleRdf().createGraph();
        graph.stream().forEach(renamed::add);
        run(VOCABULARY_RENAMES, renamed);
        ShaclWriteGate gate = new ShaclWriteGate(new ShaclValidationRdf4j(), shapes(), new SimpleRdf().createGraph(),
                ValidationOptions.defaults(), DisplayLocale.DEFAULT);
        return gate.violations(renamed, new SimpleRdf().createGraph());
    }

    private static ReadableGraph shapes() {
        URL resource = Objects.requireNonNull(StepFixture.class.getResource(SHAPES_RESOURCE), SHAPES_RESOURCE);
        try (InputStream in = resource.openStream()) {
            return new GraphImportRdf4j().readTurtle(in);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
