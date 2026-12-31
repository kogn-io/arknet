// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package io.kogn.resourceengine.resource.adapter.kogniordf;

import static io.kogn.resourceengine.resource.adapter.kogniordf.OnRdf4j.RESOURCES;
import static io.kogn.resourceengine.resource.adapter.kogniordf.OnRdf4j.TURTLE;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import org.eclipse.rdf4j.model.Model;
import org.eclipse.rdf4j.model.util.Models;
import org.eclipse.rdf4j.rio.RDFFormat;
import org.eclipse.rdf4j.rio.Rio;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;

import io.kogn.rdf.dataset.GraphExport;
import io.kogn.rdf.dataset.hosting.DatasetId;
import io.kogn.rdf.dataset.hosting.DatasetLifecycle;
import io.kogn.rdf.dataset.hosting.DatasetStoreConfig;
import io.kogn.rdf.rdf4j.dataset.GraphExportRdf4j;
import io.kogn.rdf.rdf4j.dataset.hosting.DatasetLifecycleRdf4j;
import io.kogn.rdf.terms.BlankNode;
import io.kogn.rdf.terms.Graph;
import io.kogn.rdf.terms.IRI;
import io.kogn.rdf.terms.Literal;
import io.kogn.rdf.terms.ReadableGraph;
import io.kogn.rdf.terms.SimpleRdf;
import io.kogn.rdf.terms.Triple;

import io.kogn.resourceengine.kernel.DatasetKey;
import io.kogn.resourceengine.kernel.DisplayLocale;
import io.kogn.resourceengine.permission.User;
import io.kogn.resourceengine.resource.application.port.in.DocumentReading;
import io.kogn.resourceengine.resource.application.port.in.ReadResourceDocument;
import io.kogn.resourceengine.resource.application.port.in.ReadStoredResources;
import io.kogn.resourceengine.resource.application.port.in.ReadStoredResources.Stored;
import io.kogn.resourceengine.resource.application.port.in.ResourceDocument;
import io.kogn.resourceengine.resource.application.port.out.Authorship;
import io.kogn.resourceengine.resource.application.port.out.ResourceBatch;
import io.kogn.resourceengine.resource.domain.Deletion;
import io.kogn.resourceengine.resource.domain.HistoryEntry;
import io.kogn.resourceengine.resource.domain.PublishState;
import io.kogn.resourceengine.resource.domain.ResourceReadConflictException;

/**
 * Resources read as they are stored, as a graph and as a document, against a real store. The section
 * under test has a child, blank nodes below both and statements no shape describes; what comes back is
 * compared with the Turtle it was written from.
 */
class StoredResourcesRealStoreTest {

    private static final SimpleRdf RDF = new SimpleRdf();
    private static final DatasetKey DATASET = new DatasetKey("stored-resources");
    private static final GraphExport EXPORT = new GraphExportRdf4j();
    private static final String TURTLE_TYPE = "text/turtle";

    private static final IRI NOVELS = RDF.createIRI("https://example.org/id/novels");
    private static final IRI SHELF = RDF.createIRI("https://example.org/id/novels#Shelf-1");
    private static final IRI ATLASES = RDF.createIRI("https://example.org/id/atlases");
    private static final IRI NEXT_TO = RDF.createIRI("https://example.org/fixture#nextTo");
    private static final IRI SECTION = RDF.createIRI("https://example.org/library#Section");

    private static final String PREFIXES = """
            @prefix lib: <https://example.org/library#> .
            @prefix fix: <https://example.org/fixture#> .
            @prefix dcterms: <http://purl.org/dc/terms/> .
            @prefix xsd: <http://www.w3.org/2001/XMLSchema#> .
            """;
    private static final String NOVELS_TURTLE = PREFIXES + """
            <https://example.org/id/novels> a lib:Section ;
                dcterms:identifier "SECTION-1" ;
                lib:name "Novels"@en , "Romane"@de ;
                lib:purpose "Lends novels."@en ;
                fix:rows "042"^^xsd:integer ;
                fix:shelf <https://example.org/id/novels#Shelf-1> ;
                fix:note [ fix:text "Upstairs" ; fix:by [ fix:text "Kim" ] ] .
            <https://example.org/id/novels#Shelf-1> fix:text "Oak \\"A\\"" ;
                fix:note [ fix:text "Repaired" ] .
            """;
    private static final String ATLASES_TURTLE = PREFIXES + """
            <https://example.org/id/atlases> a lib:Section ;
                dcterms:identifier "SECTION-2" ;
                lib:name "Atlases"@en ;
                lib:purpose "Lends atlases."@en ;
                fix:shelf <https://example.org/id/atlases#Shelf-1> .
            <https://example.org/id/atlases#Shelf-1> fix:note [ fix:nextTo <https://example.org/id/novels> ] .
            """;

    @TempDir
    Path storageRoot;

    private DatasetLifecycle lifecycle;
    private ReadStoredResources resources;
    private ReadResourceDocument documents;

    @BeforeEach
    void setUp() {
        lifecycle = new DatasetLifecycleRdf4j(DatasetStoreConfig.persistentDefault(), storageRoot);
        resources = RESOURCES.stored(lifecycle);
        documents = RESOURCES.documents(resources, EXPORT);
        write(batch -> batch.create(NOVELS, "SECTION-1", graph(NOVELS_TURTLE), RDF.createGraph()));
        write(batch -> batch.create(ATLASES, "SECTION-2", graph(ATLASES_TURTLE), RDF.createGraph()));
    }

    @AfterEach
    void tearDown() {
        lifecycle.shutDownAll();
    }

    // --- as a graph ---------------------------------------------------------------------

    @Test
    void aResourceIsItsStatementsThoseOfItsChildrenAndOfTheirBlankNodes() throws IOException {
        ReadableGraph novels = read(stored -> stored.resource(NOVELS));

        assertSameStatements(NOVELS_TURTLE, writtenBy(novels));
    }

    @Test
    void anUnknownIriOrThatOfAChildHoldsNoResource() {
        assertTrue(read(stored -> stored.resource(RDF.createIRI("https://example.org/id/none"))).isEmpty());
        assertTrue(read(stored -> stored.resource(SHELF)).isEmpty());
    }

    @Test
    void aHandleStandsForItsIri() {
        assertEquals(List.of(NOVELS), read(stored -> stored.named("SECTION-1")));
        assertEquals(List.of(SECTION), read(stored -> stored.named("lib:Section")));
        assertEquals(List.of(), read(stored -> stored.named("SECTION-9")));
    }

    @Test
    void aCodeOfTwoResourcesStandsForBoth() {
        twoSectionsWithOneCode();

        assertEquals(Set.of(NOVELS, ATLASES), Set.copyOf(read(stored -> stored.named("SECTION-1"))));
    }

    @Test
    void theCodeOfADeletedResourceStillStandsForIt() {
        write(batch -> batch.delete(ATLASES, "SECTION-2"));

        assertEquals(List.of(ATLASES), read(stored -> stored.named("SECTION-2")));
    }

    @Test
    void anIncomingEdgeComesAsStoredAndItsBlankNodeLeadsToItsResource() {
        List<Triple> edges = read(stored -> stored.pointingAt(NOVELS)).stream().toList();
        Optional<IRI> from = read(stored -> stored.pointingAt(NOVELS).stream()
                .map(edge -> assertInstanceOf(BlankNode.class, edge.getSubject()))
                .findFirst().flatMap(stored::resourceHolding));

        assertEquals(List.of(NEXT_TO), edges.stream().map(Triple::getPredicate).toList());
        assertEquals(Optional.of(ATLASES), from);
        assertEquals(1, read(stored -> stored.pointingAt(SHELF)).size());
    }

    @Test
    void theHistoryNamesEveryVersionOldestFirst() {
        write(batch -> batch.update(NOVELS, changedNovels(), RDF.createGraph()));

        List<HistoryEntry> entries = read(stored -> stored.history(NOVELS));

        assertEquals(2, entries.size());
        assertTrue(entries.get(0).sequence() < entries.get(1).sequence());
        assertTrue(entries.stream().noneMatch(HistoryEntry::tombstone));
        assertEquals(PublishState.PUBLISHED_UNCHANGED, read(stored -> stored.publishState(NOVELS)));
    }

    @Test
    void aDeletedResourceKeepsItsDeletionItsLastVersionAndItsHistory() throws IOException {
        assertEquals(Optional.empty(), read(stored -> stored.deletion(ATLASES)));
        write(batch -> batch.delete(ATLASES, "SECTION-2"));

        Deletion deletion = read(stored -> stored.deletion(ATLASES)).orElseThrow();

        assertTrue(read(stored -> stored.resource(ATLASES)).isEmpty());
        assertTrue(deletion.deletedAt().isPresent());
        assertEquals(Optional.of("SECTION-2"), deletion.code());
        assertSameStatements(ATLASES_TURTLE, writtenBy(deletion.lastVersion()));
        assertEquals(PublishState.DELETED, read(stored -> stored.publishState(ATLASES)));
        assertTrue(read(stored -> stored.history(ATLASES)).getLast().tombstone());
    }

    @Test
    void theResourcesOfAClassAreFoundWithoutTheirDeletedOnes() {
        assertEquals(Set.of(NOVELS, ATLASES), read(stored -> stored.typedWith(Set.of(SECTION))));
        assertEquals(Set.of(), read(stored -> stored.typedWith(
                Set.of(RDF.createIRI("https://example.org/library#Desk")))));

        write(batch -> batch.delete(ATLASES, "SECTION-2"));

        assertEquals(Set.of(NOVELS), read(stored -> stored.typedWith(Set.of(SECTION))));
    }

    @Test
    void aTextIsFoundInAnyLanguageAndItsBlankNodeLeadsToItsResource() {
        assertEquals(Set.of("Romane"), read(stored -> stored.literalsContaining("ROMAN")).stream()
                .map(statement -> assertInstanceOf(Literal.class, statement.getObject())
                        .getLexicalForm())
                .collect(Collectors.toSet()));
        assertEquals(List.of(Optional.of(NOVELS)), read(stored -> stored.literalsContaining("repaired").stream()
                .map(statement -> stored.resourceHolding((BlankNode) statement.getSubject())).toList()));
    }

    /** A write that commits between two reads of one call is seen by all of them or by none. */
    @Test
    void severalReadsOfOneCallSeeTheSameState() {
        String changed = "Changed meanwhile";
        List<List<Integer>> runs = new ArrayList<>();
        read(stored -> {
            int before = stored.literalsContaining(changed).stream().toList().size();
            if (runs.isEmpty()) {
                inAnotherThread(() -> write(batch -> batch.update(NOVELS, changedNovels(), RDF.createGraph())));
            }
            runs.add(List.of(before, stored.literalsContaining(changed).stream().toList().size(),
                    (int) stored.resource(NOVELS).stream()
                            .filter(statement -> statement.getObject() instanceof Literal literal
                                    && literal.getLexicalForm().equals(changed))
                            .count(),
                    stored.history(NOVELS).size() - 1));
            return runs.size();
        });

        assertEquals(List.of(0, 0, 0, 0), runs.getFirst());
        assertTrue(runs.stream().skip(1).allMatch(List.of(1, 1, 1, 1)::equals), runs.toString());
        assertEquals(2, read(stored -> stored.history(NOVELS)).size());
    }

    @Test
    void aStringThatIsNoIriIsAnsweredLikeAnUnknownIri() {
        IRI noIri = RDF.createIRI("https://example.org/a b");

        assertTrue(read(stored -> stored.resource(noIri)).isEmpty());
        assertTrue(read(stored -> stored.pointingAt(noIri)).isEmpty());
        assertEquals(Optional.empty(), read(stored -> stored.deletion(noIri)));
        assertEquals(Set.of(NOVELS, ATLASES), read(stored -> stored.typedWith(Set.of(SECTION, noIri))));
    }

    /** An IRI may contain spaces beyond ASCII; such a resource is found under its code and its IRI. */
    @ParameterizedTest
    @ValueSource(strings = {"\u00A0", "\u2003", "\u00E4", "\u8A9E"})
    void aResourceWithCharactersBeyondAsciiInItsIriIsFound(final String character) {
        IRI maps = RDF.createIRI("https://example.org/id/old" + character + "maps");
        write(batch -> batch.create(maps, "SECTION-3", graph(ATLASES_TURTLE
                .replace("https://example.org/id/atlases", maps.getIRIString())
                .replace("SECTION-2", "SECTION-3").replace("Atlases", "Old maps")), RDF.createGraph()));

        assertEquals(List.of(maps), read(stored -> stored.named("SECTION-3")));
        assertEquals(maps.getIRIString(), found(User.NOT_NAMED, "SECTION-3", TURTLE_TYPE).iri());
        assertEquals(maps.getIRIString(), found(User.NOT_NAMED, maps.getIRIString(), TURTLE_TYPE).iri());
    }

    @Test
    void aReadThatLosesToWritesOnEveryAttemptFailsWithATypeTheCallerSees() {
        AtomicInteger runs = new AtomicInteger();

        assertThrows(ResourceReadConflictException.class, () -> read(stored -> {
            String purpose = "Changed " + runs.incrementAndGet();
            int before = stored.resource(NOVELS).stream().toList().size();
            inAnotherThread(() -> write(batch -> batch.update(NOVELS,
                    graph(NOVELS_TURTLE.replace("Lends novels.", purpose)), RDF.createGraph())));
            return before;
        }));
        assertTrue(runs.get() > 1);
    }

    // --- as a document ------------------------------------------------------------------

    static Stream<String> formats() {
        return EXPORT.mediaTypes().stream();
    }

    @ParameterizedTest
    @MethodSource("formats")
    void aDocumentReadsBackAsTheStatementsAsStored(final String format) throws IOException {
        DocumentReading.Found found = found(User.NOT_NAMED, "SECTION-1", format);

        assertEquals(NOVELS.getIRIString(), found.iri());
        assertEquals(format, found.document().mediaType());
        assertSameStatements(NOVELS_TURTLE, found.document());
    }

    @ParameterizedTest
    @MethodSource("formats")
    void aDeletedResourceComesWithItsLastVersion(final String format) throws IOException {
        write(batch -> batch.delete(ATLASES, "SECTION-2"));

        DocumentReading.Deleted deleted = assertInstanceOf(DocumentReading.Deleted.class,
                documents.read(DATASET, User.NOT_NAMED, "SECTION-2", format));

        assertEquals(ATLASES.getIRIString(), deleted.iri());
        assertTrue(deleted.deletedAt().isPresent());
        assertSameStatements(ATLASES_TURTLE, deleted.lastVersion().orElseThrow());
    }

    @Test
    void theDocumentDeclaresThePrefixesOfTheShippedFiles() {
        String document = new String(found(User.NOT_NAMED, "SECTION-1", TURTLE_TYPE).document().bytes(),
                StandardCharsets.UTF_8);

        Map<String, String> prefixes = RESOURCES.prefixes().byPrefix();
        assertFalse(prefixes.isEmpty());
        prefixes.forEach((prefix, namespace) -> assertTrue(
                document.contains("@prefix " + prefix + ": <" + namespace + "> ."), prefix + " in " + document));
    }

    @Test
    void anAmbiguousCodeIsAnsweredWithTheReason() {
        twoSectionsWithOneCode();

        DocumentReading.Unresolved unresolved = assertInstanceOf(DocumentReading.Unresolved.class,
                documents.read(DATASET, User.NOT_NAMED, "SECTION-1", TURTLE_TYPE));

        assertTrue(unresolved.reason().contains(NOVELS.getIRIString()), unresolved.reason());
        assertTrue(unresolved.reason().contains(ATLASES.getIRIString()), unresolved.reason());
    }

    @ParameterizedTest
    @ValueSource(strings = {"SECTION-9", "https://example.org/id/none", "https://example.org/id/novels#Shelf-1",
            "none:x", "", "_:b0", "https://example.org/id/a b", "<>", "urn:", "https://example.org/<x>",
            "https://example.org:abc/x", "urn:a[b]", "https://u@h@x/", "https://example.org/?a[]=1",
            "https://example.org/%zz"})
    void aHandleThatNamesNothingIsAnsweredWithTheReason(final String handle) {
        DocumentReading.Unresolved unresolved = assertInstanceOf(DocumentReading.Unresolved.class,
                documents.read(DATASET, User.NOT_NAMED, handle, TURTLE_TYPE));

        assertFalse(unresolved.reason().isBlank());
    }

    @Test
    void namingAUserChangesNoResult() throws IOException {
        User unknown = User.of("nobody-knows-me");

        assertSameStatements(NOVELS_TURTLE,
                writtenBy(resources.read(DATASET, unknown, stored -> stored.resource(NOVELS))));
        assertSameStatements(NOVELS_TURTLE, found(unknown, "SECTION-1", TURTLE_TYPE).document());
        assertEquals(documents.read(DATASET, User.NOT_NAMED, "SECTION-9", TURTLE_TYPE),
                documents.read(DATASET, unknown, "SECTION-9", TURTLE_TYPE));
    }

    // --- helpers ------------------------------------------------------------------------

    private <T> T read(final Function<Stored, T> reading) {
        return resources.read(DATASET, User.NOT_NAMED, reading);
    }

    private DocumentReading.Found found(final User user, final String handle, final String format) {
        return assertInstanceOf(DocumentReading.Found.class, documents.read(DATASET, user, handle, format));
    }

    private void write(final Consumer<ResourceBatch> writes) {
        RESOURCES.over(lifecycle, DisplayLocale.DEFAULT).writeAll(DATASET, Authorship.NONE, writes);
    }

    /** Codes are unique for every write through the engine; a store edited past it can break that. */
    private void twoSectionsWithOneCode() {
        try (var handle = lifecycle.acquire(new DatasetId(DATASET.value()))) {
            handle.sparqlUpdate().update("INSERT DATA { GRAPH <" + ExampleIris.STORE.contentGraph() + "> { <"
                    + ATLASES.getIRIString() + "> <http://purl.org/dc/terms/identifier> \"SECTION-1\" } }");
        }
    }

    private static void inAnotherThread(final Runnable work) {
        try {
            CompletableFuture.runAsync(work).get(30, TimeUnit.SECONDS);
        } catch (Exception e) {
            throw new IllegalStateException("the write did not get through while the read was open", e);
        }
    }

    private static Graph changedNovels() {
        return graph(NOVELS_TURTLE.replace("Lends novels.", "Changed meanwhile"));
    }

    private static Graph graph(final String turtle) {
        return TURTLE.readTurtle(new ByteArrayInputStream(turtle.getBytes(StandardCharsets.UTF_8)));
    }

    private static ResourceDocument writtenBy(final ReadableGraph graph) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        EXPORT.write(out, graph, TURTLE_TYPE, Map.of());
        return new ResourceDocument(TURTLE_TYPE, out.toByteArray());
    }

    private static void assertSameStatements(final String turtle, final ResourceDocument document)
            throws IOException {
        RDFFormat format = Rio.getParserFormatForMIMEType(document.mediaType()).orElseThrow();
        Model expected = Rio.parse(new ByteArrayInputStream(turtle.getBytes(StandardCharsets.UTF_8)),
                RDFFormat.TURTLE);
        Model actual = Rio.parse(new ByteArrayInputStream(document.bytes()), format);
        assertTrue(Models.isomorphic(expected, actual), "expected " + expected + " but read " + actual);
    }
}
