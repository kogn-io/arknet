// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package de.hauschel.arknet.mcp.store;

import static de.hauschel.arknet.mcp.OnRdf4j.STORAGE;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

import java.nio.file.Path;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import io.kogn.rdf.dataset.hosting.DatasetId;
import io.kogn.rdf.dataset.hosting.DatasetLifecycle;
import io.kogn.rdf.dataset.hosting.DatasetHandle;

import io.kogn.resourceengine.kernel.DatasetKey;
import de.hauschel.arknet.mcp.ArknetIris;
import io.kogn.resourceengine.persistence.HandleResolver;
import de.hauschel.arknet.mcp.DomainPrefixes;
import io.kogn.resourceengine.persistence.Prefixes;
import io.kogn.resourceengine.persistence.StoreReader;
import de.hauschel.arknet.mcp.SubmitSeed;

/**
 * Unit tests for {@link HandleResolver#resolve(DatasetKey, String)}'s handle contract
 * (CURIE/IRI-first, bare-id fallback via {@code dcterms:identifier}), seeded through
 * {@code submit} against a real kognio-rdf store - never
 * hand-written triples.
 */
class HandleResolverTest {

    private static final DatasetKey DATASET = new DatasetKey("handle-resolver-test");
    private static final String DUPLICATE_TERM_IRI = "https://w3id.org/arknet/id/handle-resolver-test-term-dup";

    @TempDir
    Path storageDir;

    private DatasetLifecycle lifecycle;
    private HandleResolver handleResolver;
    private String fr1Iri;
    private String term1Iri;

    @BeforeEach
    void setUp() {
        lifecycle = STORAGE.open(storageDir);
        final SubmitSeed seed = new SubmitSeed(lifecycle);
        final StoreReader reader = new StoreReader(lifecycle, ArknetIris.STORE);

        final String fr1 = seed.create(DATASET, "a arkreq:FunctionalRequirement ; dcterms:title \"Login\"@en ;"
                + " dcterms:description \"The system shall authenticate a user.\"@en ;"
                + " arkreq:acceptanceCriterion [ arknet:position 1 ;"
                + " arkreq:criterionText \"Login succeeds with valid credentials\"@en ]");
        final String term1 = seed.create(DATASET, "a skos:Concept ; skos:prefLabel \"Anmeldung\"@en ;"
                + " skos:definition \"The act of proving one's identity.\"@en");
        assertThat(fr1).isEqualTo("FR-1");
        assertThat(term1).isEqualTo("TERM-1");
        fr1Iri = reader.findByIdentifier(DATASET, fr1).getFirst();
        term1Iri = reader.findByIdentifier(DATASET, term1).getFirst();
        // Same dcterms:identifier as FR-1 on a second resource - the ambiguity resolve() must
        // reject rather than guess (issue #103/#14). Written store-first: every write path refuses
        // a code already held anywhere in the content graph, so only a direct edit can do this.
        try (DatasetHandle handle = lifecycle.acquire(new DatasetId(DATASET.value()))) {
            handle.transactor().inTransaction(tx -> {
                tx.update("INSERT DATA { GRAPH <" + ArknetIris.STORE.contentGraph()
                        + "> { <" + DUPLICATE_TERM_IRI + "> a <"
                        + "http://www.w3.org/2004/02/skos/core#Concept> ; <http://purl.org/dc/terms/identifier> \"FR-1\" } }");
                return null;
            });
        }

        handleResolver = new HandleResolver(new StoreReader(lifecycle, ArknetIris.STORE),
                Prefixes.generic().with(DomainPrefixes.bindings()));
    }

    @AfterEach
    void tearDown() {
        lifecycle.shutDown(new DatasetId(DATASET.value()));
    }

    @Test
    void resolvesACurieToItsAbsoluteIri() {
        assertThat(handleResolver.resolve(DATASET, "term:TERM-1")).isEqualTo(
                "https://w3id.org/arknet/model/term/TERM-1");
    }

    @Test
    void resolvesABareBusinessIdViaDctermsIdentifier() {
        assertThat(handleResolver.resolve(DATASET, "TERM-1")).isEqualTo(term1Iri);
    }

    @Test
    void rejectsABareIdThatMatchesResourcesInSeveralBoundedContexts() {
        assertThatIllegalArgumentException()
                .isThrownBy(() -> handleResolver.resolve(DATASET, "FR-1"))
                .withMessageContaining("Ambiguous id 'FR-1'")
                .withMessageContaining(fr1Iri)
                .withMessageContaining(DUPLICATE_TERM_IRI);
    }

    /**
     * Regression test for issue #136's remaining gap: {@code store_overview} advertises a
     * store-first, blank-node-subject resource's drill-down as {@code resource_get("_:...")}
     * (see {@code StoreReaderTest}). Before this fix, that exact handle - it contains a colon but
     * no {@code "://"} - fell into the "unknown prefix" branch and was rejected, even though it
     * is not a CURIE at all. A blank-node reference is already the handle {@link StoreReader}
     * expects, so it must resolve to itself rather than through prefix expansion.
     */
    @Test
    void resolvesABlankNodeReferenceToItself() {
        assertThat(handleResolver.resolve(DATASET, "_:b1")).isEqualTo("_:b1");
    }

    /**
     * Regression test for issue #305: a {@code urn:}/{@code mailto:}-style handle is a complete,
     * self-authoritative IRI - its "prefix" is an RFC 3986 URI scheme, not a CURIE prefix - and
     * must resolve to itself instead of being rejected as an unknown prefix (see
     * {@code PrefixesTest#schemeShapedUnknownPrefixExpandsToItselfAsANonHierarchicalIri}).
     */
    @Test
    void resolvesAUrnHandleToItself() {
        String urn = "urn:uuid:6ba7b810-9dad-11d1-80b4-00c04fd430c8";
        assertThat(handleResolver.resolve(DATASET, urn)).isEqualTo(urn);
    }

    /**
     * A prefix that is neither known nor a syntactically valid URI scheme (it starts with a
     * digit) still gets the didactic "unknown prefix" rejection rather than being guessed at as
     * a bare business id.
     */
    @Test
    void rejectsAHandleWithAPrefixThatIsNeitherKnownNorAValidUriScheme() {
        assertThatIllegalArgumentException()
                .isThrownBy(() -> handleResolver.resolve(DATASET, "1nope:X"))
                .withMessageContaining("Unknown prefix in handle '1nope:X'");
    }
}
