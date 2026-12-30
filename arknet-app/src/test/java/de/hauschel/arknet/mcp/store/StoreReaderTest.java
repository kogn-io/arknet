// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package de.hauschel.arknet.mcp.store;

import static de.hauschel.arknet.mcp.OnRdf4j.STORAGE;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

import java.nio.file.Path;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import io.kogn.rdf.dataset.hosting.DatasetHandle;
import io.kogn.rdf.dataset.hosting.DatasetId;
import io.kogn.rdf.dataset.hosting.DatasetLifecycle;
import io.kogn.rdf.terms.BlankNode;
import io.kogn.rdf.terms.Graph;
import io.kogn.rdf.terms.IRI;
import io.kogn.rdf.terms.RDF;
import io.kogn.rdf.terms.SimpleRdf;
import io.kogn.rdf.versioning.PublishState;
import io.kogn.rdf.versioning.VersioningGraphs;
import io.kogn.rdf.versioning.VocabVersioning;

import io.kogn.resourceengine.kernel.DatasetKey;
import de.hauschel.arknet.mcp.ArknetIris;
import io.kogn.resourceengine.dataset.adapter.kogniordf.ArkprjVocabulary;
import io.kogn.resourceengine.persistence.RdfNode;
import io.kogn.resourceengine.persistence.VersionEntry;
import io.kogn.resourceengine.persistence.StoreReader;
import io.kogn.resourceengine.persistence.StoreSnapshot;
import io.kogn.resourceengine.persistence.Triple;
import de.hauschel.arknet.mcp.SubmitSeed;

/**
 * Tests of {@link StoreReader} against a store seeded through {@code submit}: identifier lookup,
 * free-text search, the snapshot's blank-node subjects, the library history and the language tags
 * per field - and that neither the snapshot nor the free-text search surfaces the library's own
 * graphs.
 */
class StoreReaderTest {

    private static final DatasetKey DATASET = new DatasetKey("sample-project");
    private static final String DATASET_IRI = "https://w3id.org/arknet/id/store-reader-test-project";

    /**
     * A raw newline is legal in a Java string but SPARQL forbids it unescaped inside a
     * {@code STRING_LITERAL2} - {@link #findByIdentifier} used to hand-roll its escaping and
     * missed exactly this case, so a payload like this broke the query and leaked a raw
     * kognio-rdf/RDF4J exception instead of the handle contract's documented rejection.
     */
    private static final String MULTILINE_IDENTIFIER = "FR-1\nX";

    @TempDir
    Path storageDir;

    private DatasetLifecycle lifecycle;
    private SubmitSeed seed;
    private StoreReader storeReader;
    private String frIri;

    @BeforeEach
    void setUp() {
        lifecycle = STORAGE.open(storageDir);
        seed = new SubmitSeed(lifecycle);
        final String code = seed.create(DATASET, "a arkreq:FunctionalRequirement ; dcterms:title \"Login\"@en ;"
                + " dcterms:description \"The system shall authenticate a user.\"@en ;"
                + " arkreq:acceptanceCriterion [ arknet:position 1 ;"
                + " arkreq:criterionText \"Login succeeds with valid credentials\"@en ]");
        storeReader = new StoreReader(lifecycle, ArknetIris.STORE);
        frIri = storeReader.findByIdentifier(DATASET, code).getFirst();
    }

    /** Replaces the English title through submit; every update is one more version. */
    private void replaceTitle(final String title) {
        seed.submit(DATASET, "[] a arkres:Update ; arkres:object <" + frIri + "> ;"
                + " arkres:set [ dcterms:title \"" + title + "\"@en ] .\n");
    }

    @AfterEach
    void tearDown() {
        lifecycle.shutDown(new DatasetId(DATASET.value()));
    }

    @Test
    void findByIdentifierDoesNotLeakARawBackendExceptionForAnIdentifierContainingARawNewline() {
        assertThat(storeReader.findByIdentifier(DATASET, MULTILINE_IDENTIFIER)).isEmpty();
    }

    @Test
    void findByIdentifierStillFindsAWellFormedIdentifier() {
        assertThat(storeReader.findByIdentifier(DATASET, "FR-1")).containsExactly(frIri);
    }

    /**
     * Regression test for issue #299: a store-first resource with no minted IRI is
     * RDF-legally allowed to carry a {@code dcterms:identifier} on a blank-node subject just like
     * an IRI subject can - {@code DigestRenderer} already prints such an identifier as a
     * drill-down handle (see {@code StoreReaderTest#readSnapshotIncludesStatementsOnABlankNodeSubject}
     * for the same shape). Before the fix, {@code findByIdentifier} filtered the query result down
     * to {@link IRI} subjects only, so resolving that exact handle back always found nothing.
     */
    @Test
    void findByIdentifierFindsABlankNodeSubject() {
        seedBlankNodeSubjectWithIdentifier("BN-1");

        List<String> matches = storeReader.findByIdentifier(DATASET, "BN-1");

        assertThat(matches).hasSize(1);
        assertThat(matches.get(0)).startsWith("_:");
    }

    // --- literalContaining (kogn-io/arknet#594 Part 1) ------------------------

    @Test
    void literalContainingFindsAMatchCaseInsensitively() {
        List<Triple> matches = literalContaining("LOGIN");

        assertThat(matches).anyMatch(triple -> triple.subject().equals(frIri)
                && triple.object() instanceof RdfNode.Literal literal
                && literal.lexicalForm().contains("Login"));
    }

    @Test
    void literalContainingRejectsABlankNeedle() {
        assertThatIllegalArgumentException().isThrownBy(() -> literalContaining("   "));
    }

    /**
     * Every write publishes, so each version adds to the library's graphs; the search still finds
     * the content graph's literal once.
     */
    @Test
    void literalContainingDoesNotSurfaceThePublishedCopy() {
        List<Triple> beforeSecondVersion = literalContaining("Login");

        replaceTitle("Login v2");

        assertThat(literalContaining("Login")).hasSameSizeAs(beforeSecondVersion)
                .noneMatch(StoreReaderTest::isVersioning);
    }

    /**
     * Every write copies the resource into the library's published view and records a history
     * entry. The snapshot surfaces neither: it reads the content graph alone, so a resource is
     * shown once, and no versioning vocabulary reaches a renderer - also after a second version.
     */
    @Test
    void snapshotDoesNotSurfaceTheLibraryGraphs() {
        long versioningBefore = versioningStatementCount();
        int snapshotBefore = snapshotTriples().size();

        replaceTitle("Login v2");

        assertThat(versioningStatementCount())
                .as("the second version must have written to the library's graphs - else this test is vacuous")
                .isGreaterThan(versioningBefore);
        assertThat(snapshotTriples()).hasSize(snapshotBefore).noneMatch(StoreReaderTest::isVersioning);
    }

    private List<Triple> literalContaining(final String needle) {
        return storeReader.read(DATASET, tx -> storeReader.literalContaining(tx, needle));
    }

    private List<VersionEntry> history(final String iri) {
        return storeReader.read(DATASET, tx -> storeReader.history(tx, iri));
    }

    private PublishState publishState(final String iri) {
        return storeReader.read(DATASET, tx -> storeReader.publishState(tx, iri));
    }

    /** Writes a minimal dataset self-description straight into the identity graph. */
    private void writeSelfDescription() {
        RDF rdf = new SimpleRdf();
        Graph identity = rdf.createGraph();
        IRI dataset = rdf.createIRI(DATASET_IRI);
        identity.add(dataset, rdf.createIRI("http://www.w3.org/1999/02/22-rdf-syntax-ns#type"),
                rdf.createIRI(ArkprjVocabulary.PROJECT_TYPE));
        identity.add(dataset, rdf.createIRI(ArkprjVocabulary.ANCHOR_VALUE),
                rdf.createLiteral("/home/somebody/DEV/sample-project"));
        try (DatasetHandle handle = lifecycle.acquire(new DatasetId(DATASET.value()))) {
            handle.transactor().inTransaction(tx -> {
                tx.add(rdf.createIRI(ArknetIris.REGISTRY.identityGraph()), identity);
                return null;
            });
        }
    }

    private static boolean isDatasetIdentity(Triple triple) {
        return triple.subject().equals(DATASET_IRI)
                || triple.predicate().startsWith(ArkprjVocabulary.NAMESPACE);
    }

    private static boolean isVersioning(Triple triple) {
        return triple.predicate().startsWith(VocabVersioning.NAMESPACE);
    }

    private List<Triple> snapshotTriples() {
        return storeReader.readSnapshot(DATASET).resources().stream()
                .flatMap(resource -> resource.outgoing().stream())
                .toList();
    }

    /** Counts the library's published view and history straight from the store. */
    private long versioningStatementCount() {
        return selectCount("SELECT ?s ?p ?o WHERE { VALUES ?g { <" + VersioningGraphs.PUBLISHED.getIRIString()
                + "> <" + VersioningGraphs.HISTORY.getIRIString() + "> } GRAPH ?g { ?s ?p ?o } }");
    }

    private long selectCount(String query) {
        try (DatasetHandle handle = lifecycle.acquire(new DatasetId(DATASET.value()))) {
            return handle.sparqlQuery().select(query).count();
        }
    }

    @Test
    void readSnapshotDoesNotDuplicateStatementsLivingInANamedGraph() {
        StoreSnapshot snapshot = storeReader.readSnapshot(DATASET);

        List<Triple> triples = snapshot.resources().stream()
                .flatMap(resource -> resource.outgoing().stream())
                .toList();
        Set<Triple> distinct = new HashSet<>(triples);
        assertThat(triples).hasSameSizeAs(distinct);
    }

    /**
     * Regression test for issue #136: {@code arkreq:usesTerm} carries no {@code sh:nodeKind}
     * constraint (see {@code KognioRdfDatasetContentsExportTest}), so its subject is RDF-legally allowed to be a
     * blank node too - a store-first SKOS concept with no minted IRI is a real, SHACL-legal case,
     * not a hypothetical one. {@code readSnapshot} already handles a blank-node
     * <em>object</em> via {@code toNode}; before this fix it silently dropped a row whose
     * <em>subject</em> was a blank node instead, so such a resource neither counted towards
     * {@code tripleCount()}/{@code resourceCount()} nor appeared among {@link
     * StoreSnapshot#resources()}.
     */
    @Test
    void readSnapshotIncludesStatementsOnABlankNodeSubject() {
        String predicate = "https://w3id.org/arknet/requirements#usesTerm";
        int tripleCountBefore = storeReader.readSnapshot(DATASET).tripleCount();

        seedBlankNodeSubjectTriple(predicate);

        StoreSnapshot snapshot = storeReader.readSnapshot(DATASET);
        assertThat(snapshot.tripleCount())
                .as("the blank-node-subject triple must be counted, not silently dropped")
                .isEqualTo(tripleCountBefore + 1);
        assertThat(snapshotTriples())
                .anyMatch(triple -> triple.subject().startsWith("_:") && triple.predicate().equals(predicate));
    }

    /**
     * Writes a single blank-node-subject triple pointing at {@link #frIri} straight into its
     * own named graph - the requirement domain path never produces one itself (see {@code
     * KognioRdfDatasetContentsExportTest}'s identical seeding technique for the export-path counterpart of this
     * scenario).
     */
    private void seedBlankNodeSubjectTriple(String predicate) {
        RDF rdf = new SimpleRdf();
        Graph graph = rdf.createGraph();
        BlankNode subject = rdf.createBlankNode();
        graph.add(subject, rdf.createIRI(predicate), rdf.createIRI(frIri));
        try (DatasetHandle handle = lifecycle.acquire(new DatasetId(DATASET.value()))) {
            handle.transactor().inTransaction(tx -> {
                tx.add(rdf.createIRI(ArknetIris.STORE.contentGraph()), graph);
                return null;
            });
        }
    }

    /**
     * Writes a single blank-node-subject {@code dcterms:identifier} triple straight into its own
     * named graph - the shape {@link #findByIdentifierFindsABlankNodeSubject} needs, analogous to
     * {@link #seedBlankNodeSubjectTriple}.
     */
    private void seedBlankNodeSubjectWithIdentifier(String identifier) {
        RDF rdf = new SimpleRdf();
        Graph graph = rdf.createGraph();
        BlankNode subject = rdf.createBlankNode();
        graph.add(subject, rdf.createIRI("http://purl.org/dc/terms/identifier"), rdf.createLiteral(identifier));
        try (DatasetHandle handle = lifecycle.acquire(new DatasetId(DATASET.value()))) {
            handle.transactor().inTransaction(tx -> {
                tx.add(rdf.createIRI(ArknetIris.STORE.contentGraph()), graph);
                return null;
            });
        }
    }

    /** Every write publishes: right after the create the history holds its one version. */
    @Test
    void historyHoldsTheCreatedVersionRightAfterTheCreate() {
        assertThat(history(frIri)).hasSize(1);
        assertThat(publishState(frIri)).isEqualTo(PublishState.PUBLISHED_UNCHANGED);
    }

    /**
     * The create and a changing update are two entries, oldest first, each naming a
     * content-addressed version, and nothing stays unpublished.
     */
    @Test
    void historyListsEveryWriteOldestFirst() {
        replaceTitle("Login v2");

        List<VersionEntry> history = history(frIri);
        assertThat(history).extracting(VersionEntry::sequence).containsExactly(1L, 2L);
        assertThat(history).extracting(VersionEntry::tombstone).containsExactly(false, false);
        assertThat(history).allMatch(entry -> entry.cid() != null);
        assertThat(history.get(0).cid()).isNotEqualTo(history.get(1).cid());
        assertThat(publishState(frIri)).isEqualTo(PublishState.PUBLISHED_UNCHANGED);
    }

    /**
     * A resource the funnel has never written through - here, a store-first blank-node subject
     * seeded straight into the store, the same fixture {@link
     * #readSnapshotIncludesStatementsOnABlankNodeSubject} uses - has no revision to report. Empty,
     * not an error: {@code resource_history} tells this apart from "no such resource" itself.
     */
    @Test
    void historyIsEmptyForABlankNodeHandle() {
        String predicate = "https://w3id.org/arknet/requirements#usesTerm";
        seedBlankNodeSubjectTriple(predicate);
        String blankNodeHandle = snapshotTriples().stream()
                .filter(triple -> triple.subject().startsWith("_:") && triple.predicate().equals(predicate))
                .map(Triple::subject)
                .findFirst()
                .orElseThrow();

        assertThat(history(blankNodeHandle)).isEmpty();
    }
    // --- languageTagsByField (kogn-io/arknet#474) -----------------------------

    /**
     * The store side of the stale-translation signal: after a German create and an English
     * correction, the requirement's title carries both tags - and so does its acceptance
     * criterion, whose text lives on a child resource and is therefore reported under the edge
     * that owns it.
     *
     * <p>This is the one place the per-field tags are visible at all: every layer above collapses
     * a field to a single {@link String} through the display-language fallback chain, which is
     * exactly why the signal needs its own read rather than the answer the tool already has.</p>
     */
    @Test
    void languageTagsByFieldReportsEveryTagAFieldCarriesIncludingAChildResources() {
        DatasetId dataset = new DatasetId(DATASET.value());
        seed.submit(DATASET, "[] a arkres:Update ; arkres:object <" + frIri + "> ;"
                + " arkres:set [ dcterms:title \"Anmelden\"@de ] .\n"
                + "[] a arkres:UpdateIn ; arkres:object <" + frIri + "> ; arkres:field arkreq:acceptanceCriterion ;"
                + " arkres:position 1 ; arkres:set [ arkreq:criterionText \"Anmelden gelingt\"@de ] .\n");
        replaceTitle("Sign in");

        Map<String, Set<String>> byField = storeReader.languageTagsByField(dataset,
                ArknetIris.STORE.contentGraph(), "FR-1");

        assertThat(byField.get("title")).containsExactlyInAnyOrder("de", "en");
        assertThat(byField.get("acceptanceCriterion")).containsExactlyInAnyOrder("de", "en");
    }

    /** An identifier nothing in the dataset carries yields an empty map, not an error. */
    @Test
    void languageTagsByFieldAnswersEmptyForAnUnknownIdentifier() {
        assertThat(storeReader.languageTagsByField(new DatasetId(DATASET.value()),
                ArknetIris.STORE.contentGraph(), "FR-999")).isEmpty();
    }
}
