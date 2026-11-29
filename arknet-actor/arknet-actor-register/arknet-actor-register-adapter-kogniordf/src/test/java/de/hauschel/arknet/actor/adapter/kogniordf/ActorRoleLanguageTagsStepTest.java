// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package de.hauschel.arknet.actor.adapter.kogniordf;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

import org.junit.jupiter.api.Test;

import io.kogn.rdf.dataset.DatasetTx;
import io.kogn.rdf.terms.Graph;
import io.kogn.rdf.terms.IRI;
import io.kogn.rdf.terms.RDF;
import io.kogn.rdf.terms.RDFTerm;
import io.kogn.rdf.terms.SimpleRdf;
import io.kogn.rdf.terms.Triple;
import io.kogn.rdf.terms.vocab.VocabRdf;

import de.hauschel.arknet.actor.adapter.kogniordf.migration.ActorRoleLanguageTagsStep;
import de.hauschel.arknet.kernel.DisplayLocale;
import de.hauschel.arknet.persistence.SchemaMigrationStep;
import de.hauschel.arknet.persistence.SchemaMigrationSteps;
import de.hauschel.arknet.persistence.MappingTableStep;

/**
 * The migration step {@code 0220-actor-role-language-tags} on an actor and a role as older
 * releases stored them: name and description without a language tag. IRIs are spelled out as
 * v0.12.0 stored them, never read from the live vocabulary.
 */
class ActorRoleLanguageTagsStepTest {

    /** Step 0900 with this context's part of the rename table, run after this step as the migration does. */
    private static final SchemaMigrationStep VOCABULARY_RENAMES = MappingTableStep.read("0900-vocabulary-renames",
            ActorRoleLanguageTagsStepTest.class.getClassLoader(), "META-INF/arknet/0900-vocabulary-renames-actor.tsv");

    private static final String ARKPROC = "https://w3id.org/arknet/process#";
    private static final String NAME = "https://w3id.org/arknet/core#name";
    private static final String DESCRIPTION = "https://w3id.org/arknet/core#description";

    private final RDF rdf = new SimpleRdf();
    private final SchemaMigrationStep step = new ActorRoleLanguageTagsStep();
    private final IRI actor = rdf.createIRI("https://w3id.org/arknet/id/f385d2ca-0162-436d-a65f-7b31a6f7f728");
    private final IRI role = rdf.createIRI("https://w3id.org/arknet/id/cc4c2420-a27b-437f-9109-a964067f92e8");
    private final List<String> notes = new ArrayList<>();

    private Graph legacyActorAndRole() {
        Graph content = rdf.createGraph();
        content.add(actor, VocabRdf.TYPE, rdf.createIRI(ARKPROC + "HumanActor"));
        content.add(actor, rdf.createIRI(NAME), rdf.createLiteral("Recipient"));
        content.add(actor, rdf.createIRI(DESCRIPTION), rdf.createLiteral("A person waiting for a parcel."));
        content.add(role, VocabRdf.TYPE, rdf.createIRI(ARKPROC + "Role"));
        content.add(role, rdf.createIRI(NAME), rdf.createLiteral("Parcel Recipient"));
        content.add(role, rdf.createIRI(DESCRIPTION), rdf.createLiteral("Receives and tracks parcels."));
        content.add(role, rdf.createIRI(ARKPROC + "filledBy"), actor);
        return content;
    }

    @Test
    void theStepHasItsReservedId() {
        assertEquals("0220-actor-role-language-tags", step.id());
    }

    @Test
    void theStepIsRegisteredInTheMigrationIndexOfThisAdapter() {
        assertTrue(SchemaMigrationSteps.fromClasspath(getClass().getClassLoader()).ids().contains(step.id()),
                "META-INF/arknet/migration.index must list " + step.id());
    }

    @Test
    void withADefaultLanguageNameAndDescriptionOfActorAndRoleGetItsTag() {
        // given
        Graph content = legacyActorAndRole();

        // when
        step.apply(work(content, Optional.of("de")));

        // then
        assertEquals(Set.of(rdf.createLiteral("Recipient", "de")), values(content, actor, NAME));
        assertEquals(Set.of(rdf.createLiteral("A person waiting for a parcel.", "de")),
                values(content, actor, DESCRIPTION));
        assertEquals(Set.of(rdf.createLiteral("Parcel Recipient", "de")), values(content, role, NAME));
        assertEquals(Set.of(rdf.createLiteral("Receives and tracks parcels.", "de")),
                values(content, role, DESCRIPTION));
        assertEquals(List.of("tagged 4 literal(s) with @de"), notes);
    }

    @Test
    void withoutADefaultLanguageTheTextsStayUntaggedAndAreReported() {
        // given
        Graph content = legacyActorAndRole();
        Set<Triple> before = triples(content);

        // when
        step.apply(work(content, Optional.empty()));

        // then
        assertEquals(before, triples(content));
        assertEquals(4, notes.size());
        assertTrue(notes.stream().allMatch(note -> note.startsWith("left untagged")), notes::toString);
    }

    @Test
    void aTextAlreadyTaggedIsLeftAlone() {
        // given
        Graph content = rdf.createGraph();
        content.add(actor, VocabRdf.TYPE, rdf.createIRI(ARKPROC + "SystemActor"));
        content.add(actor, rdf.createIRI(NAME), rdf.createLiteral("Courier App", "en"));
        Set<Triple> before = triples(content);

        // when
        step.apply(work(content, Optional.of("de")));

        // then
        assertEquals(before, triples(content));
        assertEquals(List.of(), notes);
    }

    @Test
    void anUntaggedNameBesideOneUnderTheDefaultLanguageIsDroppedAndReported() {
        // given
        Graph content = legacyActorAndRole();
        content.add(actor, rdf.createIRI(NAME), rdf.createLiteral("Empfaenger", "de"));

        // when
        step.apply(work(content, Optional.of("de")));

        // then
        assertEquals(Set.of(rdf.createLiteral("Empfaenger", "de")), values(content, actor, NAME));
        assertTrue(notes.stream().anyMatch(note -> note.startsWith("dropped") && note.contains("\"Recipient\"")),
                notes::toString);
    }

    @Test
    void theHealedActorAndRolePassTheActorGate() {
        // given
        Graph content = legacyActorAndRole();

        // when
        step.apply(work(content, Optional.of("en")));
        VOCABULARY_RENAMES.apply(work(content, Optional.of("en")));

        // then
        KognioRdfActorRepositoryFactory.buildGate(DisplayLocale.DEFAULT).enforce(content);
    }

    @Test
    void aSecondRunChangesNothing() {
        // given
        Graph content = legacyActorAndRole();
        step.apply(work(content, Optional.of("en")));
        Set<Triple> afterFirstRun = triples(content);
        notes.clear();

        // when
        step.apply(work(content, Optional.of("en")));

        // then
        assertEquals(afterFirstRun, triples(content));
        assertEquals(List.of(), notes);
    }

    private Set<RDFTerm> values(final Graph content, final IRI subject, final String property) {
        return content.stream(subject, rdf.createIRI(property), null).map(Triple::getObject)
                .collect(Collectors.toSet());
    }

    private static Set<Triple> triples(final Graph content) {
        return content.stream().map(Triple.class::cast).collect(Collectors.toSet());
    }

    private SchemaMigrationStep.Work work(final Graph content, final Optional<String> defaultLanguage) {
        return new SchemaMigrationStep.Work() {
            @Override
            public Graph content() {
                return content;
            }

            @Override
            public DatasetTx tx() {
                throw new UnsupportedOperationException("the step reads no graph outside the content graph");
            }

            @Override
            public Optional<String> defaultLanguage() {
                return defaultLanguage;
            }

            @Override
            public void note(final String line) {
                notes.add(line);
            }
        };
    }
}
