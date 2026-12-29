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
import java.util.Set;
import java.util.concurrent.ExecutionException;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import io.kogn.resourceengine.persistence.testsupport.LibraryVocabulary;
import io.kogn.resourceengine.resource.adapter.kogniordf.Document.Node;
import io.kogn.resourceengine.resource.domain.SubmitRejectedException;

/**
 * The two topic interleavings whose invariant is a shape over more than the written value: the
 * one word of a topic under every language tag ({@code libs:Topic-oneWord}) and a broader chain
 * without a cycle ({@code libs:Topic-noCycle}). In both the racer's document is valid against the
 * state it read; only the second run, against the state the concurrent writer committed, breaks the
 * rule - so the rule must be checked on that second run and not once before the race.
 */
class SubmitTopicRealStoreConcurrencyTest {

    private static final String EN = "en";
    private static final String DE = "de";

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

    /**
     * The racer translates the word it read while the concurrent writer renames the topic. The
     * translation of the old word is rejected, not written next to the new one.
     */
    @Test
    void aTranslationOfAWordRenamedMeanwhileIsRejectedOnTheSecondRun() {
        // given
        String topic = race.created(document().create(Node.typed(LibraryVocabulary.TOPIC_TYPE)
                .with(LibraryVocabulary.WORD, text("Kunde", DE))
                .with(LibraryVocabulary.MEANING, text("Erste Definition.", DE))));

        // when
        SubmitRace.Outcome outcome = race.race(PausingBatch.Read.SLICE, topic,
                document().update(topic, Node.fields()
                        .with(LibraryVocabulary.WORD, text("Kunde", EN))
                        .with(LibraryVocabulary.MEANING, text("First definition.", EN))),
                document().update(topic, Node.fields().with(LibraryVocabulary.WORD, text("Kunde (korrigiert)", DE))));

        // then
        ExecutionException failure = assertThrows(ExecutionException.class, outcome::racerResult);
        assertInstanceOf(SubmitRejectedException.class, failure.getCause());
        assertTrue(failure.getCause().getMessage().contains("one word under every language tag"),
                failure.getCause().getMessage());
        assertEquals(2, outcome.runs(), "the lost commit runs the document once more");
        assertEquals(Set.of("Kunde (korrigiert)@de"), race.values(topic, LibraryVocabulary.WORD));
        assertEquals(Set.of("Erste Definition.@de"), race.values(topic, LibraryVocabulary.MEANING));
    }

    /**
     * The write-skew case: each racer writes only its own topic, and each document alone is free of
     * a cycle. The racer read the other topic before the
     * concurrent writer pointed it back; its second run sees the cycle and is rejected.
     */
    @Test
    void twoRacersClosingATwoTopicCycleLeaveTheSecondRejected() {
        // given
        String whales = race.created(topic("Whales"));
        String ships = race.created(topic("Ships"));

        // when the racer read the ships it points at, and the ships is pointed at the whales first
        SubmitRace.Outcome outcome = race.race(PausingBatch.Read.SLICE, ships,
                document().update(whales, Node.fields().with(LibraryVocabulary.BROADER, iri(ships))),
                document().update(ships, Node.fields().with(LibraryVocabulary.BROADER, iri(whales))));

        // then
        ExecutionException failure = assertThrows(ExecutionException.class, outcome::racerResult);
        assertInstanceOf(SubmitRejectedException.class, failure.getCause());
        assertTrue(failure.getCause().getMessage().contains("cycle"), failure.getCause().getMessage());
        assertEquals(2, outcome.runs(), "the lost commit runs the document once more");
        assertEquals(Set.of(), race.values(whales, LibraryVocabulary.BROADER));
        assertEquals(Set.of(whales), race.values(ships, LibraryVocabulary.BROADER));
    }

    private static Document topic(final String label) {
        return document().create(Node.typed(LibraryVocabulary.TOPIC_TYPE)
                .with(LibraryVocabulary.WORD, text(label, EN))
                .with(LibraryVocabulary.MEANING, text("Means " + label + ".", EN)));
    }
}
