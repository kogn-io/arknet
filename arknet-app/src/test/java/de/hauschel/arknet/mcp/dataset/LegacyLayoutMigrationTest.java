// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package de.hauschel.arknet.mcp.dataset;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import de.hauschel.arknet.kernel.DisplayLocale;
import de.hauschel.arknet.kernel.ProjectId;
import de.hauschel.arknet.mcp.ArknetMcpConfiguration;
import de.hauschel.arknet.mcp.SubmitSeed;
import de.hauschel.arknet.analysis.adapter.mcp.StoreCheckMcpTools;
import de.hauschel.arknet.analysis.adapter.mcp.TraceabilityMcpTools;
import de.hauschel.arknet.persistence.ContentGraph;
import de.hauschel.arknet.persistence.SchemaMigration;
import de.hauschel.arknet.persistence.SchemaMigrationReport;
import de.hauschel.arknet.persistence.SchemaMigrationStep;
import de.hauschel.arknet.persistence.SchemaMigrationSteps;
import de.hauschel.arknet.persistence.StorageFolderBackup;
import de.hauschel.arknet.persistence.VersionedWriteFunnel;
import de.hauschel.arknet.prj.application.ProjectService;
import de.hauschel.arknet.prj.domain.Anchor;
import de.hauschel.arknet.prj.domain.AnchorType;
import de.hauschel.arknet.report.adapter.mcp.StoreReportTools;
import de.hauschel.arknet.resource.adapter.kogniordf.KognioRdfResourceRepositoryFactory;
import de.hauschel.arknet.resource.adapter.mcp.ResourceReadMcpTools;
import de.hauschel.arknet.resource.application.ReadService;
import de.hauschel.arknet.resource.application.port.in.ListedResource;
import de.hauschel.arknet.resource.application.port.in.RenderedField;
import de.hauschel.arknet.resource.application.port.in.RenderedResource;
import de.hauschel.arknet.resource.application.port.in.RenderedValue;
import de.hauschel.arknet.resource.application.port.in.ResourceReading;
import de.hauschel.arknet.resource.domain.SubmitRejectedException;
import io.kogn.rdf.dataset.hosting.DatasetHandle;
import io.kogn.rdf.dataset.hosting.DatasetId;
import io.kogn.rdf.dataset.hosting.DatasetLifecycle;
import io.kogn.rdf.terms.IRI;
import io.kogn.rdf.terms.Literal;
import io.kogn.rdf.terms.vocab.VocabRdf;
import io.kogn.rdf.versioning.PublishState;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.function.Consumer;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.ApplicationContext;

/**
 * Step {@code 0000-legacy-layout} of the schema migration against the real store under a
 * {@link TempDir}: a model with every resource type and every child kind is written through
 * {@code submit}, rewritten into the earlier layout by {@link LegacyLayoutFixture}, and then migrated
 * by {@link LegacyLayoutRun} - step 0000, with step {@code 0900-vocabulary-renames} where the end
 * state is read in the current vocabulary. The migrated store is read and written through the generic
 * read path and {@code submit} over the unguarded lifecycle.
 *
 * <p>The migration never runs every step the daemon's classpath names: the steps between 0000 and
 * 0900 belong to components that retire them. Where a promise concerns what a daemon tool shows,
 * the dataset is first migrated by 0000 and 0900 and then recorded as having run every other step
 * the classpath index names, running or retired ({@link #migrateForTheDaemon}) - the state a dataset
 * migrated by an earlier daemon has, so the daemon opens it without a migration of its own.</p>
 */
class LegacyLayoutMigrationTest {

    private static final ProjectId PROJECT = new ProjectId("legacy-migration");
    private static final DatasetId DATASET = new DatasetId(PROJECT.value());
    private static final String EN = "en";
    private static final DisplayLocale ENGLISH = new DisplayLocale(Locale.ENGLISH, Locale.ENGLISH);
    private static final String GERMAN_TITLE = "Kunde gibt eine Bestellung auf";
    /** The datatype suffix N-Triples gives a plain, untagged literal. */
    private static final String XSD_STRING = "^^<http://www.w3.org/2001/XMLSchema#string>";
    private static final String REQ = "https://w3id.org/arknet/requirements#";
    /** The codes of the model {@link LegacyLayoutFixture#writeModel} writes, the relationship has none. */
    private static final List<String> CODES = List.of("FR-1", "NFR-1", "TCON-1", "UC1", "UC2", "TERM-1", "TERM-2",
            "BC-1", "BC-2", "ADR-1", "ACTOR-1", "ROLE-1");
    /** A child IRI's opaque id, which step 0000 mints anew: {@code #<kind>-<id>}. */
    private static final String CHILD_ID = "(#[A-Za-z]+)-[A-Za-z0-9-]+";

    @TempDir
    Path storageDir;

    private final ApplicationContextRunner contextRunner = new ApplicationContextRunner()
            .withUserConfiguration(ArknetMcpConfiguration.class);

    /** What the read path showed before the store was rewritten into the earlier layout. */
    private record Model(Map<String, String> byCode, String requirementIri, String untaggedUseCaseIri) {
    }

    @Test
    void everyResourceReadsTheSameContentAfterTheMigrationAsBefore() {
        Model before = legacyStore();

        withRaw(raw -> {
            migrate(raw, vocabularyRenames());
            Map<String, String> after = readAll(raw);
            assertThat(after.keySet()).isEqualTo(before.byCode().keySet());
            before.byCode().forEach((code, resource) -> {
                if (!code.equals("UC2")) {
                    assertThat(after.get(code)).as(code).isEqualTo(resource);
                }
            });
            assertThat(found(raw, "FR-1", "de").label()).hasValueSatisfying(
                    title -> assertThat(title.text()).isEqualTo(GERMAN_TITLE));
        });
    }

    @Test
    void noOldGraphIsLeftAndTheGuardHandsTheDatasetOut() {
        legacyStore();
        migrateForTheDaemon();

        inDaemon(context -> {
            try (DatasetHandle handle = context.getBean(DatasetLifecycle.class).acquire(DATASET)) {
                assertThat(holdsLegacyLayout(handle)).isFalse();
            }
        });
    }

    @Test
    void everyResourceIsPublishedExactlyOnceAndTakesARegularUpdate() {
        legacyStore();

        withRaw(raw -> {
            migrate(raw, vocabularyRenames());
            VersionedWriteFunnel funnel = funnel(raw);
            List<String> resources = resourceIris(raw);
            assertThat(resources).hasSize(13);
            for (String resource : resources) {
                assertThat(funnel.history(DATASET, resource)).as(resource).hasSize(1);
                assertThat(funnel.publishState(DATASET, resource)).as(resource)
                        .isEqualTo(PublishState.PUBLISHED_UNCHANGED);
            }

            new SubmitSeed(raw).submit(PROJECT, "[] a arkres:AddTo ; arkres:object <FR-1> ;"
                    + " arkres:field arkreq:usesTerm ; arkres:value <TERM-2> .\n");

            RenderedResource linked = found(raw, "FR-1", EN);
            assertThat(values(linked, REQ + "usesTerm")).hasSize(2);
            assertThat(funnel.history(DATASET, linked.iri())).hasSize(2);
        });
    }

    @Test
    void aCodeDeletedUnderTheEarlierLayoutIsNotHandedOutAgain() {
        legacyStore();

        withRaw(raw -> {
            migrate(raw, vocabularyRenames());

            String next = new SubmitSeed(raw).create(PROJECT, "a arkreq:FunctionalRequirement ;"
                    + " dcterms:title \"Another\"@en ; dcterms:description \"Another requirement.\"@en ;"
                    + " arkreq:acceptanceCriterion [ arknet:position 1 ; arkreq:criterionText \"It exists\"@en ]");

            assertThat(next).isEqualTo("FR-4");
        });
    }

    /**
     * Issue #596, review round 1 of PR #738: a code the migration retained for a resource deleted
     * under the earlier layout answers with a deletion record in {@code resource_get} and
     * {@code resource_history} - deleted, content not recorded - instead of "No resource found".
     */
    @Test
    void aCodeDeletedUnderTheEarlierLayoutAnswersWithADeletionRecord() throws Exception {
        legacyStore();
        migrateForTheDaemon();
        Path anchor = Files.createDirectories(storageDir.resolve("anchor"));

        contextRunner.withPropertyValues("arknet.rdf.storage=" + storageDir).run(context -> {
            assertThat(context).hasNotFailed();
            context.getBean(ProjectService.class).adopt(PROJECT, "Legacy migration",
                    new Anchor(anchor.toString(), AnchorType.PATH));
            ResourceReadMcpTools tools = context.getBean(ResourceReadMcpTools.class);

            String get = tools.resourceGet(null, "FR-3", null, null, anchor.toString());
            String history = tools.resourceHistory(null, "FR-3", null, anchor.toString());

            for (String result : List.of(get, history)) {
                assertThat(result).contains("DELETED\n").contains("FR-3 stays taken")
                        .contains("deleted before versioning").contains("content is not recorded")
                        .doesNotContain("deleted at ").doesNotContain("## Last version")
                        .doesNotContain("NOT FOUND");
            }
            assertThat(tools.resourceGet(null, "FR-99", null, null, anchor.toString()))
                    .startsWith("# FR-99 NOT FOUND\n");
        });
    }

    /** Issue #675's case: a use case with untagged legacy literals takes an edge-only change. */
    @Test
    void aLegacyUseCaseWithUntaggedLiteralsTakesAnEdgeOnlyChange() {
        legacyStore();

        withRaw(raw -> {
            migrate(raw, vocabularyRenames());

            new SubmitSeed(raw).submit(PROJECT, "[] a arkres:AddTo ; arkres:object <UC2> ;"
                    + " arkres:field arkreq:usesTerm ; arkres:value <TERM-2> .\n");

            RenderedResource linked = found(raw, "UC2", EN);
            assertThat(linked.label()).hasValueSatisfying(title -> assertThat(title.text()).isEqualTo("Cancel order"));
            assertThat(values(linked, REQ + "usesTerm")).hasSize(1);
        });
    }

    @Test
    void aBlankNodeEdgeIsDroppedAndListedInTheReport() {
        Model before = legacyStore();

        withRaw(raw -> {
            LegacyLayoutRun run = migrate(raw);
            LegacyLayoutMigrationReport report = run.moved();

            assertThat(run.outcome()).isEqualTo(SchemaMigrationReport.Outcome.MIGRATED);
            assertThat(report.droppedEdges()).singleElement().satisfies(edge -> {
                assertThat(edge.subject()).isEqualTo(before.requirementIri());
                assertThat(edge.code()).isEqualTo("FR-1");
                assertThat(edge.property()).isEqualTo(REQ + "usesTerm");
                assertThat(edge.reason()).isEqualTo(LegacyLayoutMigrationReport.DropReason.BLANK_NODE);
            });
            assertThat(report.retainedCodes()).containsExactly("FR-3");
            assertThat(report.resourcesByType()).containsEntry("requirement", 2).containsEntry("use case", 2)
                    .containsEntry("glossary term", 2).containsEntry("bounded context", 2)
                    .containsEntry("context relationship", 1).containsEntry("architecture decision", 1)
                    .containsEntry("actor", 1).containsEntry("role", 1).containsEntry("constraint", 1);
            assertThat(report.droppedSubjects()).anySatisfy(subject -> assertThat(subject).startsWith("_:"))
                    .anySatisfy(subject -> assertThat(subject).contains("model/glossary"));
        });
    }

    /**
     * Step 0 is a step of the schema migration like any other: a v0.12.0 store and a later step run
     * in one start, with one backup, one report naming both and one history entry per resource; the
     * later step sees what step 0 moved; a second start does nothing.
     */
    @Test
    void stepZeroAndALaterStepRunInOneStartWithOneBackupAndOneReport() {
        legacyStore();

        withRaw(raw -> {
            LegacyLayoutRun run = migrate(raw, new FixtureCountingStep());

            assertThat(run.outcome()).isEqualTo(SchemaMigrationReport.Outcome.MIGRATED);
            assertThat(run.schema().steps()).containsExactly(LegacyLayoutMigration.ID, FixtureCountingStep.ID);
            assertThat(run.schema().notes())
                    .anySatisfy(line -> assertThat(line).startsWith(LegacyLayoutMigration.ID + ": moved the storage"))
                    .contains(FixtureCountingStep.ID + ": saw 2 requirements in the content graph");
            assertThat(run.schema().changedResources()).hasSize(13);
            try (DatasetHandle handle = raw.acquire(DATASET)) {
                assertThat(SchemaMigration.appliedSteps(handle.sparqlQuery()))
                        .containsExactly(LegacyLayoutMigration.ID, FixtureCountingStep.ID);
                assertThat(holdsLegacyLayout(handle)).isFalse();
            }
            VersionedWriteFunnel funnel = funnel(raw);
            for (String resource : run.schema().changedResources()) {
                assertThat(funnel.history(DATASET, resource)).as(resource).singleElement()
                        .satisfies(entry -> assertThat(entry.comment()).contains(SchemaMigration.MIGRATION_COMMENT_PREFIX
                                + LegacyLayoutMigration.ID + ", " + FixtureCountingStep.ID));
            }
            Path datasetBackups = datasetBackups();
            assertThat(countEntries(datasetBackups)).isEqualTo(1);

            LegacyLayoutRun second = migrate(raw, new FixtureCountingStep());

            assertThat(second.outcome()).isEqualTo(SchemaMigrationReport.Outcome.NOT_NEEDED);
            assertThat(countEntries(datasetBackups)).isEqualTo(1);
        });
    }

    /** A later fixture step: counts the requirements step 0 moved into the working copy. */
    private static final class FixtureCountingStep implements SchemaMigrationStep {

        static final String ID = "0001-fixture-count-requirements";

        @Override
        public String id() {
            return ID;
        }

        @Override
        public void apply(Work work) {
            long requirements = work.content().stream(null, VocabRdf.TYPE, null)
                    .filter(typing -> typing.getObject() instanceof IRI type
                            && type.getIRIString().endsWith("requirements#FunctionalRequirement")
                            || typing.getObject() instanceof IRI other
                            && other.getIRIString().endsWith("requirements#NonFunctionalRequirement"))
                    .count();
            work.note("saw " + requirements + " requirements in the content graph");
        }
    }

    @Test
    void aSecondRunFindsNothingToDoAndChangesNothing() {
        legacyStore();

        withRaw(raw -> {
            migrate(raw);
            long migrated = tripleCount(raw, DATASET);

            LegacyLayoutRun second = migrate(raw);

            assertThat(second.outcome()).isEqualTo(SchemaMigrationReport.Outcome.NOT_NEEDED);
            assertThat(tripleCount(raw, DATASET)).isEqualTo(migrated);
        });
    }

    @Test
    void aTechnicalFailureRollsTheWholeDatasetBack() {
        Model before = legacyStore();

        withRaw(raw -> {
            // an intermediate build's draft next to the old graphs: the move only creates
            update(raw, DATASET, "INSERT DATA { GRAPH <" + ContentGraph.GRAPH_IRI + "> { <"
                    + before.requirementIri() + "> <http://purl.org/dc/terms/title> \"Draft\" } }");
            long legacy = tripleCount(raw, DATASET);

            LegacyLayoutRun run = migrate(raw);

            assertThat(run.outcome()).isEqualTo(SchemaMigrationReport.Outcome.FAILED);
            assertThat(run.schema().failure()).contains(before.requirementIri());
            assertThat(tripleCount(raw, DATASET)).isEqualTo(legacy);
            try (DatasetHandle handle = raw.acquire(DATASET)) {
                assertThat(holdsLegacyLayout(handle)).isTrue();
            }
        });
    }

    /**
     * Decision for P1 of round 1: a record the current gate rejects is carried over and listed;
     * the retired actor edges of a use case are dropped and listed with the actor they named, and
     * literal acceptance criteria are reshaped into criterion resources and listed with their text.
     */
    @Test
    void recordsTheCurrentGateRejectsAreCarriedOverListedAndTheRestMigratesNormally() {
        Model before = legacyStoreWithLegacyOnlyForms();

        withRaw(raw -> {
            LegacyLayoutRun run = migrate(raw, vocabularyRenames());
            LegacyLayoutMigrationReport report = run.moved();

            assertThat(run.outcome()).isEqualTo(SchemaMigrationReport.Outcome.MIGRATED);
            assertThat(report.resourcesByType()).containsEntry("requirement", 6).containsEntry("use case", 3);
            // checked once, on the end state, against the gate over every current shape
            assertThat(run.schema().violations())
                    .extracting(line -> line.substring(0, line.indexOf(": ")))
                    .containsOnly("FR-10 <" + LegacyLayoutFixture.WITHOUT_CRITERION + ">",
                            "UC9 <" + LegacyLayoutFixture.ACTOR_USE_CASE + ">");
            assertThat(run.schema().violations())
                    .anySatisfy(line -> assertThat(line).startsWith("FR-10 <").contains("acceptanceCriterion"))
                    .anySatisfy(line -> assertThat(line).startsWith("UC9 <").contains("primaryRole"));
            assertThat(report.summary())
                    .contains("requirements whose literal acceptance criteria became criterion resources: 2");
            assertThat(report.convertedCriteria()).hasSize(2)
                    .anySatisfy(line -> assertThat(line).startsWith("FR-11 (")
                            .contains(LegacyLayoutFixture.LITERAL_CRITERION).contains("2 literal")
                            .contains("1. \"" + LegacyLayoutFixture.LITERAL_CRITERIA.get(0) + "\"")
                            .contains("2. \"" + LegacyLayoutFixture.LITERAL_CRITERIA.get(1) + "\""))
                    .anySatisfy(line -> assertThat(line).startsWith("FR-13 (")
                            .contains("1. \"" + LegacyLayoutFixture.TAGGED_CRITERION_TEXT + "\"@de"));
            assertThat(report.droppedEdges()).noneSatisfy(edge -> assertThat(edge.property())
                    .isEqualTo(REQ + "acceptanceCriterion"));
            assertThat(report.droppedEdges()).filteredOn(edge -> "UC9".equals(edge.code()))
                    .extracting(LegacyLayoutMigrationReport.DroppedEdge::property)
                    .containsExactlyInAnyOrder(REQ + "primaryActor", REQ + "supportingActor");
            assertThat(report.droppedEdges()).filteredOn(edge -> "UC9".equals(edge.code())).allSatisfy(edge -> {
                assertThat(edge.reason()).isEqualTo(LegacyLayoutMigrationReport.DropReason.RETIRED_PROPERTY);
                assertThat(edge.value()).isEqualTo("<" + LegacyLayoutFixture.LEGACY_ACTOR + "> (ACTOR-9)");
                assertThat(edge.line()).contains("retired property");
            });

            try (DatasetHandle handle = raw.acquire(DATASET)) {
                assertThat(holdsLegacyLayout(handle)).isFalse();
            }
            Map<String, String> after = readAll(raw);
            before.byCode().forEach((code, resource) -> {
                if (!code.equals("UC2")) {
                    assertThat(after.get(code)).as(code).isEqualTo(resource);
                }
            });
            VersionedWriteFunnel funnel = funnel(raw);
            for (String resource : resourceIris(raw)) {
                assertThat(funnel.history(DATASET, resource)).as(resource).hasSize(1);
                assertThat(funnel.publishState(DATASET, resource)).as(resource)
                        .isEqualTo(PublishState.PUBLISHED_UNCHANGED);
            }
        });
    }

    @Test
    void aRecordCarriedPastTheGateIsReadableThroughGetAndList() {
        legacyStoreWithLegacyOnlyForms();

        withRaw(raw -> {
            migrate(raw, vocabularyRenames());
            ReadService reading = new SubmitSeed(raw).reading(ENGLISH);

            RenderedResource withoutCriterion = found(raw, "FR-10", EN);
            RenderedResource literalTermEdge = found(raw, "FR-12", EN);
            assertThat(withoutCriterion.label()).hasValueSatisfying(
                    title -> assertThat(title.text()).isEqualTo("Legacy without criterion"));
            assertThat(values(withoutCriterion, REQ + "acceptanceCriterion")).isEmpty();
            // a literal term edge is not a reference and is not shown as one
            assertThat(values(literalTermEdge, REQ + "usesTerm")).isEmpty();
            assertThat(values(literalTermEdge, REQ + "acceptanceCriterion")).singleElement()
                    .asString().contains("It is linked");
            assertThat(reading.list(PROJECT, "arkreq:FunctionalRequirement", null, EN, false, 0).resources())
                    .extracting(ListedResource::handle).contains("FR-10", "FR-11", "FR-12", "FR-13");

            // a use case without a primary role is still there, with its steps
            RenderedResource actorUseCase = found(raw, "UC9", EN);
            assertThat(actorUseCase.label()).hasValueSatisfying(
                    title -> assertThat(title.text()).isEqualTo("Legacy actor use case"));
            assertThat(values(actorUseCase, REQ + "primaryRole")).isEmpty();
            assertThat(values(actorUseCase, REQ + "supportingRole")).isEmpty();
            assertThat(values(actorUseCase, REQ + "mainStep")).singleElement()
                    .asString().contains("Clerk files the order");
            assertThat(reading.list(PROJECT, "arkreq:UseCase", null, EN, false, 0).resources())
                    .extracting(ListedResource::handle).contains("UC9");
        });
    }

    /**
     * Decision for the literal criterion: it becomes a criterion resource with its text and
     * language tag unchanged, so the requirement passes the gate and shows its own text.
     */
    @Test
    void aLiteralCriterionBecomesACriterionResourceWithItsTextAndTag() {
        legacyStoreWithLegacyOnlyForms();

        withRaw(raw -> {
            migrate(raw, vocabularyRenames());

            assertThat(criterionTexts(raw, LegacyLayoutFixture.LITERAL_CRITERION))
                    .containsExactlyInAnyOrder("\"" + LegacyLayoutFixture.LITERAL_CRITERIA.get(0) + "\"" + XSD_STRING,
                            "\"" + LegacyLayoutFixture.LITERAL_CRITERIA.get(1) + "\"" + XSD_STRING);
            assertThat(criterionTexts(raw, LegacyLayoutFixture.TAGGED_LITERAL_CRITERION))
                    .containsExactly("\"" + LegacyLayoutFixture.TAGGED_CRITERION_TEXT + "\"@de");
            assertThat(criterionPositions(raw, LegacyLayoutFixture.LITERAL_CRITERION)).containsExactly(
                    "1 \"" + LegacyLayoutFixture.LITERAL_CRITERIA.get(0) + "\"" + XSD_STRING,
                    "2 \"" + LegacyLayoutFixture.LITERAL_CRITERIA.get(1) + "\"" + XSD_STRING);

            // both take a regular update right away, the untagged criteria included
            SubmitSeed submit = new SubmitSeed(raw);
            submit.submit(PROJECT, "[] a arkres:Update ; arkres:object <FR-11> ;"
                    + " arkres:set [ dcterms:title \"Renamed literal criterion\"@en ] .\n");
            submit.submit(PROJECT, "[] a arkres:AddTo ; arkres:object <FR-13> ;"
                    + " arkres:field arkreq:usesTerm ; arkres:value <TERM-1> .\n");

            assertThat(criterionTexts(raw, LegacyLayoutFixture.LITERAL_CRITERION))
                    .containsExactlyInAnyOrder("\"" + LegacyLayoutFixture.LITERAL_CRITERIA.get(0) + "\"" + XSD_STRING,
                            "\"" + LegacyLayoutFixture.LITERAL_CRITERIA.get(1) + "\"" + XSD_STRING);
            assertThat(values(found(raw, "FR-13", EN), REQ + "usesTerm")).hasSize(1);
            assertThat(criterionTexts(raw, LegacyLayoutFixture.TAGGED_LITERAL_CRITERION))
                    .containsExactly("\"" + LegacyLayoutFixture.TAGGED_CRITERION_TEXT + "\"@de");
        });
    }

    /**
     * A literal criterion next to an existing criterion resource is placed after it: positions stay
     * unique and gapless, no criterion is lost, and the report names the new position.
     */
    @Test
    void aLiteralCriterionNextToACriterionResourceIsPlacedAfterIt() {
        legacyStore();

        withRaw(raw -> {
            update(raw, DATASET, LegacyLayoutFixture.mixedCriterionForm());
            LegacyLayoutRun run = migrate(raw, vocabularyRenames());
            LegacyLayoutMigrationReport report = run.moved();

            assertThat(run.outcome()).isEqualTo(SchemaMigrationReport.Outcome.MIGRATED);
            assertThat(report.convertedCriteria()).singleElement().satisfies(line -> assertThat(line)
                    .startsWith("FR-14 (").contains(LegacyLayoutFixture.MIXED_CRITERION).contains("1 literal")
                    .contains("2. \"" + LegacyLayoutFixture.MIXED_LITERAL_CRITERION_TEXT + "\"")
                    .doesNotContain("1. \""));
            assertThat(criterionPositions(raw, LegacyLayoutFixture.MIXED_CRITERION)).containsExactly(
                    "1 \"" + LegacyLayoutFixture.MIXED_RESOURCE_CRITERION_TEXT + "\"@en",
                    "2 \"" + LegacyLayoutFixture.MIXED_LITERAL_CRITERION_TEXT + "\"" + XSD_STRING);
            assertThat(values(found(raw, "FR-14", EN), REQ + "acceptanceCriterion")).hasSize(2);
        });
    }

    @Test
    void anUpdateClosingTheGapRepairsACarriedRecordAndOneLeavingItOpenIsRejected() {
        legacyStoreWithLegacyOnlyForms();

        withRaw(raw -> {
            migrate(raw, vocabularyRenames());
            SubmitSeed submit = new SubmitSeed(raw);
            VersionedWriteFunnel funnel = funnel(raw);
            String linkFr10 = "[] a arkres:AddTo ; arkres:object <FR-10> ;"
                    + " arkres:field arkreq:usesTerm ; arkres:value <TERM-1> .\n";
            assertThatThrownBy(() -> submit.submit(PROJECT, linkFr10))
                    .isInstanceOf(SubmitRejectedException.class)
                    .hasMessageContaining("acceptanceCriterion");

            submit.submit(PROJECT, "[] a arkres:AddTo ; arkres:object <FR-10> ; arkres:field arkreq:acceptanceCriterion ;"
                    + " arkres:value [ arknet:position 1 ; arkreq:criterionText \"An order shows up\"@en ] .\n");
            submit.submit(PROJECT, linkFr10);

            RenderedResource repaired = found(raw, "FR-10", EN);
            assertThat(values(repaired, REQ + "acceptanceCriterion")).singleElement()
                    .asString().contains("An order shows up");
            assertThat(values(repaired, REQ + "usesTerm")).hasSize(1);
            assertThat(funnel.history(DATASET, repaired.iri())).hasSize(3);

            String linkUc9 = "[] a arkres:AddTo ; arkres:object <UC9> ;"
                    + " arkres:field arkreq:usesTerm ; arkres:value <TERM-1> .\n";
            assertThatThrownBy(() -> submit.submit(PROJECT, linkUc9))
                    .isInstanceOf(SubmitRejectedException.class)
                    .hasMessageContaining("primaryRole");
            assertThatThrownBy(() -> submit.submit(PROJECT, "[] a arkres:Update ; arkres:object <UC9> ;"
                    + " arkres:set [ dcterms:title \"Still without a role\"@en ] .\n"))
                    .isInstanceOf(SubmitRejectedException.class);

            submit.submit(PROJECT, "[] a arkres:Update ; arkres:object <UC9> ;"
                    + " arkres:set [ arkreq:primaryRole <ROLE-1> ] .\n");
            submit.submit(PROJECT, linkUc9);

            RenderedResource withRole = found(raw, "UC9", EN);
            assertThat(values(withRole, REQ + "primaryRole")).hasSize(1);
            assertThat(values(withRole, REQ + "usesTerm")).hasSize(1);
            assertThat(funnel.history(DATASET, withRole.iri())).hasSize(3);
        });
    }

    /**
     * Review round 2: the analysis and report tools read a carried record without throwing and
     * show it, and a carried use case that was never repaired can still be deleted.
     */
    @Test
    void theAnalysisAndReportToolsReadACarriedRecordAndItCanBeDeleted() throws Exception {
        legacyStoreWithLegacyOnlyForms();
        migrateForTheDaemon();
        Path anchor = Files.createDirectories(storageDir.resolve("anchor"));
        Path reports = storageDir.resolve("reports");

        contextRunner.withPropertyValues("arknet.rdf.storage=" + storageDir, "arknet.report.dir=" + reports)
                .run(context -> {
                    assertThat(context).hasNotFailed();
                    context.getBean(ProjectService.class).adopt(PROJECT, "Legacy migration",
                            new Anchor(anchor.toString(), AnchorType.PATH));

                    String check = context.getBean(StoreCheckMcpTools.class)
                            .storeCheck(null, null, null, anchor.toString());
                    String matrix = context.getBean(TraceabilityMcpTools.class)
                            .traceMatrix(null, null, anchor.toString());
                    String overview = context.getBean(StoreReportTools.class).storeOverview(null, anchor.toString());

                    assertThat(check).isNotBlank();
                    assertThat(matrix).contains("FR-10 \"Legacy without criterion\"")
                            .contains("FR-11 \"Legacy literal criterion\"");
                    assertThat(overview).contains("FR-10").contains("UC9");

                    DatasetLifecycle lifecycle = context.getBean(DatasetLifecycle.class);
                    new SubmitSeed(lifecycle).submit(PROJECT, "[] a arkres:Delete ; arkres:object <UC9> .\n");
                    assertThat(new SubmitSeed(lifecycle).reading(ENGLISH).read(PROJECT, List.of("UC9"), EN, false))
                            .singleElement().isInstanceOf(ResourceReading.Deleted.class);
                });
    }

    /**
     * Decision for FR-12: a literal on a property whose shape requires another resource is dropped
     * and listed with its value; the resource then passes the gate and takes regular writes.
     */
    @Test
    void aLiteralTermEdgeIsDroppedAndListedAndTheRequirementPassesTheGate() {
        legacyStoreWithLegacyOnlyForms();

        withRaw(raw -> {
            LegacyLayoutRun run = migrate(raw, vocabularyRenames());
            LegacyLayoutMigrationReport report = run.moved();

            assertThat(report.droppedEdges()).filteredOn(edge -> "FR-12".equals(edge.code())).singleElement()
                    .satisfies(edge -> {
                        assertThat(edge.subject()).isEqualTo(LegacyLayoutFixture.LITERAL_TERM_EDGE);
                        assertThat(edge.property()).isEqualTo(REQ + "usesTerm");
                        assertThat(edge.reason()).isEqualTo(LegacyLayoutMigrationReport.DropReason.LITERAL);
                        assertThat(edge.value()).isEqualTo("\"Kunde\"@de");
                        assertThat(edge.line()).contains("FR-12").contains("\"Kunde\"@de").contains("literal");
                    });
            assertThat(run.schema().violations()).noneSatisfy(line -> assertThat(line).contains("FR-12"));
            assertThat(values(found(raw, "FR-12", EN), REQ + "usesTerm")).isEmpty();

            SubmitSeed submit = new SubmitSeed(raw);
            submit.submit(PROJECT, "[] a arkres:Update ; arkres:object <FR-12> ;"
                    + " arkres:set [ dcterms:title \"Renamed legacy requirement\"@en ] .\n");
            submit.submit(PROJECT, "[] a arkres:AddTo ; arkres:object <FR-12> ;"
                    + " arkres:field arkreq:usesTerm ; arkres:value <TERM-2> .\n");

            RenderedResource renamed = found(raw, "FR-12", EN);
            assertThat(renamed.label()).hasValueSatisfying(
                    title -> assertThat(title.text()).isEqualTo("Renamed legacy requirement"));
            assertThat(values(renamed, REQ + "usesTerm")).hasSize(1);
        });
    }

    @Test
    void theSystemDatasetIsNeverMigrated() {
        legacyStore();
        DatasetId system = new DatasetId(ProjectId.RESERVED_SYSTEM_DATASET);

        withRaw(raw -> {
            update(raw, system, "INSERT DATA { GRAPH <" + LegacyLayoutFixture.PROVENANCE
                    + "> { <urn:revision> <urn:p> \"o\" } }");
            long systemTriples = tripleCount(raw, system);

            List<SchemaMigrationReport> reports = LegacyLayoutRun.schemaMigration(raw, storageDir,
                    List.of(new LegacyLayoutMigration())).migrateAll(raw);

            assertThat(reports).extracting(SchemaMigrationReport::dataset).doesNotContain(system.value());
            assertThat(tripleCount(raw, system)).isEqualTo(systemTriples);
        });
    }

    @Test
    void theMigrationBacksTheDatasetUpInItsEarlierLayoutBeforeItMigrates(@TempDir Path restoreDir) throws Exception {
        legacyStore();
        long[] legacy = new long[1];

        withRaw(raw -> {
            legacy[0] = tripleCount(raw, DATASET);
            assertThat(migrate(raw, vocabularyRenames()).outcome()).isEqualTo(SchemaMigrationReport.Outcome.MIGRATED);
        });

        List<Path> backups;
        try (Stream<Path> entries = Files.list(datasetBackups())) {
            backups = entries.toList();
        }
        assertThat(backups).hasSize(1);
        assertThat(Files.readString(backups.get(0).resolve(StorageFolderBackup.NOTE_FILE)))
                .contains("project id: " + DATASET.value());
        Path copy = backups.get(0).resolve(StorageFolderBackup.directoryName(DATASET));
        try (Stream<Path> tree = Files.walk(copy)) {
            for (Path entry : tree.toList()) {
                Path to = restoreDir.resolve(StorageFolderBackup.directoryName(DATASET))
                        .resolve(copy.relativize(entry).toString());
                if (Files.isDirectory(entry)) {
                    Files.createDirectories(to);
                } else {
                    Files.copy(entry, to);
                }
            }
        }
        DatasetLifecycle restored = KognioRdfResourceRepositoryFactory.persistentLifecycle(restoreDir);
        try {
            assertThat(tripleCount(restored, DATASET)).isEqualTo(legacy[0]);
            try (DatasetHandle handle = restored.acquire(DATASET)) {
                assertThat(holdsLegacyLayout(handle)).isTrue();
            }
        } finally {
            restored.shutDownAll();
        }
    }

    @Test
    void aDatasetWhoseBackupFailsIsNotMigratedAndStaysRefused() throws Exception {
        legacyStore();
        Files.writeString(storageDir.resolve(StorageFolderBackup.BACKUP_DIRECTORY), "not a directory");

        withRaw(raw -> {
            long legacy = tripleCount(raw, DATASET);

            LegacyLayoutRun run = migrate(raw);

            assertThat(run.outcome()).isEqualTo(SchemaMigrationReport.Outcome.FAILED);
            assertThat(run.schema().failure()).contains("backup").contains(StorageFolderBackup.BACKUP_DIRECTORY);
            assertThat(tripleCount(raw, DATASET)).isEqualTo(legacy);
            try (DatasetHandle handle = raw.acquire(DATASET)) {
                assertThat(holdsLegacyLayout(handle)).isTrue();
            }
        });
    }

    @Test
    void aDatasetThatNeedsNoMigrationIsNotBackedUp() {
        legacyStore();

        withRaw(raw -> {
            migrate(raw);
            long first = countEntries(datasetBackups());

            LegacyLayoutRun second = migrate(raw);

            assertThat(second.outcome()).isEqualTo(SchemaMigrationReport.Outcome.NOT_NEEDED);
            assertThat(first).isEqualTo(1);
            assertThat(countEntries(datasetBackups())).isEqualTo(first);
        });
    }

    // --- fixture ------------------------------------------------------------------------------

    private Path datasetBackups() {
        return storageDir.resolve(StorageFolderBackup.BACKUP_DIRECTORY)
                .resolve(StorageFolderBackup.directoryName(DATASET));
    }

    private static long countEntries(Path directory) {
        try (Stream<Path> entries = Files.list(directory)) {
            return entries.count();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /**
     * Writes the model of {@link LegacyLayoutFixture#writeModel}, reads it all back, and rewrites the
     * dataset into the earlier layout: plus a German title, a blank-node edge, the glossary scheme
     * declaration the earlier term path stored, a use case whose literals lost their language tags,
     * and the provenance record of a deleted FR-3.
     */
    private Model legacyStore() {
        Model[] model = new Model[1];
        withRaw(raw -> {
            LegacyLayoutFixture.writeModel(new SubmitSeed(raw), PROJECT);
            model[0] = new Model(readAll(raw), found(raw, "FR-1", EN).iri(), found(raw, "UC2", EN).iri());

            new LegacyLayoutFixture().legacify(raw, DATASET, Set.of(model[0].untaggedUseCaseIri()));
            String requirementsGraph = LegacyLayoutFixture.BASE + "requirements";
            update(raw, DATASET, "INSERT DATA { GRAPH <" + requirementsGraph + "> { <" + model[0].requirementIri()
                    + "> <http://purl.org/dc/terms/title> \"" + GERMAN_TITLE + "\"@de ; "
                    + "<" + REQ + "usesTerm> _:ghost . "
                    + "_:ghost <http://www.w3.org/2004/02/skos/core#prefLabel> \"Ghost\" } }");
            update(raw, DATASET, "INSERT DATA { GRAPH <" + LegacyLayoutFixture.BASE + "ubiquitous-language> { "
                    + "<https://w3id.org/arknet/model/glossary> a <http://www.w3.org/2004/02/skos/core#ConceptScheme> } }");
            update(raw, DATASET, LegacyLayoutFixture.deletedRevision("FR-3"));
            try (DatasetHandle handle = raw.acquire(DATASET)) {
                assertThat(holdsLegacyLayout(handle)).isTrue();
            }
        });
        return model[0];
    }

    /** {@link #legacyStore()} plus the frozen legacy-only forms of {@link LegacyLayoutFixture#legacyOnlyForms()}. */
    private Model legacyStoreWithLegacyOnlyForms() {
        Model model = legacyStore();
        withRaw(raw -> update(raw, DATASET, LegacyLayoutFixture.legacyOnlyForms()));
        return model;
    }

    /**
     * Every coded resource of the model as the read path renders it in English, without the times of
     * its history and with each child's opaque id left out - both are what step 0000 writes anew.
     */
    private static Map<String, String> readAll(DatasetLifecycle raw) {
        Map<String, String> byCode = new TreeMap<>();
        new SubmitSeed(raw).reading(ENGLISH).read(PROJECT, CODES, EN, false).forEach(reading -> {
            if (reading instanceof ResourceReading.Found found) {
                RenderedResource resource = found.resource();
                byCode.put(found.handle(), new RenderedResource(resource.iri(), resource.handle(),
                        resource.typeLabel(), resource.types(), resource.label(), resource.status(), Optional.empty(),
                        Optional.empty(), resource.fields(), resource.incoming(), resource.otherStatements())
                        .toString().replaceAll(CHILD_ID, "$1"));
            }
        });
        return byCode;
    }

    private static RenderedResource found(DatasetLifecycle raw, String handle, String locale) {
        ResourceReading reading = new SubmitSeed(raw).reading(ENGLISH).read(PROJECT, List.of(handle), locale, false)
                .getFirst();
        assertThat(reading).as(handle).isInstanceOf(ResourceReading.Found.class);
        return ((ResourceReading.Found) reading).resource();
    }

    /** The values {@code resource} shows for the property {@code iri}. */
    private static List<RenderedValue> values(RenderedResource resource, String iri) {
        return resource.fields().stream().filter(field -> field.iri().equals(iri))
                .map(RenderedField::values).flatMap(List::stream).toList();
    }

    private void withRaw(Consumer<DatasetLifecycle> work) {
        DatasetLifecycle raw = KognioRdfResourceRepositoryFactory.persistentLifecycle(storageDir);
        try {
            work.accept(raw);
        } finally {
            raw.shutDownAll();
        }
    }

    private void inDaemon(Consumer<ApplicationContext> work) {
        contextRunner.withPropertyValues("arknet.rdf.storage=" + storageDir).run(context -> {
            assertThat(context).hasNotFailed();
            work.accept(context);
        });
    }

    /**
     * Migrates by steps 0000 and 0900 and records every other step the classpath index names, running
     * or retired, as applied: the state an earlier daemon left the dataset in, which this daemon opens
     * without a migration of its own.
     */
    private void migrateForTheDaemon() {
        withRaw(raw -> {
            assertThat(migrate(raw, vocabularyRenames()).outcome()).isEqualTo(SchemaMigrationReport.Outcome.MIGRATED);
            SchemaMigrationSteps known = SchemaMigrationSteps.fromClasspath(
                    LegacyLayoutMigrationTest.class.getClassLoader());
            try (DatasetHandle handle = raw.acquire(DATASET)) {
                Set<String> others = new HashSet<>(known.retired());
                known.steps().forEach(step -> others.add(step.id()));
                others.removeAll(SchemaMigration.appliedSteps(handle.sparqlQuery()));
                handle.transactor().inTransaction(tx -> {
                    SchemaMigration.stamp(tx, others, Instant.now());
                    return null;
                });
            }
        });
    }

    /** Step 0900 as the daemon finds it on its classpath; the end state is read in the target vocabulary. */
    private static SchemaMigrationStep vocabularyRenames() {
        return SchemaMigrationSteps.fromClasspath(LegacyLayoutMigrationTest.class.getClassLoader()).steps().stream()
                .filter(step -> step.id().equals("0900-vocabulary-renames"))
                .findFirst()
                .orElseThrow();
    }

    private static VersionedWriteFunnel funnel(DatasetLifecycle raw) {
        return new VersionedWriteFunnel(raw, KognioRdfResourceRepositoryFactory.gate(ENGLISH), ContentGraph.GRAPH_IRI,
                VersionedWriteFunnel.DEFAULT_WRITE_CONFLICT);
    }

    private LegacyLayoutRun migrate(DatasetLifecycle raw, SchemaMigrationStep... later) {
        return LegacyLayoutRun.migrate(raw, DATASET, storageDir, later);
    }

    private static boolean holdsLegacyLayout(DatasetHandle handle) {
        return LegacyLayoutRun.holdsLegacyLayout(handle);
    }

    private static List<String> resourceIris(DatasetLifecycle lifecycle) {
        try (DatasetHandle handle = lifecycle.acquire(DATASET)) {
            return handle.sparqlQuery().select("SELECT DISTINCT ?s WHERE { GRAPH <" + ContentGraph.GRAPH_IRI
                    + "> { ?s a ?type } FILTER(!CONTAINS(STR(?s), \"#\")) }")
                    .map(row -> ((IRI) row.getValue("s").orElseThrow()).getIRIString())
                    .sorted()
                    .collect(Collectors.toList());
        }
    }

    /** The {@code criterionText} literals of {@code requirement}'s criteria, in N-Triples form. */
    private static List<String> criterionTexts(DatasetLifecycle lifecycle, String requirement) {
        try (DatasetHandle handle = lifecycle.acquire(DATASET)) {
            return handle.sparqlQuery().select("SELECT ?text WHERE { GRAPH <" + ContentGraph.GRAPH_IRI + "> { <"
                    + requirement + "> <" + REQ + "acceptanceCriterion> ?criterion . "
                    + "?criterion <" + REQ + "criterionText> ?text } }")
                    .map(row -> row.getValue("text").orElseThrow().ntriplesString())
                    .collect(Collectors.toList());
        }
    }

    /**
     * {@code requirement}'s criteria as "position text" in position order, the text in N-Triples form,
     * the position under either name step 0900 leaves it.
     */
    private static List<String> criterionPositions(DatasetLifecycle lifecycle, String requirement) {
        try (DatasetHandle handle = lifecycle.acquire(DATASET)) {
            return handle.sparqlQuery().select("SELECT ?pos ?text WHERE { GRAPH <" + ContentGraph.GRAPH_IRI + "> { <"
                    + requirement + "> <" + REQ + "acceptanceCriterion> ?criterion . "
                    + "?criterion <" + REQ + "position>|<https://w3id.org/arknet/core#position> ?pos ; "
                    + "<" + REQ + "criterionText> ?text } } ORDER BY ?pos ?text")
                    .map(row -> ((Literal) row.getValue("pos").orElseThrow()).getLexicalForm() + " "
                            + row.getValue("text").orElseThrow().ntriplesString())
                    .collect(Collectors.toList());
        }
    }

    private static long tripleCount(DatasetLifecycle lifecycle, DatasetId dataset) {
        try (DatasetHandle handle = lifecycle.acquire(dataset)) {
            return handle.transactor().inTransaction(tx -> tx.count());
        }
    }

    private static void update(DatasetLifecycle lifecycle, DatasetId dataset, String update) {
        try (DatasetHandle handle = lifecycle.acquire(dataset)) {
            handle.transactor().inTransaction(tx -> {
                tx.update(update);
                return null;
            });
        }
    }
}
