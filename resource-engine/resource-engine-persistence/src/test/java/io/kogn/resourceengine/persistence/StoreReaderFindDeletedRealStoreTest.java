// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package io.kogn.resourceengine.persistence;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;
import java.time.Clock;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import io.kogn.rdf.dataset.DatasetTx;
import io.kogn.rdf.dataset.hosting.DatasetHandle;
import io.kogn.rdf.dataset.hosting.DatasetId;
import io.kogn.rdf.dataset.hosting.DatasetStoreConfig;
import io.kogn.rdf.rdf4j.dataset.hosting.DatasetLifecycleRdf4j;
import io.kogn.rdf.shacl.ShaclReport;
import io.kogn.rdf.shacl.ShaclValidation;
import io.kogn.rdf.shacl.ValidationOptions;
import io.kogn.rdf.terms.BlankNode;
import io.kogn.rdf.terms.Graph;
import io.kogn.rdf.terms.IRI;
import io.kogn.rdf.terms.RDF;
import io.kogn.rdf.terms.SimpleRdf;
import io.kogn.rdf.terms.vocab.VocabDct;
import io.kogn.rdf.versioning.EntryDetails;

import io.kogn.resourceengine.kernel.DisplayLocale;

/**
 * {@link StoreReader#findDeleted(DatasetTx, String)} against a real on-disk {@code NativeStore}: the
 * last version of a deleted resource is its whole slice - root, owned {@code #fragment} children and
 * the blank nodes it reaches - re-keyed from the content id to the resource's own IRI.
 */
class StoreReaderFindDeletedRealStoreTest {

    private static final DatasetId DATASET = new DatasetId("test-project");
    private static final String NS = "https://example.org/";
    private static final String SUBJECT = NS + "req/1";
    private static final String CHILD = SUBJECT + "#ac-x";
    private static final String OTHER = NS + "req/2";
    private static final String CODE = "FR-1";

    private final RDF rdf = new SimpleRdf();
    private final IRI title = rdf.createIRI(NS + "title");
    private final IRI criterion = rdf.createIRI(NS + "criterion");
    private final IRI inline = rdf.createIRI(NS + "inline");
    private final IRI related = rdf.createIRI(NS + "related");
    private final IRI text = rdf.createIRI(NS + "text");

    @TempDir
    Path storageRoot;

    private DatasetLifecycleRdf4j lifecycle;
    private VersionedWriteFunnel funnel;
    private StoreReader reader;

    @BeforeEach
    void setUp() {
        lifecycle = new DatasetLifecycleRdf4j(DatasetStoreConfig.persistentDefault(), storageRoot);
        funnel = new VersionedWriteFunnel(lifecycle, acceptingGate(), ExampleIris.STORE,
                VersionedWriteFunnel.DEFAULT_WRITE_CONFLICT, Clock.systemUTC());
        reader = new StoreReader(lifecycle, ExampleIris.STORE);
    }

    @AfterEach
    void tearDown() {
        lifecycle.shutDownAll();
    }

    @Test
    void theLastVersionIsTheWholeSliceReKeyedToTheResourcesOwnIri() {
        // given - a resource with an owned child, an inline blank node and a reference to another resource
        funnel.writeAll(DATASET, EntryDetails.NONE, conflict -> null, batch -> batch.create(SUBJECT, CODE, null,
                new VersionedWriteFunnel.CreateSignals(Signals::unexpected, Signals::unexpected),
                (tx, current) -> requirement()));
        funnel.writeAll(DATASET, EntryDetails.NONE, conflict -> null,
                batch -> batch.delete(SUBJECT, CODE, Signals::unexpected, tx -> { }));

        // when
        DeletedResource deleted = tx(t -> reader.findDeleted(t, SUBJECT)).orElseThrow();

        // then - no content-id IRI is left, in any position
        List<Triple> statements = deleted.lastStatements();
        assertTrue(statements.stream().noneMatch(StoreReaderFindDeletedRealStoreTest::mentionsContentId),
                () -> "an ni: IRI leaked: " + statements);

        // the root, re-keyed, with its edge to the child under the resource's own IRI
        assertEquals(Optional.of(CODE), deleted.identifier());
        assertTrue(hasLiteral(statements, SUBJECT, title, "v1"), () -> "root content missing: " + statements);
        assertTrue(statements.contains(new Triple(SUBJECT, criterion.getIRIString(), new RdfNode.Resource(CHILD))),
                () -> "edge to the child not re-keyed: " + statements);
        assertTrue(statements.contains(new Triple(SUBJECT, related.getIRIString(), new RdfNode.Resource(OTHER))),
                () -> "a reference to another resource must stay as it is: " + statements);

        // the child's own statements
        assertTrue(hasLiteral(statements, CHILD, text, "crit x"), () -> "child content missing: " + statements);

        // the inline blank node and its content
        String blank = statements.stream()
                .filter(t -> t.subject().equals(SUBJECT) && t.predicate().equals(inline.getIRIString()))
                .map(t -> ((RdfNode.Resource) t.object()).iri())
                .findFirst().orElseThrow(() -> new AssertionError("edge to the blank node missing: " + statements));
        assertTrue(blank.startsWith("_:"), blank);
        assertTrue(hasLiteral(statements, blank, text, "inline text"),
                () -> "blank-node content missing: " + statements);

        assertEquals(Set.of(SUBJECT, CHILD, blank),
                statements.stream().map(Triple::subject).collect(Collectors.toSet()));
        assertEquals(7, statements.size(), () -> statements.toString());
    }

    private Graph requirement() {
        IRI s = rdf.createIRI(SUBJECT);
        IRI child = rdf.createIRI(CHILD);
        BlankNode node = rdf.createBlankNode();
        Graph g = rdf.createGraph();
        g.add(s, VocabDct.IDENTIFIER, rdf.createLiteral(CODE));
        g.add(s, title, rdf.createLiteral("v1"));
        g.add(s, criterion, child);
        g.add(child, text, rdf.createLiteral("crit x"));
        g.add(s, inline, node);
        g.add(node, text, rdf.createLiteral("inline text"));
        g.add(s, related, rdf.createIRI(OTHER));
        return g;
    }

    private static boolean hasLiteral(List<Triple> statements, String subject, IRI predicate, String lexical) {
        return statements.stream().anyMatch(t -> t.subject().equals(subject)
                && t.predicate().equals(predicate.getIRIString())
                && t.object() instanceof RdfNode.Literal literal && literal.lexicalForm().equals(lexical));
    }

    private static boolean mentionsContentId(Triple triple) {
        return triple.subject().startsWith("ni:")
                || triple.object() instanceof RdfNode.Resource resource && resource.iri().startsWith("ni:");
    }

    private <T> T tx(Function<DatasetTx, T> work) {
        try (DatasetHandle handle = lifecycle.acquire(DATASET)) {
            return handle.transactor().inTransaction(work);
        }
    }

    private ShaclWriteGate acceptingGate() {
        ShaclValidation validation = (data, shapes, options) -> new ShaclReport(true, List.of());
        return new ShaclWriteGate(validation, rdf.createGraph(), rdf.createGraph(), ValidationOptions.defaults(),
                DisplayLocale.DEFAULT);
    }

    private static final class Signals {
        static RuntimeException unexpected() {
            return new IllegalStateException("unexpected signal");
        }
    }
}
