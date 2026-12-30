// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package io.kogn.resourceengine.dataset.adapter.kogniordf;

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

import io.kogn.resourceengine.kernel.DatasetKey;

/**
 * What the startup migration and its backup learn about a dataset from its id alone, over the
 * form the registry writes: the language in the registry dataset only, the name in the
 * self-description of the dataset itself.
 */
class DatasetFactsRealStoreTest {

    private static final DatasetId DATASET = new DatasetId("project-a");
    private static final DatasetId REGISTRY_DATASET = new DatasetId(DatasetKey.RESERVED_REGISTRY_DATASET);
    private static final String DATASET_IRI = "https://example.org/registry/project/project-a";
    private static final String OTHER_DATASET_IRI = "https://example.org/registry/project/project-b";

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
    void theDefaultLanguageIsTheOneTheRegistryRecordsForTheDataset() {
        describeDataset();
        register(DATASET_IRI, "de");
        register(OTHER_DATASET_IRI, "fr");

        assertEquals(Optional.of("de"), defaultLanguage());
    }

    @Test
    void noDefaultLanguageWhenTheRegistryRecordsNoneForTheDataset() {
        describeDataset();
        register(OTHER_DATASET_IRI, "fr");

        assertEquals(Optional.empty(), defaultLanguage());
    }

    @Test
    void noDefaultLanguageWithoutARegistryDatasetAndNoneIsCreated() {
        describeDataset();

        assertEquals(Optional.empty(), defaultLanguage());
        assertFalse(lifecycle.list().contains(REGISTRY_DATASET), "reading the registry must not create the registry dataset");
    }

    @Test
    void noDefaultLanguageForADatasetWithoutASelfDescription() {
        register(DATASET_IRI, "de");

        assertEquals(Optional.empty(), defaultLanguage());
    }

    @Test
    void theNameIsTheOneTheSelfDescriptionRecords() {
        describeDataset();

        assertEquals(Optional.of("Shop"), KognioRdfDatasetRepositoryFactory.names(ExampleIris.REGISTRY)
                .name(lifecycle, DATASET));
    }

    @Test
    void noNameForADatasetWithoutASelfDescription() {
        assertEquals(Optional.empty(), KognioRdfDatasetRepositoryFactory.names(ExampleIris.REGISTRY)
                .name(lifecycle, DATASET));
    }

    private Optional<String> defaultLanguage() {
        return KognioRdfDatasetRepositoryFactory.defaultLanguages(ExampleIris.REGISTRY)
                .defaultLanguage(lifecycle, DATASET);
    }

    private void describeDataset() {
        insert(DATASET, ExampleIris.REGISTRY.identityGraph(),
                "<" + DATASET_IRI + "> a <" + ArkprjVocabulary.PROJECT_TYPE
                + "> ; <http://purl.org/dc/terms/identifier> \"Shop\"");
    }

    private void register(final String datasetIri, final String defaultLanguage) {
        insert(REGISTRY_DATASET, ExampleIris.REGISTRY.registryGraph(), "<" + datasetIri + "> a <" + ArkprjVocabulary.PROJECT_TYPE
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
