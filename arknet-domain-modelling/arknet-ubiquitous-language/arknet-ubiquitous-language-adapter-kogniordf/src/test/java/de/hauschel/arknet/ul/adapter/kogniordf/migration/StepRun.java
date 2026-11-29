// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package de.hauschel.arknet.ul.adapter.kogniordf.migration;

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

import de.hauschel.arknet.kernel.DisplayLocale;
import de.hauschel.arknet.persistence.SchemaMigrationStep;
import de.hauschel.arknet.persistence.ShaclWriteGate;
import io.kogn.rdf.dataset.DatasetTx;
import io.kogn.rdf.rdf4j.dataset.GraphImportRdf4j;
import io.kogn.rdf.rdf4j.shacl.ShaclValidationRdf4j;
import io.kogn.rdf.shacl.ValidationOptions;
import io.kogn.rdf.terms.Graph;
import io.kogn.rdf.terms.ReadableGraph;
import io.kogn.rdf.terms.SimpleRdf;

/** A step run on a content graph given as Turtle, without a store: graph in, graph and report out. */
final class StepRun {

    static final String PREFIXES = """
            @prefix skos: <http://www.w3.org/2004/02/skos/core#> .
            @prefix dct:  <http://purl.org/dc/terms/> .
            @prefix proc: <https://w3id.org/arknet/process#> .
            @prefix ddd:  <https://w3id.org/arknet/ddd#> .
            @prefix req:  <https://w3id.org/arknet/requirements#> .
            @prefix t:    <https://example.org/term/> .
            """;

    private final Graph content;
    private final List<String> notes = new ArrayList<>();

    private StepRun(final Graph content) {
        this.content = content;
    }

    /** @return a run on the content graph the Turtle (after {@link #PREFIXES}) describes */
    static StepRun on(final String turtle) {
        Graph content = new SimpleRdf().createGraph();
        parse(PREFIXES + turtle).stream().forEach(content::add);
        return new StepRun(content);
    }

    /** Applies the step once; the report lines add up over several runs. */
    StepRun apply(final SchemaMigrationStep step) {
        return apply(step, Optional.empty());
    }

    /** Applies the step once in a project with the given default language; the report lines add up. */
    StepRun apply(final SchemaMigrationStep step, final Optional<String> defaultLanguage) {
        step.apply(new SchemaMigrationStep.Work() {
            @Override
            public Graph content() {
                return content;
            }

            @Override
            public DatasetTx tx() {
                throw new UnsupportedOperationException("a glossary step works on the content graph only");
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
        return this;
    }

    Graph content() {
        return content;
    }

    List<String> notes() {
        return List.copyOf(notes);
    }

    /** @return the content graph as N-Triples lines, for an order-free comparison */
    Set<String> lines() {
        return lines(content);
    }

    static Set<String> lines(final ReadableGraph graph) {
        return graph.stream()
                .map(triple -> triple.getSubject().ntriplesString() + " " + triple.getPredicate().ntriplesString()
                        + " " + triple.getObject().ntriplesString())
                .collect(Collectors.toSet());
    }

    /** @return the content graph's violations of the glossary shapes this module ships */
    List<String> violations() {
        ReadableGraph shapes;
        try (InputStream in = StepRun.class.getResourceAsStream("/ul-shapes.ttl")) {
            shapes = new GraphImportRdf4j().readTurtle(in);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        ShaclWriteGate gate = new ShaclWriteGate(new ShaclValidationRdf4j(), shapes, new SimpleRdf().createGraph(),
                ValidationOptions.defaults(), DisplayLocale.DEFAULT);
        return gate.violations(content, new SimpleRdf().createGraph());
    }

    private static ReadableGraph parse(final String turtle) {
        try (InputStream in = new ByteArrayInputStream(turtle.getBytes(StandardCharsets.UTF_8))) {
            return new GraphImportRdf4j().readTurtle(in);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
