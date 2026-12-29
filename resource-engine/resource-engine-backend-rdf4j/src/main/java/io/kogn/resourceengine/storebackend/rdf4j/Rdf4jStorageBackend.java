// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package io.kogn.resourceengine.storebackend.rdf4j;

import java.nio.file.Path;
import java.util.Objects;

import io.kogn.rdf.dataset.hosting.DatasetLifecycle;
import io.kogn.rdf.dataset.hosting.DatasetStoreConfig;
import io.kogn.rdf.rdf4j.dataset.hosting.DatasetLifecycleRdf4j;

import io.kogn.resourceengine.persistence.DatasetNameLookup;
import io.kogn.resourceengine.persistence.MigrationBackup;
import io.kogn.resourceengine.persistence.StorageBackend;

/**
 * RDF4J as storage backend: one {@code NativeStore} per dataset, each in a directory of its own under
 * the storage root, backed up by copying that directory ({@link StorageFolderBackup}).
 */
public final class Rdf4jStorageBackend implements StorageBackend {

    @Override
    public DatasetLifecycle open(final Path storageRoot) {
        Objects.requireNonNull(storageRoot, "storageRoot");
        return new DatasetLifecycleRdf4j(DatasetStoreConfig.persistentDefault(), storageRoot);
    }

    @Override
    public MigrationBackup migrationBackup(final Path storageRoot, final String daemonVersion,
            final DatasetNameLookup names) {
        return new StorageFolderBackup(storageRoot, daemonVersion, names);
    }
}
