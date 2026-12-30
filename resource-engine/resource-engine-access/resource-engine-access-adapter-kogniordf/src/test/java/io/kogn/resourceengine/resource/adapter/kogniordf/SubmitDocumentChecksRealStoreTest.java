// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package io.kogn.resourceengine.resource.adapter.kogniordf;

import static io.kogn.resourceengine.resource.adapter.kogniordf.OnRdf4j.RESOURCES;
import static io.kogn.resourceengine.resource.adapter.kogniordf.OnRdf4j.TURTLE;
import static io.kogn.resourceengine.resource.adapter.kogniordf.SubmitRealStoreTest.DATASET;
import static io.kogn.resourceengine.resource.adapter.kogniordf.SubmitRealStoreTest.PREFIXES;
import static io.kogn.resourceengine.resource.adapter.kogniordf.SubmitRealStoreTest.iriOf;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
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
import io.kogn.resourceengine.persistence.StoreReader;
import io.kogn.resourceengine.persistence.testsupport.LibraryVocabulary;
import io.kogn.resourceengine.resource.application.SubmitService;
import io.kogn.resourceengine.resource.application.port.in.SubmitResult;
import io.kogn.resourceengine.resource.domain.ResourceIriBase;
import io.kogn.resourceengine.resource.domain.SubmitRejectedException;

/**
 * The two document checks of the engine against the example shapes and ontology and a real store:
 * a document writes only predicates a shape of the node's class names, and a delete leaves no edge
 * pointing into nothing.
 */
class SubmitDocumentChecksRealStoreTest {

    private static final String LIB = LibraryVocabulary.NAMESPACE;
    private static final String TOP = LibraryVocabulary.TOPICS_NAMESPACE;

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
    void aCreateWritingAFieldOfAnotherTypeIsRejected() {
        // when
        SubmitRejectedException rejected = assertThrows(SubmitRejectedException.class, () -> submit.submit(DATASET,
                PREFIXES + "[] a arkres:Create ; arkres:object _:t .\n"
                        + "_:t a top:Topic ; top:word \"Order\"@en ; top:meaning \"A request.\"@en ;"
                        + " lib:heading \"Not a field of a topic.\"@en .\n"));

        // then
        assertTrue(rejected.getMessage().contains(LIB + "heading"), rejected.getMessage());
        assertTrue(rejected.getMessage().contains(TOP + "Topic"), rejected.getMessage());
        assertTrue(rejected.getMessage().contains("@prefix lib: <" + LIB + "> ."), rejected.getMessage());
        assertTrue(reader.findByIdentifier(DATASET, "TOPIC-1").isEmpty());
    }

    @Test
    void anInlineChildWritingAFieldOfItsParentIsRejected() {
        // when
        SubmitRejectedException rejected = assertThrows(SubmitRejectedException.class, () -> submit.submit(DATASET,
                PREFIXES + "[] a arkres:Create ; arkres:object _:book .\n"
                        + "_:book a lib:Book ; lib:title \"Moby-Dick\"@en ;"
                        + " lib:summary \"A captain hunts a whale.\"@en ;"
                        + " lib:chapter [ lib:position 1 ; lib:heading \"Opens.\"@en ;"
                        + " lib:title \"A title belongs to the book.\"@en ] .\n"));

        // then
        assertTrue(rejected.getMessage().contains(LIB + "title"), rejected.getMessage());
        assertTrue(rejected.getMessage().contains(LIB + "chapter"), rejected.getMessage());
        assertTrue(reader.findByIdentifier(DATASET, "BOOK-1").isEmpty());
    }

    @Test
    void aSetOfAFieldOfAnotherTypeIsRejected() {
        // given
        String book = storedBookAboutATopic()[0];

        // when
        SubmitRejectedException rejected = assertThrows(SubmitRejectedException.class, () -> submit.submit(DATASET,
                PREFIXES + "[] a arkres:Update ; arkres:object <" + book + "> ;"
                        + " arkres:set [ top:meaning \"A definition belongs to a topic.\"@en ] .\n"));

        // then
        assertTrue(rejected.getMessage().contains(TOP + "meaning"), rejected.getMessage());
        assertTrue(rejected.getMessage().contains(book), rejected.getMessage());
    }

    @Test
    void anActivityOnAnIriWithAFragmentIsRejectedLikeEveryOtherProblem() {
        // given
        String book = storedBookAboutATopic()[0];

        // when
        SubmitRejectedException child = assertThrows(SubmitRejectedException.class, () -> submit.submit(DATASET,
                PREFIXES + "[] a arkres:Update ; arkres:object <" + book + "#chapter-1> ;"
                        + " arkres:set [ lib:heading \"Works well.\"@en ] .\n"));
        SubmitRejectedException topic = assertThrows(SubmitRejectedException.class, () -> submit.submit(DATASET,
                PREFIXES + "[] a arkres:Delete ; arkres:object lib:Draft .\n"));

        // then
        for (SubmitRejectedException rejected : List.of(child, topic)) {
            assertTrue(rejected.getMessage().contains("Nothing was written"), rejected.getMessage());
            assertTrue(rejected.getMessage().contains("describe"), rejected.getMessage());
            assertTrue(rejected.getMessage().contains("UpdateIn"), rejected.getMessage());
        }
        assertTrue(child.getMessage().contains(book + "#chapter-1"), child.getMessage());
        assertTrue(reader.findByIdentifier(DATASET, "BOOK-1").size() == 1);
    }

    @Test
    void anAddToOfAFieldOfAnotherTypeIsRejected() {
        // given
        String[] stored = storedBookAboutATopic();

        // when
        SubmitRejectedException rejected = assertThrows(SubmitRejectedException.class, () -> submit.submit(DATASET,
                PREFIXES + "[] a arkres:AddTo ; arkres:object <" + stored[0] + "> ; arkres:field top:broader ;"
                        + " arkres:value <" + stored[1] + "> .\n"));

        // then
        assertTrue(rejected.getMessage().contains(TOP + "broader"), rejected.getMessage());
    }

    @Test
    void deletingATopicABookIsStillAboutIsRejected() {
        // given
        String[] stored = storedBookAboutATopic();

        // when
        SubmitRejectedException rejected = assertThrows(SubmitRejectedException.class, () -> submit.submit(DATASET,
                PREFIXES + "[] a arkres:Delete ; arkres:object <" + stored[1] + "> .\n"));

        // then
        assertTrue(rejected.getMessage().contains(stored[1] + " is not deleted"), rejected.getMessage());
        assertTrue(rejected.getMessage().contains(stored[0]), rejected.getMessage());
        assertTrue(rejected.getMessage().contains(LIB + "about"), rejected.getMessage());
        assertFalse(reader.findByIdentifier(DATASET, "TOPIC-1").isEmpty());
    }

    @Test
    void deletingTheTopicTogetherWithTheBookAboutItIsAccepted() {
        // given
        String[] stored = storedBookAboutATopic();

        // when
        assertDoesNotThrow(() -> submit.submit(DATASET, PREFIXES
                + "[] a arkres:Delete ; arkres:object <" + stored[1] + "> .\n"
                + "[] a arkres:Delete ; arkres:object <" + stored[0] + "> .\n"));

        // then
        assertTrue(reader.findByIdentifier(DATASET, "TOPIC-1").isEmpty());
        assertTrue(reader.findByIdentifier(DATASET, "BOOK-1").isEmpty());
    }

    @Test
    void deletingTheTopicWhileRemovingTheEdgeToItIsAccepted() {
        // given
        String[] stored = storedBookAboutATopic();

        // when
        assertDoesNotThrow(() -> submit.submit(DATASET, PREFIXES
                + "[] a arkres:Delete ; arkres:object <" + stored[1] + "> .\n"
                + "[] a arkres:RemoveFrom ; arkres:object <" + stored[0] + "> ; arkres:field lib:about ;"
                + " arkres:value <" + stored[1] + "> .\n"));

        // then
        assertTrue(reader.findByIdentifier(DATASET, "TOPIC-1").isEmpty());
        assertFalse(reader.findByIdentifier(DATASET, "BOOK-1").isEmpty());
    }

    @Test
    void deletingABookAStepOfAReadingPlanReadsIsRejectedNamingTheStep() {
        // given
        SubmitResult result = submit.submit(DATASET, PREFIXES + """
                [] a arkres:Create ; arkres:object _:book .
                _:book a lib:Book ; lib:title "Moby-Dick"@en ; lib:summary "A captain hunts a whale."@en ;
                    lib:chapter [ lib:position 1 ; lib:heading "Opens."@en ] .
                [] a arkres:Create ; arkres:object _:member .
                _:member a lib:Reader ; lib:name "Ada"@en .
                [] a arkres:Create ; arkres:object _:desk .
                _:desk a lib:Desk ; lib:name "Information"@en ; lib:staffedBy _:member .
                [] a arkres:Create ; arkres:object _:plan .
                _:plan a lib:ReadingPlan ; lib:title "Whales"@en ; lib:goal "Knows whales."@en ;
                    lib:offeredAt _:desk ; lib:covers _:book ;
                    lib:step [ lib:position 1 ; lib:instruction "A captain hunts a whale."@en ; lib:reads _:book ] .
                """);
        String book = iriOf(result, "BOOK-1");
        String plan = iriOf(result, "PLAN1");

        // when
        SubmitRejectedException rejected = assertThrows(SubmitRejectedException.class, () -> submit.submit(DATASET,
                PREFIXES + "[] a arkres:Delete ; arkres:object <" + book + "> .\n"));

        // then
        assertTrue(rejected.getMessage().contains(plan + " still points at it over " + LIB + "covers"),
                rejected.getMessage());
        assertTrue(rejected.getMessage().contains(plan + "#Step-"), rejected.getMessage());
        assertTrue(rejected.getMessage().contains(LIB + "reads"), rejected.getMessage());
    }

    /** A stored book about a stored topic: the book's IRI first, the topic's second. */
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
