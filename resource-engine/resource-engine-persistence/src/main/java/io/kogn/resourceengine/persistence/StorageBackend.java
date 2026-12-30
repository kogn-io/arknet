// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package io.kogn.resourceengine.persistence;

import java.nio.file.Path;

import io.kogn.rdf.dataset.hosting.DatasetLifecycle;

/**
 * Opens a store at a location and backs up what it keeps there - the part of a storage backend that
 * knows where and how the data lies.
 *
 * <p><strong>What a backend is.</strong> The implementation of technology-neutral ports with one
 * storage technology, in a module of its own that belongs to no component (ADR-74). It provides five:
 * this one, {@link TurtlePrefixes}, and the RDF library's
 * {@code io.kogn.rdf.shacl.ShaclValidation}, {@code io.kogn.rdf.dataset.GraphImport} and
 * {@code io.kogn.rdf.dataset.GraphExport}, which decides the formats a resource can be read in. Whoever
 * works on the store gets them handed in and names no backend; the application includes the module of
 * the one backend it runs on (ADR-75).</p>
 *
 * <p><strong>Why opening and backing up are one port.</strong> A backup copies files the backend laid
 * out. Taken by a different backend than the one that opened the store, it would copy the wrong
 * directory or nothing.</p>
 *
 * <p>A backend never opens a store on its own: when a store is opened, whether something guards the
 * location and whether data is migrated is decided by the caller.</p>
 */
public interface StorageBackend {

    /**
     * Opens the persistent store under a location. Opening does not lock the location as a whole; a
     * dataset another process holds open is refused when it is acquired, with
     * {@code io.kogn.rdf.dataset.hosting.DatasetStoreLockedException}.
     *
     * @param storageRoot the directory the store persists into
     * @return the lifecycle every dataset of the store is acquired from; the caller shuts it down
     */
    DatasetLifecycle open(Path storageRoot);

    /**
     * The backup that fits a store {@link #open} opens under the same location. A migration takes it
     * before it changes a dataset.
     *
     * @param storageRoot   the directory the store persists into
     * @param daemonVersion the version of the daemon taking the backup, recorded with it
     * @param names         tells the dataset name recorded with the backup
     * @return the backup
     */
    MigrationBackup migrationBackup(Path storageRoot, String daemonVersion, DatasetNameLookup names);
}
