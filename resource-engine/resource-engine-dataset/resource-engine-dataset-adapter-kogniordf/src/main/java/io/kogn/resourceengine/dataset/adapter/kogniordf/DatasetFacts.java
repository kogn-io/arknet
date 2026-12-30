// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package io.kogn.resourceengine.dataset.adapter.kogniordf;

import java.util.List;
import java.util.Optional;
import java.util.stream.Collectors;

import io.kogn.rdf.dataset.hosting.DatasetHandle;
import io.kogn.rdf.dataset.hosting.DatasetId;
import io.kogn.rdf.dataset.hosting.DatasetLifecycle;
import io.kogn.rdf.terms.IRI;
import io.kogn.rdf.terms.Literal;
import io.kogn.rdf.terms.vocab.VocabDct;

import io.kogn.resourceengine.kernel.DatasetKey;
import io.kogn.resourceengine.persistence.SparqlTerms;

/**
 * What the registry and the self-description record about a dataset, looked up by its id alone -
 * for the startup migration and its backup, which know a dataset but not its registration.
 */
final class DatasetFacts {

    private static final DatasetId REGISTRY_DATASET = new DatasetId(DatasetKey.RESERVED_REGISTRY_DATASET);

    private DatasetFacts() {
    }

    /**
     * The dataset's default language as the dataset registry records it. The registry in the registry
     * dataset is the only place it is kept: the self-description in the dataset itself names the
     * dataset but never carries its languages. The dataset is found by the subject of that
     * self-description; a dataset without one, or a storage root without a registry dataset, has none,
     * and no registry dataset is created by asking.
     */
    static Optional<String> defaultLanguage(RegistryIris iris, DatasetLifecycle lifecycle, DatasetId id) {
        List<String> datasets;
        try (DatasetHandle handle = lifecycle.acquire(id)) {
            datasets = handle.sparqlQuery()
                    .select("SELECT ?dataset WHERE { GRAPH <" + iris.identityGraph() + "> { ?dataset a <"
                            + ArkprjVocabulary.PROJECT_TYPE + "> } }")
                    .map(row -> row.getValue("dataset").orElseThrow())
                    .filter(IRI.class::isInstance)
                    .map(dataset -> ((IRI) dataset).getIRIString())
                    .toList();
        }
        if (datasets.isEmpty() || !lifecycle.list().contains(REGISTRY_DATASET)) {
            return Optional.empty();
        }
        String values = datasets.stream().map(SparqlTerms::iriRef).collect(Collectors.joining(" "));
        try (DatasetHandle registry = lifecycle.acquire(REGISTRY_DATASET)) {
            return registry.sparqlQuery()
                    .select("SELECT ?language WHERE { VALUES ?dataset { " + values + " } GRAPH <"
                            + iris.registryGraph() + "> { ?dataset <" + ArkprjVocabulary.DEFAULT_LANGUAGE
                            + "> ?language } }")
                    .map(row -> row.getValue("language").orElseThrow())
                    .filter(Literal.class::isInstance)
                    .map(language -> ((Literal) language).getLexicalForm())
                    .sorted()
                    .findFirst();
        }
    }

    /** The dataset's name as the self-description in the dataset itself records it; the registry is not consulted. */
    static Optional<String> name(RegistryIris iris, DatasetLifecycle lifecycle, DatasetId id) {
        String query = "SELECT ?name WHERE { GRAPH <" + iris.identityGraph() + "> { ?dataset a <"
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
