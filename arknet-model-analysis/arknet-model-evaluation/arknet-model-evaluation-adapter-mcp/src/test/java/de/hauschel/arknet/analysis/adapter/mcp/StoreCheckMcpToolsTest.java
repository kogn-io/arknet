// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package de.hauschel.arknet.analysis.adapter.mcp;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.Arrays;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.ai.mcp.annotation.McpTool;

import de.hauschel.arknet.analysis.application.port.in.ReadModelSnapshot;
import de.hauschel.arknet.analysis.application.port.in.ReadTraceabilityGraph;
import de.hauschel.arknet.analysis.domain.StoreCheckKind;
import de.hauschel.arknet.analysis.domain.TraceabilityGraph;
import io.kogn.resourceengine.kernel.DatasetKey;
import io.kogn.resourceengine.kernel.DisplayLocale;
import io.kogn.resourceengine.mcpsupport.ResolvedDataset;
import io.kogn.resourceengine.persistence.Prefixes;
import io.kogn.resourceengine.persistence.RdfNode;
import io.kogn.resourceengine.persistence.StoreSnapshot;
import io.kogn.resourceengine.persistence.Triple;

/**
 * Unit tests for {@code store_check}'s tool surface: which checks a {@code checks} argument
 * selects, and what the declared schema promises an agent.
 *
 * <p>The tool description is asserted here on purpose. Only the schema reliably reaches an agent -
 * a limit documented in a {@code CLAUDE.md} does not - so "the description names what the check
 * cannot see" is a property of the product, not of the documentation, and belongs in a test.</p>
 */
class StoreCheckMcpToolsTest {

    private static final String RESOURCE_BASE = "https://w3id.org/arknet/id/";

    @Test
    void runsEveryCheckWhenTheSelectorIsOmittedOrEmpty() {
        assertThat(StoreCheckMcpTools.select(null)).containsExactly(StoreCheckKind.values());
        assertThat(StoreCheckMcpTools.select(List.of())).containsExactly(StoreCheckKind.values());
        assertThat(StoreCheckMcpTools.select(Arrays.asList(" ", null)))
                .containsExactly(StoreCheckKind.values());
    }

    @Test
    void acceptsASelectorRegardlessOfCasingAndCollapsesARepeatedOne() {
        assertThat(StoreCheckMcpTools.select(List.of("language", "LANGUAGE")))
                .containsExactly(StoreCheckKind.LANGUAGE);
    }

    @Test
    void acceptsSeveralDistinctSelectorsInTheOrderGiven() {
        assertThat(StoreCheckMcpTools.select(List.of("role_term_duplicate", "language")))
                .containsExactly(StoreCheckKind.ROLE_TERM_DUPLICATE, StoreCheckKind.LANGUAGE);
    }

    /** Point (c) of kogn-io/arknet#512: an omitted selector runs every check, this one included. */
    @Test
    void runsEveryDeclaredCheckWhenTheSelectorIsOmitted() {
        assertThat(StoreCheckMcpTools.select(null))
                .containsExactly(StoreCheckKind.LANGUAGE, StoreCheckKind.ROLE_TERM_DUPLICATE,
                        StoreCheckKind.STEP_ACCEPTANCE, StoreCheckKind.ORPHAN);
    }

    /** kogn-io/arknet#473: ORPHAN is selectable like every other check. */
    @Test
    void acceptsOrphanAsASelector() {
        assertThat(StoreCheckMcpTools.select(List.of("orphan"))).containsExactly(StoreCheckKind.ORPHAN);
    }

    /** A silently skipped rule is worse than a rejected call: nobody notices a check that did not run. */
    @Test
    void rejectsAnUnknownSelectorAndNamesTheAllowedValues() {
        assertThatThrownBy(() -> StoreCheckMcpTools.select(List.of("orphans")))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("orphans")
                .hasMessageContaining("LANGUAGE")
                .hasMessageContaining("ROLE_TERM_DUPLICATE")
                .hasMessageContaining("STEP_ACCEPTANCE")
                .hasMessageContaining("ORPHAN");
    }

    /**
     * PR #643 review, P2-2: a selection of ORPHAN alone must not read the raw snapshot -
     * ORPHAN reads only the traceability graph (see {@link StoreCheckMcpTools} constructor
     * Javadoc), and LANGUAGE/ROLE_TERM_DUPLICATE/STEP_ACCEPTANCE are the only checks that need it.
     */
    @Test
    void doesNotReadTheRawSnapshotWhenOnlyOrphanIsSelected() {
        final AtomicBoolean snapshotRead = new AtomicBoolean(false);
        final ReadModelSnapshot snapshots = datasetKey -> {
            snapshotRead.set(true);
            return StoreSnapshot.of(RESOURCE_BASE, List.of());
        };
        final ReadTraceabilityGraph graphs =
                (datasetKey, locale) -> TraceabilityGraph.of(StoreSnapshot.of(RESOURCE_BASE, List.of()), locale);
        final StoreCheckMcpTools tools = new StoreCheckMcpTools(snapshots, graphs, TestPrefixes.domain(),
                anchor -> new ResolvedDataset(new DatasetKey("sample-project"), null, List.of()),
                DisplayLocale.DEFAULT);

        tools.storeCheck(null, List.of("ORPHAN"), null, "sample-project");

        assertThat(snapshotRead).isFalse();
    }

    /**
     * PR #645 review, P2: {@code StoreCheckMcpTools#storeCheck} now hands every check a
     * memoizing {@code Supplier<StoreSnapshot>} instead of a precomputed field, so a check that
     * needs the snapshot can never see it as {@code null} - the parametrization over every
     * declared {@link StoreCheckKind} means a future kind is exercised here automatically,
     * without a second, hand-maintained list of "which kinds need the snapshot" to keep in sync
     * with the {@code switch} in {@link StoreCheckMcpTools#storeCheck}.
     */
    @ParameterizedTest
    @EnumSource(StoreCheckKind.class)
    void readsTheSnapshotAtMostOnceWhenExactlyOneCheckIsSelected(final StoreCheckKind kind) {
        final AtomicInteger snapshotReads = new AtomicInteger();
        final ReadModelSnapshot snapshots = datasetKey -> {
            snapshotReads.incrementAndGet();
            return StoreSnapshot.of(RESOURCE_BASE, List.of());
        };
        final ReadTraceabilityGraph graphs =
                (datasetKey, locale) -> TraceabilityGraph.of(StoreSnapshot.of(RESOURCE_BASE, List.of()), locale);
        final StoreCheckMcpTools tools = new StoreCheckMcpTools(snapshots, graphs, TestPrefixes.domain(),
                anchor -> new ResolvedDataset(new DatasetKey("sample-project"), null, List.of()),
                DisplayLocale.DEFAULT);

        tools.storeCheck(null, List.of(kind.name()), null, "sample-project");

        assertThat(snapshotReads.get()).isLessThanOrEqualTo(1);
    }

    /**
     * PR #645 review, P2: proves the memoization actually caches, not merely defers - with every
     * check selected together, LANGUAGE, ROLE_TERM_DUPLICATE and STEP_ACCEPTANCE all read the
     * same {@code Supplier<StoreSnapshot>}, so the store is read exactly once, not three times.
     */
    @Test
    void readsTheSnapshotExactlyOnceWhenEveryCheckIsSelectedTogether() {
        final AtomicInteger snapshotReads = new AtomicInteger();
        final ReadModelSnapshot snapshots = datasetKey -> {
            snapshotReads.incrementAndGet();
            return StoreSnapshot.of(RESOURCE_BASE, List.of());
        };
        final ReadTraceabilityGraph graphs =
                (datasetKey, locale) -> TraceabilityGraph.of(StoreSnapshot.of(RESOURCE_BASE, List.of()), locale);
        final StoreCheckMcpTools tools = new StoreCheckMcpTools(snapshots, graphs, TestPrefixes.domain(),
                anchor -> new ResolvedDataset(new DatasetKey("sample-project"), null, List.of()),
                DisplayLocale.DEFAULT);

        tools.storeCheck(null, null, null, "sample-project");

        assertThat(snapshotReads.get()).isEqualTo(1);
    }

    /**
     * kogn-io/arknet#689: withMentions only switches the two mention lists, and leaving it out keeps
     * them - the shape every existing caller, checks=[ORPHAN] included, relies on.
     */
    @Test
    void showsTheMentionListsUnlessWithMentionsIsFalse() {
        final String id = RESOURCE_BASE;
        final StoreSnapshot model = StoreSnapshot.of(RESOURCE_BASE, List.of(
                new Triple(id + "fr-3", "http://www.w3.org/1999/02/22-rdf-syntax-ns#type",
                        new RdfNode.Resource("https://w3id.org/arknet/requirements#FunctionalRequirement")),
                literal(id + "fr-3", "http://purl.org/dc/terms/title", "Bestandsdaten"),
                literal(id + "fr-3", "http://purl.org/dc/terms/identifier", "FR-3"),
                literal(id + "fr-3", "http://purl.org/dc/terms/description", "Der Kunde sieht seine Daten ein."),
                new Triple(id + "term-9", "http://www.w3.org/1999/02/22-rdf-syntax-ns#type",
                        new RdfNode.Resource("http://www.w3.org/2004/02/skos/core#Concept")),
                literal(id + "term-9", "http://www.w3.org/2004/02/skos/core#prefLabel", "Kunde"),
                literal(id + "term-9", "http://purl.org/dc/terms/identifier", "TERM-9")));
        final StoreCheckMcpTools tools = new StoreCheckMcpTools(datasetKey -> model,
                (datasetKey, locale) -> TraceabilityGraph.of(model, locale), TestPrefixes.domain(),
                anchor -> new ResolvedDataset(new DatasetKey("sample-project"), null, List.of()),
                DisplayLocale.DEFAULT);

        final String byDefault = tools.storeCheck(null, List.of("ORPHAN"), null, "sample-project");
        final String switchedOn = tools.storeCheck(null, List.of("ORPHAN"), true, "sample-project");
        final String switchedOff = tools.storeCheck(null, List.of("ORPHAN"), false, "sample-project");

        assertThat(byDefault)
                .contains("1 unlinked mention")
                .contains("- TERM-9 Kunde (1): description: FR-3")
                .isEqualTo(switchedOn);
        assertThat(switchedOff)
                .contains("1 unlinked mention")
                .contains(StoreCheckRenderer.MENTIONS_OMITTED)
                .doesNotContain("Kunde (1)");
    }

    private static Triple literal(final String subject, final String predicate, final String lexical) {
        return new Triple(subject, predicate,
                new RdfNode.Literal(lexical, "http://www.w3.org/2001/XMLSchema#string", null));
    }

    @Test
    void declaresExactlyOneReadOnlyTool() {
        List<McpTool> tools = Arrays.stream(StoreCheckMcpTools.class.getDeclaredMethods())
                .map(method -> method.getAnnotation(McpTool.class))
                .filter(annotation -> annotation != null)
                .toList();

        assertThat(tools).singleElement().satisfies(tool -> {
            assertThat(tool.name()).isEqualTo("store_check");
            assertThat(tool.annotations().readOnlyHint()).isTrue();
        });
    }

    @Test
    void statesInItsOwnDescriptionWhatTheLanguageCheckCannotSee() {
        McpTool tool = Arrays.stream(StoreCheckMcpTools.class.getDeclaredMethods())
                .map(method -> method.getAnnotation(McpTool.class))
                .filter(annotation -> annotation != null)
                .findFirst()
                .orElseThrow();

        assertThat(tool.description())
                .contains("does NOT see")
                .contains("no language-tagged value at all")
                .contains("no maintained language set");
    }

    @Test
    void namesRoleTermDuplicateAndItsIntentInItsOwnDescription() {
        McpTool tool = Arrays.stream(StoreCheckMcpTools.class.getDeclaredMethods())
                .map(method -> method.getAnnotation(McpTool.class))
                .filter(annotation -> annotation != null)
                .findFirst()
                .orElseThrow();

        assertThat(tool.description())
                .contains("ROLE_TERM_DUPLICATE")
                .contains("never a rejection");
    }

    /**
     * The scope limit of kogn-io/arknet#317 only reaches an agent through the schema: a caller
     * that does not know extension steps are out of scope reads a clean STEP_ACCEPTANCE section as
     * "every step is covered".
     */
    @Test
    void namesStepAcceptanceAndWhatItCannotSeeInItsOwnDescription() {
        McpTool tool = Arrays.stream(StoreCheckMcpTools.class.getDeclaredMethods())
                .map(method -> method.getAnnotation(McpTool.class))
                .filter(annotation -> annotation != null)
                .findFirst()
                .orElseThrow();

        assertThat(tool.description())
                .contains("STEP_ACCEPTANCE")
                .contains("arkreq:realises")
                .contains("does NOT see")
                .contains("extension steps");
    }

    /**
     * kogn-io/arknet#473: ORPHAN's own description names what it folds in from the former
     * {@code orphan_check} tool, and that {@code orphan_check} is now a deprecated alias.
     */
    @Test
    void namesOrphanAndPointsFromTheDeprecatedAliasInItsOwnDescription() {
        McpTool tool = Arrays.stream(StoreCheckMcpTools.class.getDeclaredMethods())
                .map(method -> method.getAnnotation(McpTool.class))
                .filter(annotation -> annotation != null)
                .findFirst()
                .orElseThrow();

        assertThat(tool.description())
                .contains("ORPHAN")
                .contains("requirement no use case satisfies")
                .contains("orphan_check is a deprecated alias");
    }
}
