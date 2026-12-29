// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package io.kogn.resourceengine.resource.adapter.kogniordf;

import static io.kogn.resourceengine.resource.adapter.kogniordf.Document.document;
import static io.kogn.resourceengine.resource.adapter.kogniordf.Document.iri;
import static io.kogn.resourceengine.resource.adapter.kogniordf.Document.integer;
import static io.kogn.resourceengine.resource.adapter.kogniordf.Document.text;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

import java.nio.file.Path;
import java.util.Set;
import java.util.function.BiFunction;
import java.util.function.Function;
import java.util.stream.Stream;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

import io.kogn.resourceengine.persistence.testsupport.LibraryVocabulary;
import io.kogn.resourceengine.resource.adapter.kogniordf.Document.Node;
import io.kogn.resourceengine.resource.application.port.in.SubmitResult;

/**
 * Two creates racing for the next code of one prefix: of a type with and without a neighbour, of one
 * with owned children, and of two types that share a prefix and so one counter. The racer reads the
 * highest running number of the prefix, the concurrent create commits the next code, and the racer's
 * commit must not land a second resource under that code: it loses the commit, runs its document
 * again and takes the code after.
 */
class SubmitCodeAssignmentRealStoreConcurrencyTest {

    private static final String EN = "en";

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

    static Stream<CodedType> codedTypes() {
        return Stream.of(
                new CodedType("MEMBER-", fixture -> null, SubmitCodeAssignmentRealStoreConcurrencyTest::reader,
                        SubmitCodeAssignmentRealStoreConcurrencyTest::institution),
                new CodedType("DESK-", fixture -> fixture.created(reader(null, "Ada")),
                        SubmitCodeAssignmentRealStoreConcurrencyTest::desk),
                new CodedType("SECTION-", fixture -> null, (neighbour, label) -> document().create(
                        Node.typed(LibraryVocabulary.SECTION_TYPE)
                                .with(LibraryVocabulary.NAME, text(label, EN))
                                .with(LibraryVocabulary.PURPOSE, text("Keeps " + label + ".", EN)))),
                new CodedType("TOPIC-", fixture -> null, (neighbour, label) -> document().create(
                        Node.typed(LibraryVocabulary.TOPIC_TYPE)
                                .with(LibraryVocabulary.WORD, text(label, EN))
                                .with(LibraryVocabulary.MEANING, text("Means " + label + ".", EN)))),
                new CodedType("BOOK-", fixture -> null, (neighbour, label) -> document().create(
                        Node.typed(LibraryVocabulary.BOOK_TYPE)
                                .with(LibraryVocabulary.TITLE, text(label, EN))
                                .with(LibraryVocabulary.SUMMARY, text("Tells of " + label + ".", EN))
                                .with(LibraryVocabulary.CHAPTER, Node.fields()
                                        .with(LibraryVocabulary.POSITION, integer(1))
                                        .with(LibraryVocabulary.HEADING, text("Loomings", EN)).value()))),
                new CodedType("PLAN",
                        fixture -> fixture.created(desk(fixture.created(reader(null, "Ada")), "Information")),
                        (desk, label) -> document().create(Node.typed(LibraryVocabulary.READING_PLAN_TYPE)
                                .with(LibraryVocabulary.TITLE, text(label, EN))
                                .with(LibraryVocabulary.GOAL, text(label + " is read.", EN))
                                .with(LibraryVocabulary.OFFERED_AT, iri(desk))
                                .with(LibraryVocabulary.STEP, Node.fields()
                                        .with(LibraryVocabulary.POSITION, integer(1))
                                        .with(LibraryVocabulary.INSTRUCTION, text("Read it.", EN)).value()))));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("codedTypes")
    void twoCreatesRacingForTheNextCodeGetDistinctCodes(final CodedType type) throws Exception {
        // given
        String neighbour = type.given().apply(race);

        // when the racer read the highest running number and the concurrent create commits first
        SubmitRace.Outcome outcome = race.race(PausingBatch.Read.RUNNING_NUMBER, type.prefix(),
                type.racer().apply(neighbour, "Racer"), type.winner().apply(neighbour, "Winner"));
        SubmitResult racer = outcome.racerResult();

        // then
        String winnerCode = code(outcome.winner());
        String racerCode = code(racer);
        assertEquals(Set.of(type.prefix() + 1, type.prefix() + 2), Set.of(winnerCode, racerCode));
        assertEquals(2, outcome.runs(), "the lost commit runs the document once more");
        assertFalse(race.reader().findByIdentifier(SubmitRealStoreTest.PROJECT, winnerCode).isEmpty());
        assertFalse(race.reader().findByIdentifier(SubmitRealStoreTest.PROJECT, racerCode).isEmpty());
    }

    private static Document reader(final String neighbour, final String name) {
        return document().create(Node.typed(LibraryVocabulary.READER_TYPE)
                .with(LibraryVocabulary.NAME, text(name, EN)));
    }

    private static Document institution(final String neighbour, final String name) {
        return document().create(Node.typed(LibraryVocabulary.INSTITUTION_TYPE)
                .with(LibraryVocabulary.NAME, text(name, EN)));
    }

    private static Document desk(final String member, final String name) {
        return document().create(Node.typed(LibraryVocabulary.DESK_TYPE)
                .with(LibraryVocabulary.NAME, text(name, EN))
                .with(LibraryVocabulary.STAFFED_BY, iri(member)));
    }

    private static String code(final SubmitResult result) {
        return result.changes().stream().filter(change -> change.code() != null).findFirst().orElseThrow().code();
    }

    /**
     * A code prefix whose running number two creates race for.
     *
     * @param prefix the code prefix
     * @param given  the resource the creates need, written before the race, or {@code null}
     * @param racer  the paused create, from that resource and a label
     * @param winner the concurrent create, from that resource and a label
     */
    record CodedType(String prefix, Function<SubmitRace, String> given,
            BiFunction<String, String, Document> racer, BiFunction<String, String, Document> winner) {

        /** Both racers create the same type. */
        CodedType(final String prefix, final Function<SubmitRace, String> given,
                final BiFunction<String, String, Document> create) {
            this(prefix, given, create, create);
        }

        @Override
        public String toString() {
            return prefix;
        }
    }
}
