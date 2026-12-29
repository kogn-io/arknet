// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package io.kogn.resourceengine.project.adapter.kogniordf;

import java.util.List;
import java.util.Optional;
import java.util.stream.Collectors;

import io.kogn.rdf.dataset.hosting.DatasetHandle;
import io.kogn.rdf.dataset.hosting.DatasetId;
import io.kogn.rdf.dataset.hosting.DatasetLifecycle;
import io.kogn.rdf.terms.IRI;
import io.kogn.rdf.terms.Literal;
import io.kogn.rdf.terms.vocab.VocabDct;

import io.kogn.resourceengine.kernel.ProjectId;
import io.kogn.resourceengine.persistence.SparqlTerms;

/**
 * What the project registry records about the project a dataset belongs to, looked up by the dataset
 * alone - for the startup migration and its backup, which know a dataset and no project.
 */
final class ProjectDatasetFacts {

    private static final DatasetId SYSTEM_DATASET = new DatasetId(ProjectId.RESERVED_SYSTEM_DATASET);

    private ProjectDatasetFacts() {
    }

    /**
     * The project's default language as the project registry records it. The registry in the system
     * dataset is the only place it is kept: the self-description in the project's own dataset names the
     * project but never carries its languages. The project is found by the subject of that
     * self-description; a dataset without one, or a storage root without a system dataset, has none,
     * and no system dataset is created by asking.
     */
    static Optional<String> defaultLanguage(RegistryIris iris, DatasetLifecycle lifecycle, DatasetId id) {
        List<String> projects;
        try (DatasetHandle handle = lifecycle.acquire(id)) {
            projects = handle.sparqlQuery()
                    .select("SELECT ?project WHERE { GRAPH <" + iris.identityGraph() + "> { ?project a <"
                            + ArkprjVocabulary.PROJECT_TYPE + "> } }")
                    .map(row -> row.getValue("project").orElseThrow())
                    .filter(IRI.class::isInstance)
                    .map(project -> ((IRI) project).getIRIString())
                    .toList();
        }
        if (projects.isEmpty() || !lifecycle.list().contains(SYSTEM_DATASET)) {
            return Optional.empty();
        }
        String values = projects.stream().map(SparqlTerms::iriRef).collect(Collectors.joining(" "));
        try (DatasetHandle registry = lifecycle.acquire(SYSTEM_DATASET)) {
            return registry.sparqlQuery()
                    .select("SELECT ?language WHERE { VALUES ?project { " + values + " } GRAPH <"
                            + iris.registryGraph() + "> { ?project <" + ArkprjVocabulary.DEFAULT_LANGUAGE
                            + "> ?language } }")
                    .map(row -> row.getValue("language").orElseThrow())
                    .filter(Literal.class::isInstance)
                    .map(language -> ((Literal) language).getLexicalForm())
                    .sorted()
                    .findFirst();
        }
    }

    /** The project's name as the self-description in its own dataset records it; the registry is not consulted. */
    static Optional<String> name(RegistryIris iris, DatasetLifecycle lifecycle, DatasetId id) {
        String query = "SELECT ?name WHERE { GRAPH <" + iris.identityGraph() + "> { ?project a <"
                + ArkprjVocabulary.PROJECT_TYPE + "> ; <" + VocabDct.IDENTIFIER.getIRIString() + "> ?name } }";
        try (DatasetHandle handle = lifecycle.acquire(id)) {
            return handle.sparqlQuery().select(query)
                    .map(row -> row.getValue("name").orElseThrow())
                    .filter(Literal.class::isInstance)
                    .map(name -> ((Literal) name).getLexicalForm())
                    .sorted()
                    .findFirst();
        }
    }
}
