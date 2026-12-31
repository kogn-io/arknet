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

import io.kogn.resourceengine.kernel.DisplayLocale;
import io.kogn.resourceengine.kernel.UuidResourceIdFactory;
import io.kogn.resourceengine.permission.User;
import io.kogn.resourceengine.resource.application.SubmitService;
import io.kogn.resourceengine.resource.application.port.in.DescribeResourceType;
import io.kogn.resourceengine.resource.application.port.in.ResourceTypeDescription;
import io.kogn.resourceengine.resource.application.port.in.ResourceTypeSummary;
import io.kogn.resourceengine.resource.application.port.in.SubmittedChange;
import io.kogn.resourceengine.resource.domain.ResourceIriBase;
import io.kogn.resourceengine.resource.rendering.application.ReadService;
import io.kogn.resourceengine.resource.rendering.application.port.in.ListedResource;
import io.kogn.resourceengine.resource.rendering.application.port.in.ResourceListing;
import io.kogn.resourceengine.resource.rendering.application.port.in.ResourceReading;

/**
 * The listing against the example shapes and a real store: every resource type lists what its
 * {@code describe} example wrote, by label and by prefixed name.
 */
class ResourceListRealStoreTest {

    private static final DescribeResourceType DESCRIBER =
            RESOURCES.describer(DisplayLocale.DEFAULT);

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
                TURTLE, new UuidResourceIdFactory(ExampleIris.STORE.resourceBase()),
                new ResourceIriBase(ExampleIris.STORE.resourceBase()),
                RESOURCES.prefixes(), KognioRdfResourceRepositoryFactory.handles(lifecycle, ExampleIris.STORE),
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
    void everyTypeListsWhatItsExampleWroteByLabelAndByPrefixedName(final ResourceTypeSummary type) {
        // given
        ResourceTypeDescription description = DESCRIBER.describe(type.name(), "en");
        SubmittedChange created = submit.submit(SubmitRealStoreTest.DATASET, description.example()).changes().stream()
                .filter(change -> type.codePrefix().map(prefix -> change.code() != null
                        && change.code().startsWith(prefix)).orElse(change.code() == null))
                .findFirst().orElseThrow();
        String handle = created.code() != null ? created.code() : created.iri();

        // when
        ResourceListing byLabel = reading.list(SubmitRealStoreTest.DATASET, User.NOT_NAMED,
                type.label(), null, "en", false, 0);
        ResourceListing byName = reading.list(SubmitRealStoreTest.DATASET, User.NOT_NAMED,
                type.name(), null, "en", false, 0);
        ResourceListing everyType = reading.list(SubmitRealStoreTest.DATASET, User.NOT_NAMED,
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
    void aStatusFilterKeepsTheWorksInThatStatusAndFullShowsEachOne() {
        // given
        submit.submit(SubmitRealStoreTest.DATASET, DESCRIBER.describe("lib:Book", "en").example());

        // when
        ResourceListing drafts = reading.list(SubmitRealStoreTest.DATASET, User.NOT_NAMED,
                "Work", "Draft", "en", true, 0);
        ResourceListing released = reading.list(SubmitRealStoreTest.DATASET, User.NOT_NAMED,
                "Work", "Released", "en", false,
                0);

        // then
        assertEquals(1, drafts.total(), drafts.toString());
        assertEquals(Optional.of("Draft"), drafts.resources().get(0).status().map(status -> status.label()));
        assertInstanceOf(ResourceReading.Found.class, drafts.readings().get(0));
        assertEquals(0, released.total());
        assertThrows(IllegalArgumentException.class,
                () -> reading.list(SubmitRealStoreTest.DATASET, User.NOT_NAMED, "Work", "Nonsense", "en", false, 0));
        assertThrows(IllegalArgumentException.class,
                () -> reading.list(SubmitRealStoreTest.DATASET, User.NOT_NAMED, null, "Draft", "en", false, 0));
    }

    private static List<String> handles(final ResourceListing listing) {
        return listing.resources().stream().map(ListedResource::handle).toList();
    }
}
