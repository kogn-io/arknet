// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package de.hauschel.arknet.mcp;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Path;
import java.util.List;
import java.util.regex.Pattern;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import de.hauschel.arknet.analysis.domain.OrphanCheck;
import de.hauschel.arknet.analysis.domain.TraceabilityGraph;
import de.hauschel.arknet.report.application.port.in.RenderStoreReport;
import io.kogn.rdf.dataset.hosting.DatasetLifecycle;
import io.kogn.resourceengine.kernel.DatasetKey;
import io.kogn.resourceengine.kernel.DisplayLocale;

/**
 * The coverage chapter of the specification and {@code store_check ORPHAN} over one real store: both
 * decide on their own which requirement no use case carries, because the store report takes nothing
 * but the mention matcher from the model evaluation, and this test keeps the two answers the same.
 */
class CoverageChapterMatchesOrphanCheckTest {

    private static final DatasetKey DATASET = new DatasetKey("coverage");
    private static final Pattern ROW = Pattern.compile("<tr><td><a [^>]*>([A-Z]+-?\\d+ [^<]+)</a>");

    /**
     * One requirement is realised by a main step, one by an extension step alone - a case the shapes admit
     * without {@code satisfies}. The other three are gaps: one left out on purpose, one that only a decision
     * names, and a quality requirement. The second use case carries no requirement.
     */
    private static final String MODEL = """
            [] a arkres:Create ; arkres:object _:role .
            _:role a arkact:Role ; arknet:name "Clerk"@en .
            [] a arkres:Create ; arkres:object _:fr1 .
            _:fr1 a arkreq:FunctionalRequirement ; dcterms:title "In the main flow"@en ;
                dcterms:description "The system shall do it."@en ;
                arkreq:acceptanceCriterion [ arknet:position 1 ; arkreq:criterionText "It is done"@en ] .
            [] a arkres:Create ; arkres:object _:fr2 .
            _:fr2 a arkreq:FunctionalRequirement ; dcterms:title "In an extension"@en ;
                dcterms:description "The system shall do it."@en ;
                arkreq:acceptanceCriterion [ arknet:position 1 ; arkreq:criterionText "It is done"@en ] .
            [] a arkres:Create ; arkres:object _:fr3 .
            _:fr3 a arkreq:FunctionalRequirement ; dcterms:title "Left out"@en ;
                dcterms:description "The system shall do it."@en ; arkreq:priority arkreq:WontHave ;
                arkreq:acceptanceCriterion [ arknet:position 1 ; arkreq:criterionText "It is done"@en ] .
            [] a arkres:Create ; arkres:object _:fr4 .
            _:fr4 a arkreq:FunctionalRequirement ; dcterms:title "Only decided"@en ;
                dcterms:description "The system shall do it."@en ;
                arkreq:acceptanceCriterion [ arknet:position 1 ; arkreq:criterionText "It is done"@en ] .
            [] a arkres:Create ; arkres:object _:nfr1 .
            _:nfr1 a arkreq:NonFunctionalRequirement ; dcterms:title "Fast answers"@en ;
                dcterms:description "The system shall be fast."@en ;
                arkreq:acceptanceCriterion [ arknet:position 1 ; arkreq:criterionText "It is done"@en ] .
            [] a arkres:Create ; arkres:object _:adr1 .
            _:adr1 a arkarch:ADR ; arknet:name "A decision"@en ; arkarch:context "A choice is open."@en ;
                arkarch:decision "The choice is made."@en ; arkarch:addressesRequirement _:fr4 .
            [] a arkres:Create ; arkres:object _:uc1 .
            _:uc1 a arkreq:UseCase ; dcterms:title "Work"@en ;
                arkreq:goal "Work is done"@en ; arkreq:primaryRole _:role ; oslc_rm:satisfies _:fr1 ;
                arkreq:mainStep [ arknet:position 1 ; arkreq:stepText "Does it"@en ; arkreq:realises _:fr1 ] ;
                arkreq:extensionStep [ arknet:position 1 ; arkreq:stepText "Something fails"@en ; arkreq:realises _:fr2 ] .
            [] a arkres:Create ; arkres:object _:uc2 .
            _:uc2 a arkreq:UseCase ; dcterms:title "Idle"@en ;
                arkreq:goal "Nothing is done"@en ; arkreq:primaryRole _:role ;
                arkreq:mainStep [ arknet:position 1 ; arkreq:stepText "Waits for work"@en ] .
            """;

    @TempDir
    Path storageDir;

    @Test
    void listsTheRequirementsOrphanCheckReportsAndTheUseCasesWithoutOne() {
        ComposedDaemon.contextRunner().withPropertyValues("arknet.rdf.storage=" + storageDir).run(context -> {
            // given
            assertThat(context).hasNotFailed();
            final DatasetLifecycle lifecycle = context.getBean(DatasetLifecycle.class);
            new SubmitSeed(lifecycle).submit(DATASET, MODEL);

            // when
            final String specification = context.getBean(RenderStoreReport.class).render(DATASET, "en")
                    .specification().get();
            final TraceabilityGraph graph = TraceabilityGraph.of(
                    StoreReaders.over(lifecycle).readSnapshot(DATASET), DisplayLocale.DEFAULT);

            // then
            final List<String> uncovered = rows(specification, "Requirements without a process");
            assertThat(uncovered).extracting(row -> row.substring(row.indexOf(' ') + 1))
                    .containsExactlyInAnyOrder("Left out", "Only decided", "Fast answers");
            assertThat(uncovered).containsExactlyInAnyOrderElementsOf(OrphanCheck.run(graph).orphanRequirements()
                    .stream().map(finding -> finding.handle() + " " + finding.label()).toList());
            assertThat(rows(specification, "Processes without a requirement")).singleElement().asString()
                    .endsWith(" Idle");
            assertThat(specification)
                    .contains(" Left out</a></td><td>Functional requirement</td><td>Won&#39;t</td>");
        });
    }

    /** The entries, "CODE Title", in the table under {@code heading}. */
    private static List<String> rows(final String specification, final String heading) {
        final int start = specification.indexOf("</span> " + heading + "</h3>");
        assertThat(start).as(heading).isPositive();
        return ROW.matcher(specification.substring(start, specification.indexOf("</table>", start))).results()
                .map(match -> match.group(1)).toList();
    }
}
