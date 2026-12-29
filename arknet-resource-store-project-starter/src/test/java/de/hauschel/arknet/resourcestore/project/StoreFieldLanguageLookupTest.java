// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package de.hauschel.arknet.resourcestore.project;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Path;
import java.util.Map;
import java.util.Set;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

import de.hauschel.arknet.persistence.StoreIris;
import de.hauschel.arknet.persistence.StoreReader;
import de.hauschel.arknet.prj.adapter.kogniordf.RegistryIris;
import de.hauschel.arknet.prj.application.ProjectService;
import de.hauschel.arknet.prj.domain.Anchor;
import de.hauschel.arknet.prj.domain.AnchorType;
import de.hauschel.arknet.prj.domain.Project;
import de.hauschel.arknet.resourcestore.ResourceStoreAutoConfiguration;
import de.hauschel.arknet.storebackend.rdf4j.Rdf4jStorageBackendAutoConfiguration;

/**
 * The production branch of {@link StoreFieldLanguageLookup}, over a real store:
 * {@link StoreFieldLanguageLookup#ofProjectRegistration} has to read the registry graph of the
 * reserved system dataset, which the store adapter of the registry names.
 * Every adapter test stubs the lookup, so if it read the wrong graph, {@code project_update} would
 * lose its stale-translation hint without any other test noticing.
 *
 * <p>Wires the registry through the resource store starters, so the project is written exactly the way
 * {@code project_add} and {@code project_update} write it.</p>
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
                            ResourceStoreAutoConfiguration.class, ResourceStoreProjectAutoConfiguration.class))
                    .withPropertyValues("arknet.iri.resource-base=https://example.org/id/",
                            "arknet.iri.graph-base=https://example.org/graph/",
                            "arknet.iri.registry-base=https://example.org/registry/",
                            "arknet.iri.server-agent=https://example.org/agent/example");

    @Test
    void aRegistrationDescribedInGermanAndThenEnglishCarriesBothTagsOnItsDescription() {
        contextRunner.withPropertyValues("arknet.rdf.storage=" + storageDir,
                "arknet.export.dir=" + exportDir).run(context -> {
            // given
            ProjectService projects = context.getBean(ProjectService.class);
            Project project = projects.register(LABEL, new Anchor(storageDir.resolve("checkout").toString(),
                    AnchorType.PATH), "Ein Projekt", "de", "de", null);
            projects.update(project.id(), "A project", "en", null, null);
            StoreFieldLanguageLookup lookup = new StoreFieldLanguageLookup(context.getBean(StoreReader.class),
                    context.getBean(StoreIris.class).contentGraph(),
                    context.getBean(RegistryIris.class).registryGraph());

            // when
            Map<String, Set<String>> byField = lookup.ofProjectRegistration(LABEL);

            // then
            assertThat(byField).isEqualTo(Map.of("description", Set.of("de", "en")));
        });
    }
}
