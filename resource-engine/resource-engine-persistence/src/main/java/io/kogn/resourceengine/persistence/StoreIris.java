// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package io.kogn.resourceengine.persistence;

import java.util.List;
import java.util.stream.Stream;

import io.kogn.rdf.terms.IRI;
import io.kogn.rdf.versioning.VersioningGraphs;

import io.kogn.resourceengine.kernel.UuidResourceIdFactory;

/**
 * The IRIs of a project dataset that belong to the application, not to this library: the base its
 * resources are minted under (ADR-76) and the base of the names of the internal graphs. The library
 * fixes only the local names of the graphs; it has no default for either base.
 *
 * <p>The {@linkplain #contentGraph() content graph} is the one graph every model resource of a
 * project lives in, whatever its type (ADR-63): resource types differ by their class, not by their
 * graph. It is the draft view of the library versioning (ADR-61), so every read path names it
 * explicitly - a query without {@code GRAPH} would also see the published view and the library's own
 * graphs.</p>
 *
 * <p>Changing a base over existing data moves nothing: the graphs under the former base are no longer
 * read, and new resources lie under another base than the existing ones.</p>
 *
 * @param resourceBase the base of the IRIs of new resources, in the form of
 *                     {@link UuidResourceIdFactory#requireBase}
 * @param graphBase    the base of the names of the internal graphs, in the same form
 */
public record StoreIris(String resourceBase, String graphBase) {

    /**
     * @throws IllegalArgumentException if a base is not of the expected form
     */
    public StoreIris {
        UuidResourceIdFactory.requireBase(resourceBase);
        UuidResourceIdFactory.requireBase(graphBase);
    }

    /** @return the content graph, the one graph holding the model */
    public String contentGraph() {
        return graphBase + "content";
    }

    /**
     * The graph holding the business code of each deleted resource, as
     * {@code <tombstone entry> dcterms:identifier "code"}. It lies beside the library's graphs and
     * carries no model resource.
     *
     * @return the graph IRI
     */
    public String retainedCodesGraph() {
        return graphBase + "retained-codes";
    }

    /** @return the graph of each project dataset that records the migration steps that ran on it */
    public String schemaGraph() {
        return graphBase + "schema";
    }

    /**
     * The IRI a recorded migration step is named by.
     *
     * @param stepId the step id
     * @return the step's IRI
     */
    public String schemaStep(String stepId) {
        return schemaGraph() + "/step/" + stepId;
    }

    /** @return the graph an export carries its envelope in; it is never stored, see {@link ExportMetadata} */
    public String exportMetadataGraph() {
        return graphBase + "export-metadata";
    }

    /**
     * The graphs this library adds to a project dataset besides its {@linkplain #contentGraph()
     * content graph}: the library versioning's own graphs (published view, history, content store,
     * configuration), the {@linkplain #retainedCodesGraph() retained codes} of deleted resources and
     * the {@linkplain #schemaGraph() steps} the schema migration recorded. Nobody wrote them as part
     * of the model.
     *
     * <p>A graph another component keeps in the same dataset is not listed: whoever composes the
     * application names it to {@link SchemaMigration} and {@link SchemaStateRefusingDatasetLifecycle},
     * the two places that tell data from machinery.</p>
     *
     * <p>No read path filters by this list: every read of the model names the content graph alone,
     * which is what leaves these graphs out. The list documents what a dataset holds besides the
     * model, and tests use it to check that none of these graphs reaches a model read.</p>
     *
     * @return the graph IRIs
     */
    public List<String> infrastructureGraphs() {
        return Stream.concat(
                VersioningGraphs.ALL.stream().map(IRI::getIRIString),
                Stream.of(retainedCodesGraph(), schemaGraph()))
                .toList();
    }
}
