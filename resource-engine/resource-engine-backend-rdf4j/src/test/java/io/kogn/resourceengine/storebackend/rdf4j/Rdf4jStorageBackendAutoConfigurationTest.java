// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package io.kogn.resourceengine.storebackend.rdf4j;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.context.annotation.ImportCandidates;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

import io.kogn.rdf.dataset.GraphExport;
import io.kogn.rdf.dataset.GraphImport;
import io.kogn.rdf.dataset.hosting.DatasetLifecycle;
import io.kogn.rdf.rdf4j.dataset.GraphExportRdf4j;
import io.kogn.rdf.rdf4j.dataset.GraphImportRdf4j;
import io.kogn.rdf.rdf4j.shacl.ShaclValidationRdf4j;
import io.kogn.rdf.shacl.ShaclValidation;

import io.kogn.resourceengine.persistence.StorageBackend;
import io.kogn.resourceengine.persistence.TurtlePrefixes;

/**
 * The backend offers its five ports and nothing that opens a store, it is found by Spring Boot, and it
 * stays visible next to a second implementation of a port instead of stepping back.
 */
class Rdf4jStorageBackendAutoConfigurationTest {

    private final ApplicationContextRunner contextRunner = new ApplicationContextRunner()
            .withConfiguration(AutoConfigurations.of(Rdf4jStorageBackendAutoConfiguration.class));

    @Test
    void springBootFindsTheAutoConfiguration() {
        assertThat(ImportCandidates.load(AutoConfiguration.class, getClass().getClassLoader()))
                .contains(Rdf4jStorageBackendAutoConfiguration.class.getName());
    }

    @Test
    void offersEachPortOnceAndOpensNoStoreItself() {
        contextRunner.run(context -> {
            assertThat(context).hasSingleBean(StorageBackend.class);
            assertThat(context).hasSingleBean(TurtlePrefixes.class);
            assertThat(context).hasSingleBean(ShaclValidation.class);
            assertThat(context).hasSingleBean(GraphImport.class);
            assertThat(context).hasSingleBean(GraphExport.class);
            assertThat(context).doesNotHaveBean(DatasetLifecycle.class);
        });
    }

    /** A condition on a missing bean would hide a second backend; both have to stay visible. */
    @Test
    void noPortStepsBackForASecondImplementation() {
        contextRunner
                .withBean("otherStorageBackend", StorageBackend.class, Rdf4jStorageBackend::new)
                .withBean("otherTurtlePrefixes", TurtlePrefixes.class, Rdf4jTurtlePrefixes::new)
                .withBean("otherShaclValidation", ShaclValidation.class, ShaclValidationRdf4j::new)
                .withBean("otherGraphImport", GraphImport.class, GraphImportRdf4j::new)
                .withBean("otherGraphExport", GraphExport.class, GraphExportRdf4j::new)
                .run(context -> {
                    assertThat(context.getBeansOfType(StorageBackend.class)).hasSize(2);
                    assertThat(context.getBeansOfType(TurtlePrefixes.class)).hasSize(2);
                    assertThat(context.getBeansOfType(ShaclValidation.class)).hasSize(2);
                    assertThat(context.getBeansOfType(GraphImport.class)).hasSize(2);
                    assertThat(context.getBeansOfType(GraphExport.class)).hasSize(2);
                });
    }
}
