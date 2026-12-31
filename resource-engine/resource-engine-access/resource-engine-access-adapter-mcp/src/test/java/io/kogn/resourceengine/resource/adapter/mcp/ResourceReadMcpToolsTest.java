// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package io.kogn.resourceengine.resource.adapter.mcp;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.stream.IntStream;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;

import io.kogn.resourceengine.kernel.DatasetKey;
import io.kogn.resourceengine.mcpsupport.DatasetResolver;
import io.kogn.resourceengine.mcpsupport.ResolvedDataset;
import io.kogn.resourceengine.resource.rendering.application.port.in.HistoryReading;
import io.kogn.resourceengine.resource.rendering.application.port.in.ReadResources;
import io.kogn.resourceengine.resource.rendering.application.port.in.RenderedField;
import io.kogn.resourceengine.resource.rendering.application.port.in.RenderedResource;
import io.kogn.resourceengine.resource.rendering.application.port.in.RenderedValue;
import io.kogn.resourceengine.resource.rendering.application.port.in.ResourceHistory;
import io.kogn.resourceengine.resource.rendering.application.port.in.ResourceReading;

class ResourceReadMcpToolsTest {

    private static final DatasetKey DATASET = new DatasetKey("p");
    private static final String IRI = "https://example.org/id/1";
    private static final RenderedValue.Reference THING = new RenderedValue.Reference("https://example.org/m#Thing",
            "m:Thing", "Thing");
    private static final RenderedValue.Reference DRAFT = new RenderedValue.Reference("https://example.org/m#Draft",
            "m:Draft", "Draft");
    private static final RenderedValue.Text TITLE = new RenderedValue.Text("Titel", Optional.of("de"),
            Optional.empty(), true);
    private static final RenderedField TITLE_FIELD = new RenderedField("https://example.org/m#title", "m:title",
            "Title", List.of(TITLE));
    private static final RenderedField PARTS = new RenderedField("https://example.org/m#part", "m:part", "Part",
            List.of(new RenderedValue.Child(IRI + "#Part-b", Optional.of(1), List.of(new RenderedField(
                    "https://example.org/m#text", "m:text", "Text", List.of(new RenderedValue.Text("first",
                            Optional.of("en"), Optional.empty(), false)))), List.of()),
                    new RenderedValue.Child(IRI + "#Part-a", Optional.of(2), List.of(), List.of())));
    private static final RenderedField MENTIONS = new RenderedField("https://example.org/m#mentions", "m:mentions",
            "Mentions", List.of(new RenderedValue.Reference("https://example.org/id/2", "T-2", "Other"),
                    new RenderedValue.Reference("https://example.org/id/3", "https://example.org/id/3",
                            "Link https://example.org/id/3")));
    private static final RenderedField DATED = new RenderedField("https://example.org/m#on", "m:on", "On",
            List.of(new RenderedValue.Text("2026-01-01", Optional.empty(), Optional.of("xsd:date"), false)));
    private static final RenderedResource RESOURCE = new RenderedResource(IRI, "T-1", "Thing", List.of(THING),
            Optional.of(TITLE), Optional.of(DRAFT), Optional.of("2026-01-01T00:00:00Z"),
            Optional.of("2026-02-01T00:00:00Z"), List.of(TITLE_FIELD, PARTS, DATED), List.of(MENTIONS),
            List.of(new RenderedField("https://example.org/old#legacy", "<https://example.org/old#legacy>",
                    "legacy", List.of(new RenderedValue.Text("flat", Optional.empty(), Optional.empty(), false)))));

    private final List<String> resolvedAnchors = new ArrayList<>();
    private final List<String> requests = new ArrayList<>();
    private final List<ResourceReading> answers = new ArrayList<>();
    private HistoryReading history;

    private final DatasetResolver datasets = anchor -> {
        resolvedAnchors.add(anchor);
        return new ResolvedDataset(DATASET, "de");
    };

    private final ReadResources reader = (datasetKey, user, handles, displayLocale, allLanguages) -> {
        requests.add(datasetKey.value() + " " + handles + " " + displayLocale + " " + allLanguages);
        return List.copyOf(answers);
    };

    private final ResourceHistory histories = (datasetKey, user, handle, displayLocale) -> {
        requests.add(datasetKey.value() + " " + handle + " " + displayLocale);
        return history;
    };

    private final ResourceReadMcpTools tools = new ResourceReadMcpTools(reader, histories, datasets);

    @Test
    void handlesAreSplitAtCommasAndWhiteSpaceAndReadInTheDatasetLanguage() {
        // given
        answers.add(new ResourceReading.Unresolved("T-1", "no resource carries the code T-1"));

        // when
        tools.resourceGet(null, " T-1, T-2\n<https://example.org/id/3>  ", null, null, "/anchor");

        // then
        assertEquals(List.of("/anchor"), resolvedAnchors);
        assertEquals(List.of("p [T-1, T-2, <https://example.org/id/3>] de false"), requests);
    }

    /** A create may choose an IRI with a comma, so a comma inside an IRI does not end the handle. */
    @ParameterizedTest
    @MethodSource("argumentsWithAnIriCarryingAComma")
    void aCommaInsideAnIriDoesNotEndTheHandle(final String id, final List<String> handles) {
        assertEquals(handles, ResourceReadMcpTools.handles(id));
    }

    private static Stream<Arguments> argumentsWithAnIriCarryingAComma() {
        String iri = "https://example.org/id/a,b";
        String other = "https://example.org/id/c";
        return Stream.of(
                Arguments.of(iri, List.of(iri)),
                Arguments.of("https://example.org/id/a,,b", List.of("https://example.org/id/a,,b")),
                Arguments.of("T-1,T-2," + iri, List.of("T-1", "T-2", iri)),
                Arguments.of(iri + "," + other, List.of(iri, other)),
                Arguments.of(iri + ",<" + other + ">", List.of(iri, "<" + other + ">")),
                Arguments.of(iri + ", T-1,m:thing", List.of(iri, "T-1", "m:thing")),
                Arguments.of(iri + " T-1", List.of(iri, "T-1")),
                Arguments.of(iri + ",, ", List.of(iri)),
                Arguments.of("<" + iri + ">,T-1", List.of("<" + iri + ">", "T-1")),
                Arguments.of("<" + iri + ",>,<" + other + ">", List.of("<" + iri + ",>", "<" + other + ">")),
                Arguments.of(other + ",T-1", List.of(other + ",T-1")));
    }

    /** Only angle brackets delimit an IRI that ends in a comma or contains one before {@code https://}. */
    @Test
    void anIriEndingInACommaOrContainingAnotherIriAfterOneIsExactInAngleBracketsOnly() {
        String ending = "https://example.org/id/a,";
        String containing = "https://example.org/id/a,https://example.org/id/b";

        assertEquals(List.of("https://example.org/id/a", "T-1"), ResourceReadMcpTools.handles(ending + " T-1"));
        assertEquals(List.of("https://example.org/id/a", "https://example.org/id/b"),
                ResourceReadMcpTools.handles(containing));
        assertEquals(List.of("<" + ending + ">", "<" + containing + ">", "T-1"),
                ResourceReadMcpTools.handles("<" + ending + ">,<" + containing + ">,T-1"));
    }

    /**
     * Splitting takes time linear in the length and does not recurse per comma: quadratic time would run
     * into the time limit all tests share, recursion into a stack overflow.
     */
    @ParameterizedTest
    @ValueSource(strings = {",", ",b"})
    void anIriWithVeryManyCommasIsOneHandle(final String repeated) {
        String iri = "https://example.org/id/a" + repeated.repeat(100_000) + "c";

        assertEquals(List.of(iri, "T-1"), ResourceReadMcpTools.handles(iri + " T-1"));
    }

    @Test
    void anIriWithACommaThatNamesNothingAnswersHowToSeparateTheNextHandle() {
        // given
        String joined = "https://example.org/id/a,T-1";
        answers.add(new ResourceReading.Unresolved(joined, "no resource " + joined));

        // when
        String answer = tools.resourceGet(null, joined, null, null, null);

        // then
        assertEquals("# " + joined + " NOT FOUND\n- no resource " + joined + "\n"
                + "- the comma was read as part of the IRI; if another handle follows it, put a space after the IRI"
                + " or write the IRI in angle brackets\n", answer);
    }

    @ParameterizedTest
    @ValueSource(strings = {"T-1", "https://example.org/id/a", "<https://example.org/id/a,b>"})
    void anyOtherHandleThatNamesNothingAnswersTheReasonOnly(final String handle) {
        // given
        answers.add(new ResourceReading.Unresolved(handle, "the reason"));

        // when
        String answer = tools.resourceGet(null, handle, null, null, null);

        // then
        assertEquals("# " + handle + " NOT FOUND\n- the reason\n", answer);
    }

    @Test
    void anExplicitDisplayLanguageAndAllLanguagesReachTheInPort() {
        // when
        tools.resourceGet(null, "T-1", "en", true, null);

        // then
        assertEquals(List.of("p [T-1] en true"), requests);
    }

    @Test
    void noHandleOrMoreThanTheCapIsRejectedBeforeAnyRead() {
        String tooMany = String.join(",", IntStream.rangeClosed(1, ResourceReadMcpTools.MAX_HANDLES + 1)
                .mapToObj(number -> "T-" + number).toList());

        assertTrue(assertThrows(IllegalArgumentException.class, () -> tools.resourceGet(null, " , ", null, null, null))
                .getMessage().contains("at least one handle"));
        assertTrue(assertThrows(IllegalArgumentException.class, () -> tools.resourceGet(null, tooMany, null, null,
                null)).getMessage().contains("At most 50 handles"));
        assertEquals(ResourceReadMcpTools.MAX_HANDLES, ResourceReadMcpTools.handles(tooMany.substring(0,
                tooMany.lastIndexOf(','))).size());
        assertTrue(requests.isEmpty());
    }

    @Test
    void aFoundResourceRendersHeadingFieldsChildrenInOrderOtherStatementsAndIncoming() {
        // given
        answers.add(new ResourceReading.Found("T-1", RESOURCE));

        // when
        String answer = tools.resourceGet(null, "T-1", null, null, null);

        // then
        assertEquals("""
                # T-1 [Thing] "Titel"@de [fallback: de]
                IRI: <https://example.org/id/1>
                Type: m:Thing "Thing"
                Status: m:Draft "Draft"
                Created: 2026-01-01T00:00:00Z
                Last changed: 2026-02-01T00:00:00Z
                ## Fields
                - Title (m:title): "Titel"@de [fallback: de]
                - Part (m:part):
                  - [1] <https://example.org/id/1#Part-b>
                    - Text (m:text): "first"@en
                  - [2] <https://example.org/id/1#Part-a>
                - On (m:on): "2026-01-01"^^xsd:date
                ## Other statements (outside the shapes)
                - legacy (<https://example.org/old#legacy>): "flat"
                ## Incoming (what points here)
                - Mentions (m:mentions):
                  - T-2 "Other"
                  - https://example.org/id/3 "Link https://example.org/id/3"
                """, answer);
    }

    @Test
    void severalReadingsRenderAsBlocksInTheOrderOfTheHandles() {
        // given
        answers.add(new ResourceReading.Unresolved("_:b1", "a blank node has no handle"));
        answers.add(new ResourceReading.Found("T-1", RESOURCE));
        answers.add(new ResourceReading.Deleted("T-9", "https://example.org/id/9", Optional.of("2026-03-01T00:00:00Z"),
                Optional.of("gone"), Optional.of("T-9"), List.of(TITLE_FIELD)));

        // when
        String answer = tools.resourceGet(null, "_:b1 T-1 T-9", null, null, null);

        // then
        assertTrue(answer.startsWith("# _:b1 NOT FOUND\n- a blank node has no handle\n\n# T-1 [Thing]"), answer);
        assertTrue(answer.endsWith("""

                # T-9 DELETED
                IRI: <https://example.org/id/9>
                - deleted at 2026-03-01T00:00:00Z ("gone")
                - code T-9 stays taken, it is never assigned to another resource
                ## Last version
                - Title (m:title): "Titel"@de [fallback: de]
                """), answer);
    }

    @Test
    void aDeletionWithoutContentSaysWhyTheContentIsNotRecorded() {
        // given
        answers.add(new ResourceReading.Deleted("T-8", "https://example.org/id/8", Optional.of("2026-03-01T00:00:00Z"),
                Optional.empty(), Optional.empty(), List.of()));
        answers.add(new ResourceReading.Deleted("T-7", "https://example.org/id/7", Optional.empty(),
                Optional.empty(), Optional.of("T-7"), List.of()));

        // when
        String answer = tools.resourceGet(null, "T-8 T-7", null, null, null);

        // then
        assertTrue(answer.contains("- the content is not recorded: the resource was deleted without ever having been"
                + " published\n"), answer);
        assertTrue(answer.contains("- deleted before versioning: the deletion time is not recorded\n"
                + "- code T-7 stays taken, it is never assigned to another resource\n"
                + "- the content is not recorded: the storage layout of that time kept only the code"), answer);
        assertFalse(answer.contains("## Last version"), answer);
    }

    @Test
    void theHistoryNamesPublishStateCreatedLastChangedAndEveryEntry() {
        // given
        history = new HistoryReading("T-1", IRI, "PUBLISHED_UNCHANGED", List.of(
                new HistoryReading.Entry(1, false, "2026-01-01T00:00:00Z", Optional.of("bafy1"), Optional.empty(),
                        Optional.empty()),
                new HistoryReading.Entry(2, false, "2026-02-01T00:00:00Z", Optional.of("bafy2"),
                        Optional.of("client: claude-code 2.1.0"), Optional.of(new RenderedValue.Reference(
                                "https://example.org/id/a", "ACTOR-1", "Fred")))), Optional.empty());

        // when
        String answer = tools.resourceHistory(null, "T-1", null, "/anchor");

        // then
        assertEquals(List.of("p T-1 de"), requests);
        assertEquals("""
                # T-1
                IRI: <https://example.org/id/1>
                Publish state: PUBLISHED_UNCHANGED
                Created: 2026-01-01T00:00:00Z
                Last changed: 2026-02-01T00:00:00Z

                ## History (2)
                1. 2026-01-01T00:00:00Z  publish  bafy1  actor not given
                2. 2026-02-01T00:00:00Z  publish  bafy2  by ACTOR-1 "Fred"  "client: claude-code 2.1.0"
                """, answer);
    }

    @Test
    void theHistoryOfADeletedResourceShowsTheDeletionBeforeTheEntries() {
        // given
        history = new HistoryReading("T-9", IRI, "DELETED", List.of(
                new HistoryReading.Entry(1, false, "2026-01-01T00:00:00Z", Optional.of("bafy1"), Optional.empty(),
                        Optional.empty()),
                new HistoryReading.Entry(2, true, "2026-03-01T00:00:00Z", Optional.empty(), Optional.empty(),
                        Optional.empty())),
                Optional.of(new ResourceReading.Deleted("T-9", IRI, Optional.of("2026-03-01T00:00:00Z"),
                        Optional.empty(), Optional.of("T-9"), List.of(TITLE_FIELD))));

        // when
        String answer = tools.resourceHistory(null, "T-9", "en", null);

        // then
        assertTrue(answer.contains("Publish state: DELETED\n"), answer);
        assertTrue(answer.contains("\n## DELETED\n- deleted at 2026-03-01T00:00:00Z\n"), answer);
        assertTrue(answer.contains("## Last version\n- Title (m:title)"), answer);
        assertTrue(answer.endsWith("## History (2)\n1. 2026-01-01T00:00:00Z  publish  bafy1  actor not given\n"
                + "2. 2026-03-01T00:00:00Z  tombstone  actor not given\n"), answer);
    }

    @Test
    void anEmptyHistorySaysWhyItIsEmpty() {
        // given
        history = new HistoryReading("T-1", IRI, "NEVER_PUBLISHED", List.of(), Optional.empty());

        // when
        String unpublished = tools.resourceHistory(null, "T-1", null, null);
        history = new HistoryReading("T-7", IRI, "DELETED", List.of(), Optional.of(new ResourceReading.Deleted("T-7",
                IRI, Optional.empty(), Optional.empty(), Optional.of("T-7"), List.of())));
        String beforeVersioning = tools.resourceHistory(null, "T-7", null, null);

        // then
        assertTrue(unpublished.endsWith("## History (0)\n- never published - every write through the tools publishes"
                + " a version, so this resource was only ever written past the tools\n"), unpublished);
        assertFalse(unpublished.contains("Created:"), unpublished);
        assertTrue(beforeVersioning.endsWith("## History (0)\n- no entries - the resource was deleted before the store"
                + " recorded a history\n"), beforeVersioning);
    }
}
