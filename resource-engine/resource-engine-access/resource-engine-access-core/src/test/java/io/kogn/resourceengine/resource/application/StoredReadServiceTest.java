// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package io.kogn.resourceengine.resource.application;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import io.kogn.rdf.terms.BlankNode;
import io.kogn.rdf.terms.IRI;
import io.kogn.rdf.terms.SimpleRdf;
import io.kogn.rdf.terms.vocab.VocabDct;

import io.kogn.resourceengine.kernel.DatasetKey;
import io.kogn.resourceengine.permission.User;
import io.kogn.resourceengine.resource.application.port.in.ReadStoredResources.Stored;
import io.kogn.resourceengine.resource.domain.PrefixBindings;
import io.kogn.resourceengine.resource.domain.PublishState;

/** The handles and the answers for IRIs that name no resource; the statements come from the store as they are. */
class StoredReadServiceTest {

    private static final SimpleRdf RDF = new SimpleRdf();
    private static final DatasetKey DATASET = new DatasetKey("example");
    private static final String EX = "https://example.org/vocabulary#";
    private static final IRI TASK = RDF.createIRI("https://example.org/id/42");
    private static final IRI OTHER = RDF.createIRI("https://example.org/id/43");
    private static final IRI STEP = RDF.createIRI("https://example.org/id/42#Step-1");
    private static final IRI NOTE = RDF.createIRI(EX + "note");

    private final FakeReader reader = new FakeReader();
    private final StoredReadService service = new StoredReadService(reader,
            new PrefixBindings(Map.of("ex", EX, "id", "https://example.org/id/")));

    @BeforeEach
    void setUp() {
        reader.content.add(TASK, VocabDct.IDENTIFIER, RDF.createLiteral("TASK-1"));
    }

    @Test
    void aCodeStandsForTheResourceCarryingIt() {
        assertEquals(List.of(TASK), read(stored -> stored.named(" TASK-1 ")));
    }

    @Test
    void anAmbiguousCodeStandsForAllItsResources() {
        reader.content.add(OTHER, VocabDct.IDENTIFIER, RDF.createLiteral("TASK-1"));

        assertEquals(Set.of(TASK, OTHER), Set.copyOf(read(stored -> stored.named("TASK-1"))));
    }

    @Test
    void aCodeADeletedResourceKeptStandsForThatResource() {
        reader.retainedCodes.put("TASK-2", OTHER);

        assertEquals(List.of(OTHER), read(stored -> stored.named("TASK-2")));
    }

    @Test
    void aLivingResourceTakesPrecedenceOverTheDeletedOneThatKeptTheCode() {
        reader.retainedCodes.put("TASK-1", OTHER);

        assertEquals(List.of(TASK), read(stored -> stored.named("TASK-1")));
    }

    @Test
    void aPrefixedNameOrAFullIriStandsForItselfStoredOrNot() {
        assertEquals(List.of(TASK), read(stored -> stored.named("id:42")));
        assertEquals(List.of(NOTE), read(stored -> stored.named("ex:note")));
        assertEquals(List.of(OTHER), read(stored -> stored.named("https://example.org/id/43")));
        assertEquals(List.of(OTHER), read(stored -> stored.named("<https://example.org/id/43>")));
    }

    @ParameterizedTest
    @ValueSource(strings = {"", " ", "TASK-9", "unbound:42", "_:b0", "https://example.org/a b", "<x>",
            "https://example.org/?a[]=1"})
    void aHandleThatMeansNothingStandsForNoIri(final String handle) {
        assertEquals(List.of(), read(stored -> stored.named(handle)));
    }

    @Test
    void theIriOfAChildNamesNoResource() {
        reader.content.add(STEP, NOTE, RDF.createLiteral("Buy paint"));

        assertTrue(read(stored -> stored.resource(STEP)).isEmpty());
        assertEquals(List.of(), read(stored -> stored.history(STEP)));
        assertEquals(PublishState.NEVER_PUBLISHED, read(stored -> stored.publishState(STEP)));
        assertEquals(Optional.empty(), read(stored -> stored.deletion(STEP)));
    }

    @Test
    void aBlankNodeUnderAChildBelongsToTheResourceOfTheChild() {
        BlankNode node = RDF.createBlankNode();
        reader.content.add(STEP, NOTE, node);

        assertEquals(Optional.of(TASK), read(stored -> stored.resourceHolding(node)));
        assertEquals(Optional.empty(), read(stored -> stored.resourceHolding(RDF.createBlankNode())));
    }

    @Test
    void aBlankTextIsRefused() {
        assertThrows(IllegalArgumentException.class, () -> read(stored -> stored.literalsContaining(" ")));
    }

    @Test
    void theUserIsRequired() {
        assertThrows(NullPointerException.class, () -> service.read(DATASET, null, stored -> ""));
        assertEquals(0, reader.reads);
    }

    @Test
    void aCallIsOneReadOfTheStore() {
        read(stored -> List.of(stored.named("TASK-1"), stored.resource(TASK), stored.pointingAt(TASK)));

        assertEquals(1, reader.reads);
    }

    private <T> T read(final Function<Stored, T> reading) {
        return service.read(DATASET, User.NOT_NAMED, reading);
    }
}
