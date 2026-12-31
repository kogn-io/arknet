// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package io.kogn.resourceengine.storebackend.rdf4j;

import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.context.annotation.Bean;

import io.kogn.rdf.dataset.GraphExport;
import io.kogn.rdf.dataset.GraphImport;
import io.kogn.rdf.rdf4j.dataset.GraphExportRdf4j;
import io.kogn.rdf.rdf4j.dataset.GraphImportRdf4j;
import io.kogn.rdf.rdf4j.shacl.ShaclValidationRdf4j;
import io.kogn.rdf.shacl.ShaclValidation;

import io.kogn.resourceengine.persistence.StorageBackend;
import io.kogn.resourceengine.persistence.TurtlePrefixes;

/**
 * Provides the five ports of a storage backend (see {@link StorageBackend}) with RDF4J, as Spring Boot
 * auto-configuration: an application that has this module on its classpath runs on RDF4J (ADR-75).
 *
 * <p><strong>No bean steps back.</strong> None carries a condition on a missing bean: with one, a
 * second backend on the classpath would silently leave part of one of them unused, port by port. Every
 * bean is always there, and the wiring refuses to start when a port has more than one.</p>
 *
 * <p><strong>The bean names carry the technology.</strong> A definition of the same name replaces an
 * earlier one where an application allows that, and would hide a second backend from the wiring's
 * check. The prefix {@code rdf4j} keeps the names apart from those of any other backend.</p>
 */
@AutoConfiguration
public class Rdf4jStorageBackendAutoConfiguration {

    @Bean
    StorageBackend rdf4jStorageBackend() {
        return new Rdf4jStorageBackend();
    }

    @Bean
    TurtlePrefixes rdf4jTurtlePrefixes() {
        return new Rdf4jTurtlePrefixes();
    }

    @Bean
    ShaclValidation rdf4jShaclValidation() {
        return new ShaclValidationRdf4j();
    }

    @Bean
    GraphImport rdf4jGraphImport() {
        return new GraphImportRdf4j();
    }

    @Bean
    GraphExport rdf4jGraphExport() {
        return new GraphExportRdf4j();
    }
}
