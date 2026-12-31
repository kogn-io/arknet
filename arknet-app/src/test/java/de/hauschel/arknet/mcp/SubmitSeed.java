// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package de.hauschel.arknet.mcp;

import static de.hauschel.arknet.mcp.OnRdf4j.RESOURCES;
import static de.hauschel.arknet.mcp.OnRdf4j.TURTLE;

import java.time.Clock;
import java.util.List;
import java.util.Objects;

import io.kogn.rdf.dataset.hosting.DatasetLifecycle;

import io.kogn.resourceengine.kernel.DatasetKey;
import io.kogn.resourceengine.kernel.DisplayLocale;
import io.kogn.resourceengine.kernel.UuidResourceIdFactory;
import io.kogn.resourceengine.resource.adapter.kogniordf.KognioRdfResourceRepositoryFactory;
import io.kogn.resourceengine.resource.application.SubmitService;
import io.kogn.resourceengine.resource.application.port.in.SubmitResult;
import io.kogn.resourceengine.resource.application.port.in.SubmittedChange;
import io.kogn.resourceengine.resource.domain.ResourceIriBase;
import io.kogn.resourceengine.resource.rendering.application.ReadService;

/**
 * Seeds a real store for a test the way production writes it: through {@code submit}, one Turtle
 * document at a time, over the dataset lifecycle the test already owns. The engine declares the
 * prefixes itself, so a document names only its activities. Extend with further short forms as tests
 * need them.
 */
public final class SubmitSeed {

    private static final String NEW_RESOURCE = "_:seeded";

    private final DatasetLifecycle lifecycle;
    private final SubmitService submit;

    /**
     * Wires submit over the given lifecycle.
     *
     * @param lifecycle the dataset lifecycle the test's store lives in
     */
    public SubmitSeed(final DatasetLifecycle lifecycle) {
        this.lifecycle = Objects.requireNonNull(lifecycle, "lifecycle");
        final var repository = RESOURCES.over(lifecycle, DisplayLocale.DEFAULT);
        this.submit = new SubmitService(RESOURCES.schema(), repository,
                TURTLE, new UuidResourceIdFactory(ArknetIris.STORE.resourceBase()),
                new ResourceIriBase(ArknetIris.STORE.resourceBase()),
                RESOURCES.prefixes(), KognioRdfResourceRepositoryFactory.handles(lifecycle, ArknetIris.STORE),
                Clock.systemDefaultZone());
    }

    /**
     * Submits a document; the engine declares the prefixes itself.
     *
     * @param dataset  the dataset that is written
     * @param document the activities, as Turtle without prefix declarations
     * @return what the document changed
     */
    public SubmitResult submit(final DatasetKey dataset, final String document) {
        return submit.submit(dataset, document);
    }

    /**
     * Creates one resource. {@code properties} is the predicate-object list of the new resource, for
     * example {@code a skos:Concept ; skos:prefLabel "Term"@en ; skos:definition "Text"@en}.
     *
     * @param dataset    the dataset that is written
     * @param properties the predicate-object list, without subject and final dot
     * @return the business code the store assigned, {@code null} for a type without codes
     */
    public String create(final DatasetKey dataset, final String properties) {
        final SubmitResult result = submit(dataset, "[] a arkres:Create ; arkres:object " + NEW_RESOURCE + " .\n"
                + NEW_RESOURCE + " " + properties + " .\n");
        return codes(result).getFirst();
    }

    /**
     * The business codes of the created resources of a result, in the order the result lists them.
     *
     * @param result what a document changed
     * @return the codes of the created resources; a type without codes yields {@code null}
     */
    public static List<String> codes(final SubmitResult result) {
        return result.changes().stream().filter(change -> change.kind() == SubmittedChange.Kind.CREATED)
                .map(SubmittedChange::code).toList();
    }

    /**
     * The generic read side over the same lifecycle.
     *
     * @param locale the display locale
     * @return the read service
     */
    public ReadService reading(final DisplayLocale locale) {
        return new ReadService(RESOURCES.stored(lifecycle), RESOURCES.types(), locale);
    }
}
