// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package de.hauschel.arknet.resourcestore.project;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Path;
import java.util.EnumSet;
import java.util.SequencedMap;
import java.util.Set;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import io.kogn.rdf.dataset.GraphImport;
import io.kogn.rdf.dataset.hosting.DatasetLifecycle;
import io.kogn.rdf.rdf4j.dataset.GraphImportRdf4j;
import io.kogn.rdf.rdf4j.shacl.ShaclValidationRdf4j;
import io.kogn.rdf.shacl.ShaclValidation;
import io.kogn.rdf.terms.Graph;
import io.kogn.rdf.terms.IRI;

import de.hauschel.arknet.persistence.DatasetNameLookup;
import de.hauschel.arknet.persistence.MigrationBackup;
import de.hauschel.arknet.persistence.StorageBackend;
import de.hauschel.arknet.persistence.TurtlePrefixes;
import de.hauschel.arknet.storebackend.rdf4j.Rdf4jStorageBackend;
import de.hauschel.arknet.storebackend.rdf4j.Rdf4jTurtlePrefixes;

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
        STORAGE_BACKEND, SHACL_VALIDATION, GRAPH_IMPORT, TURTLE_PREFIXES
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
