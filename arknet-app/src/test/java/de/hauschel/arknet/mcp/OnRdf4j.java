// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package de.hauschel.arknet.mcp;

import io.kogn.rdf.dataset.GraphImport;
import io.kogn.rdf.rdf4j.dataset.GraphImportRdf4j;
import io.kogn.rdf.rdf4j.shacl.ShaclValidationRdf4j;
import io.kogn.rdf.shacl.ShaclValidation;

import io.kogn.resourceengine.persistence.StorageBackend;
import io.kogn.resourceengine.resource.adapter.kogniordf.KognioRdfResourceRepositoryFactory;
import io.kogn.resourceengine.storebackend.rdf4j.Rdf4jStorageBackend;
import io.kogn.resourceengine.storebackend.rdf4j.Rdf4jTurtlePrefixes;

/**
 * The repository factory over the RDF4J backend, for tests that run against a real store. What it is
 * handed here is what the backend of the daemon provides as beans.
 */
public final class OnRdf4j {

    /** Assembles generic resource access over RDF4J. */
    public static final KognioRdfResourceRepositoryFactory RESOURCES = new KognioRdfResourceRepositoryFactory(
            new ShaclValidationRdf4j(), new GraphImportRdf4j(), new Rdf4jTurtlePrefixes(), ArknetIris.STORE);

    /** Reads a submitted document, and any Turtle a test writes. */
    public static final GraphImport TURTLE = new GraphImportRdf4j();

    /** Opens stores, and reads back what a daemon under test left behind. */
    public static final StorageBackend STORAGE = new Rdf4jStorageBackend();

    /** Validates against the shapes. */
    public static final ShaclValidation VALIDATION = new ShaclValidationRdf4j();

    private OnRdf4j() {
    }
}
