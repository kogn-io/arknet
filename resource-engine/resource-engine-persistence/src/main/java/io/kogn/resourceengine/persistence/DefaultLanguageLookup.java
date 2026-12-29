// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package io.kogn.resourceengine.persistence;

import java.util.Optional;

import io.kogn.rdf.dataset.hosting.DatasetId;
import io.kogn.rdf.dataset.hosting.DatasetLifecycle;

/**
 * Tells the default language of the project a dataset belongs to. Where that language is recorded is
 * not known here; {@link SchemaMigration} hands the answer to its steps.
 */
@FunctionalInterface
public interface DefaultLanguageLookup {

    /**
     * @param lifecycle the lifecycle the dataset is open in; the caller holds no lease on it
     * @param id        the project dataset
     * @return the default language as a BCP-47 tag, or empty if none is recorded
     */
    Optional<String> defaultLanguage(DatasetLifecycle lifecycle, DatasetId id);
}
