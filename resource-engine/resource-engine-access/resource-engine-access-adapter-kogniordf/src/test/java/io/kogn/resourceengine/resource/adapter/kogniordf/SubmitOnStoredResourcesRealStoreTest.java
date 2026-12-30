// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package io.kogn.resourceengine.resource.adapter.kogniordf;

import static io.kogn.resourceengine.resource.adapter.kogniordf.OnRdf4j.RESOURCES;
import static io.kogn.resourceengine.resource.adapter.kogniordf.OnRdf4j.TURTLE;
import static io.kogn.resourceengine.resource.adapter.kogniordf.SubmitRealStoreTest.DATASET;
import static io.kogn.resourceengine.resource.adapter.kogniordf.SubmitRealStoreTest.PREFIXES;
import static io.kogn.resourceengine.resource.adapter.kogniordf.SubmitRealStoreTest.iriOf;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;
import java.time.Clock;
import java.util.List;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import io.kogn.rdf.dataset.hosting.DatasetLifecycle;
import io.kogn.rdf.dataset.hosting.DatasetStoreConfig;
import io.kogn.rdf.rdf4j.dataset.hosting.DatasetLifecycleRdf4j;

import io.kogn.resourceengine.kernel.DisplayLocale;
import io.kogn.resourceengine.kernel.UuidResourceIdFactory;
import io.kogn.resourceengine.persistence.RdfNode;
import io.kogn.resourceengine.persistence.StoreReader;
import io.kogn.resourceengine.persistence.testsupport.LibraryVocabulary;
import io.kogn.resourceengine.resource.application.SubmitService;
import io.kogn.resourceengine.resource.application.port.in.SubmitResult;
import io.kogn.resourceengine.resource.domain.ResourceIriBase;
import io.kogn.resourceengine.resource.domain.SubmitRejectedException;

/**
 * A document that changes resources an earlier document stored: the delete guard counts a stored
 * edge even when the same document touches its holder, and a stored resource cannot lose a field
 * its shape requires. The lone delete of a referenced topic is pinned in {@link
 * SubmitDocumentChecksRealStoreTest#deletingATopicABookIsStillAboutIsRejected()}.
 */
class SubmitOnStoredResourcesRealStoreTest {

    private static final String ABOUT = LibraryVocabulary.NAMESPACE + "about";
    private static final String TITLE = LibraryVocabulary.NAMESPACE + "title";

    @TempDir
    Path storageRoot;

    private DatasetLifecycle lifecycle;
    private SubmitService submit;
    private StoreReader reader;

    @BeforeEach
    void setUp() {
        lifecycle = new DatasetLifecycleRdf4j(DatasetStoreConfig.persistentDefault(), storageRoot);
        submit = new SubmitService(RESOURCES.schema(),
                RESOURCES.over(lifecycle, DisplayLocale.DEFAULT),
                TURTLE, new UuidResourceIdFactory(ExampleIris.STORE.resourceBase()),
                new ResourceIriBase(ExampleIris.STORE.resourceBase()),
                RESOURCES.prefixes(), KognioRdfResourceRepositoryFactory.handles(lifecycle, ExampleIris.STORE),
                Clock.systemDefaultZone());
        reader = new StoreReader(lifecycle, ExampleIris.STORE);
    }

    @AfterEach
    void tearDown() {
        lifecycle.shutDownAll();
    }

    @Test
    void deletingATopicInTheDocumentThatChangesTheBookStillAboutItIsRejected() {
        // given
        String[] stored = storedBookAboutATopic();

        // when: the book is changed, but keeps its edge to the topic
        SubmitRejectedException rejected = assertThrows(SubmitRejectedException.class, () -> submit.submit(DATASET,
                PREFIXES + "[] a arkres:Delete ; arkres:object <" + stored[1] + "> .\n"
                        + "[] a arkres:Update ; arkres:object <" + stored[0] + "> ;"
                        + " arkres:set [ lib:title \"Place an order\"@en ] .\n"));

        // then
        assertTrue(rejected.getMessage().contains(stored[1] + " is not deleted"), rejected.getMessage());
        assertTrue(rejected.getMessage().contains(ABOUT), rejected.getMessage());
        assertFalse(reader.findByIdentifier(DATASET, "TOPIC-1").isEmpty());
        assertEquals(List.of("Moby-Dick"), values(stored[0], TITLE));
        assertEquals(List.of(stored[1]), values(stored[0], ABOUT));
    }

    @Test
    void clearingTheRequiredTitleOfAStoredBookIsRejected() {
        // given
        String[] stored = storedBookAboutATopic();

        // when
        SubmitRejectedException rejected = assertThrows(SubmitRejectedException.class, () -> submit.submit(DATASET,
                PREFIXES + "[] a arkres:Update ; arkres:object <" + stored[0] + "> ; arkres:clear lib:title .\n"));

        // then
        assertTrue(rejected.getMessage().contains(TITLE), rejected.getMessage());
        assertEquals(List.of("Moby-Dick"), values(stored[0], TITLE));
    }

    /** The IRIs or lexical forms of a stored resource's values under {@code predicate}. */
    private List<String> values(final String iri, final String predicate) {
        return StoreReads.outgoing(reader, DATASET, iri).stream().filter(triple -> triple.predicate().equals(predicate))
                .map(triple -> switch (triple.object()) {
                    case RdfNode.Resource resource -> resource.iri();
                    case RdfNode.Literal literal -> literal.lexicalForm();
                }).toList();
    }

    private String[] storedBookAboutATopic() {
        SubmitResult result = submit.submit(DATASET, PREFIXES + """
                [] a arkres:Create ; arkres:object _:t .
                _:t a top:Topic ; top:word "Order"@en ; top:meaning "A request."@en .
                [] a arkres:Create ; arkres:object _:book .
                _:book a lib:Book ; lib:title "Moby-Dick"@en ; lib:summary "A captain hunts a whale."@en ;
                    lib:about _:t ;
                    lib:chapter [ lib:position 1 ; lib:heading "Opens."@en ] .
                """);
        return new String[] {iriOf(result, "BOOK-1"), iriOf(result, "TOPIC-1")};
    }
}
