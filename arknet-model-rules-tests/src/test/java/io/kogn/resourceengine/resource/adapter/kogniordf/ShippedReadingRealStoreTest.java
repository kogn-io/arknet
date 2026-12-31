// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package io.kogn.resourceengine.resource.adapter.kogniordf;

import static io.kogn.resourceengine.resource.adapter.kogniordf.OnRdf4j.RESOURCES;
import static io.kogn.resourceengine.resource.adapter.kogniordf.OnRdf4j.TURTLE;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;
import java.time.Clock;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Stream;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

import io.kogn.rdf.dataset.hosting.DatasetLifecycle;
import io.kogn.rdf.dataset.hosting.DatasetStoreConfig;
import io.kogn.rdf.rdf4j.dataset.hosting.DatasetLifecycleRdf4j;
import io.kogn.rdf.terms.IRI;
import io.kogn.rdf.terms.SimpleRdf;

import io.kogn.resourceengine.kernel.DisplayLocale;
import io.kogn.resourceengine.kernel.UuidResourceIdFactory;
import io.kogn.resourceengine.permission.User;
import io.kogn.resourceengine.resource.application.SubmitService;
import io.kogn.resourceengine.resource.application.port.in.DescribeResourceType;
import io.kogn.resourceengine.resource.application.port.in.FieldDescription.Kind;
import io.kogn.resourceengine.resource.application.port.in.FieldDescription.Presence;
import io.kogn.resourceengine.resource.application.port.in.ResourceTypeDescription;
import io.kogn.resourceengine.resource.application.port.in.ResourceTypeSummary;
import io.kogn.resourceengine.resource.application.port.in.SubmittedChange;
import io.kogn.resourceengine.resource.domain.ResourceIriBase;
import io.kogn.resourceengine.resource.domain.ResourceSchema;
import io.kogn.resourceengine.resource.rendering.application.ReadService;
import io.kogn.resourceengine.resource.rendering.application.port.in.ListedResource;
import io.kogn.resourceengine.resource.rendering.application.port.in.RenderedField;
import io.kogn.resourceengine.resource.rendering.application.port.in.RenderedResource;
import io.kogn.resourceengine.resource.rendering.application.port.in.RenderedValue;
import io.kogn.resourceengine.resource.rendering.application.port.in.ResourceListing;
import io.kogn.resourceengine.resource.rendering.application.port.in.ResourceReading;

/**
 * The read path over the resource types arknet ships, against a real store: every type reads back
 * and lists what its {@code describe} example wrote.
 */
class ShippedReadingRealStoreTest {

    private static final DescribeResourceType DESCRIBER =
            RESOURCES.describer(DisplayLocale.DEFAULT);
    private static final ResourceSchema SCHEMA = RESOURCES.schema();

    @TempDir
    Path storageRoot;

    private DatasetLifecycle lifecycle;
    private SubmitService submit;
    private ReadService reading;

    @BeforeEach
    void setUp() {
        lifecycle = new DatasetLifecycleRdf4j(DatasetStoreConfig.persistentDefault(), storageRoot);
        submit = new SubmitService(RESOURCES.schema(),
                RESOURCES.over(lifecycle, DisplayLocale.DEFAULT),
                TURTLE, new UuidResourceIdFactory(ArknetIris.STORE.resourceBase()),
                new ResourceIriBase(ArknetIris.STORE.resourceBase()),
                RESOURCES.prefixes(), KognioRdfResourceRepositoryFactory.handles(lifecycle, ArknetIris.STORE),
                Clock.systemDefaultZone());
        reading = new ReadService(RESOURCES.stored(lifecycle), RESOURCES.types(), DisplayLocale.DEFAULT);
    }

    @AfterEach
    void tearDown() {
        lifecycle.shutDownAll();
    }

    static Stream<ResourceTypeSummary> resourceTypes() {
        return DESCRIBER.catalog(null).types().stream();
    }

    @ParameterizedTest
    @MethodSource("resourceTypes")
    void everyTypeReadsBackWhatItsExampleWrote(final ResourceTypeSummary type) {
        // given
        ResourceTypeDescription description = DESCRIBER.describe(type.name(), "en");
        Optional<String> codePrefix = description.summary().codePrefix();
        SubmittedChange created = submit.submit(ShippedModelFixtures.DATASET, description.example()).changes().stream()
                .filter(change -> codePrefix.map(prefix -> change.code() != null && change.code().startsWith(prefix))
                        .orElse(change.code() == null))
                .findFirst().orElseThrow();
        String handle = created.code() != null ? created.code() : created.iri();

        // when
        RenderedResource resource = found(handle);

        // then
        assertEquals(handle, resource.handle());
        assertEquals(description.summary().label(), resource.typeLabel());
        IRI typeIri = new SimpleRdf().createIRI(description.summary().iri());
        assertEquals(!SCHEMA.labelFields(Set.of(typeIri)).isEmpty(), resource.label().isPresent(),
                resource.toString());
        if (resource.label().isEmpty()) {
            assertEquals(resource.typeLabel() + " " + handle, resource.displayLabel());
        }
        assertTrue(resource.created().isPresent(), "every write publishes");
        description.fields().stream().filter(field -> field.kind() == Kind.CHILDREN).forEach(owned -> assertTrue(
                values(resource.fields(), owned.iri()).stream().allMatch(RenderedValue.Child.class::isInstance),
                owned.name()));
        assertTrue(resource.fields().stream().map(RenderedField::iri).toList()
                .containsAll(description.fields().stream()
                        .filter(field -> field.presence() == Presence.REQUIRED)
                        .map(field -> field.iri())
                        .toList()),
                "every required field the example wrote is rendered");
    }

    @ParameterizedTest
    @MethodSource("resourceTypes")
    void everyTypeListsWhatItsExampleWroteByLabelAndByPrefixedName(final ResourceTypeSummary type) {
        // given
        ResourceTypeDescription description = DESCRIBER.describe(type.name(), "en");
        SubmittedChange created = submit.submit(ShippedModelFixtures.DATASET, description.example()).changes().stream()
                .filter(change -> type.codePrefix().map(prefix -> change.code() != null
                        && change.code().startsWith(prefix)).orElse(change.code() == null))
                .findFirst().orElseThrow();
        String handle = created.code() != null ? created.code() : created.iri();

        // when
        ResourceListing byLabel = reading.list(ShippedModelFixtures.DATASET, User.NOT_NAMED,
                type.label(), null, "en", false, 0);
        ResourceListing byName = reading.list(ShippedModelFixtures.DATASET, User.NOT_NAMED,
                type.name(), null, "en", false, 0);
        ResourceListing everyType = reading.list(ShippedModelFixtures.DATASET, User.NOT_NAMED,
                null, null, "en", false, 0);

        // then
        assertTrue(handles(byLabel).contains(handle), byLabel.toString());
        assertEquals(handles(byLabel), handles(byName));
        assertTrue(handles(everyType).contains(handle));
        ListedResource row = byName.resources().stream().filter(candidate -> candidate.handle().equals(handle))
                .findFirst().orElseThrow();
        assertEquals(type.label(), row.typeLabel());
    }

    @Test
    void aStatusFilterKeepsTheRequirementsInThatStatusAndFullShowsEachOne() {
        // given
        submit.submit(ShippedModelFixtures.DATASET, DESCRIBER.describe("arkreq:FunctionalRequirement", "en").example());

        // when
        ResourceListing proposed = reading.list(ShippedModelFixtures.DATASET, User.NOT_NAMED,
                "Requirement", "Proposed", "en", true, 0);
        ResourceListing approved = reading.list(ShippedModelFixtures.DATASET, User.NOT_NAMED,
                "Requirement", "Accepted", "en", false,
                0);

        // then
        assertEquals(1, proposed.total(), proposed.toString());
        assertEquals(Optional.of("Proposed"), proposed.resources().get(0).status().map(status -> status.label()));
        assertInstanceOf(ResourceReading.Found.class, proposed.readings().get(0));
        assertEquals(0, approved.total());
        assertThrows(IllegalArgumentException.class,
                () -> reading.list(ShippedModelFixtures.DATASET, User.NOT_NAMED,
                        "Requirement", "Nonsense", "en", false, 0));
        assertThrows(IllegalArgumentException.class,
                () -> reading.list(ShippedModelFixtures.DATASET, User.NOT_NAMED, null, "Proposed", "en", false, 0));
    }

    private static List<String> handles(final ResourceListing listing) {
        return listing.resources().stream().map(ListedResource::handle).toList();
    }

    private RenderedResource found(final String handle) {
        return assertInstanceOf(ResourceReading.Found.class,
                reading.read(ShippedModelFixtures.DATASET, User.NOT_NAMED,
                        List.of(handle), "en", false).get(0)).resource();
    }

    private static List<RenderedValue> values(final List<RenderedField> fields, final String property) {
        return fields.stream().filter(field -> field.iri().equals(property))
                .findFirst()
                .map(RenderedField::values)
                .orElseThrow(() -> new AssertionError("no field " + property + " in " + fields));
    }
}
