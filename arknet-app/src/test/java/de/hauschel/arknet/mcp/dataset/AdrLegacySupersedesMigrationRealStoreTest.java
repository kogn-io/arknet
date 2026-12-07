// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package de.hauschel.arknet.mcp.dataset;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;

import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import io.kogn.rdf.dataset.hosting.DatasetHandle;
import io.kogn.rdf.dataset.hosting.DatasetId;
import io.kogn.rdf.dataset.hosting.DatasetLifecycle;

import de.hauschel.arknet.kernel.DisplayLocale;
import de.hauschel.arknet.kernel.ProjectId;
import de.hauschel.arknet.mcp.SeededResources;
import de.hauschel.arknet.mcp.SubmitSeed;
import de.hauschel.arknet.persistence.ContentGraph;
import de.hauschel.arknet.persistence.MigrationBackup;
import de.hauschel.arknet.persistence.SchemaMigration;
import de.hauschel.arknet.persistence.SchemaMigrationReport;
import de.hauschel.arknet.persistence.SchemaMigrationSteps;
import de.hauschel.arknet.persistence.ShaclWriteGate;
import de.hauschel.arknet.persistence.VersionedWriteFunnel;
import de.hauschel.arknet.resource.adapter.kogniordf.KognioRdfResourceRepositoryFactory;
import de.hauschel.arknet.resource.application.port.in.SubmitResult;
import de.hauschel.arknet.resource.domain.SubmitRejectedException;

/**
 * The legacy succession edge in a store as v0.13.0 left it, migrated with the steps and the gate the
 * daemon wires: decisions written through {@code submit}, every step up to v0.13.0 recorded, and the
 * legacy {@code arkarch:supersedes} triples, which no write path produces any more, inserted raw into
 * the content graph, the one graph every read path reads. One has its {@code supersededBy}
 * counterpart and just goes; for the other the step adds the {@code supersededBy} edge on the older
 * decision first. The step leaves the older decision's status alone, so the final-state check lists
 * that it is not {@code Superseded}. That a changed resource is published with the migration comment
 * is {@code SchemaMigrationRealStoreTest}'s subject.
 */
class AdrLegacySupersedesMigrationRealStoreTest {

    private static final ProjectId PROJECT = new ProjectId("adr-legacy-supersedes-test");
    private static final DatasetId DATASET = new DatasetId(PROJECT.value());
    private static final String STEP = "0910-adr-legacy-supersedes-removed";
    private static final String SUPERSEDES = "https://w3id.org/arknet/architecture#supersedes";
    private static final String SUPERSEDED_BY = "https://w3id.org/arknet/architecture#supersededBy";
    private static final String STATUS = "https://w3id.org/arknet/architecture#status";
    private static final String DEPRECATED = "https://w3id.org/arknet/architecture#Deprecated";
    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-12-05T10:00:00Z"), ZoneOffset.UTC);

    @TempDir
    Path storageDir;

    private DatasetLifecycle lifecycle;
    private SchemaMigrationSteps steps;
    private String adr1;
    private String adr2;
    private String adr3;
    private String adr4;

    @BeforeEach
    void setUp() {
        lifecycle = KognioRdfResourceRepositoryFactory.persistentLifecycle(storageDir);
        steps = SchemaMigrationSteps.fromClasspath(getClass().getClassLoader());
        SubmitSeed seed = new SubmitSeed(lifecycle);
        SubmitResult decisions = seed.submit(PROJECT, """
                [] a arkres:Create ; arkres:object _:adr1 .
                _:adr1 a arkarch:ADR ; arknet:name "Use an embedded triple store"@en ;
                    arkarch:context "A single-user client must work without a server."@en ;
                    arkarch:decision "Use kognio-rdf behind an out-port."@en .
                [] a arkres:Create ; arkres:object _:adr2 .
                _:adr2 a arkarch:ADR ; arknet:name "Swap the store"@en ;
                    arkarch:context "The embedded store no longer covers the team case."@en ;
                    arkarch:decision "Move to a remote endpoint behind the same out-port."@en .
                [] a arkres:Create ; arkres:object _:adr3 .
                _:adr3 a arkarch:ADR ; arknet:name "Store data in files"@en ;
                    arkarch:context "An earlier storage choice."@en ;
                    arkarch:decision "Use plain files behind an out-port."@en .
                [] a arkres:Create ; arkres:object _:adr4 .
                _:adr4 a arkarch:ADR ; arknet:name "Back to the triple store"@en ;
                    arkarch:context "The file-based approach did not scale."@en ;
                    arkarch:decision "Revisit the embedded triple store."@en .
                """);
        adr1 = SeededResources.iriOf(decisions, "ADR-1");
        adr2 = SeededResources.iriOf(decisions, "ADR-2");
        adr3 = SeededResources.iriOf(decisions, "ADR-3");
        adr4 = SeededResources.iriOf(decisions, "ADR-4");
        seed.submit(PROJECT, """
                [] a arkres:Update ; arkres:object <%s> ; arkres:set [ arkarch:status arkarch:Accepted ] .
                [] a arkres:Update ; arkres:object <%s> ; arkres:set [ arkarch:status arkarch:Accepted ] .
                [] a arkres:Update ; arkres:object <%s> ; arkres:set [ arkarch:status arkarch:Accepted ] .
                """.formatted(adr1, adr2, adr3));
        seed.submit(PROJECT, """
                [] a arkres:Update ; arkres:object <%s> ;
                    arkres:set [ arkarch:status arkarch:Superseded ; arkarch:supersededBy <%s> ] .
                """.formatted(adr1, adr2));

        try (DatasetHandle handle = lifecycle.acquire(DATASET)) {
            handle.transactor().inTransaction(tx -> {
                SchemaMigration.stamp(tx, steps.retired(), CLOCK.instant());
                tx.update("INSERT DATA { GRAPH <" + ContentGraph.GRAPH_IRI + "> { <" + adr2 + "> <" + SUPERSEDES
                        + "> <" + adr1 + "> . <" + adr4 + "> <" + SUPERSEDES + "> <" + adr3 + "> } }");
                return null;
            });
        }
    }

    @AfterEach
    void tearDown() {
        lifecycle.shutDownAll();
    }

    @Test
    void everyLegacyEdgeGoesAndTheMissingSuccessorEdgeIsAdded() {
        // when
        SchemaMigrationReport report = migration().migrate(lifecycle, DATASET);

        // then
        assertThat(report.outcome()).as(report.failure()).isEqualTo(SchemaMigrationReport.Outcome.MIGRATED);
        assertThat(report.steps()).containsExactly(STEP);
        assertThat(report.changedResources()).containsExactlyInAnyOrder(adr2, adr3, adr4);
        assertThat(report.violations()).singleElement().asString()
                .startsWith("ADR-3 <" + adr3 + ">")
                .contains("status must be Superseded");
        assertThat(report.notes()).containsExactly(
                STEP + ": ADR-4 supersedes ADR-3: added ADR-3 superseded by ADR-4",
                STEP + ": removed 2 legacy supersedes edge(s)");
        assertThat(edge(adr2, SUPERSEDES, adr1)).isFalse();
        assertThat(edge(adr4, SUPERSEDES, adr3)).isFalse();
        assertThat(edge(adr1, SUPERSEDED_BY, adr2)).isTrue();
        assertThat(edge(adr3, SUPERSEDED_BY, adr4)).isTrue();
    }

    @Test
    void aDecisionGivenTwoSuccessorsIsListedAndOneUpdateRepairsIt() {
        // given - ADR-2 supersedes ADR-3 as well, besides ADR-4
        try (DatasetHandle handle = lifecycle.acquire(DATASET)) {
            handle.transactor().inTransaction(tx -> {
                tx.update("INSERT DATA { GRAPH <" + ContentGraph.GRAPH_IRI + "> { <" + adr2 + "> <" + SUPERSEDES
                        + "> <" + adr3 + "> } }");
                return null;
            });
        }
        SchemaMigrationReport report = migration().migrate(lifecycle, DATASET);
        SubmitSeed seed = new SubmitSeed(lifecycle);

        // when - a German name is a write an Accepted decision would otherwise take
        Throwable otherWrite = catchThrowable(() -> seed.submit(PROJECT, """
                [] a arkres:Update ; arkres:object <%s> ; arkres:set [ arknet:name "Einfache Dateien"@de ] .
                """.formatted(adr3)));
        seed.submit(PROJECT, """
                [] a arkres:Update ; arkres:object <%s> ;
                    arkres:set [ arkarch:status arkarch:Superseded ; arkarch:supersededBy <%s> ] .
                """.formatted(adr3, adr2));

        // then
        assertThat(report.violations()).anyMatch(line -> line.startsWith("ADR-3 <" + adr3 + ">"));
        assertThat(otherWrite).isInstanceOf(SubmitRejectedException.class)
                .hasMessageContaining("An arkarch:supersededBy edge must point at exactly one other ADR");
        assertThat(edge(adr3, SUPERSEDED_BY, adr2)).isTrue();
        assertThat(edge(adr3, SUPERSEDED_BY, adr4)).isFalse();
    }

    @Test
    void aSupersededDecisionGivenTwoSuccessorsIsRepointedToOneThatIsNotAccepted() {
        // given - the still Proposed ADR-4 supersedes the Superseded ADR-1 as well, besides ADR-2
        insertRaw("<" + adr4 + "> <" + SUPERSEDES + "> <" + adr1 + ">");
        SchemaMigrationReport report = migration().migrate(lifecycle, DATASET);

        // when - no status change, so the successor's status is not checked
        new SubmitSeed(lifecycle).submit(PROJECT, """
                [] a arkres:Update ; arkres:object <%s> ; arkres:set [ arkarch:supersededBy <%s> ] .
                """.formatted(adr1, adr4));

        // then
        assertThat(report.violations()).anyMatch(line -> line.startsWith("ADR-1 <" + adr1 + ">"));
        assertThat(edge(adr1, SUPERSEDED_BY, adr4)).isTrue();
        assertThat(edge(adr1, SUPERSEDED_BY, adr2)).isFalse();
    }

    @Test
    void aDeprecatedDecisionGivenASuccessorHasTheEdgeCleared() {
        // given - ADR-3, which ADR-4 supersedes, is Deprecated, a status that cannot move to Superseded
        try (DatasetHandle handle = lifecycle.acquire(DATASET)) {
            handle.transactor().inTransaction(tx -> {
                tx.update("DELETE { GRAPH <" + ContentGraph.GRAPH_IRI + "> { <" + adr3 + "> <" + STATUS
                        + "> ?status } } INSERT { GRAPH <" + ContentGraph.GRAPH_IRI + "> { <" + adr3 + "> <"
                        + STATUS + "> <" + DEPRECATED + "> } } WHERE { GRAPH <" + ContentGraph.GRAPH_IRI
                        + "> { <" + adr3 + "> <" + STATUS + "> ?status } }");
                return null;
            });
        }
        SchemaMigrationReport report = migration().migrate(lifecycle, DATASET);

        // when
        new SubmitSeed(lifecycle).submit(PROJECT, """
                [] a arkres:Update ; arkres:object <%s> ; arkres:clear arkarch:supersededBy .
                """.formatted(adr3));

        // then
        assertThat(report.violations()).anyMatch(line -> line.startsWith("ADR-3 <" + adr3 + ">"));
        assertThat(edge(adr3, SUPERSEDED_BY, adr4)).isFalse();
        assertThat(edge(adr3, STATUS, DEPRECATED)).isTrue();
    }

    @Test
    void aSecondRunFindsNothingDue() {
        // given
        migration().migrate(lifecycle, DATASET);

        // when
        SchemaMigrationReport second = migration().migrate(lifecycle, DATASET);

        // then
        assertThat(second.outcome()).isEqualTo(SchemaMigrationReport.Outcome.NOT_NEEDED);
    }

    private void insertRaw(final String triple) {
        try (DatasetHandle handle = lifecycle.acquire(DATASET)) {
            handle.transactor().inTransaction(tx -> {
                tx.update("INSERT DATA { GRAPH <" + ContentGraph.GRAPH_IRI + "> { " + triple + " } }");
                return null;
            });
        }
    }

    private boolean edge(final String subject, final String predicate, final String object) {
        try (DatasetHandle handle = lifecycle.acquire(DATASET)) {
            return handle.sparqlQuery().ask("ASK { GRAPH <" + ContentGraph.GRAPH_IRI + "> { <" + subject + "> <"
                    + predicate + "> <" + object + "> } }");
        }
    }

    private SchemaMigration migration() {
        ShaclWriteGate gate = gate();
        return new SchemaMigration(steps, funnel(gate), gate, new NoBackup(), CLOCK);
    }

    private ShaclWriteGate gate() {
        return KognioRdfResourceRepositoryFactory.gate(DisplayLocale.DEFAULT);
    }

    private VersionedWriteFunnel funnel(final ShaclWriteGate gate) {
        return new VersionedWriteFunnel(lifecycle, gate, ContentGraph.GRAPH_IRI,
                VersionedWriteFunnel.DEFAULT_WRITE_CONFLICT, CLOCK);
    }

    /** The backup is {@code StorageFolderBackup}'s concern; this test is about the step. */
    private static final class NoBackup implements MigrationBackup {

        @Override
        public Copy backUp(final DatasetLifecycle ignored, final DatasetId id, final List<String> dueSteps) {
            return new Copy(Path.of("backup"), 0);
        }

        @Override
        public void discardIncomplete() {
        }
    }
}
