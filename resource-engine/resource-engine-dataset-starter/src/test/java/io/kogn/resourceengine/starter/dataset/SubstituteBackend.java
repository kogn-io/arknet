// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package io.kogn.resourceengine.starter.dataset;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Path;
import java.util.EnumSet;
import java.util.Map;
import java.util.SequencedMap;
import java.util.Set;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import io.kogn.rdf.dataset.GraphExport;
import io.kogn.rdf.dataset.GraphImport;
import io.kogn.rdf.dataset.hosting.DatasetLifecycle;
import io.kogn.rdf.rdf4j.dataset.GraphExportRdf4j;
import io.kogn.rdf.rdf4j.dataset.GraphImportRdf4j;
import io.kogn.rdf.rdf4j.shacl.ShaclValidationRdf4j;
import io.kogn.rdf.shacl.ShaclValidation;
import io.kogn.rdf.terms.Graph;
import io.kogn.rdf.terms.IRI;
import io.kogn.rdf.terms.ReadableGraph;

import io.kogn.resourceengine.persistence.DatasetNameLookup;
import io.kogn.resourceengine.persistence.MigrationBackup;
import io.kogn.resourceengine.persistence.StorageBackend;
import io.kogn.resourceengine.persistence.TurtlePrefixes;
import io.kogn.resourceengine.storebackend.rdf4j.Rdf4jStorageBackend;
import io.kogn.resourceengine.storebackend.rdf4j.Rdf4jTurtlePrefixes;

/**
 * A substitute for each port of a storage backend, for a context without the backend's
 * auto-configuration. Each records that the wiring reached the store through it and then answers with
 * RDF4J, so writing and reading work as with a real backend. A copy of the class of that
 * name in the tests of the base starter, which this module cannot depend on.
 */
@Configuration(proxyBeanMethods = false)
class SubstituteBackend {

    /** The ports, by what each of them is for. */
    enum Port {
        STORAGE_BACKEND, SHACL_VALIDATION, GRAPH_IMPORT, GRAPH_EXPORT, TURTLE_PREFIXES
    }

    /** The substitutes the wiring used so far. */
    static final class Used {

        private final Set<Port> ports = EnumSet.noneOf(Port.class);

        Set<Port> ports() {
            return ports;
        }
    }

    @Bean
    Used used() {
        return new Used();
    }

    @Bean
    StorageBackend substituteStorageBackend(final Used used) {
        StorageBackend real = new Rdf4jStorageBackend();
        return new StorageBackend() {
            @Override
            public DatasetLifecycle open(final Path storageRoot) {
                used.ports.add(Port.STORAGE_BACKEND);
                return real.open(storageRoot);
            }

            @Override
            public MigrationBackup migrationBackup(final Path storageRoot, final String daemonVersion,
                    final DatasetNameLookup names) {
                return real.migrationBackup(storageRoot, daemonVersion, names);
            }
        };
    }

    @Bean
    ShaclValidation substituteShaclValidation(final Used used) {
        ShaclValidation real = new ShaclValidationRdf4j();
        return (data, shapes, options) -> {
            used.ports.add(Port.SHACL_VALIDATION);
            return real.validate(data, shapes, options);
        };
    }

    @Bean
    GraphImport substituteGraphImport(final Used used) {
        GraphImport real = new GraphImportRdf4j();
        return new GraphImport() {
            @Override
            public Graph readTurtle(final InputStream turtle, final IRI base) {
                used.ports.add(Port.GRAPH_IMPORT);
                return real.readTurtle(turtle, base);
            }

            @Override
            public Graph readTurtle(final InputStream turtle) {
                used.ports.add(Port.GRAPH_IMPORT);
                return real.readTurtle(turtle);
            }
        };
    }

    @Bean
    GraphExport substituteGraphExport(final Used used) {
        GraphExport real = new GraphExportRdf4j();
        return new GraphExport() {
            @Override
            public Set<String> mediaTypes() {
                return real.mediaTypes();
            }

            @Override
            public void write(final OutputStream out, final ReadableGraph graph, final String mediaType,
                    final Map<String, String> prefixes) {
                used.ports.add(Port.GRAPH_EXPORT);
                real.write(out, graph, mediaType, prefixes);
            }
        };
    }

    @Bean
    TurtlePrefixes substituteTurtlePrefixes(final Used used) {
        TurtlePrefixes real = new Rdf4jTurtlePrefixes();
        return new TurtlePrefixes() {
            @Override
            public SequencedMap<String, String> read(final InputStream turtle) throws IOException {
                used.ports.add(Port.TURTLE_PREFIXES);
                return real.read(turtle);
            }
        };
    }
}
