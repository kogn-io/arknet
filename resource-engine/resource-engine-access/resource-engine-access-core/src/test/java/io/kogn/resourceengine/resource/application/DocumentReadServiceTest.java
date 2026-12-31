// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package io.kogn.resourceengine.resource.application;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import io.kogn.rdf.dataset.GraphExport;
import io.kogn.rdf.terms.Graph;
import io.kogn.rdf.terms.IRI;
import io.kogn.rdf.terms.ReadableGraph;
import io.kogn.rdf.terms.SimpleRdf;
import io.kogn.rdf.terms.vocab.VocabDct;

import io.kogn.resourceengine.kernel.DatasetKey;
import io.kogn.resourceengine.permission.User;
import io.kogn.resourceengine.resource.application.port.in.DocumentReading;
import io.kogn.resourceengine.resource.application.port.in.ReadStoredResources;
import io.kogn.resourceengine.resource.application.port.in.ResourceDocument;
import io.kogn.resourceengine.resource.domain.Deletion;
import io.kogn.resourceengine.resource.domain.PrefixBindings;

/** Which document a handle leads to, with formats only the {@link GraphExport} knows. */
class DocumentReadServiceTest {

    private static final SimpleRdf RDF = new SimpleRdf();
    private static final DatasetKey DATASET = new DatasetKey("example");
    private static final Map<String, String> PREFIXES = Map.of("ex", "https://example.org/vocabulary#");
    private static final String FORMAT = "application/x-count";
    private static final IRI TASK = RDF.createIRI("https://example.org/id/42");
    private static final IRI OTHER = RDF.createIRI("https://example.org/id/43");
    private static final IRI TITLE = RDF.createIRI("https://example.org/vocabulary#title");

    private final FakeReader reader = new FakeReader();
    private final StoredReadService stored = new StoredReadService(reader, new PrefixBindings(PREFIXES));
    private final DocumentReadService service =
            new DocumentReadService(stored, new Counting(), new PrefixBindings(PREFIXES));

    @BeforeEach
    void setUp() {
        reader.content.add(TASK, VocabDct.IDENTIFIER, RDF.createLiteral("TASK-1"));
        reader.content.add(TASK, TITLE, RDF.createLiteral("Paint the fence", "en"));
    }

    @Test
    void aLivingResourceIsWrittenInTheFormatWithThePrefixesOfTheShippedFiles() {
        DocumentReading.Found found = assertInstanceOf(DocumentReading.Found.class, read("TASK-1"));

        assertEquals("TASK-1", found.handle());
        assertEquals(TASK.getIRIString(), found.iri());
        assertEquals(counted(2), found.document());
    }

    @Test
    void theFormatIsAnsweredAsTheBackendNamesIt() {
        DocumentReading reading = service.read(DATASET, User.NOT_NAMED, "TASK-1", "Application/X-Count");

        assertEquals(FORMAT, assertInstanceOf(DocumentReading.Found.class, reading).document().mediaType());
    }

    @Test
    void anUnknownFormatIsRejectedWithTheAvailableOnesBeforeAnythingIsRead() {
        IllegalArgumentException rejected = assertThrows(IllegalArgumentException.class,
                () -> service.read(DATASET, User.NOT_NAMED, "TASK-1", "text/html"));

        assertTrue(rejected.getMessage().contains("\"text/html\""), rejected.getMessage());
        assertTrue(rejected.getMessage().endsWith("application/x-count, application/x-other"), rejected.getMessage());
        assertEquals(0, reader.reads);
    }

    @Test
    void anAmbiguousCodeIsAnsweredWithItsResources() {
        reader.content.add(OTHER, VocabDct.IDENTIFIER, RDF.createLiteral("TASK-1"));

        assertEquals(new DocumentReading.Unresolved("TASK-1", "the code TASK-1 names several resources: ["
                + TASK.getIRIString() + ", " + OTHER.getIRIString() + "]; pass the IRI of the one you mean"),
                read("TASK-1"));
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "TASK-9 | no resource carries the code TASK-9",
            "unbound:42 | the prefix of \"unbound:42\" is not bound; the prefixes are [ex]",
            "https://example.org/id/99 | no resource https://example.org/id/99",
            "https://example.org/id/42#Step-1 | is part of <https://example.org/id/42>; read that resource, its"
                    + " document holds the statements of its parts",
            "https://example.org/id/99#Step-1 | names no resource",
            "https://example.org/a b | is no valid IRI",
            "'' | an empty handle names no resource",
            "_:b0 | has no handle that stays the same"})
    void aHandleThatNamesNoResourceIsAnsweredWithTheReason(final String handle, final String reason) {
        DocumentReading.Unresolved unresolved = assertInstanceOf(DocumentReading.Unresolved.class, read(handle));

        assertEquals(handle, unresolved.handle());
        assertTrue(unresolved.reason().contains(reason), unresolved.reason());
    }

    @Test
    void aDeletedResourceIsAnsweredWithItsLastVersion() {
        Graph last = RDF.createGraph();
        last.add(OTHER, TITLE, RDF.createLiteral("Buy paint", "en"));
        delete(last);

        assertEquals(new DocumentReading.Deleted("TASK-2", OTHER.getIRIString(), Optional.of("2026-03-01T00:00:00Z"),
                Optional.of("done"), Optional.of("TASK-2"), Optional.of(counted(1))), read("TASK-2"));
    }

    @Test
    void aDeletionWithoutARecordedVersionHasNoDocument() {
        delete(RDF.createGraph());

        assertEquals(Optional.empty(),
                assertInstanceOf(DocumentReading.Deleted.class, read("TASK-2")).lastVersion());
    }

    @Test
    void theUserReachesTheReadOfTheStatements() {
        Set<User> users = new LinkedHashSet<>();
        ReadStoredResources recording = new ReadStoredResources() {
            @Override
            public <T> T read(final DatasetKey datasetKey, final User user, final Function<Stored, T> reading) {
                users.add(user);
                return stored.read(datasetKey, user, reading);
            }
        };

        new DocumentReadService(recording, new Counting(), new PrefixBindings(PREFIXES))
                .read(DATASET, User.of("kim"), "TASK-1", FORMAT);

        assertEquals(Set.of(User.of("kim")), users);
        assertEquals(1, reader.reads);
    }

    private void delete(final ReadableGraph lastVersion) {
        reader.retainedCodes.put("TASK-2", OTHER);
        reader.deletions.put(OTHER, new Deletion(OTHER, Optional.of("2026-03-01T00:00:00Z"), Optional.of("done"),
                Optional.of("TASK-2"), lastVersion));
    }

    private DocumentReading read(final String handle) {
        return service.read(DATASET, User.NOT_NAMED, handle, FORMAT);
    }

    private static ResourceDocument counted(final long statements) {
        return new ResourceDocument(FORMAT, (statements + " " + PREFIXES).getBytes(StandardCharsets.UTF_8));
    }

    /** Writes how many statements the graph has and which prefixes it was given. */
    private static final class Counting implements GraphExport {

        @Override
        public Set<String> mediaTypes() {
            return new LinkedHashSet<>(List.of("application/x-other", FORMAT));
        }

        @Override
        public void write(final OutputStream out, final ReadableGraph graph, final String mediaType,
                final Map<String, String> prefixes) {
            assertEquals(FORMAT, mediaType);
            try {
                out.write((graph.size() + " " + prefixes).getBytes(StandardCharsets.UTF_8));
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
        }
    }
}
