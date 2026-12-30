// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package io.kogn.resourceengine.starter.dataset;

import java.util.Map;
import java.util.Objects;
import java.util.Set;

import io.kogn.rdf.dataset.hosting.DatasetId;

import io.kogn.resourceengine.kernel.DatasetKey;
import io.kogn.resourceengine.mcpsupport.FieldLanguageLookup;
import io.kogn.resourceengine.persistence.StoreReader;

/**
 * The resource store's {@link FieldLanguageLookup}: answers "which languages does this field
 * already carry" out of the same generic store read path that backs {@code store_overview} and
 * {@code store_check}, for every bounded context alike (kogn-io/arknet#474).
 *
 * <p>The mapping this class exists for is the one no other layer may make: a {@link DatasetKey}
 * names the dataset itself, while a <em>dataset registry record</em> lives in the reserved
 * registry dataset, which {@link DatasetKey} cannot express. To {@link StoreReader} each is
 * a dataset id and a graph; deciding which ones a question means is wiring work outside every
 * bounded context, exactly like {@link RegisteredAnchorDatasetResolver}'s routing.</p>
 */
public final class StoreFieldLanguageLookup implements FieldLanguageLookup {

    /** The registry's home - the one dataset no {@link DatasetKey} may name. */
    private static final DatasetId REGISTRY_DATASET = new DatasetId(DatasetKey.RESERVED_REGISTRY_DATASET);

    private final StoreReader reader;
    private final String contentGraph;
    private final String registryGraph;

    /**
     * @param reader the generic store read path (must not be {@code null})
     * @param contentGraph the absolute IRI of the content graph of a dataset (must not be
     *                     {@code null})
     * @param registryGraph the absolute IRI of the graph the registry records lie in, inside the
     *                      reserved registry dataset (must not be {@code null})
     */
    public StoreFieldLanguageLookup(final StoreReader reader, final String contentGraph, final String registryGraph) {
        this.reader = Objects.requireNonNull(reader, "reader");
        this.contentGraph = Objects.requireNonNull(contentGraph, "contentGraph");
        this.registryGraph = Objects.requireNonNull(registryGraph, "registryGraph");
    }

    @Override
    public Map<String, Set<String>> ofResource(final DatasetKey datasetKey, final String code) {
        Objects.requireNonNull(datasetKey, "datasetKey");
        Objects.requireNonNull(code, "code");
        return reader.languageTagsByField(new DatasetId(datasetKey.value()), contentGraph, code);
    }

    @Override
    public Map<String, Set<String>> ofDatasetRegistration(final String datasetLabel) {
        Objects.requireNonNull(datasetLabel, "datasetLabel");
        return reader.languageTagsByField(REGISTRY_DATASET, registryGraph, datasetLabel);
    }
}
