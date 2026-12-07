// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package de.hauschel.arknet.resource.adapter.kogniordf;

import static de.hauschel.arknet.resource.adapter.kogniordf.SubmitRealStoreTest.PREFIXES;
import static de.hauschel.arknet.resource.adapter.kogniordf.SubmitRealStoreTest.PROJECT;
import static de.hauschel.arknet.resource.adapter.kogniordf.SubmitRealStoreTest.iriOf;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;
import java.time.Clock;
import java.util.List;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import io.kogn.rdf.dataset.hosting.DatasetLifecycle;
import io.kogn.rdf.dataset.hosting.DatasetStoreConfig;
import io.kogn.rdf.rdf4j.dataset.hosting.DatasetLifecycleRdf4j;

import de.hauschel.arknet.kernel.DisplayLocale;
import de.hauschel.arknet.kernel.UuidResourceIdFactory;
import de.hauschel.arknet.persistence.RdfNode;
import de.hauschel.arknet.persistence.StoreReader;
import de.hauschel.arknet.resource.application.SubmitService;
import de.hauschel.arknet.resource.application.port.in.SubmitResult;
import de.hauschel.arknet.resource.domain.SubmitRejectedException;

/**
 * A document that changes resources an earlier document stored: the delete guard counts a stored
 * edge even when the same document touches its holder, and a stored resource cannot lose a field
 * its shape requires. The lone delete of a referenced term is pinned in {@link
 * SubmitDocumentChecksRealStoreTest#deletingATermARequirementStillUsesIsRejected()}.
 */
class SubmitOnStoredResourcesRealStoreTest {

    private static final String USES_TERM = "https://w3id.org/arknet/requirements#usesTerm";
    private static final String TITLE = "http://purl.org/dc/terms/title";

    @TempDir
    Path storageRoot;

    private DatasetLifecycle lifecycle;
    private SubmitService submit;
    private StoreReader reader;

    @BeforeEach
    void setUp() {
        lifecycle = new DatasetLifecycleRdf4j(DatasetStoreConfig.persistentDefault(), storageRoot);
        submit = new SubmitService(KognioRdfResourceRepositoryFactory.schema(),
                KognioRdfResourceRepositoryFactory.over(lifecycle, DisplayLocale.DEFAULT),
                KognioRdfResourceRepositoryFactory.parser(), new UuidResourceIdFactory(),
                KognioRdfResourceRepositoryFactory.prefixes(), KognioRdfResourceRepositoryFactory.handles(lifecycle),
                Clock.systemDefaultZone());
        reader = new StoreReader(lifecycle);
    }

    @AfterEach
    void tearDown() {
        lifecycle.shutDownAll();
    }

    @Test
    void deletingATermInTheDocumentThatChangesTheRequirementStillUsingItIsRejected() {
        // given
        String[] stored = storedRequirementUsingATerm();

        // when: the requirement is changed, but keeps its edge to the term
        SubmitRejectedException rejected = assertThrows(SubmitRejectedException.class, () -> submit.submit(PROJECT,
                PREFIXES + "[] a arkres:Delete ; arkres:object <" + stored[1] + "> .\n"
                        + "[] a arkres:Update ; arkres:object <" + stored[0] + "> ;"
                        + " arkres:set [ dcterms:title \"Place an order\"@en ] .\n"));

        // then
        assertTrue(rejected.getMessage().contains(stored[1] + " is not deleted"), rejected.getMessage());
        assertTrue(rejected.getMessage().contains(USES_TERM), rejected.getMessage());
        assertFalse(reader.findByIdentifier(PROJECT, "TERM-1").isEmpty());
        assertEquals(List.of("Write"), values(stored[0], TITLE));
        assertEquals(List.of(stored[1]), values(stored[0], USES_TERM));
    }

    @Test
    void clearingTheRequiredTitleOfAStoredRequirementIsRejected() {
        // given
        String[] stored = storedRequirementUsingATerm();

        // when
        SubmitRejectedException rejected = assertThrows(SubmitRejectedException.class, () -> submit.submit(PROJECT,
                PREFIXES + "[] a arkres:Update ; arkres:object <" + stored[0] + "> ; arkres:clear dcterms:title .\n"));

        // then
        assertTrue(rejected.getMessage().contains(TITLE), rejected.getMessage());
        assertEquals(List.of("Write"), values(stored[0], TITLE));
    }

    /** The IRIs or lexical forms of a stored resource's values under {@code predicate}. */
    private List<String> values(final String iri, final String predicate) {
        return StoreReads.outgoing(reader, PROJECT, iri).stream().filter(triple -> triple.predicate().equals(predicate))
                .map(triple -> switch (triple.object()) {
                    case RdfNode.Resource resource -> resource.iri();
                    case RdfNode.Literal literal -> literal.lexicalForm();
                }).toList();
    }

    private String[] storedRequirementUsingATerm() {
        SubmitResult result = submit.submit(PROJECT, PREFIXES + """
                [] a arkres:Create ; arkres:object _:t .
                _:t a skos:Concept ; skos:prefLabel "Order"@en ; skos:definition "A request."@en .
                [] a arkres:Create ; arkres:object _:fr .
                _:fr a arkreq:FunctionalRequirement ; dcterms:title "Write"@en ; dcterms:description "Writes."@en ;
                    arkreq:usesTerm _:t ;
                    arkreq:acceptanceCriterion [ arknet:position 1 ; arkreq:criterionText "Works."@en ] .
                """);
        return new String[] {iriOf(result, "FR-1"), iriOf(result, "TERM-1")};
    }
}
