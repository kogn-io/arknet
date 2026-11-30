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

class SubdomainFlatStepTest {

    private static final String PREFIXES = """
            @prefix ddd:    <https://w3id.org/arknet/ddd#> .
            @prefix arknet: <https://w3id.org/arknet/core#> .
            @prefix dct:    <http://purl.org/dc/terms/> .
            @prefix bc:     <https://example.org/bc/> .
            """;

    private static final String BC_1 = "https://example.org/bc/1";
    private static final String BC_2 = "https://example.org/bc/2";
    private static final String DDD = "https://w3id.org/arknet/ddd#";
    private static final String SUBDOMAIN_TYPE = "<" + DDD + "subdomainType>";

    private final SubdomainFlatStep step = new SubdomainFlatStep();

    private static String context(final int number, final String more) {
        return "bc:" + number + " a ddd:BoundedContext ; dct:identifier \"BC-" + number + "\" ; arknet:name \"Billing"
                + number + "\"@en ; ddd:domainVision \"Bills every customer once a month.\"@en" + more + " .\n";
    }

    private static String node(final int number, final String fragment, final String types) {
        return "<" + "https://example.org/bc/" + number + "#" + fragment + "> a ddd:Subdomain" + types + " .\n";
    }

    private static String partOf(final int number, final String fragment) {
        return " ; ddd:partOf <https://example.org/bc/" + number + "#" + fragment + ">";
    }

    /** A context with the one subdomain node release 0.12.0 wrote for it, classified {@code type}. */
    private static String classified(final int number, final String type) {
        return context(number, partOf(number, "Subdomain")) + node(number, "Subdomain", " ; ddd:subdomainType ddd:"
                + type);
    }

    @Test
    void theStepHasItsReservedId() {
        assertEquals("0510-subdomain-flat", step.id());
    }

    @Test
    void theStepIsRegisteredInTheMigrationIndexOfThisAdapter() {
        assertTrue(SchemaMigrationSteps.fromClasspath(getClass().getClassLoader()).ids().contains(step.id()),
                "META-INF/arknet/migration.index must list " + step.id());
    }

    @Test
    void oneSubdomainNodeBecomesAFlatFieldOfTheContext() {
        // given
        Graph content = parse(classified(1, "CoreDomain"));
        Graph expected = parse(context(1, " ; ddd:subdomainType ddd:CoreDomain"));

        // when
        List<String> notes = apply(content);

        // then
        assertEquals(lines(expected), lines(content));
        assertEquals(List.of("moved the subdomain classification of 1 bounded contexts from their subdomain node "
                + "onto the context"), notes);
    }

    @Test
    void aSubdomainNodeWithoutAClassificationGoesWithoutLeavingOne() {
        // given
        Graph content = parse(context(1, partOf(1, "Subdomain")) + node(1, "Subdomain", ""));

        // when
        List<String> notes = apply(content);

        // then
        assertEquals(lines(parse(context(1, ""))), lines(content));
        assertEquals(List.of("removed the subdomain node " + BC_1 + "#Subdomain of " + BC_1
                + ": it carried no classification"), notes);
    }

    @Test
    void twoSubdomainNodesAreLeftUnchangedAndReported() {
        // given
        Graph content = parse(context(1, partOf(1, "Subdomain") + partOf(1, "Other"))
                + node(1, "Subdomain", " ; ddd:subdomainType ddd:CoreDomain")
                + node(1, "Other", " ; ddd:subdomainType ddd:GenericDomain"));
        Set<String> before = lines(content);

        // when
        List<String> notes = apply(content);

        // then
        assertEquals(before, lines(content));
        assertEquals(List.of("left " + BC_1 + " with 2 subdomain nodes in place: which one classifies it is not "
                + "decidable"), notes);
    }

    @Test
    void aSubdomainNodeWithTwoClassificationsIsLeftUnchangedAndReported() {
        // given
        Graph content = parse(context(1, partOf(1, "Subdomain"))
                + node(1, "Subdomain", " ; ddd:subdomainType ddd:CoreDomain , ddd:SupportingDomain"));
        Set<String> before = lines(content);

        // when
        List<String> notes = apply(content);

        // then
        assertEquals(before, lines(content));
        assertEquals(List.of("left " + BC_1 + " partOf " + BC_1 + "#Subdomain in place: the subdomain node carries "
                + "2 classifications"), notes);
    }

    @Test
    void aClassificationOutsideTheThreeSubdomainTypesIsLeftUnchangedAndReported() {
        // given
        Graph content = parse(context(1, partOf(1, "Subdomain")) + context(2, partOf(2, "Subdomain"))
                + node(1, "Subdomain", " ; ddd:subdomainType <https://example.org/Core>")
                + node(2, "Subdomain", " ; ddd:subdomainType \"core\""));
        Set<String> before = lines(content);

        // when
        List<String> notes = apply(content);

        // then
        assertEquals(before, lines(content));
        assertEquals(List.of(
                "left " + BC_1 + " partOf " + BC_1 + "#Subdomain in place: its classification "
                        + "https://example.org/Core is none of " + DDD + "CoreDomain, " + DDD + "SupportingDomain, "
                        + DDD + "GenericDomain",
                "left " + BC_2 + " partOf " + BC_2 + "#Subdomain in place: its classification "
                        + "\"core\"^^<http://www.w3.org/2001/XMLSchema#string>"
                        + " is none of "
                        + DDD + "CoreDomain, " + DDD + "SupportingDomain, " + DDD + "GenericDomain"), notes);
        assertEquals(List.of(), violations(content));
    }

    @Test
    void aPartOfEdgeToARealDomainIsLeftUnchangedAndReported() {
        // given
        Graph content = parse(context(1, " ; ddd:partOf <https://example.org/domain/retail>")
                + "<https://example.org/domain/retail> a ddd:Domain .\n");
        Set<String> before = lines(content);

        // when
        List<String> notes = apply(content);

        // then
        assertEquals(before, lines(content));
        assertEquals(List.of("left " + BC_1 + " partOf https://example.org/domain/retail in place: it points at no "
                + "subdomain node"), notes);
    }

    @Test
    void aRealDomainNextToTheSubdomainNodeStaysWhileTheNodeIsHealed() {
        // given
        Graph content = parse(context(1, partOf(1, "Subdomain") + " ; ddd:partOf <https://example.org/domain/retail>")
                + node(1, "Subdomain", " ; ddd:subdomainType ddd:SupportingDomain"));
        Graph expected = parse(context(1, " ; ddd:partOf <https://example.org/domain/retail> ; "
                + "ddd:subdomainType ddd:SupportingDomain"));

        // when
        apply(content);

        // then
        assertEquals(lines(expected), lines(content));
    }

    @Test
    void aSubdomainNodeOutsideTheContextsSliceIsLeftUnchangedAndReported() {
        // given
        Graph content = parse(context(1, " ; ddd:partOf <https://example.org/subdomain/9>")
                + "<https://example.org/subdomain/9> a ddd:Subdomain ; ddd:subdomainType ddd:CoreDomain .\n");
        Set<String> before = lines(content);

        // when
        List<String> notes = apply(content);

        // then
        assertEquals(before, lines(content));
        assertEquals(List.of("left " + BC_1 + " partOf https://example.org/subdomain/9 in place: the subdomain node "
                + "is not a fragment of the context"), notes);
    }

    @Test
    void aContextThatAlreadyCarriesAClassificationKeepsItsNodeAndIsReported() {
        // given
        Graph content = parse(context(1, partOf(1, "Subdomain") + " ; ddd:subdomainType ddd:GenericDomain")
                + node(1, "Subdomain", " ; ddd:subdomainType ddd:CoreDomain"));
        Set<String> before = lines(content);

        // when
        List<String> notes = apply(content);

        // then
        assertEquals(before, lines(content));
        assertEquals(List.of("left " + BC_1 + " partOf " + BC_1 + "#Subdomain in place: the context already carries "
                + "a classification of its own"), notes);
    }

    @Test
    void aSubdomainNodeNoContextPointsAtIsLeftUnchangedAndReported() {
        // given
        Graph content = parse(context(1, "") + node(1, "Subdomain", " ; ddd:subdomainType ddd:CoreDomain"));
        Set<String> before = lines(content);

        // when
        List<String> notes = apply(content);

        // then
        assertEquals(before, lines(content));
        assertEquals(List.of("left subdomain node " + BC_1 + "#Subdomain in place: no bounded context points at it"),
                notes);
    }

    @Test
    void everyContextIsHealedOnItsOwn() {
        // given
        Graph content = parse(classified(1, "CoreDomain") + classified(2, "GenericDomain"));

        // when
        List<String> notes = apply(content);

        // then
        assertTrue(lines(content).contains("<" + BC_1 + "> " + SUBDOMAIN_TYPE + " <" + DDD + "CoreDomain>"));
        assertTrue(lines(content).contains("<" + BC_2 + "> " + SUBDOMAIN_TYPE + " <" + DDD + "GenericDomain>"));
        assertEquals(List.of("moved the subdomain classification of 2 bounded contexts from their subdomain node "
                + "onto the context"), notes);
    }

    @Test
    void theHealedFormMeetsTheShapes() {
        // given
        Graph content = parse(classified(1, "CoreDomain"));

        // when
        apply(content);

        // then
        assertEquals(List.of(), violations(content));
    }

    @Test
    void aSecondRunChangesNothing() {
        // given
        Graph content = parse(classified(1, "CoreDomain"));
        apply(content);
        Set<String> healed = lines(content);

        // when
        List<String> notes = apply(content);

        // then
        assertEquals(healed, lines(content));
        assertEquals(List.of(), notes);
    }

    private List<String> apply(final Graph content) {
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
                return Optional.empty();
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
        try (InputStream in = SubdomainFlatStepTest.class.getResourceAsStream("/arknet-shapes.ttl")) {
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
