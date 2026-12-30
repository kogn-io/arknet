// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package io.kogn.resourceengine.resource.adapter.kogniordf;

import static io.kogn.resourceengine.resource.adapter.kogniordf.OnRdf4j.RESOURCES;
import static io.kogn.resourceengine.resource.adapter.kogniordf.OnRdf4j.TURTLE;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;
import java.time.Clock;
import java.util.stream.Stream;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;

import io.kogn.rdf.dataset.hosting.DatasetHandle;
import io.kogn.rdf.dataset.hosting.DatasetId;
import io.kogn.rdf.dataset.hosting.DatasetLifecycle;
import io.kogn.rdf.dataset.hosting.DatasetStoreConfig;
import io.kogn.rdf.rdf4j.dataset.hosting.DatasetLifecycleRdf4j;

import io.kogn.resourceengine.kernel.DatasetKey;
import io.kogn.resourceengine.kernel.DisplayLocale;
import io.kogn.resourceengine.kernel.UuidResourceIdFactory;
import io.kogn.resourceengine.persistence.StoreReader;
import io.kogn.resourceengine.resource.application.SubmitService;
import io.kogn.resourceengine.resource.application.port.in.SubmitResult;
import io.kogn.resourceengine.resource.domain.ResourceIriBase;
import io.kogn.resourceengine.resource.domain.SubmitRejectedException;

/**
 * The shape rules of the actor bounded context, driven through {@code submit} against a real
 * store: every violating document is rejected and leaves the store as it was.
 */
class ActorRulesRealStoreTest {

    private static final DatasetKey DATASET = new DatasetKey("test-project");

    private static final String PREFIXES = ShippedModelFixtures.PREFIXES;

    private static final String CREATE = "[] a arkres:Create ; arkres:object _:x .\n_:x ";

    @TempDir
    Path storageRoot;

    private DatasetLifecycle lifecycle;
    private SubmitService submit;
    private StoreReader reader;

    @BeforeEach
    void setUp() {
        lifecycle = new DatasetLifecycleRdf4j(DatasetStoreConfig.persistentDefault(), storageRoot);
        submit = new SubmitService(RESOURCES.schema(),
                RESOURCES.over(lifecycle, DisplayLocale.DEFAULT),
                TURTLE, new UuidResourceIdFactory(ArknetIris.STORE.resourceBase()),
                new ResourceIriBase(ArknetIris.STORE.resourceBase()),
                RESOURCES.prefixes(), KognioRdfResourceRepositoryFactory.handles(lifecycle, ArknetIris.STORE),
                Clock.systemDefaultZone());
        reader = new StoreReader(lifecycle, ArknetIris.STORE);
    }

    @AfterEach
    void tearDown() {
        lifecycle.shutDownAll();
    }

    @Test
    void anActorTypedOnlyAsTheAbstractSuperclassIsNoResourceType() {
        // when
        SubmitRejectedException rejected = assertThrows(SubmitRejectedException.class, () -> submit.submit(DATASET,
                PREFIXES + CREATE + "a arkact:Actor ; arknet:name \"Somebody\"@en .\n"));

        // then
        assertTrue(rejected.getMessage().contains("actor#Actor"), rejected.getMessage());
        assertTrue(reader.findByIdentifier(DATASET, "ACTOR-1").isEmpty());
    }

    @ParameterizedTest
    @ValueSource(strings = {"arkact:HumanActor", "arkact:SystemActor", "arkact:LegalActor", "arkact:GroupActor"})
    void everyConcreteActorSubtypeIsAccepted(final String type) {
        // when
        SubmitResult result = submit.submit(DATASET, PREFIXES + CREATE + "a " + type + " ; arknet:name \"Somebody\"@en .\n");

        // then
        assertEquals("ACTOR-1", result.changes().get(0).code());
    }

    /** Every text made only of whitespace, separators or control characters, as a Turtle string escape. */
    static Stream<Arguments> blankTexts() {
        final Stream.Builder<Arguments> out = Stream.builder();
        for (final String type : new String[] {"arkact:HumanActor", "arkact:Role"}) {
            for (final String blank : new String[] {"   ", "\\u2003\\u2003", "\\u3000\\u3000", "\\u00A0\\u00A0",
                "\\u001F\\u001F", "\\t\\t", "\\n\\n"}) {
                out.add(Arguments.of(type, blank));
            }
        }
        return out.build();
    }

    @ParameterizedTest
    @MethodSource("blankTexts")
    void aBlankNameIsRejected(final String type, final String blank) {
        // when
        SubmitRejectedException rejected = assertThrows(SubmitRejectedException.class, () -> submit.submit(DATASET,
                PREFIXES + CREATE + "a " + type + " ; arknet:name \"" + blank + "\"@en .\n"));

        // then
        assertTrue(rejected.getMessage().contains("core#name"), rejected.getMessage());
    }

    @ParameterizedTest
    @MethodSource("blankTexts")
    void aBlankDescriptionIsRejected(final String type, final String blank) {
        // when
        SubmitRejectedException rejected = assertThrows(SubmitRejectedException.class, () -> submit.submit(DATASET,
                PREFIXES + CREATE + "a " + type + " ; arknet:name \"Somebody\"@en ;"
                        + " arknet:description \"" + blank + "\"@en .\n"));

        // then
        assertTrue(rejected.getMessage().contains("core#description"), rejected.getMessage());
    }

    @ParameterizedTest
    @ValueSource(strings = {"arkact:HumanActor", "arkact:Role"})
    void anEmptyDescriptionIsRejected(final String type) {
        // when
        SubmitRejectedException rejected = assertThrows(SubmitRejectedException.class, () -> submit.submit(DATASET,
                PREFIXES + CREATE + "a " + type + " ; arknet:name \"Somebody\"@en ; arknet:description \"\"@en .\n"));

        // then
        assertTrue(rejected.getMessage().contains("core#description"), rejected.getMessage());
    }

    @Test
    void aRoleFilledByAnActorIsAccepted() {
        // given
        String actor = ShippedModelFixtures.iriOf(submit.submit(DATASET,
                PREFIXES + CREATE + "a arkact:HumanActor ; arknet:name \"Architect\"@en .\n"), "ACTOR-1");

        // when
        SubmitResult result = submit.submit(DATASET, PREFIXES + CREATE
                + "a arkact:Role ; arknet:name \"Modeller\"@en ; arkact:filledBy <" + actor + "> .\n");

        // then
        assertEquals("ROLE-1", result.changes().get(0).code());
    }

    @Test
    void aRoleFilledByAResourceThatIsNoActorIsRejected() {
        // given
        String term = ShippedModelFixtures.iriOf(submit.submit(DATASET, PREFIXES + CREATE
                + "a skos:Concept ; skos:prefLabel \"Term\"@en ; skos:definition \"A term.\"@en .\n"), "TERM-1");

        // when
        SubmitRejectedException rejected = assertThrows(SubmitRejectedException.class, () -> submit.submit(DATASET,
                PREFIXES + CREATE + "a arkact:Role ; arknet:name \"Modeller\"@en ; arkact:filledBy <" + term + "> .\n"));

        // then
        assertTrue(rejected.getMessage().contains("filledBy"), rejected.getMessage());
        assertTrue(reader.findByIdentifier(DATASET, "ROLE-1").isEmpty());
    }

    @Test
    void theTypeOfAnActorStays() {
        // given
        SubmitResult created = submit.submit(DATASET,
                PREFIXES + CREATE + "a arkact:HumanActor ; arknet:name \"Architect\"@en .\n");
        String actor = ShippedModelFixtures.iriOf(created, "ACTOR-1");

        // when
        SubmitRejectedException rejected = assertThrows(SubmitRejectedException.class, () -> submit.submit(DATASET,
                PREFIXES + "[] a arkres:Update ; arkres:object <" + actor
                        + "> ; arkres:set [ a arkact:SystemActor ] .\n"));

        // then
        assertTrue(rejected.getMessage().contains("the type stays"), rejected.getMessage());
    }

    @ParameterizedTest
    @ValueSource(strings = {"arkact:HumanActor", "arkact:Role"})
    void aNameOfOneCharacterIsRejected(final String type) {
        // when
        SubmitRejectedException rejected = assertThrows(SubmitRejectedException.class, () -> submit.submit(DATASET,
                PREFIXES + CREATE + "a " + type + " ; arknet:name \"A\"@en .\n"));

        // then
        assertTrue(rejected.getMessage().contains("min. 2 characters"), rejected.getMessage());
    }

    /**
     * Exception "a legacy actor breaking the actor shapes" of {@code docs/rules-inventory.md}
     * section 6: an actor stored past the gate with two names in one language is a reached
     * neighbour of the role, so a role naming it is rejected on create and on update.
     */
    @Test
    void aRoleNamingAnActorThatBreaksTheActorShapesIsRejectedOnCreateAndOnUpdate() {
        // given
        String actor = ShippedModelFixtures.iriOf(submit.submit(DATASET,
                PREFIXES + CREATE + "a arkact:HumanActor ; arknet:name \"Clerk\"@en .\n"), "ACTOR-1");
        String role = ShippedModelFixtures.iriOf(submit.submit(DATASET,
                PREFIXES + CREATE + "a arkact:Role ; arknet:name \"Reviewer\"@en .\n"), "ROLE-1");
        try (DatasetHandle handle = lifecycle.acquire(new DatasetId(DATASET.value()))) {
            handle.transactor().inTransaction(tx -> {
                tx.update("INSERT DATA { GRAPH <https://w3id.org/arknet/model/content> { <" + actor
                        + "> <https://w3id.org/arknet/core#name> \"Second clerk\"@en } }");
                return null;
            });
        }

        // when
        SubmitRejectedException onCreate = assertThrows(SubmitRejectedException.class, () -> submit.submit(DATASET,
                PREFIXES + CREATE + "a arkact:Role ; arknet:name \"Approver\"@en ; arkact:filledBy <" + actor
                        + "> .\n"));
        SubmitRejectedException onUpdate = assertThrows(SubmitRejectedException.class, () -> submit.submit(DATASET,
                PREFIXES + "[] a arkres:AddTo ; arkres:object <" + role + "> ; arkres:field arkact:filledBy ;"
                        + " arkres:value <" + actor + "> .\n"));

        // then
        assertTrue(onCreate.getMessage().contains("sh:uniqueLang"), onCreate.getMessage());
        assertTrue(onUpdate.getMessage().contains("sh:uniqueLang"), onUpdate.getMessage());
        assertTrue(reader.findByIdentifier(DATASET, "ROLE-2").isEmpty());
        assertEquals(1, StoreReads.history(reader, DATASET, role).size());
    }
}
