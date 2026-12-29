// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package io.kogn.resourceengine.persistence;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import org.junit.jupiter.api.Test;

/**
 * Unit tests for the domain-agnostic snapshot aggregation: grouping, counts, primary-type
 * selection and dangling-reference detection.
 */
class StoreSnapshotTest {

    private static final String REQ = "https://w3id.org/arknet/model/requirement/";
    private static final String TERM = "https://w3id.org/arknet/model/term/";
    private static final String ID = "https://example.org/id/";
    private static final String ARKREQ = "https://w3id.org/arknet/requirements#";
    private static final String ARKPROC = "https://w3id.org/arknet/actor#";
    private static final String SKOS = "http://www.w3.org/2004/02/skos/core#";
    private static final String RDF_TYPE = "http://www.w3.org/1999/02/22-rdf-syntax-ns#type";

    @Test
    void groupsSubjectsAndCounts() {
        StoreSnapshot snapshot = StoreSnapshot.of(ID, List.of(
                iri(REQ + "FR-1", RDF_TYPE, ARKREQ + "FunctionalRequirement"),
                iri(REQ + "FR-2", RDF_TYPE, ARKREQ + "FunctionalRequirement"),
                iri(TERM + "login", RDF_TYPE, SKOS + "Concept")));

        assertThat(snapshot.resourceCount()).isEqualTo(3);
        assertThat(snapshot.tripleCount()).isEqualTo(3);
        assertThat(snapshot.typeCount()).isEqualTo(2);
        assertThat(snapshot.typeCounts()).containsEntry(ARKREQ + "FunctionalRequirement", 2);
        assertThat(snapshot.typeCounts()).containsEntry(SKOS + "Concept", 1);
    }

    @Test
    void picksAlphabeticallySmallestTypeAsPrimarySoMultiTypedResourceIsCountedOnce() {
        // A term that is also an actor: skos:Concept (http) sorts before arkact (https),
        // so it lands in the skos:Concept bucket and is counted exactly once.
        StoreSnapshot snapshot = StoreSnapshot.of(ID, List.of(
                iri(TERM + "nutzer", RDF_TYPE, SKOS + "Concept"),
                iri(TERM + "nutzer", RDF_TYPE, ARKPROC + "HumanActor")));

        assertThat(snapshot.resourceCount()).isEqualTo(1);
        assertThat(snapshot.typeCounts()).containsOnly(
                org.assertj.core.api.Assertions.entry(SKOS + "Concept", 1));
    }

    @Test
    void detectsDanglingInstanceReferenceButNotVocabularyObjects() {
        // arkreq:refinesTerm is deliberately declared by no shipped ontology, here and below: the
        // snapshot must follow an edge without knowing the vocabulary it comes from.
        StoreSnapshot snapshot = StoreSnapshot.of(ID, List.of(
                iri(ID + "fr-3", RDF_TYPE, ARKREQ + "FunctionalRequirement"),
                iri(ID + "fr-3", ARKREQ + "status", ARKREQ + "Proposed"),
                iri(ID + "fr-3", ARKREQ + "refinesTerm", ID + "rezept")));

        assertThat(snapshot.danglingReferences()).hasSize(1);
        StoreSnapshot.DanglingRef dangling = snapshot.danglingReferences().get(0);
        assertThat(dangling.subject()).isEqualTo(ID + "fr-3");
        assertThat(dangling.target()).isEqualTo(ID + "rezept");
    }

    @Test
    void noDanglingWhenTargetIsPresent() {
        StoreSnapshot snapshot = StoreSnapshot.of(ID, List.of(
                iri(ID + "fr-3", ARKREQ + "refinesTerm", ID + "rezept"),
                iri(ID + "rezept", RDF_TYPE, SKOS + "Concept")));

        assertThat(snapshot.danglingReferences()).isEmpty();
    }

    /** A reference below any other base is none of the application's resources, whether it resolves or not. */
    @Test
    void onlyAReferenceBelowTheConfiguredBaseCanDangle() {
        StoreSnapshot snapshot = StoreSnapshot.of(ID, List.of(
                iri(ID + "fr-3", RDF_TYPE, ARKREQ + "FunctionalRequirement"),
                iri(ID + "fr-3", ARKREQ + "refinesTerm", "https://w3id.org/arknet/id/rezept")));

        assertThat(snapshot.danglingReferences()).isEmpty();
    }

    private static Triple iri(String subject, String predicate, String objectIri) {
        return new Triple(subject, predicate, new RdfNode.Resource(objectIri));
    }
}
