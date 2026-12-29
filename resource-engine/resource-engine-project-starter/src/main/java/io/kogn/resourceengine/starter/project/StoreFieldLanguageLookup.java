// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package io.kogn.resourceengine.starter.project;

import java.util.Map;
import java.util.Objects;
import java.util.Set;

import io.kogn.rdf.dataset.hosting.DatasetId;

import io.kogn.resourceengine.kernel.ProjectId;
import io.kogn.resourceengine.mcpsupport.FieldLanguageLookup;
import io.kogn.resourceengine.persistence.StoreReader;

/**
 * The resource store's {@link FieldLanguageLookup}: answers "which languages does this field
 * already carry" out of the same generic store read path that backs {@code store_overview} and
 * {@code store_check}, for every bounded context alike (kogn-io/arknet#474).
 *
 * <p>The mapping this class exists for is the one no other layer may make: a {@link ProjectId}
 * names the project's own dataset, while a <em>project registry record</em> lives in the reserved
 * system dataset, which {@link ProjectId} cannot express. To {@link StoreReader} each is
 * a dataset id and a graph; deciding which ones a question means is wiring work outside every
 * bounded context, exactly like {@link RegisteredAnchorProjectResolver}'s routing.</p>
 */
public final class StoreFieldLanguageLookup implements FieldLanguageLookup {

    /** The registry's home - the one dataset no {@link ProjectId} may name. */
    private static final DatasetId SYSTEM_DATASET = new DatasetId(ProjectId.RESERVED_SYSTEM_DATASET);

    private final StoreReader reader;
    private final String contentGraph;
    private final String registryGraph;

    /**
     * @param reader the generic store read path (must not be {@code null})
     * @param contentGraph the absolute IRI of the content graph of a project dataset (must not be
     *                     {@code null})
     * @param registryGraph the absolute IRI of the graph the registry records lie in, inside the
     *                      reserved system dataset (must not be {@code null})
     */
    public StoreFieldLanguageLookup(final StoreReader reader, final String contentGraph, final String registryGraph) {
        this.reader = Objects.requireNonNull(reader, "reader");
        this.contentGraph = Objects.requireNonNull(contentGraph, "contentGraph");
        this.registryGraph = Objects.requireNonNull(registryGraph, "registryGraph");
    }

    @Override
    public Map<String, Set<String>> ofResource(final ProjectId projectId, final String code) {
        Objects.requireNonNull(projectId, "projectId");
        Objects.requireNonNull(code, "code");
        return reader.languageTagsByField(new DatasetId(projectId.value()), contentGraph, code);
    }

    @Override
    public Map<String, Set<String>> ofProjectRegistration(final String projectLabel) {
        Objects.requireNonNull(projectLabel, "projectLabel");
        return reader.languageTagsByField(SYSTEM_DATASET, registryGraph, projectLabel);
    }
}
