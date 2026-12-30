// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package io.kogn.resourceengine.dataset.adapter.mcp;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;

import org.junit.jupiter.api.Test;

import io.kogn.resourceengine.kernel.DatasetKey;
import io.kogn.resourceengine.mcpsupport.ResolvedDataset;

/**
 * Pins the two answer shapes the dataset registry's writing tools compose from: the closing
 * dataset line and the wholesale-list diff line. One test per shape, plus the two cases the shapes
 * exist for - a dataset without a registered label still gets named, and an unchanged list field
 * costs no line.
 */
class WriteResponseTest {

    private static final DatasetKey DATASET = new DatasetKey("11111111-1111-1111-1111-111111111111");

    @Test
    void closesTheAnswerWithTheDatasetName() {
        ResolvedDataset dataset = new ResolvedDataset(DATASET, "en", List.of(), "arknet");

        String answer = WriteResponse.withDataset("BC-1 OrderManagement (Owns orders.)", dataset);

        assertEquals("BC-1 OrderManagement (Owns orders.)\n\ndataset: arknet", answer);
        assertTrue(answer.endsWith("dataset: arknet"), answer);
    }

    /**
     * The point of the dataset line is that no answer carrying it leaves the dataset unnamed - a
     * resolution without a registered label therefore falls back to the id rather than to nothing.
     */
    @Test
    void namesTheDatasetByItsIdWhenNoLabelCameAlong() {
        String answer = WriteResponse.withDataset("BC-1", new ResolvedDataset(DATASET, "en"));

        assertEquals("BC-1\n\ndataset: " + DATASET.value(), answer);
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
        assertThrows(NullPointerException.class, () -> WriteResponse.withDataset(null,
                new ResolvedDataset(DATASET, "en")));
        assertThrows(NullPointerException.class, () -> WriteResponse.withDataset("BC-1", null));
        assertThrows(NullPointerException.class, () -> WriteResponse.listFieldDiff("maintainedLanguage", null, List.of()));
    }
}
