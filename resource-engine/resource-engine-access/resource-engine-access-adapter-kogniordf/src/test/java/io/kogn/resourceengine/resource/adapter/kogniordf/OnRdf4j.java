// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package io.kogn.resourceengine.resource.adapter.kogniordf;

import io.kogn.rdf.dataset.GraphImport;
import io.kogn.rdf.rdf4j.dataset.GraphImportRdf4j;
import io.kogn.rdf.rdf4j.shacl.ShaclValidationRdf4j;

import io.kogn.resourceengine.storebackend.rdf4j.Rdf4jTurtlePrefixes;

/**
 * The repository factory over the RDF4J backend, for tests that run against a real store. The factory itself names
 * no backend; what it is handed here is what an application's backend provides as beans.
 */
final class OnRdf4j {

    /** Assembles generic resource access over RDF4J. */
    static final KognioRdfResourceRepositoryFactory RESOURCES = new KognioRdfResourceRepositoryFactory(
            new ShaclValidationRdf4j(), new GraphImportRdf4j(), new Rdf4jTurtlePrefixes(), ExampleIris.STORE);

    /** Reads a submitted document, and any Turtle a test writes. */
    static final GraphImport TURTLE = new GraphImportRdf4j();

    private OnRdf4j() {
    }
}
