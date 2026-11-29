// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package de.hauschel.arknet.mcp.dataset;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Path;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import de.hauschel.arknet.kernel.ProjectId;
import de.hauschel.arknet.persistence.ArkprjVocabulary;
import de.hauschel.arknet.persistence.ContentGraph;
import de.hauschel.arknet.persistence.SchemaMigrationReport;
import de.hauschel.arknet.req.adapter.kogniordf.KognioRdfRequirementRepositoryFactory;
import de.hauschel.arknet.req.adapter.kogniordf.migration.RequirementLanguageTagsStep;
import de.hauschel.arknet.persistence.SchemaMigrationStep;
import de.hauschel.arknet.persistence.SchemaMigrationSteps;
import io.kogn.rdf.dataset.hosting.DatasetHandle;
import io.kogn.rdf.dataset.hosting.DatasetId;
import io.kogn.rdf.dataset.hosting.DatasetLifecycle;

/**
 * Step {@code 0000-legacy-layout} followed by {@code 0240-requirement-language-tags} on a requirement
 * whose criterion is an untagged literal, as v0.3.8 to v0.6.0 wrote it: step 0 turns the literal
 * into a criterion resource and keeps its text as it was, untagged, and step 0240 gives that text,
 * with the requirement's own texts, the project's default language in the same run. The released
 * v0.12.0 dump carries no untagged text, so the legacy form is built here from its frozen triples.
 * The default language sits where the project registry keeps it - in the registry of the system
 * dataset, while the project's own self-description carries none.
 */
class RequirementLanguageTagsAfterLegacyLayoutTest {

    private static final DatasetId DATASET = new DatasetId("legacy-untagged-criterion");
    private static final DatasetId SYSTEM = new DatasetId(ProjectId.RESERVED_SYSTEM_DATASET);
    private static final String PROJECT = "https://w3id.org/arknet/project/" + DATASET.value();
    private static final String REQUIREMENT = LegacyLayoutFixture.LEGACY_CHILD_BASE
            + "6f0c1d2e-0000-4000-8000-000000000031";
    private static final String CRITERION_TEXT = "https://w3id.org/arknet/requirements#criterionText";
    private static final List<String> CRITERIA = List.of("Approved by the owner", "Done when it is shown");

    @TempDir
    Path storageDir;

    @Test
    void theCriterionTextStepZeroCarriesOverUntaggedGetsTheDefaultLanguage() {
        // given
        DatasetLifecycle raw = KognioRdfRequirementRepositoryFactory.persistentLifecycle(storageDir);
        try {
            update(raw, DATASET, legacyRequirementWithLiteralCriteria());
            update(raw, SYSTEM, registryRecordWithGermanDefaultLanguage());

            // when
            LegacyLayoutRun run = LegacyLayoutRun.migrate(raw, DATASET, storageDir, new RequirementLanguageTagsStep(),
                    vocabularyRenames());

            // then
            assertThat(run.outcome()).isEqualTo(SchemaMigrationReport.Outcome.MIGRATED);
            assertThat(run.moved().convertedCriteria()).isNotEmpty();
            assertThat(run.schema().violations()).isEmpty();
            assertThat(objects(raw, CRITERION_TEXT)).containsExactlyInAnyOrder(
                    "\"" + CRITERIA.get(0) + "\"@de", "\"" + CRITERIA.get(1) + "\"@de");
            assertThat(objects(raw, "http://purl.org/dc/terms/title"))
                    .containsExactly("\"Legacy literal criterion\"@de");
            assertThat(run.schema().notes()).contains("0240-requirement-language-tags: tagged 4 literal(s) with @de");
        } finally {
            raw.shutDownAll();
        }
    }

    /** FR-31 with untagged texts and two untagged literal criteria, in a project whose default language is German. */
    private static String legacyRequirementWithLiteralCriteria() {
        String req = "https://w3id.org/arknet/requirements#";
        String dct = "http://purl.org/dc/terms/";
        return "INSERT DATA { GRAPH <" + LegacyLayoutFixture.BASE + "requirements> { "
                + "<" + REQUIREMENT + "> a <" + req + "FunctionalRequirement> ; <" + req + "status> <" + req
                + "Proposed> ; <" + dct + "identifier> \"FR-31\" ; <" + dct + "title> \"Legacy literal criterion\" ; <"
                + dct + "description> \"Criterion as a literal.\" ; <" + req + "acceptanceCriterion> \""
                + CRITERIA.get(0) + "\" , \"" + CRITERIA.get(1) + "\" . } "
                + "GRAPH <" + ArkprjVocabulary.IDENTITY_GRAPH + "> { <" + PROJECT + "> a <"
                + ArkprjVocabulary.PROJECT_TYPE + "> ; <" + dct + "identifier> \"" + DATASET.value() + "\" . } }";
    }

    /** The project's record in the registry, the one place its default language is kept. */
    private static String registryRecordWithGermanDefaultLanguage() {
        return "INSERT DATA { GRAPH <" + ArkprjVocabulary.REGISTRY_GRAPH + "> { <" + PROJECT + "> a <"
                + ArkprjVocabulary.PROJECT_TYPE + "> ; <" + ArkprjVocabulary.DEFAULT_LANGUAGE + "> \"de\" . } }";
    }

    private static void update(DatasetLifecycle raw, DatasetId dataset, String sparql) {
        try (DatasetHandle handle = raw.acquire(dataset)) {
            handle.transactor().inTransaction(tx -> {
                tx.update(sparql);
                return null;
            });
        }
    }

    private static List<String> objects(DatasetLifecycle raw, String property) {
        try (DatasetHandle handle = raw.acquire(DATASET)) {
            return handle.sparqlQuery().select("SELECT ?o WHERE { GRAPH <" + ContentGraph.GRAPH_IRI + "> { ?s <"
                    + property + "> ?o } }")
                    .map(row -> row.getValue("o").orElseThrow().ntriplesString())
                    .toList();
        }
    }

    /** Step 0900 as the daemon finds it on its classpath; the end state is checked in the target vocabulary. */
    private static SchemaMigrationStep vocabularyRenames() {
        return SchemaMigrationSteps.fromClasspath(RequirementLanguageTagsAfterLegacyLayoutTest.class.getClassLoader())
                .steps().stream()
                .filter(step -> step.id().equals("0900-vocabulary-renames"))
                .findFirst()
                .orElseThrow();
    }
}
