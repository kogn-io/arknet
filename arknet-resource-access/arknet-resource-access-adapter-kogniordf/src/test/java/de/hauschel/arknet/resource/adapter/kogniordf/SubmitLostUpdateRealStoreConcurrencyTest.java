// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package de.hauschel.arknet.resource.adapter.kogniordf;

import static de.hauschel.arknet.resource.adapter.kogniordf.Document.document;
import static de.hauschel.arknet.resource.adapter.kogniordf.Document.integer;
import static de.hauschel.arknet.resource.adapter.kogniordf.Document.iri;
import static de.hauschel.arknet.resource.adapter.kogniordf.Document.text;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.ExecutionException;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import de.hauschel.arknet.modelanalysis.ArknetVocabulary;
import de.hauschel.arknet.modelanalysis.ArkdddVocabulary;
import de.hauschel.arknet.modelanalysis.ArkactVocabulary;
import de.hauschel.arknet.modelanalysis.ArkreqVocabulary;
import de.hauschel.arknet.persistence.Triple;
import de.hauschel.arknet.resource.adapter.kogniordf.Document.Node;
import de.hauschel.arknet.resource.domain.SubmitRejectedException;

/**
 * Two updates of one resource through {@code submit}, the racer paused after it read the slice
 * until the concurrent update committed: neither change may be lost. It replaces the
 * lost-update cases of the removed per-type {@code *RealStoreConcurrencyTest}s, where a typed
 * repository's compare-and-set retried; here the engine loses its commit and runs the document
 * once more against the new slice.
 */
class SubmitLostUpdateRealStoreConcurrencyTest {

    private static final String EN = "en";
    private static final String DE = "de";
    private static final String DCT_TITLE = "http://purl.org/dc/terms/title";
    private static final String SKOS_PREF_LABEL = "http://www.w3.org/2004/02/skos/core#prefLabel";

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
    void anActorNameAndDescriptionUpdatedByTwoRacersKeepBoth() throws Exception {
        // given
        String actor = race.created(actor("Architect"));

        // when
        SubmitRace.Outcome outcome = race.race(PausingBatch.Read.SLICE, actor,
                document().update(actor, Node.fields().with(ArknetVocabulary.NAME, text("Lead architect", EN))),
                document().update(actor, Node.fields().with(ArknetVocabulary.DESCRIPTION, text("Designs the system.", EN))));
        outcome.racerResult();

        // then
        assertEquals(Set.of("Lead architect@en"), race.values(actor, ArknetVocabulary.NAME));
        assertEquals(Set.of("Designs the system.@en"), race.values(actor, ArknetVocabulary.DESCRIPTION));
        assertEquals(2, outcome.runs(), "the lost commit runs the document once more");
    }

    @Test
    void aGermanNameAndAnEnglishDescriptionWrittenByTwoRacersLoseNoLanguage() throws Exception {
        // given
        String actor = race.created(document().create(Node.typed(ArkactVocabulary.HUMAN_ACTOR_TYPE)
                .with(ArknetVocabulary.NAME, text("Case worker", EN))
                .with(ArknetVocabulary.DESCRIPTION, text("Handles applications.", EN))));

        // when
        SubmitRace.Outcome outcome = race.race(PausingBatch.Read.SLICE, actor,
                document().update(actor, Node.fields().with(ArknetVocabulary.NAME, text("Antragsbearbeiter", DE))),
                document().update(actor, Node.fields()
                        .with(ArknetVocabulary.DESCRIPTION, text("Handles incoming applications in the back office.", EN))));
        outcome.racerResult();

        // then
        assertEquals(Set.of("Antragsbearbeiter@de", "Case worker@en"), race.values(actor, ArknetVocabulary.NAME));
        assertEquals(Set.of("Handles incoming applications in the back office.@en"), race.values(actor, ArknetVocabulary.DESCRIPTION));
        assertEquals(2, outcome.runs(), "the lost commit runs the document once more");
    }

    @Test
    void aRoleNameAndDescriptionUpdatedByTwoRacersKeepBoth() throws Exception {
        // given
        String role = race.created(role(race.created(actor("Architect")), "Requirements Engineer"));

        // when
        SubmitRace.Outcome outcome = race.race(PausingBatch.Read.SLICE, role,
                document().update(role, Node.fields()
                        .with(ArknetVocabulary.NAME, text("Senior Requirements Engineer", EN))),
                document().update(role, Node.fields().with(ArknetVocabulary.DESCRIPTION, text("Elicits requirements.", EN))));
        outcome.racerResult();

        // then
        assertEquals(Set.of("Senior Requirements Engineer@en"), race.values(role, ArknetVocabulary.NAME));
        assertEquals(Set.of("Elicits requirements.@en"), race.values(role, ArknetVocabulary.DESCRIPTION));
        assertEquals(2, outcome.runs(), "the lost commit runs the document once more");
    }

    @Test
    void aUseCaseTitleAndGoalUpdatedByTwoRacersKeepBoth() throws Exception {
        // given
        String role = race.created(role(race.created(actor("Architect")), "Modeller"));
        String useCase = race.created(document().create(Node.typed(ArkreqVocabulary.USE_CASE_TYPE)
                .with(DCT_TITLE, text("Model a decision", EN))
                .with(ArkreqVocabulary.USE_CASE_GOAL, text("A decision is recorded.", EN))
                .with(ArkreqVocabulary.PRIMARY_ROLE, iri(role))
                .with(ArkreqVocabulary.MAIN_STEP, Node.fields()
                        .with(ArknetVocabulary.POSITION, integer(1))
                        .with(ArkreqVocabulary.STEP_TEXT, text("Writes the decision.", EN)).value())));

        // when
        SubmitRace.Outcome outcome = race.race(PausingBatch.Read.SLICE, useCase,
                document().update(useCase, Node.fields().with(DCT_TITLE, text("Record a decision", EN))),
                document().update(useCase, Node.fields()
                        .with(ArkreqVocabulary.USE_CASE_GOAL, text("The decision is stored.", EN))));
        outcome.racerResult();

        // then
        assertEquals(Set.of("Record a decision@en"), race.values(useCase, DCT_TITLE));
        assertEquals(Set.of("The decision is stored.@en"), race.values(useCase, ArkreqVocabulary.USE_CASE_GOAL));
        assertEquals(2, outcome.runs(), "the lost commit runs the document once more");
    }

    @Test
    void twoTermsLinkedToABoundedContextByTwoRacersKeepBothEdges() throws Exception {
        // given
        String context = race.created(boundedContext("Billing"));
        String invoice = race.created(term("Invoice"));
        String payment = race.created(term("Payment"));

        // when
        SubmitRace.Outcome outcome = race.race(PausingBatch.Read.SLICE, context,
                document().addTo(context, ArkdddVocabulary.UBIQUITOUS_LANGUAGE_TERM, iri(invoice)),
                document().addTo(context, ArkdddVocabulary.UBIQUITOUS_LANGUAGE_TERM, iri(payment)));
        outcome.racerResult();

        // then
        assertEquals(Set.of(invoice, payment), race.values(context, ArkdddVocabulary.UBIQUITOUS_LANGUAGE_TERM));
        assertEquals(2, outcome.runs(), "the lost commit runs the document once more");
    }

    @Test
    void aBoundedContextNameAndDomainVisionUpdatedByTwoRacersKeepBoth() throws Exception {
        // given
        String context = race.created(boundedContext("Billing"));

        // when
        SubmitRace.Outcome outcome = race.race(PausingBatch.Read.SLICE, context,
                document().update(context, Node.fields().with(ArknetVocabulary.NAME, text("Invoicing", EN))),
                document().update(context, Node.fields()
                        .with(ArkdddVocabulary.DOMAIN_VISION, text("Bills every order once.", EN))));
        outcome.racerResult();

        // then
        assertEquals(Set.of("Invoicing@en"), race.values(context, ArknetVocabulary.NAME));
        assertEquals(Set.of("Bills every order once.@en"), race.values(context, ArkdddVocabulary.DOMAIN_VISION));
        assertEquals(2, outcome.runs(), "the lost commit runs the document once more");
    }

    /**
     * The same context-relationship triple linked twice concurrently leaves one relationship: the
     * racer pauses after it read the edges pointing at the downstream context - the lookup edge of
     * the key ({@code arkres:uniqueKey}) - while the winner commits; the racer loses its commit, runs
     * the document once more, sees the winner's relationship and is rejected naming it.
     */
    @Test
    void theSameTripleLinkedByTwoRacersLeavesOneRelationshipAndRejectsTheRacer() throws Exception {
        // given
        String upstream = race.created(boundedContext("Ordering"));
        String downstream = race.created(boundedContext("Billing"));

        // when
        SubmitRace.Outcome outcome = race.race(PausingBatch.Read.EDGES, downstream,
                relationship(upstream, downstream), relationship(upstream, downstream));

        // then
        ExecutionException failure = assertThrows(ExecutionException.class, outcome::racerResult);
        assertInstanceOf(SubmitRejectedException.class, failure.getCause());
        String winner = outcome.winner().changes().get(0).iri();
        assertTrue(failure.getCause().getMessage().contains(winner + " already holds the same"),
                failure.getCause().getMessage());
        Set<String> relationships = new TreeSet<>();
        for (Triple triple : StoreReads.incoming(race.reader(), SubmitRealStoreTest.PROJECT, upstream)) {
            if (triple.predicate().equals(ArkdddVocabulary.UPSTREAM)) {
                relationships.add(triple.subject());
            }
        }
        assertEquals(Set.of(winner), relationships);
        assertEquals(2, outcome.runs(), "the lost commit runs the document once more");
    }

    /**
     * The mirrored case of the race above: the racer links the two contexts of the winner's
     * Partnership in reverse, which the key counts as the same relationship
     * ({@code arkres:unorderedPair}). The racer pauses after it read the edges pointing at its own
     * downstream context - the winner's upstream - while the winner commits; it loses its commit,
     * runs once more, finds the winner's relationship over the partner edge and is rejected naming it.
     */
    @Test
    void aPartnershipMirroredByTwoRacersLeavesOneRelationshipAndRejectsTheRacer() throws Exception {
        // given
        String upstream = race.created(boundedContext("Ordering"));
        String downstream = race.created(boundedContext("Billing"));

        // when
        SubmitRace.Outcome outcome = race.race(PausingBatch.Read.EDGES, upstream,
                relationship(downstream, upstream), relationship(upstream, downstream));

        // then
        ExecutionException failure = assertThrows(ExecutionException.class, outcome::racerResult);
        assertInstanceOf(SubmitRejectedException.class, failure.getCause());
        String winner = outcome.winner().changes().get(0).iri();
        assertTrue(failure.getCause().getMessage().contains(winner + " already holds the same"),
                failure.getCause().getMessage());
        Set<String> relationships = new TreeSet<>();
        for (Triple triple : StoreReads.incoming(race.reader(), SubmitRealStoreTest.PROJECT, upstream)) {
            if (triple.predicate().equals(ArkdddVocabulary.UPSTREAM)
                    || triple.predicate().equals(ArkdddVocabulary.DOWNSTREAM)) {
                relationships.add(triple.subject());
            }
        }
        assertEquals(Set.of(winner), relationships);
        assertEquals(2, outcome.runs(), "the lost commit runs the document once more");
    }

    private static Document actor(final String name) {
        return document().create(Node.typed(ArkactVocabulary.HUMAN_ACTOR_TYPE)
                .with(ArknetVocabulary.NAME, text(name, EN)));
    }

    private static Document role(final String actor, final String name) {
        return document().create(Node.typed(ArkactVocabulary.ROLE_TYPE)
                .with(ArknetVocabulary.NAME, text(name, EN))
                .with(ArkactVocabulary.FILLED_BY, iri(actor)));
    }

    private static Document boundedContext(final String name) {
        return document().create(Node.typed(ArkdddVocabulary.BOUNDED_CONTEXT_TYPE)
                .with(ArknetVocabulary.NAME, text(name, EN))
                .with(ArkdddVocabulary.DOMAIN_VISION, text("Keeps " + name + " consistent.", EN)));
    }

    private static Document term(final String label) {
        return document().create(Node.typed(ArkreqVocabulary.CONCEPT_TYPE)
                .with(SKOS_PREF_LABEL, text(label, EN))
                .with(ArkreqVocabulary.DEFINITION, text("Means " + label + ".", EN)));
    }

    private static Document relationship(final String upstream, final String downstream) {
        return document().create(Node.typed(ArkdddVocabulary.CONTEXT_RELATIONSHIP_TYPE)
                .with(ArkdddVocabulary.UPSTREAM, iri(upstream))
                .with(ArkdddVocabulary.DOWNSTREAM, iri(downstream))
                .with(ArkdddVocabulary.RELATIONSHIP_TYPE_PROPERTY, iri(ArkdddVocabulary.PARTNERSHIP)));
    }
}
