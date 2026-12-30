// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package io.kogn.resourceengine.resource.application.port.in;

import io.kogn.resourceengine.kernel.DatasetKey;
import io.kogn.resourceengine.permission.User;
import io.kogn.resourceengine.resource.domain.ResourceReadConflictException;

/**
 * Reads a resource as it is stored, as an RDF document in a format the caller chooses: its own
 * statements, those of the children it owns and of the blank nodes reachable from them. The same read as
 * {@link ReadStoredResources}, for a caller that wants bytes instead of a graph.
 *
 * <p>Which formats exist is decided by the storage backend of the application; {@code text/turtle} is
 * always among them.</p>
 */
public interface ReadResourceDocument {

    /**
     * Reads the resource a handle names.
     *
     * <p>The document carries no graph name. If its format has prefixes, it declares those of the shipped
     * files.</p>
     *
     * @param datasetKey the dataset to read
     * @param user       the user on whose behalf the call reads, {@link User#NOT_NAMED} if there is none.
     *                   It has no effect yet: it is not checked, resolved or stored
     * @param handle     a business code such as {@code TASK-1}, a full IRI, or a prefixed name over the
     *                   prefixes of the shipped files
     * @param mediaType  the format, as a media type without parameters such as {@code text/turtle}, in
     *                   any case
     * @return the resource, its deletion, or why the handle names no single resource
     * @throws IllegalArgumentException if the format is not available; the message lists those that are
     * @throws ResourceReadConflictException if writes got in the way on every attempt
     */
    DocumentReading read(DatasetKey datasetKey, User user, String handle, String mediaType);
}
