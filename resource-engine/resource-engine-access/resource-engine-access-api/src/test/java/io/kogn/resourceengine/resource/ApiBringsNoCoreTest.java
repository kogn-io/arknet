// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package io.kogn.resourceengine.resource;

import static org.junit.jupiter.api.Assertions.assertThrows;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * A caller of the ports gets the ports, the basic RDF types and nothing else: neither the core behind
 * them nor the rest of the RDF library (ADR-82). A dependency that brings one of these classes back turns
 * red here; that each of them exists at all is checked by {@code ClassesExpectedAbsentExistTest}.
 */
class ApiBringsNoCoreTest {

    @ParameterizedTest
    @ValueSource(strings = {
            "io.kogn.resourceengine.resource.application.StoredReadService",
            "io.kogn.resourceengine.resource.application.port.out.ResourceReader",
            "io.kogn.resourceengine.resource.rendering.application.port.in.ReadResources",
            "io.kogn.resourceengine.resource.adapter.kogniordf.KognioRdfResourceRepositoryFactory",
            "io.kogn.resourceengine.persistence.StorageBackend",
            "io.kogn.rdf.dataset.GraphExport",
            "io.kogn.rdf.dataset.hosting.DatasetLifecycle",
            "io.kogn.rdf.shacl.ShaclValidation"})
    void isNotOnTheClasspath(final String className) {
        assertThrows(ClassNotFoundException.class, () -> Class.forName(className));
    }
}
