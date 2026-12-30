// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package io.kogn.resourceengine.dataset.adapter.kogniordf;

import io.kogn.rdf.rdf4j.dataset.GraphImportRdf4j;
import io.kogn.rdf.rdf4j.shacl.ShaclValidationRdf4j;

/**
 * The repository factory over the RDF4J backend, for tests that run against a real store. The factory
 * itself names no backend; what it is handed here is what an application's backend provides as beans.
 */
final class OnRdf4j {

    /** Assembles the dataset registry over RDF4J. */
    static final KognioRdfDatasetRepositoryFactory DATASETS =
            new KognioRdfDatasetRepositoryFactory(new ShaclValidationRdf4j(), new GraphImportRdf4j(),
                    ExampleIris.REGISTRY);

    private OnRdf4j() {
    }
}
