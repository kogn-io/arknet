// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package io.kogn.resourceengine.resource.domain;

/** Whether the current state of a resource was ever published and whether it changed since. */
public enum PublishState {
    /** No history entry exists: the resource was written past the versioning, or never. */
    NEVER_PUBLISHED,
    /** The current state is the latest published version. */
    PUBLISHED_UNCHANGED,
    /** The current state differs from the latest published version. */
    PUBLISHED_WITH_UNPUBLISHED_CHANGES,
    /** The resource is deleted. */
    DELETED
}
