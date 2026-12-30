// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package io.kogn.resourceengine.resource.adapter.kogniordf;

import static io.kogn.resourceengine.resource.adapter.kogniordf.Document.document;
import static io.kogn.resourceengine.resource.adapter.kogniordf.Document.iri;
import static io.kogn.resourceengine.resource.adapter.kogniordf.Document.text;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ExecutionException;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import io.kogn.resourceengine.persistence.testsupport.LibraryVocabulary;
import io.kogn.resourceengine.resource.adapter.kogniordf.Document.Node;
import io.kogn.resourceengine.resource.application.port.in.SubmittedChange;
import io.kogn.resourceengine.resource.application.port.in.SubmittedChange.Kind;
import io.kogn.resourceengine.resource.domain.SubmitRejectedException;

/**
 * Two writers creating a resource under the same given IRI at once: one creates it, the
 * other loses its commit and is judged against what the winner wrote. The racer is paused after it
 * found the IRI free.
 */
class GivenIriRealStoreConcurrencyTest {

    private static final String EN = "en";
    private static final String IRI = ExampleIris.STORE.resourceBase() + "whales";

    @TempDir
    Path storageRoot;

    private SubmitRace race;

    @BeforeEach
    void setUp() {
        race = new SubmitRace(storageRoot);
    }

    @AfterEach
    void tearDown() {
        race.close();
    }

    @Test
    void theLoserWithTheSameContentFindsTheResourceUnchanged() throws Exception {
        // when
        SubmitRace.Outcome outcome = race.race(PausingBatch.Read.SLICE, IRI, topic("Whales"), topic("Whales"));

        // then
        assertEquals(List.of(new SubmittedChange(Kind.CREATED, IRI, "TOPIC-1")), outcome.winner().changes());
        assertEquals(List.of(new SubmittedChange(Kind.UNCHANGED, IRI, "TOPIC-1")), outcome.racerResult().changes());
        assertEquals(2, outcome.runs(), "the lost commit runs the document once more");
        assertEquals(1, StoreReads.history(race.reader(), SubmitRealStoreTest.DATASET, IRI).size());
    }

    @Test
    void theLoserWithOtherContentIsRejected() {
        // when
        SubmitRace.Outcome outcome = race.race(PausingBatch.Read.SLICE, IRI, topic("Ships"), topic("Whales"));

        // then
        ExecutionException failure = assertThrows(ExecutionException.class, outcome::racerResult);
        assertInstanceOf(SubmitRejectedException.class, failure.getCause());
        assertTrue(failure.getCause().getMessage().contains("exists already"), failure.getCause().getMessage());
        assertEquals(2, outcome.runs(), "the lost commit runs the document once more");
        assertEquals(Set.of("Whales@en"), race.values(IRI, LibraryVocabulary.WORD));
    }

    /** Without a business code nothing but the IRI itself makes the two commits collide. */
    @Test
    void theLoserIsFoundOutForATypeWithoutACodeToo() throws Exception {
        // given
        String up = race.created(section("Up"));
        String down = race.created(section("Down"));
        Document transfer = document().create(IRI, Node.typed(LibraryVocabulary.TRANSFER_TYPE)
                .with(LibraryVocabulary.FROM, iri(up)).with(LibraryVocabulary.TO, iri(down))
                .with(LibraryVocabulary.KIND, iri(LibraryVocabulary.EXCHANGE)));

        // when
        SubmitRace.Outcome outcome = race.race(PausingBatch.Read.SLICE, IRI, transfer, transfer);

        // then
        assertEquals(List.of(new SubmittedChange(Kind.CREATED, IRI, null)), outcome.winner().changes());
        assertEquals(List.of(new SubmittedChange(Kind.UNCHANGED, IRI, null)), outcome.racerResult().changes());
        assertEquals(1, StoreReads.history(race.reader(), SubmitRealStoreTest.DATASET, IRI).size());
    }

    private static Document topic(final String word) {
        return document().create(IRI, Node.typed(LibraryVocabulary.TOPIC_TYPE)
                .with(LibraryVocabulary.WORD, text(word, EN))
                .with(LibraryVocabulary.MEANING, text("What the sea holds.", EN)));
    }

    private static Document section(final String name) {
        return document().create(Node.typed(LibraryVocabulary.SECTION_TYPE)
                .with(LibraryVocabulary.NAME, text(name, EN))
                .with(LibraryVocabulary.PURPOSE, text("Lends novels.", EN)));
    }
}
