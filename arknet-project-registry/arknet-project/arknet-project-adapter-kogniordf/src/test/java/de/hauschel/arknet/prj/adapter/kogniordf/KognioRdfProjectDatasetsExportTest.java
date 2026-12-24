// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package de.hauschel.arknet.prj.adapter.kogniordf;

import static de.hauschel.arknet.prj.adapter.kogniordf.OnRdf4j.PROJECTS;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.regex.Pattern;

import org.eclipse.rdf4j.model.Model;
import org.eclipse.rdf4j.model.util.Models;
import org.eclipse.rdf4j.model.util.Values;
import org.eclipse.rdf4j.rio.RDFFormat;
import org.eclipse.rdf4j.rio.Rio;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import io.kogn.rdf.dataset.hosting.DatasetHandle;
import io.kogn.rdf.dataset.hosting.DatasetId;
import io.kogn.rdf.dataset.hosting.DatasetLifecycle;
import io.kogn.rdf.dataset.hosting.DatasetStoreConfig;
import io.kogn.rdf.rdf4j.dataset.hosting.DatasetLifecycleRdf4j;
import io.kogn.rdf.terms.BlankNode;
import io.kogn.rdf.terms.Graph;
import io.kogn.rdf.terms.RDF;
import io.kogn.rdf.terms.SimpleRdf;
import io.kogn.rdf.versioning.EntryDetails;
import io.kogn.rdf.versioning.VersioningGraphs;

import de.hauschel.arknet.kernel.DisplayLocale;
import de.hauschel.arknet.kernel.ProjectId;
import de.hauschel.arknet.persistence.ExportMetadata;
import de.hauschel.arknet.persistence.ExportMetadataVocabulary;
import de.hauschel.arknet.persistence.StoreReader;
import de.hauschel.arknet.persistence.VersionedWriteFunnel;
import de.hauschel.arknet.persistence.ContentGraph;

/**
 * Tests for {@link KognioRdfProjectDatasets#export}: unlike {@link StoreReader}, the backup export must
 * surface every named graph, including the infrastructure ones {@link StoreReader} hides.
 *
 * <p>Serialisation itself is {@link DatasetHandle#datasetExport()} (kognio-rdf 0.2.2), an
 * RDF4J-Rio-backed writer - these tests exercise the adapter's own wiring around it
 * (dataset acquisition, which graphs come back), plus one end-to-end regression for the defect
 * that motivated the switch: the previous hand-rolled serialisation fell back to
 * {@code RDFTerm#ntriplesString()} for literal objects, which resolves to
 * {@code Value#toString()} on the RDF4J-backed term implementation this store runs on - a method
 * that does not escape an embedded {@code "}, {@code \} or newline in the lexical form.</p>
 */
class KognioRdfProjectDatasetsExportTest {

    private static final ProjectId PROJECT = new ProjectId("store-exporter-test");
    private static final String FR_1_IRI = "https://w3id.org/arknet/id/store-exporter-test-fr-1";
    private static final String FR_2_IRI = "https://w3id.org/arknet/id/store-exporter-test-fr-2";
    private static final String REQUIREMENTS_GRAPH = ContentGraph.GRAPH_IRI;
    private static final String RDF_TYPE = "http://www.w3.org/1999/02/22-rdf-syntax-ns#type";
    private static final String DCTERMS_IDENTIFIER = "http://purl.org/dc/terms/identifier";
    private static final String FUNCTIONAL_REQUIREMENT = "https://w3id.org/arknet/requirements#FunctionalRequirement";
    private static final String DCTERMS_TITLE = "http://purl.org/dc/terms/title";

    @TempDir
    Path storageDir;

    private DatasetLifecycle lifecycle;
    private KognioRdfProjectDatasets exporter;

    @BeforeEach
    void setUp() {
        lifecycle = new DatasetLifecycleRdf4j(DatasetStoreConfig.persistentDefault(), storageDir);
        seedRequirement(FR_1_IRI, "FR-1", "Login");
        exporter = ExportFixtures.exporterOver(lifecycle);
    }

    @AfterEach
    void tearDown() {
        lifecycle.shutDown(new DatasetId(PROJECT.value()));
    }

    /**
     * Writes a requirement's triples through the versioned writer, so the dump carries the content
     * graph, the library configuration and real literals. The seed is raw triples: this adapter
     * cannot name the generic resource access.
     */
    private void seedRequirement(String iri, String code, String title) {
        VersionedWriteFunnel funnel = new VersionedWriteFunnel(lifecycle,
                PROJECTS.buildGate(DisplayLocale.DEFAULT), ContentGraph.GRAPH_IRI,
                VersionedWriteFunnel.DEFAULT_WRITE_CONFLICT);
        RDF rdf = new SimpleRdf();
        funnel.writeAll(new DatasetId(PROJECT.value()), EntryDetails.NONE, conflict -> null,
                batch -> batch.create(iri, code, null,
                        new VersionedWriteFunnel.CreateSignals(IllegalStateException::new, IllegalStateException::new),
                        (tx, current) -> {
                            Graph slice = rdf.createGraph();
                            slice.add(rdf.createIRI(iri), rdf.createIRI(RDF_TYPE),
                                    rdf.createIRI(FUNCTIONAL_REQUIREMENT));
                            slice.add(rdf.createIRI(iri), rdf.createIRI(DCTERMS_IDENTIFIER), rdf.createLiteral(code));
                            slice.add(rdf.createIRI(iri), rdf.createIRI(DCTERMS_TITLE), rdf.createLiteral(title));
                            return slice;
                        }));
    }

    private String exportTrig() {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        exporter.export(PROJECT, out);
        return out.toString(StandardCharsets.UTF_8);
    }

    @Test
    void exportTrigContainsTheRequirementsGraphBlock() {
        String trig = exportTrig();

        assertThat(trig).contains("<" + REQUIREMENTS_GRAPH + ">");
        assertThat(trig).contains("<" + FR_1_IRI + ">");
        assertThat(trig).contains("\"Login\"");
    }

    /**
     * A backup must not hide the graphs {@link StoreReader} leaves out for report purposes - the
     * library's binding of the content graph lives in one of them, and a restore without it would
     * no longer be bound to its content graph.
     */
    @Test
    void exportTrigContainsTheContentGraphAndTheLibraryConfiguration() {
        String trig = exportTrig();

        assertThat(trig).contains("<" + REQUIREMENTS_GRAPH + ">");
        assertThat(trig).contains("<" + VersioningGraphs.CONFIG.getIRIString() + ">");
    }

    /**
     * A dump must say which server wrote it and against which ontology versions (issue #194) -
     * a backup nobody can date or version is a backup nobody can safely restore. Asserted on the
     * whole exported document, not on {@link ExportMetadata} alone, because the envelope is
     * appended to another writer's output: the risk being covered is that the two halves together
     * stop being parseable TriG.
     */
    @Test
    void exportTrigAppendsTheExportMetadataGraphNamingTheServerVersion() throws Exception {
        String trig = exportTrig();

        Model model = Rio.parse(new ByteArrayInputStream(trig.getBytes(StandardCharsets.UTF_8)), RDFFormat.TRIG);
        Model envelope = model.filter(
                Values.iri(ExportMetadataVocabulary.SERVER_AGENT),
                Values.iri(ExportMetadataVocabulary.OWL_VERSION_INFO),
                null,
                Values.iri(ExportMetadataVocabulary.EXPORT_METADATA_GRAPH));
        assertThat(Models.objectString(envelope)).contains(ExportFixtures.TEST_VERSION);
        // The model's own graphs are untouched by the addition.
        assertThat(model.contexts()).contains(Values.iri(REQUIREMENTS_GRAPH));
    }

    /**
     * Regression test for the defect that motivated moving serialisation onto
     * {@link DatasetHandle#datasetExport()}: a literal value carrying an embedded quote and a
     * newline must still round-trip through a real TriG parser instead of breaking the grammar.
     *
     * <p>Asserts on the <em>parsed</em> literal value rather than a raw substring of the TriG
     * text: Rio is free to render such a literal as a long (triple-quoted) string, which keeps
     * the newline literal and only escapes a quote where it would clash with the closing
     * delimiter - a different, equally valid rendering than the short-string-literal escaping an
     * earlier version of this test assumed.</p>
     */
    @Test
    void exportTrigEscapesEmbeddedQuotesAndNewlinesInLiteralValues() throws Exception {
        String awkwardTitle = "Say \"hi\" then\nnew line";
        seedRequirement(FR_2_IRI, "FR-2", awkwardTitle);

        String trig = exportTrig();

        Model model = Rio.parse(new ByteArrayInputStream(trig.getBytes(StandardCharsets.UTF_8)), RDFFormat.TRIG);
        Model titleStatements = model.filter(Values.iri(FR_2_IRI), Values.iri(DCTERMS_TITLE), null);
        assertThat(Models.objectString(titleStatements)).contains(awkwardTitle);
    }

    /**
     * Regression test: {@code arkreq:usesTerm} carries no {@code sh:nodeKind} constraint, so its
     * target is RDF-legally allowed to be a blank node, and a store-first edge can and does
     * point at one. Seeded directly through the raw dataset API - the requirement domain path
     * never produces one itself - to prove the export path serialises a blank-node subject's own
     * triples instead of silently dropping them.
     */
    @Test
    void exportTrigDoesNotCrashOnABlankNodeSubjectAndSerialisesItsOwnTriples() {
        String testGraph = "https://w3id.org/arknet/id/store-exporter-test-blank-node-graph";
        String predicate = "https://w3id.org/arknet/requirements#usesTerm";
        seedBlankNodeSubjectTriple(testGraph, predicate);

        String trig = exportTrig();

        assertThat(trig).contains("<" + testGraph + ">");
        assertThat(trig).containsPattern(
                Pattern.compile("_:\\S+\\s+<" + Pattern.quote(predicate) + ">\\s+\"blank node target\"\\s*\\."));
    }

    /**
     * A dataset another lifecycle holds open cannot be read, and the export says so by throwing
     * rather than by writing a truncated dump: {@code project_export} reports such a failure as
     * "FAILED to export", and that report depends on this exception reaching it (issue #146). A
     * second lifecycle over the same {@code storageDir} reproduces a genuine RDF4J lock conflict.
     */
    @Test
    void exportOfADatasetLockedByAnotherLifecycleThrows() {
        DatasetHandle heldOpen = lifecycle.acquire(new DatasetId(PROJECT.value()));
        try {
            DatasetLifecycle competingLifecycle =
                    new DatasetLifecycleRdf4j(DatasetStoreConfig.persistentDefault(), storageDir);
            KognioRdfProjectDatasets competing = ExportFixtures.exporterOver(competingLifecycle);

            assertThatThrownBy(() -> competing.export(PROJECT, new ByteArrayOutputStream()))
                    .isInstanceOf(RuntimeException.class);
        } finally {
            heldOpen.close();
        }
    }

    /** Writes a single blank-node-subject triple straight into its own named graph. */
    private void seedBlankNodeSubjectTriple(String testGraph, String predicate) {
        RDF rdf = new SimpleRdf();
        Graph graph = rdf.createGraph();
        BlankNode subject = rdf.createBlankNode();
        graph.add(subject, rdf.createIRI(predicate), rdf.createLiteral("blank node target"));
        try (DatasetHandle handle = lifecycle.acquire(new DatasetId(PROJECT.value()))) {
            handle.transactor().inTransaction(tx -> {
                tx.add(rdf.createIRI(testGraph), graph);
                return null;
            });
        }
    }
}
