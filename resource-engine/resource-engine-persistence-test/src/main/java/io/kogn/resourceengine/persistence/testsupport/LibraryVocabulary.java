// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package io.kogn.resourceengine.persistence.testsupport;

/**
 * The IRIs of the example vocabulary this module puts on a test classpath: a library with its
 * works, members, sections, reading plans and policies, and the topics its works are about.
 *
 * <p>It belongs to no bounded context. A test of generic resource access uses it, so the test shows
 * that a rule comes from the vocabulary and not from a type the engine knows. The files are
 * {@code example-library.ttl} and {@code example-library-shapes.ttl}, found through
 * {@code META-INF/resource-engine/ontology.index} like those of any ontology module.</p>
 */
public final class LibraryVocabulary {

    /** The namespace of the library, prefix {@code lib}. */
    public static final String NAMESPACE = "https://example.org/library#";

    /** The namespace of the topics, prefix {@code top}. */
    public static final String TOPICS_NAMESPACE = "https://example.org/topics#";

    /** A topic, codes {@code TOPIC-n}. */
    public static final String TOPIC_TYPE = TOPICS_NAMESPACE + "Topic";

    /** The word of a topic, one text for all languages. */
    public static final String WORD = TOPICS_NAMESPACE + "word";

    /** The meaning of a topic. */
    public static final String MEANING = TOPICS_NAMESPACE + "meaning";

    /** The one broader topic of a topic. */
    public static final String BROADER = TOPICS_NAMESPACE + "broader";

    /** A book, codes {@code BOOK-n}. */
    public static final String BOOK_TYPE = NAMESPACE + "Book";

    /** The title of a work or a reading plan. */
    public static final String TITLE = NAMESPACE + "title";

    /** The summary of a work. */
    public static final String SUMMARY = NAMESPACE + "summary";

    /** The owned, ordered chapters of a work. */
    public static final String CHAPTER = NAMESPACE + "chapter";

    /** The heading of a chapter. */
    public static final String HEADING = NAMESPACE + "heading";

    /** The position of an owned child. */
    public static final String POSITION = NAMESPACE + "position";

    /** A reader, a member with a code {@code MEMBER-n}. */
    public static final String READER_TYPE = NAMESPACE + "Reader";

    /** An institution, a member that shares the code prefix of a reader. */
    public static final String INSTITUTION_TYPE = NAMESPACE + "Institution";

    /** A desk, codes {@code DESK-n}. */
    public static final String DESK_TYPE = NAMESPACE + "Desk";

    /** The name of a member, a desk, a section or a policy. */
    public static final String NAME = NAMESPACE + "name";

    /** The description of a member or a desk. */
    public static final String DESCRIPTION = NAMESPACE + "description";

    /** The members staffing a desk. */
    public static final String STAFFED_BY = NAMESPACE + "staffedBy";

    /** A section, codes {@code SECTION-n}. */
    public static final String SECTION_TYPE = NAMESPACE + "Section";

    /** The purpose of a section. */
    public static final String PURPOSE = NAMESPACE + "purpose";

    /** The topics a section holds. */
    public static final String HOLDS_TOPIC = NAMESPACE + "holdsTopic";

    /** A transfer between two sections: no code, unique by its fields. */
    public static final String TRANSFER_TYPE = NAMESPACE + "Transfer";

    /** The section a transfer leaves. */
    public static final String FROM = NAMESPACE + "from";

    /** The section a transfer reaches. */
    public static final String TO = NAMESPACE + "to";

    /** The kind of a transfer. */
    public static final String KIND = NAMESPACE + "kind";

    /** The kind of a transfer that counts the same in either direction. */
    public static final String EXCHANGE = NAMESPACE + "Exchange";

    /** A reading plan, codes {@code PLANn}. */
    public static final String READING_PLAN_TYPE = NAMESPACE + "ReadingPlan";

    /** The goal of a reading plan. */
    public static final String GOAL = NAMESPACE + "goal";

    /** The one desk a reading plan is offered at. */
    public static final String OFFERED_AT = NAMESPACE + "offeredAt";

    /** The owned, ordered steps of a reading plan. */
    public static final String STEP = NAMESPACE + "step";

    /** The instruction of a step. */
    public static final String INSTRUCTION = NAMESPACE + "instruction";

    private LibraryVocabulary() {
    }
}
