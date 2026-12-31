// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package io.kogn.resourceengine.starter.dataset;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Path;
import java.util.Map;
import java.util.Set;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

import io.kogn.resourceengine.dataset.adapter.kogniordf.RegistryIris;
import io.kogn.resourceengine.dataset.application.DatasetService;
import io.kogn.resourceengine.dataset.domain.Anchor;
import io.kogn.resourceengine.dataset.domain.AnchorType;
import io.kogn.resourceengine.dataset.domain.Dataset;
import io.kogn.resourceengine.persistence.StoreIris;
import io.kogn.resourceengine.persistence.StoreReader;
import io.kogn.resourceengine.starter.ResourceStoreAutoConfiguration;
import io.kogn.resourceengine.starter.rendering.ResourceStoreRenderingAutoConfiguration;
import io.kogn.resourceengine.storebackend.rdf4j.Rdf4jStorageBackendAutoConfiguration;

/**
 * The production branch of {@link StoreFieldLanguageLookup}, over a real store:
 * {@link StoreFieldLanguageLookup#ofDatasetRegistration} has to read the registry graph of the
 * reserved registry dataset, which the store adapter of the registry names.
 * Every adapter test stubs the lookup, so if it read the wrong graph, {@code dataset_update} would
 * lose its stale-translation hint without any other test noticing.
 *
 * <p>Wires the registry through the resource store starters, so the dataset is written exactly the way
 * {@code dataset_add} and {@code dataset_update} write it.</p>
 */
class StoreFieldLanguageLookupTest {

    private static final String LABEL = "lookup-project";

    @TempDir
    Path storageDir;

    @TempDir
    Path exportDir;

    private final ApplicationContextRunner contextRunner =
            new ApplicationContextRunner()
                    .withConfiguration(AutoConfigurations.of(Rdf4jStorageBackendAutoConfiguration.class,
                            ResourceStoreAutoConfiguration.class, ResourceStoreRenderingAutoConfiguration.class,
                            ResourceStoreDatasetAutoConfiguration.class))
                    .withPropertyValues("arknet.iri.resource-base=https://example.org/id/",
                            "arknet.iri.graph-base=https://example.org/graph/",
                            "arknet.iri.registry-base=https://example.org/registry/",
                            "arknet.iri.server-agent=https://example.org/agent/example");

    @Test
    void aRegistrationDescribedInGermanAndThenEnglishCarriesBothTagsOnItsDescription() {
        contextRunner.withPropertyValues("arknet.rdf.storage=" + storageDir,
                "arknet.export.dir=" + exportDir).run(context -> {
            // given
            DatasetService datasets = context.getBean(DatasetService.class);
            Dataset dataset = datasets.register(LABEL, new Anchor(storageDir.resolve("checkout").toString(),
                    AnchorType.PATH), "Ein Dataset", "de", "de", null);
            datasets.update(dataset.id(), "A dataset", "en", null, null);
            StoreFieldLanguageLookup lookup = new StoreFieldLanguageLookup(context.getBean(StoreReader.class),
                    context.getBean(StoreIris.class).contentGraph(),
                    context.getBean(RegistryIris.class).registryGraph());

            // when
            Map<String, Set<String>> byField = lookup.ofDatasetRegistration(LABEL);

            // then
            assertThat(byField).isEqualTo(Map.of("description", Set.of("de", "en")));
        });
    }
}
