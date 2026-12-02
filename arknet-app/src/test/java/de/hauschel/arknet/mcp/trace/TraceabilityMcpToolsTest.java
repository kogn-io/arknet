// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package de.hauschel.arknet.mcp.trace;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.file.Path;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

import io.kogn.rdf.dataset.hosting.DatasetLifecycle;

import de.hauschel.arknet.analysis.adapter.mcp.TraceabilityMcpTools;
import de.hauschel.arknet.kernel.ProjectId;
import de.hauschel.arknet.mcp.ArknetMcpConfiguration;
import de.hauschel.arknet.mcp.SeededResources;
import de.hauschel.arknet.mcp.SubmitSeed;
import de.hauschel.arknet.prj.application.ProjectService;
import de.hauschel.arknet.prj.domain.Anchor;
import de.hauschel.arknet.prj.domain.AnchorType;

/**
 * End-to-end tests of the five traceability tools against a real kognio-rdf store
 * shared by all model contexts - proving {@link TraceabilityMcpTools} is wired into
 * {@link ArknetMcpConfiguration} and actually reads what {@code submit} wrote. Seeds data through
 * {@link SubmitSeed} over the context's own {@link DatasetLifecycle} bean (the same store {@link
 * de.hauschel.arknet.mcp.CrossBoundedContextStoreWiringTest} pins as shared), never via raw triples
 * except where a test needs a shape the write path refuses.
 */
class TraceabilityMcpToolsTest {

    /**
     * The anchor every tool call below addresses its project by. Registered per test through the
     * real {@link ProjectService}, exactly as a client would - which is also why the project's
     * {@link ProjectId} is no longer a constant here: it is minted by the registration.
     *
     * <p>These tests used to pin the project through {@code arknet.workspace.id} instead. That
     * property is gone with the rest of the derived resolution path, and
     * replacing it with a stubbed resolver would have been the weaker test: routing a real tool
     * call through the real registry is precisely the behaviour the switch-over changed.</p>
     */
    private static final String ANCHOR = "/home/dev/projects/trace-tools-test";

    @TempDir
    Path storageDir;

    private final ApplicationContextRunner contextRunner = new ApplicationContextRunner()
            .withUserConfiguration(ArknetMcpConfiguration.class);

    /**
     * {@code storageDir} is only injected after field initializers run, so the storage property is
     * appended here rather than in the {@link #contextRunner} field (mirrors
     * {@link de.hauschel.arknet.mcp.CrossBoundedContextStoreWiringTest}).
     */
    private ApplicationContextRunner runner() {
        return contextRunner.withPropertyValues(
                "arknet.rdf.storage=" + storageDir.toAbsolutePath());
    }

    /**
     * Registers the project {@link #ANCHOR} resolves to and returns its id, so the seeding calls
     * below address the very dataset the tools will read through that anchor.
     */
    private static ProjectId registerProject(final org.springframework.context.ApplicationContext context) {
        return context.getBean(ProjectService.class)
                .register("trace-tools-test", new Anchor(ANCHOR, AnchorType.PATH), null, null, null, null)
                .id();
    }

    /**
     * Same as {@link #registerProject}, but with a configured project default language - needed
     * to reproduce issue #274: a project whose default language differs from the daemon's
     * process-wide {@code DisplayLocale} bean (english unless configured, see
     * {@code ArknetMcpConfiguration#displayLocale}).
     */
    private static ProjectId registerProject(
            final org.springframework.context.ApplicationContext context, final String defaultLanguage) {
        return context.getBean(ProjectService.class)
                .register("trace-tools-test", new Anchor(ANCHOR, AnchorType.PATH), null, null, defaultLanguage, null)
                .id();
    }

    /** Submit over the very lifecycle bean the tools read from. */
    private static SubmitSeed seed(final org.springframework.context.ApplicationContext context) {
        return new SubmitSeed(context.getBean(DatasetLifecycle.class));
    }

    /** A glossary term with an English label and definition; returns its code. */
    private static String term(final SubmitSeed seed, final ProjectId project, final String label,
            final String definition) {
        return seed.create(project, "a skos:Concept ; skos:prefLabel \"" + label + "\"@en ;"
                + " skos:definition \"" + definition + "\"@en");
    }

    /** A role without description or actor; returns its code. */
    private static String role(final SubmitSeed seed, final ProjectId project, final String name) {
        return seed.create(project, "a arkact:Role ; arknet:name \"" + name + "\"@en");
    }

    /** A functional requirement with one criterion and the given extra properties; returns its code. */
    private static String requirement(final SubmitSeed seed, final ProjectId project, final String title,
            final String description, final String criterion, final String language, final String more) {
        return seed.create(project, "a arkreq:FunctionalRequirement ; dcterms:title \"" + title + "\"@" + language
                + " ; dcterms:description \"" + description + "\"@" + language
                + " ; arkreq:acceptanceCriterion [ arknet:position 1 ; arkreq:criterionText \"" + criterion + "\"@"
                + language + " ]" + more);
    }

    /**
     * A use case with one main step; {@code realises} is the code of the requirement the step
     * realises and the use case satisfies, or {@code null}. Returns its code.
     */
    private static String useCase(final SubmitSeed seed, final ProjectId project, final String title,
            final String goal, final String roleCode, final String step, final String realises) {
        String edge = realises == null ? "" : " ; arkreq:realises <" + realises + ">";
        String satisfies = realises == null ? "" : " ; oslc_rm:satisfies <" + realises + ">";
        return seed.create(project, "a arkreq:UseCase ; dcterms:title \"" + title + "\"@en ;"
                + " arkreq:goal \"" + goal + "\"@en ; arkreq:primaryRole <" + roleCode + ">" + satisfies
                + " ; arkreq:mainStep [ arknet:position 1 ; arkreq:stepText \"" + step + "\"@en" + edge + " ]");
    }

    @Test
    void traceMatrixReportsUsedTermsAndRealisingUseCasesPerRequirement() {
        runner().run(context -> {
            assertThat(context).hasNotFailed();
            ProjectId project = registerProject(context);
            SubmitSeed seed = seed(context);
            TraceabilityMcpTools tools = context.getBean(TraceabilityMcpTools.class);

            String term = term(seed, project, "Anmeldung", "The act of proving one's identity.");
            String role = role(seed, project, "Customer");

            String fr1 = requirement(seed, project, "Login", "The system shall authenticate a user.",
                    "Login succeeds with valid credentials", "en", " ; arkreq:usesTerm <" + term + ">");
            String fr2 = requirement(seed, project, "Logout", "The system shall let a user log out.",
                    "Logout succeeds", "en", "");

            useCase(seed, project, "Log in", "Customer authenticates", role, "Customer enters credentials", fr1);

            String matrix = tools.traceMatrix(null, null, ANCHOR);

            assertThat(matrix).contains("# Traceability matrix -- project " + project.value());
            assertThat(matrix).contains(fr1).contains(fr2);
            assertThat(matrix).contains("uses terms  : " + term);
            assertThat(matrix).contains("realised by : UC1");
            // FR-2 uses nothing and is realised by nothing.
            String fr2Block = matrix.substring(matrix.indexOf(fr2));
            assertThat(fr2Block).contains("uses terms  : (none)").contains("realised by : (none)");

            String withoutTerms = tools.traceMatrix(null, false, ANCHOR);
            assertThat(withoutTerms).doesNotContain("uses terms").contains("realised by : UC1")
                    .contains("left out (withTerms=false)");
            assertThat(tools.traceMatrix(null, true, ANCHOR)).isEqualTo(matrix);
        });
    }

    @Test
    void orphanCheckListsUnrealisedRequirementsAndUnusedTermsButNotTheRole() {
        runner().run(context -> {
            assertThat(context).hasNotFailed();
            ProjectId project = registerProject(context);
            SubmitSeed seed = seed(context);
            TraceabilityMcpTools tools = context.getBean(TraceabilityMcpTools.class);

            term(seed, project, "Passwort", "A secret credential.");
            String role = role(seed, project, "Customer");

            String fr1 = requirement(seed, project, "Login", "The system shall authenticate a user.",
                    "Login succeeds with valid credentials", "en", "");
            String fr2 = requirement(seed, project, "Logout", "The system shall let a user log out.",
                    "Logout succeeds", "en", "");

            useCase(seed, project, "Log in", "Customer authenticates", role, "Customer enters credentials", fr1);

            String report = tools.orphanCheck(null, ANCHOR);

            assertThat(report).startsWith("ORPHAN:");
            assertThat(report).contains("1 requirement without a satisfying or realising use case");
            assertThat(report).contains("Requirements no use case satisfies or realises:");
            assertThat(report).contains(fr2);
            assertThat(report).doesNotContain("| " + fr1 + " |");

            assertThat(report).contains("Terms never referenced:");
            assertThat(report).contains("Passwort");
            assertThat(report).doesNotContain("Customer");

            assertThat(report).contains("Deprecated: use store_check with checks=[ORPHAN]");
        });
    }

    @Test
    void impactAnalysisResolvesABareBusinessIdAndReportsTransitiveDependents() {
        runner().run(context -> {
            assertThat(context).hasNotFailed();
            ProjectId project = registerProject(context);
            SubmitSeed seed = seed(context);
            TraceabilityMcpTools tools = context.getBean(TraceabilityMcpTools.class);

            String term = term(seed, project, "Anmeldung", "The act of proving one's identity.");
            String role = role(seed, project, "Customer");

            String fr1 = requirement(seed, project, "Login", "The system shall authenticate a user.",
                    "Login succeeds with valid credentials", "en", " ; arkreq:usesTerm <" + term + ">");

            useCase(seed, project, "Log in", "Customer authenticates", role, "Customer enters credentials", fr1);

            String impact = tools.impactAnalysis(null, term, null, ANCHOR);

            assertThat(impact).contains("# Impact analysis -- project " + project.value());
            assertThat(impact).contains("target: " + term);
            assertThat(impact).contains("## Transitively affected (2)");
            assertThat(impact).contains(fr1).contains("UC1");
        });
    }

    /**
     * Same chain (term -&gt; FR-1 via usesTerm -&gt; UC1 via the step-collapsed realises hop) as
     * {@link #impactAnalysisResolvesABareBusinessIdAndReportsTransitiveDependents}, but with
     * {@code directOnly=true}: UC1 is two semantic hops from the term, so only FR-1 must be
     * reported (issue #594).
     */
    @Test
    void impactAnalysisWithDirectOnlyReportsOnlyTheDirectDependent() {
        runner().run(context -> {
            assertThat(context).hasNotFailed();
            ProjectId project = registerProject(context);
            SubmitSeed seed = seed(context);
            TraceabilityMcpTools tools = context.getBean(TraceabilityMcpTools.class);

            String term = term(seed, project, "Anmeldung", "The act of proving one's identity.");
            String role = role(seed, project, "Customer");

            String fr1 = requirement(seed, project, "Login", "The system shall authenticate a user.",
                    "Login succeeds with valid credentials", "en", " ; arkreq:usesTerm <" + term + ">");

            useCase(seed, project, "Log in", "Customer authenticates", role, "Customer enters credentials", fr1);

            String impact = tools.impactAnalysis(null, term, true, ANCHOR);

            assertThat(impact).contains("## Directly affected (1)");
            assertThat(impact).contains(fr1);
            assertThat(impact).doesNotContain("UC1");
        });
    }

    @Test
    void impactAnalysisRejectsAnUnknownBareIdWithGuidance() {
        runner().run(context -> {
            assertThat(context).hasNotFailed();
            ProjectId project = registerProject(context);
            TraceabilityMcpTools tools = context.getBean(TraceabilityMcpTools.class);

            assertThatThrownBy(() -> tools.impactAnalysis(null, "FR-999", null, ANCHOR))
                    .isInstanceOf(IllegalArgumentException.class)
                    .hasMessageContaining("No resource found");
        });
    }

    /**
     * Unlike a bare id, a CURIE with a known prefix ({@code req:FR-999}) resolves syntactically
     * via {@link de.hauschel.arknet.persistence.Prefixes#toIri} without ever checking the store, so
     * {@link de.hauschel.arknet.persistence.HandleResolver} happily hands {@code impact_analysis} an
     * IRI for a requirement that was never written. Before issue #135 this rendered a fully formed
     * "Transitively affected (0)" report instead of surfacing the unknown handle - the false
     * "nothing depends on this" this test guards against.
     */
    @Test
    void impactAnalysisReportsNotFoundForAResolvableButUnknownCurie() {
        runner().run(context -> {
            assertThat(context).hasNotFailed();
            ProjectId project = registerProject(context);
            TraceabilityMcpTools tools = context.getBean(TraceabilityMcpTools.class);

            String impact = tools.impactAnalysis(null, "req:FR-999", null, ANCHOR);

            assertThat(impact).startsWith("Resource not found (no statements): req:FR-999");
            assertThat(impact).doesNotContain("Transitively affected");
        });
    }

    @Test
    void roleUseCaseMatrixReportsTheRoleAndItsUseCaseInBothDirections() {
        runner().run(context -> {
            assertThat(context).hasNotFailed();
            ProjectId ws = registerProject(context);
            SubmitSeed seed = seed(context);
            TraceabilityMcpTools tools = context.getBean(TraceabilityMcpTools.class);

            String role = role(seed, ws, "Customer");
            useCase(seed, ws, "Log in", "Customer authenticates", role, "Customer enters credentials", null);

            String matrix = tools.roleUseCaseMatrix(null, ANCHOR);

            assertThat(matrix).contains("# Role/use-case matrix -- project " + ws.value());
            String rolesSection = matrix.substring(matrix.indexOf("## Roles"), matrix.indexOf("## Use cases"));
            assertThat(rolesSection).contains(role).contains("use cases : UC1");
            String useCasesSection = matrix.substring(matrix.indexOf("## Use cases"));
            assertThat(useCasesSection).contains("UC1").contains("roles     : " + role);
        });
    }

    @Test
    void termCooccurrenceFindsTermsNamedTogetherInRequirementAndUseCaseText() {
        runner().run(context -> {
            assertThat(context).hasNotFailed();
            ProjectId ws = registerProject(context);
            SubmitSeed seed = seed(context);
            TraceabilityMcpTools tools = context.getBean(TraceabilityMcpTools.class);

            // "Kunde" is registered both as a term (so term_cooccurrence's text matching finds
            // it) and, separately, as the role "Kunde" (so the use case below can name it as its
            // use case's primary role) - two distinct resources sharing a label, legal since
            // issue #336/ADR-37 kept the two identity spaces disjoint.
            String kunde = term(seed, ws, "Kunde", "A customer.");
            String role = role(seed, ws, "Kunde");
            String bestellung = term(seed, ws, "Bestellung", "An order.");
            term(seed, ws, "Vertrag", "A binding agreement.");

            requirement(seed, ws, "Bestandsdaten", "Der Kunde sieht seine Bestellung ein.",
                    "Die Bestandsdaten werden korrekt angezeigt", "en", "");
            useCase(seed, ws, "View order", "Kunde bestaetigt die Bestellung", role, "Kunde ruft die Bestellung auf",
                    null);

            String report = tools.termCooccurrence(null, ANCHOR);

            assertThat(report).contains("# Term co-occurrence -- project " + ws.value());
            assertThat(report).contains("## Term pairs named together in the same text (1)");
            assertThat(report).contains(kunde).contains(bestellung);
            assertThat(report).contains("2 text(s)");
        });
    }

    /**
     * Regression test for issue #274: a project whose configured default language ({@code "de"})
     * differs from the daemon's process-wide {@code DisplayLocale} bean (english unless
     * configured) must still have its unlinked-mention scan match against <em>its own</em>
     * default-language label, not the daemon's. TERM-1 carries both an {@code @de} and an
     * {@code @en} {@code skos:prefLabel} - reproducing the real-world case (arknet's own glossary,
     * TERM-15 "Business-Code"/"Business Code") that let a genuine unlinked mention slip past
     * {@code orphan_check} before this fix: the requirement's german prose names the term under
     * its german label, which only matches if the project's own default is honoured rather than
     * the daemon's.
     *
     * <p>The {@code @en} variant is seeded store-first, straight into the graph, rather than
     * through {@code submit}: since kogn-io/arknet#502 (FR-10) a glossary term is the same word under
     * every language tag, so the write gate refuses "Business Code" under an existing
     * "Business-Code" - this test still needs the pre-existing,
     * two-different-words shape to pin the regression, which a store-first term written before the
     * rule held can still legally carry.</p>
     */
    @Test
    void orphanCheckMatchesUnlinkedMentionsAgainstTheProjectsOwnDefaultLanguageNotTheDaemons() {
        runner().run(context -> {
            assertThat(context).hasNotFailed();
            ProjectId project = registerProject(context, "de");
            SubmitSeed seed = seed(context);
            TraceabilityMcpTools tools = context.getBean(TraceabilityMcpTools.class);

            String termIri = SeededResources.create(seed, project, "a skos:Concept ;"
                    + " skos:prefLabel \"Business-Code\"@de ;"
                    + " skos:definition \"Ein Business-Code ist eine kurze Kennung.\"@de");
            try (io.kogn.rdf.dataset.hosting.DatasetHandle handle = context
                    .getBean(io.kogn.rdf.dataset.hosting.DatasetLifecycle.class)
                    .acquire(new io.kogn.rdf.dataset.hosting.DatasetId(project.value()))) {
                handle.transactor().inTransaction(tx -> {
                    tx.update("INSERT DATA { GRAPH <https://w3id.org/arknet/model/content> { <"
                            + termIri + "> "
                            + "<http://www.w3.org/2004/02/skos/core#prefLabel> \"Business Code\"@en } }");
                    return null;
                });
            }

            requirement(seed, project, "Requirement anlegen",
                    "Nach dem Anlegen liefert das System einen eindeutigen Business-Code fuer das Requirement.",
                    "Ein Anlageversuch ohne Titel wird abgelehnt.", "de", "");

            String report = tools.orphanCheck(null, ANCHOR);

            assertThat(report).contains("Mentioned in text but not linked:");
            assertThat(report).contains("Business-Code (1): description: ");
        });
    }
}
