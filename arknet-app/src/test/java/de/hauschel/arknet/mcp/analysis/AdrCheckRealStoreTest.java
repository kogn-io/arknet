// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package de.hauschel.arknet.mcp.analysis;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.nio.file.Path;
import java.util.Locale;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import io.kogn.rdf.dataset.hosting.DatasetHandle;
import io.kogn.rdf.dataset.hosting.DatasetId;
import io.kogn.rdf.dataset.hosting.DatasetLifecycle;

import de.hauschel.arknet.analysis.adapter.kogniordf.KognioRdfDecisionRecords;
import de.hauschel.arknet.analysis.adapter.mcp.AdrCheckMcpTools;
import de.hauschel.arknet.analysis.application.DecisionRecordCheckService;
import de.hauschel.arknet.kernel.DisplayLocale;
import de.hauschel.arknet.kernel.ProjectId;
import de.hauschel.arknet.mcpsupport.ResolvedProject;
import de.hauschel.arknet.mcp.DomainLabelPredicates;
import de.hauschel.arknet.persistence.LabelPredicates;
import de.hauschel.arknet.persistence.StoreReader;
import de.hauschel.arknet.resource.adapter.kogniordf.KognioRdfResourceRepositoryFactory;

/**
 * {@code adr_check} end to end over a real dataset: the model-analysis out-adapter reading the
 * decision context's published language, the check, and the rendered text, pinned byte for byte.
 *
 * <p>The fixture is written as raw triples on purpose, because it holds what no current write path
 * produces: an unrecognised status, a consequence position gap, a blank decision, the flat
 * consequence and alternative literals of the releases before kogn-io/arknet#357, a triple of the
 * parked {@code supersedes} of those releases without its {@code supersededBy} counterpart (which the
 * schema migration turns into that counterpart; the check does not read it as a link, so ADR-5 and
 * ADR-6 name each other without an edge), a
 * {@code relatedTo} edge written on one side only, a supersession pointing at an unreadable
 * successor, and fields in only one of two languages. The expected texts are the output of the
 * decision context's own check over the same fixture at the time it moved here (kogn-io/arknet#747),
 * apart from the leftover edge; a difference is a change of the tool's output, not of its location.</p>
 */
class AdrCheckRealStoreTest {

    private static final ProjectId PROJECT = new ProjectId("adr-check-real-store");
    private static final DisplayLocale DAEMON_LOCALE = new DisplayLocale(Locale.ENGLISH, Locale.ENGLISH);

    private static final String FIXTURE = """
            PREFIX arkarch: <https://w3id.org/arknet/architecture#>
            PREFIX arknet: <https://w3id.org/arknet/core#>
            PREFIX dct: <http://purl.org/dc/terms/>
            PREFIX xsd: <http://www.w3.org/2001/XMLSchema#>
            PREFIX id: <https://w3id.org/arknet/id/>
            INSERT DATA { GRAPH <https://w3id.org/arknet/model/content> {
              id:adr-1 a arkarch:ADR ; dct:identifier "ADR-1" ; arkarch:status arkarch:Accepted ;
                arknet:name "Store the ADR export under docs"@en , "ADR-Export unter docs ablegen"@de ;
                arkarch:context "Raised in #12, see ADR-2."@en , "Aufgekommen in #12, siehe ADR-2."@de ;
                arkarch:decision "Serve on localhost:8080, currently by hand."@en , "Auf localhost:8080, derzeit von Hand."@de ;
                arkarch:decisionDate "2026-08-24"^^xsd:date ;
                arkarch:addressesRequirement id:fr-1 ;
                arkarch:consequence id:adr-1-c1 , id:adr-1-c2 ;
                arkarch:consideredOption id:adr-1-o1 , id:adr-1-o2 .
              id:adr-1-c1 a arkarch:Consequence ; arknet:position 1 ; arkarch:consequenceType arkarch:Positive ;
                arkarch:statement "One truth so far."@en , "Eine Wahrheit bisher."@de .
              id:adr-1-c2 a arkarch:Consequence ; arknet:position 2 ; arkarch:consequenceType arkarch:Negative ;
                arkarch:statement "Port 4711 is fixed."@en .
              id:adr-1-o1 a arkarch:ConsideredOption ; arknet:position 1 ; arkarch:outcome arkarch:OptionRejected ;
                arknet:name "Keep files"@en ; arkarch:rationale "Two truths, ADR-5"@en .
              id:adr-1-o2 a arkarch:ConsideredOption ; arknet:position 2 ; arkarch:outcome arkarch:Chosen ;
                arknet:name "Store"@en , "Store"@de ; arkarch:rationale "One truth"@en , "Eine Wahrheit"@de .
              id:adr-2 a arkarch:ADR ; dct:identifier "ADR-2" ; arkarch:status arkarch:Proposed ;
                arknet:name "Proposed thing"@en ; arkarch:context "Context of ADR-3 and ADR-099"@en ;
                arkarch:decision "Not yet decided"@en ; arkarch:decisionDate "2026-09-01"^^xsd:date ;
                arkarch:relatedTo id:adr-1 ;
                arkarch:consideredOption id:adr-2-o1 .
              id:adr-2-o1 a arkarch:ConsideredOption ; arknet:position 1 ; arkarch:outcome arkarch:OptionRejected ;
                arknet:name "Nothing"@en ; arkarch:rationale "No"@en .
              id:adr-3 a arkarch:ADR ; dct:identifier "ADR-3" ; arkarch:status arkarch:Superseded ;
                arkarch:supersededBy id:adr-4 ; arkarch:affectsContext id:bc-1 ;
                arknet:name "Old way"@de ; arkarch:context "Replaced by ADR-4"@de ; arkarch:decision "Do it, ADR-1"@de ;
                arkarch:consideredOption id:adr-3-o1 .
              id:adr-3-o1 a arkarch:ConsideredOption ; arknet:position 1 ; arkarch:outcome arkarch:OptionRejected ;
                arknet:name "Only"@de ; arkarch:rationale "Nothing chosen"@de .
              id:adr-4 a arkarch:ADR ; dct:identifier "ADR-4" ; arkarch:status arkarch:Unknown ;
                arknet:name "Unreadable"@en ; arkarch:context "c"@en ; arkarch:decision "d"@en .
              id:adr-5 a arkarch:ADR ; dct:identifier "ADR-5" ; arkarch:status arkarch:Accepted ;
                arknet:name "Legacy record"@en ; arkarch:context "Followed by ADR-6"@en ;
                arkarch:decision "Legacy, ADR-6 heute"@en ; arkarch:adrConsequences "Flat consequence currently"@en ;
                arkarch:adrAlternatives "Flat alternative at 10.0.0.1"@en ; arkarch:affectsContext id:bc-1 .
              id:adr-6 a arkarch:ADR ; dct:identifier "ADR-6" ; arkarch:status arkarch:Accepted ;
                arkarch:supersedes id:adr-5 ;
                arknet:name "Store the ADR export under docs/"@en ; arkarch:context "Dup of ADR-1"@en ;
                arkarch:decision "Same as ADR-5"@en .
              id:adr-7 a arkarch:ADR ; dct:identifier "ADR-7" ; arkarch:status arkarch:Accepted ;
                arknet:name "Gap"@en ; arkarch:context "c"@en ; arkarch:decision "d"@en ;
                arkarch:consequence id:adr-7-c1 , id:adr-7-c3 .
              id:adr-7-c1 a arkarch:Consequence ; arknet:position 1 ; arkarch:consequenceType arkarch:Positive ; arkarch:statement "a"@en .
              id:adr-7-c3 a arkarch:Consequence ; arknet:position 3 ; arkarch:consequenceType arkarch:Positive ; arkarch:statement "b"@en .
              id:adr-8 a arkarch:ADR ; dct:identifier "ADR-8" ; arkarch:status arkarch:Accepted ;
                arknet:name "Proposed thing again"@en ; arkarch:context "c ADR-9"@en ; arkarch:decision "   "@en .
              id:adr-9 a arkarch:ADR ; dct:identifier "ADR-9" ; arkarch:status arkarch:Deprecated ;
                arknet:name "Deprecated proposed thing"@en ; arkarch:context "ctx ADR-2 and ADR-3"@en ; arkarch:decision "dec"@en ;
                arkarch:relatedTo id:adr-2 .
            } }
            """;

    private static final String EXPECTED_GERMAN =
                """
                adr_check: 6 decisions checked, 22 fact(s), 10 suspicion(s).
                (3 decisions skipped - see server logs)
                - ADR-4: unrecognised or missing arkarch:status
                - ADR-7: consequence positions do not run 1..2
                - ADR-8: no non-blank name, context and decision in the language variant read

                Facts (decidable as stated):
                - ADR-1: names a decision it has no supersedes/supersededBy/relatedTo edge to (considered option 1 rationale: ADR-5)
                - ADR-2: decisionDate set while the decision is PROPOSED
                - ADR-2: no consequence recorded
                - ADR-2: neither addressesRequirement nor affectsContext
                - ADR-2: names a decision this project does not hold (context: ADR-099)
                - ADR-2: names a decision it has no supersedes/supersededBy/relatedTo edge to (context: ADR-3)
                - ADR-3: no consequence recorded
                - ADR-3: an option was never chosen, though the decision was taken
                - ADR-3: names a decision this project does not hold (context: ADR-4)
                - ADR-3: names a decision it has no supersedes/supersededBy/relatedTo edge to (decision: ADR-1)
                - ADR-5: an option was never chosen, though the decision was taken
                - ADR-5: names a decision it has no supersedes/supersededBy/relatedTo edge to (context: ADR-6)
                - ADR-5: names a decision it has no supersedes/supersededBy/relatedTo edge to (decision: ADR-6)
                - ADR-6: no consequence recorded
                - ADR-6: no considered option recorded
                - ADR-6: neither addressesRequirement nor affectsContext
                - ADR-6: names a decision it has no supersedes/supersededBy/relatedTo edge to (context: ADR-1)
                - ADR-6: names a decision it has no supersedes/supersededBy/relatedTo edge to (decision: ADR-5)
                - ADR-9: no consequence recorded
                - ADR-9: no considered option recorded
                - ADR-9: neither addressesRequirement nor affectsContext
                - ADR-9: names a decision it has no supersedes/supersededBy/relatedTo edge to (context: ADR-3)

                Suspicions (worth a look, a reader decides):
                - ADR-1: tracker reference (context: #12)
                - ADR-1: address or port literal (consequence 2: Port 4711)
                - ADR-1: address or port literal (decision: localhost:8080)
                - ADR-1: status prose - true when written, silently false later (consequence 1: bisher)
                - ADR-1: status prose - true when written, silently false later (decision: derzeit)
                - ADR-2: status prose - true when written, silently false later (decision: Not yet)
                - ADR-5: address or port literal (considered option 1 rationale: 10.0.0.1)
                - ADR-5: status prose - true when written, silently false later (consequence 1: currently)
                - ADR-5: status prose - true when written, silently false later (decision: heute)
                - ADR-9: near-identical title to another decision (ADR-2)

                Not checked here - these need a reader:
                - whether a record carries more than one decision - the independence test
                - whether two records contradict one another
                - whether a consequence is substantial or merely dutiful
                - whether the other language variant carries the same pattern - this run read one""";

    private static final String EXPECTED_ENGLISH =
                """
                adr_check: 6 decisions checked, 22 fact(s), 11 suspicion(s).
                (3 decisions skipped - see server logs)
                - ADR-4: unrecognised or missing arkarch:status
                - ADR-7: consequence positions do not run 1..2
                - ADR-8: no non-blank name, context and decision in the language variant read

                Facts (decidable as stated):
                - ADR-1: names a decision it has no supersedes/supersededBy/relatedTo edge to (considered option 1 rationale: ADR-5)
                - ADR-2: decisionDate set while the decision is PROPOSED
                - ADR-2: no consequence recorded
                - ADR-2: neither addressesRequirement nor affectsContext
                - ADR-2: names a decision this project does not hold (context: ADR-099)
                - ADR-2: names a decision it has no supersedes/supersededBy/relatedTo edge to (context: ADR-3)
                - ADR-3: no consequence recorded
                - ADR-3: an option was never chosen, though the decision was taken
                - ADR-3: names a decision this project does not hold (context: ADR-4)
                - ADR-3: names a decision it has no supersedes/supersededBy/relatedTo edge to (decision: ADR-1)
                - ADR-5: an option was never chosen, though the decision was taken
                - ADR-5: names a decision it has no supersedes/supersededBy/relatedTo edge to (context: ADR-6)
                - ADR-5: names a decision it has no supersedes/supersededBy/relatedTo edge to (decision: ADR-6)
                - ADR-6: no consequence recorded
                - ADR-6: no considered option recorded
                - ADR-6: neither addressesRequirement nor affectsContext
                - ADR-6: names a decision it has no supersedes/supersededBy/relatedTo edge to (context: ADR-1)
                - ADR-6: names a decision it has no supersedes/supersededBy/relatedTo edge to (decision: ADR-5)
                - ADR-9: no consequence recorded
                - ADR-9: no considered option recorded
                - ADR-9: neither addressesRequirement nor affectsContext
                - ADR-9: names a decision it has no supersedes/supersededBy/relatedTo edge to (context: ADR-3)

                Suspicions (worth a look, a reader decides):
                - ADR-1: tracker reference (context: #12)
                - ADR-1: address or port literal (consequence 2: Port 4711)
                - ADR-1: address or port literal (decision: localhost:8080)
                - ADR-1: status prose - true when written, silently false later (consequence 1: so far)
                - ADR-1: status prose - true when written, silently false later (decision: currently)
                - ADR-2: status prose - true when written, silently false later (decision: Not yet)
                - ADR-5: address or port literal (considered option 1 rationale: 10.0.0.1)
                - ADR-5: status prose - true when written, silently false later (consequence 1: currently)
                - ADR-5: status prose - true when written, silently false later (decision: heute)
                - ADR-6: near-identical title to another decision (ADR-1)
                - ADR-9: near-identical title to another decision (ADR-2)

                Not checked here - these need a reader:
                - whether a record carries more than one decision - the independence test
                - whether two records contradict one another
                - whether a consequence is substantial or merely dutiful
                - whether the other language variant carries the same pattern - this run read one""";

    @TempDir
    Path storageDir;

    private DatasetLifecycle lifecycle;
    private AdrCheckMcpTools tool;

    @BeforeEach
    void setUp() {
        lifecycle = KognioRdfResourceRepositoryFactory.persistentLifecycle(storageDir);
        try (DatasetHandle handle = lifecycle.acquire(new DatasetId(PROJECT.value()))) {
            handle.transactor().inTransaction(tx -> {
                tx.update(FIXTURE);
                return null;
            });
        }
        tool = new AdrCheckMcpTools(
                new DecisionRecordCheckService(new KognioRdfDecisionRecords(new StoreReader(lifecycle,
                    LabelPredicates.generic().with(DomainLabelPredicates.iris())))),
                anchor -> new ResolvedProject(PROJECT, "de"), DAEMON_LOCALE);
    }

    @AfterEach
    void tearDown() {
        lifecycle.shutDown(new DatasetId(PROJECT.value()));
    }

    @Test
    void readsTheProjectDefaultLanguageWhenTheCallerNamesNone() {
        assertEquals(EXPECTED_GERMAN, tool.check(null, null, "anchor"));
    }

    @Test
    void readsTheLanguageTheCallerNames() {
        assertEquals(EXPECTED_ENGLISH, tool.check(null, "en", "anchor"));
    }
}
