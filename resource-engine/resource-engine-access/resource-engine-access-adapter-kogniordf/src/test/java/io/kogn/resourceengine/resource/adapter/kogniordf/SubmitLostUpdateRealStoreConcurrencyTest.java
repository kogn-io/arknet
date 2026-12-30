// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package io.kogn.resourceengine.resource.adapter.kogniordf;

import static io.kogn.resourceengine.resource.adapter.kogniordf.Document.document;
import static io.kogn.resourceengine.resource.adapter.kogniordf.Document.integer;
import static io.kogn.resourceengine.resource.adapter.kogniordf.Document.iri;
import static io.kogn.resourceengine.resource.adapter.kogniordf.Document.text;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.ExecutionException;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import io.kogn.resourceengine.persistence.Triple;
import io.kogn.resourceengine.persistence.testsupport.LibraryVocabulary;
import io.kogn.resourceengine.resource.adapter.kogniordf.Document.Node;
import io.kogn.resourceengine.resource.application.port.in.SubmitResult;
import io.kogn.resourceengine.resource.application.port.in.SubmittedChange.Child;
import io.kogn.resourceengine.resource.application.port.in.SubmittedChange.WrittenText;
import io.kogn.resourceengine.resource.domain.SubmitRejectedException;

/**
 * Two updates of one resource through {@code submit}, the racer paused after it read the slice
 * until the concurrent update committed: neither change may be lost. The engine loses its commit
 * and runs the document once more against the new slice.
 */
class SubmitLostUpdateRealStoreConcurrencyTest {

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

    @Test
    void aGermanNameAndAnEnglishDescriptionWrittenByTwoRacersLoseNoLanguage() throws Exception {
        // given
        String reader = race.created(document().create(Node.typed(LibraryVocabulary.READER_TYPE)
                .with(LibraryVocabulary.NAME, text("Reading circle", EN))
                .with(LibraryVocabulary.DESCRIPTION, text("Reads aloud.", EN))));

        // when
        SubmitRace.Outcome outcome = race.race(PausingBatch.Read.SLICE, reader,
                document().update(reader, Node.fields().with(LibraryVocabulary.NAME, text("Lesekreis", DE))),
                document().update(reader, Node.fields()
                        .with(LibraryVocabulary.DESCRIPTION, text("Reads aloud every Monday.", EN))));
        outcome.racerResult();

        // then
        assertEquals(Set.of("Lesekreis@de", "Reading circle@en"), race.values(reader, LibraryVocabulary.NAME));
        assertEquals(Set.of("Reads aloud every Monday.@en"), race.values(reader, LibraryVocabulary.DESCRIPTION));
        assertEquals(2, outcome.runs(), "the lost commit runs the document once more");
    }

    @Test
    void aDeskNameAndDescriptionUpdatedByTwoRacersKeepBoth() throws Exception {
        // given
        String desk = race.created(desk(race.created(reader("Ada")), "Information"));

        // when
        SubmitRace.Outcome outcome = race.race(PausingBatch.Read.SLICE, desk,
                document().update(desk, Node.fields()
                        .with(LibraryVocabulary.NAME, text("Main information", EN))),
                document().update(desk, Node.fields()
                        .with(LibraryVocabulary.DESCRIPTION, text("Answers questions.", EN))));
        outcome.racerResult();

        // then
        assertEquals(Set.of("Main information@en"), race.values(desk, LibraryVocabulary.NAME));
        assertEquals(Set.of("Answers questions.@en"), race.values(desk, LibraryVocabulary.DESCRIPTION));
        assertEquals(2, outcome.runs(), "the lost commit runs the document once more");
    }

    @Test
    void aReadingPlanTitleAndGoalUpdatedByTwoRacersKeepBoth() throws Exception {
        // given
        String desk = race.created(desk(race.created(reader("Ada")), "Information"));
        String plan = race.created(document().create(Node.typed(LibraryVocabulary.READING_PLAN_TYPE)
                .with(LibraryVocabulary.TITLE, text("Whales in a month", EN))
                .with(LibraryVocabulary.GOAL, text("The reader knows whales.", EN))
                .with(LibraryVocabulary.OFFERED_AT, iri(desk))
                .with(LibraryVocabulary.STEP, Node.fields()
                        .with(LibraryVocabulary.POSITION, integer(1))
                        .with(LibraryVocabulary.INSTRUCTION, text("Read the first half.", EN)).value())));

        // when
        SubmitRace.Outcome outcome = race.race(PausingBatch.Read.SLICE, plan,
                document().update(plan, Node.fields().with(LibraryVocabulary.TITLE, text("Whales in a week", EN))),
                document().update(plan, Node.fields()
                        .with(LibraryVocabulary.GOAL, text("The reader tells whales apart.", EN))));
        outcome.racerResult();

        // then
        assertEquals(Set.of("Whales in a week@en"), race.values(plan, LibraryVocabulary.TITLE));
        assertEquals(Set.of("The reader tells whales apart.@en"), race.values(plan, LibraryVocabulary.GOAL));
        assertEquals(2, outcome.runs(), "the lost commit runs the document once more");
    }

    @Test
    void twoTopicsHeldByASectionAddedByTwoRacersKeepBothEdges() throws Exception {
        // given
        String section = race.created(section("Novels"));
        String whales = race.created(topic("Whales"));
        String ships = race.created(topic("Ships"));

        // when
        SubmitRace.Outcome outcome = race.race(PausingBatch.Read.SLICE, section,
                document().addTo(section, LibraryVocabulary.HOLDS_TOPIC, iri(whales)),
                document().addTo(section, LibraryVocabulary.HOLDS_TOPIC, iri(ships)));
        outcome.racerResult();

        // then
        assertEquals(Set.of(whales, ships), race.values(section, LibraryVocabulary.HOLDS_TOPIC));
        assertEquals(2, outcome.runs(), "the lost commit runs the document once more");
    }

    /**
     * The same transfer created twice concurrently leaves one: the racer pauses after it read the
     * edges pointing at the section the transfer leaves - the lookup edge of the key
     * ({@code arkres:uniqueKey}) - while the winner commits; the racer loses its commit, runs the
     * document once more, sees the winner's transfer and is rejected naming it.
     */
    @Test
    void theSameTransferCreatedByTwoRacersLeavesOneAndRejectsTheRacer() throws Exception {
        // given
        String from = race.created(section("Archive"));
        String to = race.created(section("Novels"));

        // when
        SubmitRace.Outcome outcome = race.race(PausingBatch.Read.EDGES, from,
                transfer(from, to), transfer(from, to));

        // then
        ExecutionException failure = assertThrows(ExecutionException.class, outcome::racerResult);
        assertInstanceOf(SubmitRejectedException.class, failure.getCause());
        String winner = outcome.winner().changes().get(0).iri();
        assertTrue(failure.getCause().getMessage().contains(winner + " already holds the same"),
                failure.getCause().getMessage());
        Set<String> transfers = new TreeSet<>();
        for (Triple triple : StoreReads.incoming(race.reader(), SubmitRealStoreTest.DATASET, from)) {
            if (triple.predicate().equals(LibraryVocabulary.FROM)) {
                transfers.add(triple.subject());
            }
        }
        assertEquals(Set.of(winner), transfers);
        assertEquals(2, outcome.runs(), "the lost commit runs the document once more");
    }

    /**
     * The mirrored case of the race above: the racer creates the winner's exchange between the two
     * sections in reverse, which the key counts as the same transfer ({@code arkres:unorderedPair}).
     * The racer pauses after it read the edges pointing at the section its own transfer leaves - the
     * one the winner's reaches - while the winner commits; it loses its commit, runs once more, finds
     * the winner's transfer over the partner edge and is rejected naming it.
     */
    @Test
    void anExchangeMirroredByTwoRacersLeavesOneTransferAndRejectsTheRacer() throws Exception {
        // given
        String from = race.created(section("Archive"));
        String to = race.created(section("Novels"));

        // when
        SubmitRace.Outcome outcome = race.race(PausingBatch.Read.EDGES, to,
                transfer(to, from), transfer(from, to));

        // then
        ExecutionException failure = assertThrows(ExecutionException.class, outcome::racerResult);
        assertInstanceOf(SubmitRejectedException.class, failure.getCause());
        String winner = outcome.winner().changes().get(0).iri();
        assertTrue(failure.getCause().getMessage().contains(winner + " already holds the same"),
                failure.getCause().getMessage());
        Set<String> transfers = new TreeSet<>();
        for (Triple triple : StoreReads.incoming(race.reader(), SubmitRealStoreTest.DATASET, from)) {
            if (triple.predicate().equals(LibraryVocabulary.FROM)
                    || triple.predicate().equals(LibraryVocabulary.TO)) {
                transfers.add(triple.subject());
            }
        }
        assertEquals(Set.of(winner), transfers);
        assertEquals(2, outcome.runs(), "the lost commit runs the document once more");
    }

    /**
     * The languages an update reports are those of the state it was applied to (kogn-io/arknet#863):
     * the racer's lost run saw the English name, the winner removed it, and the racer's second run
     * reports the German one alone.
     */
    @Test
    void aLanguageRemovedMeanwhileIsNotReportedByTheSecondRun() throws Exception {
        // given
        String reader = race.created(bilingualReader());

        // when
        SubmitRace.Outcome outcome = race.race(PausingBatch.Read.SLICE, reader,
                document().update(reader, Node.fields().with(LibraryVocabulary.NAME, text("Leserunde", DE))),
                document().removeFrom(reader, LibraryVocabulary.NAME, text("Reading circle", EN)));

        // then
        assertEquals(List.of(name(Set.of(DE))), texts(outcome.racerResult()));
        assertEquals(2, outcome.runs(), "the lost commit runs the document once more");
    }

    /** The mirrored case: the winner adds the English name the racer's lost run did not see. */
    @Test
    void aLanguageAddedMeanwhileIsReportedByTheSecondRun() throws Exception {
        // given
        String reader = race.created(document().create(Node.typed(LibraryVocabulary.READER_TYPE)
                .with(LibraryVocabulary.NAME, text("Lesekreis", DE))));

        // when
        SubmitRace.Outcome outcome = race.race(PausingBatch.Read.SLICE, reader,
                document().update(reader, Node.fields().with(LibraryVocabulary.NAME, text("Leserunde", DE))),
                document().update(reader, Node.fields().with(LibraryVocabulary.NAME, text("Reading circle", EN))));

        // then
        assertEquals(List.of(name(Set.of(DE, EN))), texts(outcome.racerResult()));
        assertEquals(2, outcome.runs(), "the lost commit runs the document once more");
    }

    @Test
    void aChildChangedInPlaceReportsItsOwnLanguages() {
        // given
        String book = race.created(document().create(Node.typed(LibraryVocabulary.BOOK_TYPE)
                .with(LibraryVocabulary.TITLE, text("Moby-Dick", EN))
                .with(LibraryVocabulary.SUMMARY, text("A captain hunts a whale.", EN))
                .with(LibraryVocabulary.CHAPTER, Node.fields()
                        .with(LibraryVocabulary.POSITION, integer(1))
                        .with(LibraryVocabulary.HEADING, text("Loomings", EN))
                        .with(LibraryVocabulary.HEADING, text("Schemen", DE)).value())
                .with(LibraryVocabulary.CHAPTER, Node.fields()
                        .with(LibraryVocabulary.POSITION, integer(2))
                        .with(LibraryVocabulary.HEADING, text("The Carpet-Bag", EN)).value())));

        // when
        SubmitResult result = race.submit(document()
                .updateIn(book, LibraryVocabulary.CHAPTER, 1, Node.fields()
                        .with(LibraryVocabulary.HEADING, text("Looming shapes", EN)))
                .updateIn(book, LibraryVocabulary.CHAPTER, 2, Node.fields()
                        .with(LibraryVocabulary.HEADING, text("The Bag", EN))));

        // then
        assertEquals(List.of(heading(1, Set.of(DE, EN)), heading(2, Set.of(EN))), texts(result));
    }

    private static List<WrittenText> texts(final SubmitResult result) {
        assertEquals(1, result.changes().size());
        return result.changes().getFirst().texts();
    }

    private static WrittenText name(final Set<String> kept) {
        return new WrittenText(Optional.empty(), LibraryVocabulary.NAME, Set.of(DE), Set.of(DE), kept);
    }

    private static WrittenText heading(final int position, final Set<String> kept) {
        return new WrittenText(Optional.of(new Child(LibraryVocabulary.CHAPTER, position)), LibraryVocabulary.HEADING,
                Set.of(EN), Set.of(EN), kept);
    }

    private static Document bilingualReader() {
        return document().create(Node.typed(LibraryVocabulary.READER_TYPE)
                .with(LibraryVocabulary.NAME, text("Reading circle", EN))
                .with(LibraryVocabulary.NAME, text("Lesekreis", DE)));
    }

    private static Document reader(final String name) {
        return document().create(Node.typed(LibraryVocabulary.READER_TYPE)
                .with(LibraryVocabulary.NAME, text(name, EN)));
    }

    private static Document desk(final String reader, final String name) {
        return document().create(Node.typed(LibraryVocabulary.DESK_TYPE)
                .with(LibraryVocabulary.NAME, text(name, EN))
                .with(LibraryVocabulary.STAFFED_BY, iri(reader)));
    }

    private static Document section(final String name) {
        return document().create(Node.typed(LibraryVocabulary.SECTION_TYPE)
                .with(LibraryVocabulary.NAME, text(name, EN))
                .with(LibraryVocabulary.PURPOSE, text("Keeps " + name + " together.", EN)));
    }

    private static Document topic(final String label) {
        return document().create(Node.typed(LibraryVocabulary.TOPIC_TYPE)
                .with(LibraryVocabulary.WORD, text(label, EN))
                .with(LibraryVocabulary.MEANING, text("Means " + label + ".", EN)));
    }

    private static Document transfer(final String from, final String to) {
        return document().create(Node.typed(LibraryVocabulary.TRANSFER_TYPE)
                .with(LibraryVocabulary.FROM, iri(from))
                .with(LibraryVocabulary.TO, iri(to))
                .with(LibraryVocabulary.KIND, iri(LibraryVocabulary.EXCHANGE)));
    }
}
