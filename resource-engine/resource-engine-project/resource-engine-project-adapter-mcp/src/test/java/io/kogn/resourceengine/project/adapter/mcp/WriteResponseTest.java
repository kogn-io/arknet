// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package io.kogn.resourceengine.project.adapter.mcp;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;

import org.junit.jupiter.api.Test;

import io.kogn.resourceengine.kernel.ProjectId;
import io.kogn.resourceengine.mcpsupport.ResolvedProject;

/**
 * Pins the two answer shapes the project registry's writing tools compose from: the closing
 * project line and the wholesale-list diff line. One test per shape, plus the two cases the shapes
 * exist for - a project without a registered label still gets named, and an unchanged list field
 * costs no line.
 */
class WriteResponseTest {

    private static final ProjectId PROJECT = new ProjectId("11111111-1111-1111-1111-111111111111");

    @Test
    void closesTheAnswerWithTheProjectName() {
        ResolvedProject project = new ResolvedProject(PROJECT, "en", List.of(), "arknet");

        String answer = WriteResponse.withProject("BC-1 OrderManagement (Owns orders.)", project);

        assertEquals("BC-1 OrderManagement (Owns orders.)\n\nproject: arknet", answer);
        assertTrue(answer.endsWith("project: arknet"), answer);
    }

    /**
     * The point of the project line is that no answer carrying it leaves the project unnamed - a
     * resolution without a registered label therefore falls back to the id rather than to nothing.
     */
    @Test
    void namesTheProjectByItsIdWhenNoLabelCameAlong() {
        String answer = WriteResponse.withProject("BC-1", new ResolvedProject(PROJECT, "en"));

        assertEquals("BC-1\n\nproject: " + PROJECT.value(), answer);
    }

    @Test
    void rendersWhatLeftAndWhatJoinedAListField() {
        String diff = WriteResponse.listFieldDiff("maintainedLanguage", List.of("fr", "en"),
                List.of("en", "de"));

        assertEquals("maintainedLanguage: removed fr, added de", diff);
    }

    @Test
    void namesOnlyTheSideThatChanged() {
        assertEquals("maintainedLanguage: added de",
                WriteResponse.listFieldDiff("maintainedLanguage", List.of(), List.of("de")));
        assertEquals("maintainedLanguage: removed de",
                WriteResponse.listFieldDiff("maintainedLanguage", List.of("de"), List.of()));
    }

    /** An unchanged field costs no line - reordering it is not a change either. */
    @Test
    void staysSilentWhenTheFieldHoldsWhatItHeldBefore() {
        assertEquals("", WriteResponse.listFieldDiff("maintainedLanguage", List.of("en", "de"),
                List.of("de", "en")));
    }

    /** A list field is a set: a duplicate entry is not a change. */
    @Test
    void treatsADuplicateEntryAsOneEntry() {
        assertEquals("", WriteResponse.listFieldDiff("maintainedLanguage", List.of("en"),
                List.of("en", "en")));
    }

    @Test
    void rejectsNullArguments() {
        assertThrows(NullPointerException.class, () -> WriteResponse.withProject(null,
                new ResolvedProject(PROJECT, "en")));
        assertThrows(NullPointerException.class, () -> WriteResponse.withProject("BC-1", null));
        assertThrows(NullPointerException.class, () -> WriteResponse.listFieldDiff("maintainedLanguage", null, List.of()));
    }
}
