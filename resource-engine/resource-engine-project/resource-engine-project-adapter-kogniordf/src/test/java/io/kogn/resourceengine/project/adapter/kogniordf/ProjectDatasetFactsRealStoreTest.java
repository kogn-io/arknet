// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package io.kogn.resourceengine.project.adapter.kogniordf;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

import java.nio.file.Path;
import java.util.Optional;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import io.kogn.rdf.dataset.hosting.DatasetHandle;
import io.kogn.rdf.dataset.hosting.DatasetId;
import io.kogn.rdf.dataset.hosting.DatasetLifecycle;
import io.kogn.rdf.dataset.hosting.DatasetStoreConfig;
import io.kogn.rdf.rdf4j.dataset.hosting.DatasetLifecycleRdf4j;

import io.kogn.resourceengine.kernel.ProjectId;

/**
 * What the startup migration and its backup learn about a project from its dataset alone, over the
 * form the registry writes: the language in the registry of the system dataset only, the name in the
 * self-description of the project's own dataset.
 */
class ProjectDatasetFactsRealStoreTest {

    private static final DatasetId PROJECT = new DatasetId("project-a");
    private static final DatasetId SYSTEM = new DatasetId(ProjectId.RESERVED_SYSTEM_DATASET);
    private static final String PROJECT_IRI = "https://example.org/registry/project/project-a";
    private static final String OTHER_PROJECT_IRI = "https://example.org/registry/project/project-b";

    @TempDir
    Path storageDir;

    private DatasetLifecycle lifecycle;

    @BeforeEach
    void setUp() {
        lifecycle = new DatasetLifecycleRdf4j(DatasetStoreConfig.persistentDefault(), storageDir);
    }

    @AfterEach
    void tearDown() {
        lifecycle.shutDownAll();
    }

    @Test
    void theDefaultLanguageIsTheOneTheRegistryRecordsForTheProject() {
        describeProject();
        register(PROJECT_IRI, "de");
        register(OTHER_PROJECT_IRI, "fr");

        assertEquals(Optional.of("de"), defaultLanguage());
    }

    @Test
    void noDefaultLanguageWhenTheRegistryRecordsNoneForTheProject() {
        describeProject();
        register(OTHER_PROJECT_IRI, "fr");

        assertEquals(Optional.empty(), defaultLanguage());
    }

    @Test
    void noDefaultLanguageWithoutASystemDatasetAndNoneIsCreated() {
        describeProject();

        assertEquals(Optional.empty(), defaultLanguage());
        assertFalse(lifecycle.list().contains(SYSTEM), "reading the registry must not create the system dataset");
    }

    @Test
    void noDefaultLanguageForADatasetWithoutASelfDescription() {
        register(PROJECT_IRI, "de");

        assertEquals(Optional.empty(), defaultLanguage());
    }

    @Test
    void theNameIsTheOneTheSelfDescriptionRecords() {
        describeProject();

        assertEquals(Optional.of("Shop"), KognioRdfProjectRepositoryFactory.names(ExampleIris.REGISTRY)
                .name(lifecycle, PROJECT));
    }

    @Test
    void noNameForADatasetWithoutASelfDescription() {
        assertEquals(Optional.empty(), KognioRdfProjectRepositoryFactory.names(ExampleIris.REGISTRY)
                .name(lifecycle, PROJECT));
    }

    private Optional<String> defaultLanguage() {
        return KognioRdfProjectRepositoryFactory.defaultLanguages(ExampleIris.REGISTRY)
                .defaultLanguage(lifecycle, PROJECT);
    }

    private void describeProject() {
        insert(PROJECT, ExampleIris.REGISTRY.identityGraph(),
                "<" + PROJECT_IRI + "> a <" + ArkprjVocabulary.PROJECT_TYPE
                + "> ; <http://purl.org/dc/terms/identifier> \"Shop\"");
    }

    private void register(final String projectIri, final String defaultLanguage) {
        insert(SYSTEM, ExampleIris.REGISTRY.registryGraph(), "<" + projectIri + "> a <" + ArkprjVocabulary.PROJECT_TYPE
                + "> ; <" + ArkprjVocabulary.DEFAULT_LANGUAGE + "> \"" + defaultLanguage + "\"");
    }

    private void insert(final DatasetId dataset, final String graph, final String triples) {
        try (DatasetHandle handle = lifecycle.acquire(dataset)) {
            handle.transactor().inTransaction(tx -> {
                tx.update("INSERT DATA { GRAPH <" + graph + "> { " + triples + " } }");
                return null;
            });
        }
    }
}
