// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package io.kogn.resourceengine.resource.adapter.kogniordf;

import static io.kogn.resourceengine.resource.adapter.kogniordf.OnRdf4j.RESOURCES;
import static io.kogn.resourceengine.resource.adapter.kogniordf.OnRdf4j.TURTLE;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;
import java.time.Clock;
import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import io.kogn.rdf.dataset.hosting.DatasetLifecycle;
import io.kogn.rdf.dataset.hosting.DatasetStoreConfig;
import io.kogn.rdf.rdf4j.dataset.hosting.DatasetLifecycleRdf4j;

import io.kogn.resourceengine.kernel.DisplayLocale;
import io.kogn.resourceengine.kernel.UuidResourceIdFactory;
import io.kogn.resourceengine.permission.User;
import io.kogn.resourceengine.resource.application.SubmitService;
import io.kogn.resourceengine.resource.domain.ResourceIriBase;
import io.kogn.resourceengine.resource.rendering.application.ReadService;
import io.kogn.resourceengine.resource.rendering.application.port.in.TextHit;
import io.kogn.resourceengine.resource.rendering.application.port.in.TextSearchResult;

/**
 * The text search against the example shapes and a real store: a match in the child of a resource
 * is reported under the resource that owns it, found from the rule data and not from a type named in
 * code.
 */
class TextSearchRealStoreTest {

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

    @Test
    void aMatchInAChapterIsReportedUnderTheBookWithTheFieldItWasReachedThrough() {
        // given
        submit.submit(SubmitRealStoreTest.DATASET, SubmitRealStoreTest.PREFIXES + """
                [] a arkres:Create ; arkres:object _:book .
                _:book a lib:Book ; lib:title "Login"@en ; lib:summary "Logs in."@en ;
                    lib:chapter [ lib:position 1 ; lib:heading "Needs a zzzvalidcredential."@en ] .
                """);

        // when
        TextSearchResult result = reading.find(SubmitRealStoreTest.DATASET, User.NOT_NAMED, "ZZZVALIDCREDENTIAL", null);

        // then
        assertEquals(List.of(new TextHit("BOOK-1", "lib:heading", Optional.of("lib:chapter"),
                Optional.of("en"), "Needs a zzzvalidcredential.")), result.hits());
    }

    @Test
    void aMatchInAStepOfAReadingPlanIsReportedUnderThePlanAndATypeKeepsOnlyItsOwnResources() {
        // given
        submit.submit(SubmitRealStoreTest.DATASET, SubmitRealStoreTest.PREFIXES + """
                [] a arkres:Create ; arkres:object _:book .
                _:book a lib:Book ; lib:title "Whales zzzshared"@en ;
                    lib:summary "A captain hunts a whale."@en ;
                    lib:chapter [ lib:position 1 ; lib:heading "Opens."@en ] .
                [] a arkres:Create ; arkres:object _:member .
                _:member a lib:Reader ; lib:name "Ada"@en .
                [] a arkres:Create ; arkres:object _:desk .
                _:desk a lib:Desk ; lib:name "Information"@en ; lib:staffedBy _:member .
                [] a arkres:Create ; arkres:object _:plan .
                _:plan a lib:ReadingPlan ; lib:title "Whales"@en ; lib:goal "Knows whales."@en ;
                    lib:offeredAt _:desk ; lib:covers _:book ;
                    lib:step [ lib:position 1 ; lib:instruction "Read zzzshared."@en ;
                        lib:reads _:book ] .
                """);

        // when
        TextSearchResult all = reading.find(SubmitRealStoreTest.DATASET, User.NOT_NAMED, "zzzshared", null);
        TextSearchResult plans = reading.find(SubmitRealStoreTest.DATASET, User.NOT_NAMED, "zzzshared", "ReadingPlan");

        // then
        assertEquals(List.of("BOOK-1", "PLAN1"), all.hits().stream().map(TextHit::handle).sorted().toList());
        assertEquals(List.of("PLAN1"), plans.hits().stream().map(TextHit::handle).toList());
        assertEquals(1, plans.total());
        assertTrue(plans.hits().get(0).viaField().isPresent(), plans.hits().toString());
    }

    @Test
    void aStoreWithoutAnyMatchAnswersWithAnEmptyResult() {
        TextSearchResult result = reading.find(SubmitRealStoreTest.DATASET, User.NOT_NAMED,
                "nothing-matches-this-zzz", null);

        assertEquals(0, result.total());
    }
}
