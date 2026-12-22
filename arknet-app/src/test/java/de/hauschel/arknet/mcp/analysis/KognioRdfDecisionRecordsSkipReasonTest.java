// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package de.hauschel.arknet.mcp.analysis;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Path;
import java.util.List;
import java.util.Locale;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import io.kogn.rdf.dataset.hosting.DatasetHandle;
import io.kogn.rdf.dataset.hosting.DatasetId;
import io.kogn.rdf.dataset.hosting.DatasetLifecycle;

import de.hauschel.arknet.analysis.adapter.kogniordf.KognioRdfDecisionRecords;
import de.hauschel.arknet.analysis.domain.DecisionCorpus;
import de.hauschel.arknet.analysis.domain.SkippedDecision;
import de.hauschel.arknet.kernel.DisplayLocale;
import de.hauschel.arknet.kernel.ProjectId;
import de.hauschel.arknet.mcp.DomainLabelPredicates;
import de.hauschel.arknet.persistence.LabelPredicates;
import de.hauschel.arknet.persistence.StoreReader;
import de.hauschel.arknet.resource.adapter.kogniordf.KognioRdfResourceRepositoryFactory;

/**
 * Pins one case per way the reader behind {@code adr_check} leaves a decision out: the reason it
 * hands to the tool is the text the tool's skip note shows, so each case is the note's claim for
 * that cause.
 */
class KognioRdfDecisionRecordsSkipReasonTest {

    private static final ProjectId PROJECT = new ProjectId("decision-skip-reasons");
    private static final DisplayLocale LOCALE = new DisplayLocale(Locale.ENGLISH, Locale.ENGLISH);

    private static final String PREFIXES = """
            PREFIX arkarch: <https://w3id.org/arknet/architecture#>
            PREFIX arknet: <https://w3id.org/arknet/core#>
            PREFIX dct: <http://purl.org/dc/terms/>
            PREFIX id: <https://w3id.org/arknet/id/>
            """;

    private static final String VALID_TEXT =
            "arknet:name \"N\"@en ; arkarch:context \"c\"@en ; arkarch:decision \"d\"@en";

    @TempDir
    Path storageDir;

    private DatasetLifecycle lifecycle;

    @BeforeEach
    void setUp() {
        lifecycle = KognioRdfResourceRepositoryFactory.persistentLifecycle(storageDir);
    }

    @AfterEach
    void tearDown() {
        lifecycle.shutDown(new DatasetId(PROJECT.value()));
    }

    @Test
    void namesABlankNodeRecord() {
        assertSkipped("[] a arkarch:ADR ; dct:identifier \"ADR-1\" ; arkarch:status arkarch:Accepted ; "
                + VALID_TEXT + " .", "recorded on a blank node, not on an IRI");
    }

    @Test
    void namesAnUnrecognisedStatus() {
        assertSkipped(adr("arkarch:status arkarch:Unknown", VALID_TEXT), "unrecognised or missing arkarch:status");
    }

    @Test
    void namesAMissingStatus() {
        assertSkipped(adr(VALID_TEXT), "unrecognised or missing arkarch:status");
    }

    @Test
    void namesAMissingDecisionText() {
        assertSkipped(adr(accepted(), "arknet:name \"N\"@en ; arkarch:context \"c\"@en"),
                "no non-blank name, context and decision in the language variant read");
    }

    @Test
    void namesAnUnreadablePosition() {
        assertSkipped(adr(accepted(), VALID_TEXT, "arkarch:consequence id:c1")
                + consequence("id:c1", "\"one\""), "a consequence or considered option has a position that is not an integer");
    }

    @Test
    void namesConsequencePositionsThatDoNotRunFromOne() {
        assertSkipped(adr(accepted(), VALID_TEXT, "arkarch:consequence id:c1")
                + consequence("id:c1", "2"), "consequence positions do not run 1..1");
    }

    @Test
    void namesConsideredOptionPositionsThatDoNotRunFromOne() {
        assertSkipped(adr(accepted(), VALID_TEXT, "arkarch:consideredOption id:o1")
                + option("id:o1", "2", "arkarch:OptionRejected", "\"n\"@en", "\"r\"@en"),
                "considered option positions do not run 1..1");
    }

    @Test
    void namesMoreThanOneChosenOption() {
        assertSkipped(adr(accepted(), VALID_TEXT, "arkarch:consideredOption id:o1 , id:o2")
                + option("id:o1", "1", "arkarch:Chosen", "\"n\"@en", "\"r\"@en")
                + option("id:o2", "2", "arkarch:Chosen", "\"n\"@en", "\"r\"@en"),
                "more than one considered option is chosen");
    }

    @Test
    void namesAConsideredOptionWithABlankName() {
        assertSkipped(adr(accepted(), VALID_TEXT, "arkarch:consideredOption id:o1")
                + option("id:o1", "1", "arkarch:OptionRejected", "\" \"@en", "\"r\"@en"),
                "a considered option with a blank name or rationale");
    }

    @Test
    void namesASupersededByEdgeToItself() {
        assertSkipped(adr(accepted(), VALID_TEXT, "arkarch:supersededBy id:dr-1"),
                "supersededBy names the record itself");
    }

    @Test
    void namesARelatedToEdgeToItself() {
        assertSkipped(adr(accepted(), VALID_TEXT, "arkarch:relatedTo id:dr-1"),
                "relatedTo names the record itself");
    }

    @Test
    void namesASupersededStatusWithoutASupersededByEdge() {
        assertSkipped(adr("arkarch:status arkarch:Superseded", VALID_TEXT),
                "status arkarch:Superseded without a supersededBy edge");
    }

    @Test
    void namesASupersededByEdgeWithoutTheSupersededStatus() {
        assertSkipped(adr(accepted(), VALID_TEXT, "arkarch:supersededBy id:dr-2")
                + "id:dr-2 a arkarch:ADR ; dct:identifier \"ADR-2\" ; " + accepted() + " ; " + VALID_TEXT + " .\n",
                "supersededBy set on status arkarch:Accepted - only arkarch:Superseded carries it");
    }

    private static String accepted() {
        return "arkarch:status arkarch:Accepted";
    }

    /** The record {@code ADR-1} on {@code id:dr-1}, one clause per argument. */
    private static String adr(final String... clauses) {
        return "id:dr-1 a arkarch:ADR ; dct:identifier \"ADR-1\" ; " + String.join(" ; ", clauses) + " .\n";
    }

    private static String consequence(final String subject, final String position) {
        return subject + " arknet:position " + position
                + " ; arkarch:consequenceType arkarch:Positive ; arkarch:statement \"s\"@en .\n";
    }

    private static String option(final String subject, final String position, final String outcome,
            final String name, final String rationale) {
        return subject + " arknet:position " + position + " ; arkarch:outcome " + outcome + " ; arknet:name " + name
                + " ; arkarch:rationale " + rationale + " .\n";
    }

    /** Reads a store holding exactly {@code triples} and expects the one record {@code ADR-1} left out. */
    private void assertSkipped(final String triples, final String reasonStart) {
        try (DatasetHandle handle = lifecycle.acquire(new DatasetId(PROJECT.value()))) {
            handle.transactor().inTransaction(tx -> {
                tx.update(PREFIXES + "INSERT DATA { GRAPH <https://w3id.org/arknet/model/content> {\n" + triples
                        + "} }");
                return null;
            });
        }

        final DecisionCorpus corpus = new KognioRdfDecisionRecords(new StoreReader(lifecycle,
                    LabelPredicates.generic().with(DomainLabelPredicates.iris()))).read(PROJECT, LOCALE);

        final List<SkippedDecision> skipped = corpus.skipped().stream()
                .filter(decision -> decision.code().equals("ADR-1"))
                .toList();
        assertThat(skipped).hasSize(1);
        assertThat(skipped.get(0).reason()).startsWith(reasonStart);
        assertThat(corpus.records()).extracting(record -> record.code()).doesNotContain("ADR-1");
    }
}
