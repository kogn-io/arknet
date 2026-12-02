// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package de.hauschel.arknet.mcp;

import java.time.Clock;
import java.util.List;
import java.util.Objects;

import io.kogn.rdf.dataset.hosting.DatasetLifecycle;

import de.hauschel.arknet.kernel.DisplayLocale;
import de.hauschel.arknet.kernel.ProjectId;
import de.hauschel.arknet.kernel.UuidResourceIdFactory;
import de.hauschel.arknet.resource.adapter.kogniordf.KognioRdfResourceRepositoryFactory;
import de.hauschel.arknet.resource.application.ReadService;
import de.hauschel.arknet.resource.application.SubmitService;
import de.hauschel.arknet.resource.application.port.in.SubmitResult;
import de.hauschel.arknet.resource.application.port.in.SubmittedChange;

/**
 * Seeds a real store for a test the way production writes it: through {@code submit}, one Turtle
 * document at a time, over the dataset lifecycle the test already owns. Prefixes are prepended, so
 * a document names only its activities. Extend with further short forms as tests need them.
 */
public final class SubmitSeed {

    /** The prefixes every seeded document may use. */
    public static final String PREFIXES = """
            @prefix arkres:  <https://w3id.org/arknet/resource#> .
            @prefix arknet:  <https://w3id.org/arknet/core#> .
            @prefix arkreq:  <https://w3id.org/arknet/requirements#> .
            @prefix arkarch: <https://w3id.org/arknet/architecture#> .
            @prefix arkddd:  <https://w3id.org/arknet/ddd#> .
            @prefix arkact:  <https://w3id.org/arknet/actor#> .
            @prefix oslc_rm: <http://open-services.net/ns/rm#> .
            @prefix skos:    <http://www.w3.org/2004/02/skos/core#> .
            @prefix dcterms: <http://purl.org/dc/terms/> .
            """;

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
        final var repository = KognioRdfResourceRepositoryFactory.over(lifecycle, DisplayLocale.DEFAULT);
        this.submit = new SubmitService(KognioRdfResourceRepositoryFactory.schema(), repository,
                KognioRdfResourceRepositoryFactory.parser(), new UuidResourceIdFactory(),
                KognioRdfResourceRepositoryFactory.prefixes(), KognioRdfResourceRepositoryFactory.handles(lifecycle),
                Clock.systemDefaultZone());
    }

    /**
     * Submits a document; {@link #PREFIXES} are prepended.
     *
     * @param project  the project whose dataset is written
     * @param document the activities, as Turtle without prefix declarations
     * @return what the document changed
     */
    public SubmitResult submit(final ProjectId project, final String document) {
        return submit.submit(project, PREFIXES + document);
    }

    /**
     * Creates one resource. {@code properties} is the predicate-object list of the new resource, for
     * example {@code a skos:Concept ; skos:prefLabel "Term"@en ; skos:definition "Text"@en}.
     *
     * @param project    the project whose dataset is written
     * @param properties the predicate-object list, without subject and final dot
     * @return the business code the store assigned, {@code null} for a type without codes
     */
    public String create(final ProjectId project, final String properties) {
        final SubmitResult result = submit(project, "[] a arkres:Create ; arkres:object " + NEW_RESOURCE + " .\n"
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
        return KognioRdfResourceRepositoryFactory.reading(lifecycle, locale);
    }
}
