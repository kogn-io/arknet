// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package io.kogn.resourceengine.resource.adapter.kogniordf;

import static io.kogn.resourceengine.resource.adapter.kogniordf.OnRdf4j.RESOURCES;
import static io.kogn.resourceengine.resource.adapter.kogniordf.OnRdf4j.TURTLE;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.util.Set;

import org.junit.jupiter.api.Test;

import io.kogn.rdf.terms.ReadableGraph;

import io.kogn.resourceengine.kernel.UuidResourceIdFactory;
import io.kogn.resourceengine.resource.application.SubmitService;
import io.kogn.resourceengine.resource.domain.ResourceIriBase;
import io.kogn.resourceengine.resource.domain.ResourceSchema;
import io.kogn.resourceengine.resource.domain.SubmitRejectedException;
import io.kogn.resourceengine.resource.domain.SubmittedDocument;

/**
 * The checks a document passes before the store is touched, and the rule data the shapes carry.
 */
class SubmittedDocumentTest {

    private static final ResourceIriBase BASE = new ResourceIriBase(ExampleIris.STORE.resourceBase());
    private static final ResourceSchema SCHEMA = RESOURCES.schema();

    @Test
    void theShapesDeclareEveryResourceType() {
        assertEquals(Set.of(
                "https://example.org/topics#Topic",
                "https://example.org/library#Book",
                "https://example.org/library#Magazine",
                "https://example.org/library#Reader",
                "https://example.org/library#Institution",
                "https://example.org/library#Desk",
                "https://example.org/library#Section",
                "https://example.org/library#Transfer",
                "https://example.org/library#ReadingPlan",
                "https://example.org/library#Policy"), SCHEMA.resourceTypes());
    }

    @Test
    void aTripleAboutAnIriNoCreateNamesBelongsToNoActivity() {
        assertRejected("no activity", "[] a arkres:Create ; arkres:object <https://example.org/id/x> .\n"
                + "<https://example.org/id/x> a top:Topic ; top:word \"A\"@en .\n"
                + "<https://example.org/id/x#Chapter-1> top:word \"A\"@en .");
    }

    @Test
    void aDocumentWithoutActivityIsRejected() {
        assertRejected("no activity", "<https://example.org/id/x> top:word \"A\"@en .");
    }

    @Test
    void aCreateNamesANewResourceOfOneResourceType() {
        assertRejected("a blank node or an IRI", "[] a arkres:Create ; arkres:object \"x\" .");
        assertRejected("one resource type", "[] a arkres:Create ; arkres:object <https://example.org/id/x> .\n"
                + "<https://example.org/id/x> a lib:Work ; lib:title \"A\"@en .");
        assertRejected("one resource type",
                "[] a arkres:Create ; arkres:object _:x .\n_:x a lib:Work ; lib:title \"A\"@en .");
    }

    @Test
    void aDeletedResourceIsNotChangedInTheSameDocument() {
        assertRejected("deleted and changed", """
                [] a arkres:Delete ; arkres:object <https://example.org/id/x> .
                [] a arkres:Update ; arkres:object <https://example.org/id/x> ; arkres:clear top:meaning .
                """);
    }

    @Test
    void anOwnedChildIsRemovedByPositionAndAReferenceByValue() {
        assertRejected("resource#position", "[] a arkres:RemoveFrom ; arkres:object <https://example.org/id/x> ;"
                + " arkres:field lib:chapter ; arkres:value <https://example.org/id/y> .");
        assertRejected("resource#value", "[] a arkres:RemoveFrom ; arkres:object <https://example.org/id/x> ;"
                + " arkres:field lib:about ; arkres:position 1 .");
    }

    @Test
    void aCycleOfInlineBlankNodesIsRejected() {
        assertRejected("cycle", "[] a arkres:Create ; arkres:object _:t .\n"
                + "_:t a top:Topic ; top:word \"A\"@en ; top:related _:a .\n"
                + "_:a top:related _:b .\n_:b top:related _:a .");
    }

    @Test
    void newResourcesMayReferToEachOtherInACycle() {
        assertEquals(2, SubmittedDocument.of(parse(SubmitRealStoreTest.PREFIXES
                + "[] a arkres:Create ; arkres:object _:a .\n[] a arkres:Create ; arkres:object _:b .\n"
                + "_:a a top:Topic ; top:word \"A\"@en ; top:related _:b .\n"
                + "_:b a top:Topic ; top:word \"B\"@en ; top:related _:a ."), SCHEMA, BASE).creates().size());
    }

    @Test
    void oneBlankNodeIsCreatedOnce() {
        assertRejected("two creates", "[] a arkres:Create ; arkres:object _:t .\n"
                + "[] a arkres:Create ; arkres:object _:t .\n_:t a top:Topic ; top:word \"A\"@en .");
    }

    @Test
    void anUnparseableDocumentIsRejected() {
        SubmitService service = new SubmitService(SCHEMA, (datasetKey, authorship, writes) -> {
            throw new AssertionError("an unparseable document reaches the store");
        }, TURTLE, new UuidResourceIdFactory(ExampleIris.STORE.resourceBase()),
                BASE, RESOURCES.prefixes(), (datasetKey, handle) -> {
                    throw new AssertionError("an unparseable document names no handle");
                }, Clock.systemDefaultZone());

        SubmitRejectedException rejected = assertThrows(SubmitRejectedException.class,
                () -> service.submit(SubmitRealStoreTest.DATASET, "[] a undeclared:Create ."));

        assertTrue(rejected.getMessage().contains("not valid Turtle"), rejected.getMessage());
        assertTrue(rejected.getMessage().contains("@prefix arkres: <https://w3id.org/arknet/resource#> ."),
                rejected.getMessage());
        assertTrue(rejected.getMessage().contains("Call describe"), rejected.getMessage());
    }

    private static void assertRejected(final String reason, final String body) {
        SubmitRejectedException rejected = assertThrows(SubmitRejectedException.class,
                () -> SubmittedDocument.of(parse(SubmitRealStoreTest.PREFIXES + body), SCHEMA, BASE));
        assertTrue(rejected.getMessage().contains(reason), rejected.getMessage());
        assertFalse(rejected.getMessage().contains("belongs to no activity") && !reason.equals("no activity"),
                rejected.getMessage());
    }

    private static ReadableGraph parse(final String document) {
        return TURTLE.readTurtle(new ByteArrayInputStream(document.getBytes(StandardCharsets.UTF_8)));
    }
}
