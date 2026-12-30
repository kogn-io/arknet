// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package de.hauschel.arknet.mcp;

import static de.hauschel.arknet.mcp.OnRdf4j.STORAGE;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import io.kogn.rdf.dataset.hosting.DatasetLifecycle;

import io.kogn.resourceengine.kernel.DatasetKey;
import io.kogn.resourceengine.persistence.StoreReader;
import io.kogn.resourceengine.resource.application.port.in.SubmitResult;

/** The seed helper writes through submit into a real store, and the store reads it back. */
class SubmitSeedTest {

    private static final DatasetKey DATASET = new DatasetKey("seed-project");

    @TempDir
    Path storageDir;

    private DatasetLifecycle lifecycle;
    private SubmitSeed seed;

    @BeforeEach
    void setUp() {
        lifecycle = STORAGE.open(storageDir);
        seed = new SubmitSeed(lifecycle);
    }

    @AfterEach
    void tearDown() {
        lifecycle.shutDownAll();
    }

    @Test
    void createReturnsTheCodeOfTheSeededResourceAndTheStoreHoldsIt() {
        // when
        final String code = seed.create(DATASET,
                "a skos:Concept ; skos:prefLabel \"Seed\"@en ; skos:definition \"Seeded through submit.\"@en");

        // then
        assertNotNull(code);
        assertTrue(new StoreReader(lifecycle, ArknetIris.STORE).readSnapshot(DATASET).resourceCount() > 0);
        assertEquals(1, new StoreReader(lifecycle, ArknetIris.STORE).findByIdentifier(DATASET, code).size());
    }

    @Test
    void submitReportsEveryCreatedResourceInOneDocument() {
        // when
        final SubmitResult result = seed.submit(DATASET, """
                [] a arkres:Create ; arkres:object _:a .
                _:a a skos:Concept ; skos:prefLabel "One"@en ; skos:definition "First."@en .
                [] a arkres:Create ; arkres:object _:b .
                _:b a skos:Concept ; skos:prefLabel "Two"@en ; skos:definition "Second."@en .
                """);

        // then
        assertEquals(2, SubmitSeed.codes(result).size());
    }

    @Test
    void everyPrefixSeedsNeedWorksWithoutOwnDeclaration() {
        // given: one resource per prefix family the old seed constant carried, none declaring a prefix
        final String[] documents = {
            "a skos:Concept ; skos:prefLabel \"Pfx\"@en ; skos:definition \"d\"@en",
            "a arkddd:BoundedContext ; arknet:name \"Ctx\"@en ; arkddd:domainVision \"Seeds a context.\"@en",
            "a arkact:HumanActor ; arknet:name \"Act\"@en",
            "a arkarch:ADR ; arknet:name \"Adr\"@en ; arkarch:context \"Why it was needed.\"@en ; arkarch:decision \"What was decided.\"@en",
        };

        // when
        for (final String properties : documents) {
            final String code = seed.create(DATASET, properties);

            // then
            assertEquals(1, new StoreReader(lifecycle, ArknetIris.STORE).findByIdentifier(DATASET, code).size(),
                    properties);
        }
    }
}
