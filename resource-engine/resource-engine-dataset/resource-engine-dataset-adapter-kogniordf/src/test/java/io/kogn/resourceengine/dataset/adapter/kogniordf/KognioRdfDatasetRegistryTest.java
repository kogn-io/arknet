// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package io.kogn.resourceengine.dataset.adapter.kogniordf;

import static io.kogn.resourceengine.dataset.adapter.kogniordf.OnRdf4j.DATASETS;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import io.kogn.rdf.dataset.hosting.DatasetHandle;
import io.kogn.rdf.dataset.hosting.DatasetId;
import io.kogn.rdf.dataset.hosting.DatasetLifecycle;
import io.kogn.rdf.dataset.hosting.DatasetStoreConfig;
import io.kogn.rdf.rdf4j.dataset.hosting.DatasetLifecycleRdf4j;
import io.kogn.rdf.terms.Graph;
import io.kogn.rdf.terms.IRI;
import io.kogn.rdf.terms.Literal;
import io.kogn.rdf.terms.RDF;
import io.kogn.rdf.terms.SimpleRdf;
import io.kogn.rdf.terms.vocab.VocabDct;
import io.kogn.rdf.terms.vocab.VocabRdf;

import io.kogn.resourceengine.kernel.DisplayLocale;
import io.kogn.resourceengine.persistence.ShaclWriteGate;
import io.kogn.resourceengine.persistence.WriteConstraintViolationException;
import io.kogn.resourceengine.dataset.application.port.out.DatasetRegistry;
import io.kogn.resourceengine.dataset.application.port.out.RevisionToken;
import io.kogn.resourceengine.dataset.domain.Anchor;
import io.kogn.resourceengine.dataset.domain.AnchorAlreadyRegisteredException;
import io.kogn.resourceengine.dataset.domain.AnchorType;
import io.kogn.resourceengine.dataset.domain.DuplicateDatasetLabelException;
import io.kogn.resourceengine.dataset.domain.Dataset;
import io.kogn.resourceengine.kernel.DatasetKey;
import io.kogn.resourceengine.dataset.domain.DatasetNotRegisteredException;
import io.kogn.resourceengine.dataset.domain.StaleDatasetException;

/**
 * Integration test for {@link KognioRdfDatasetRegistry} against an in-memory RDF4J-backed
 * kognio-rdf store.
 */
class KognioRdfDatasetRegistryTest {

    /**
     * Where the store would persist to. It does not - this test runs {@code IN_MEMORY} - but the
     * lifecycle takes a storage root regardless, and letting JUnit own it keeps the directory from
     * outliving the test the way {@code Files.createTempDirectory} let it.
     */
    @TempDir
    Path storageRoot;

    private DatasetLifecycleRdf4j lifecycle;
    private KognioRdfDatasetRegistry registry;

    @BeforeEach
    void setUp() {
        DatasetLifecycle datasetLifecycle = new DatasetLifecycleRdf4j(
                new DatasetStoreConfig(DatasetStoreConfig.Persistence.IN_MEMORY), storageRoot);
        lifecycle = (DatasetLifecycleRdf4j) datasetLifecycle;
        ShaclWriteGate gate = DATASETS.buildGate(DisplayLocale.DEFAULT);
        registry = new KognioRdfDatasetRegistry(datasetLifecycle, ExampleIris.REGISTRY, DisplayLocale.DEFAULT,
                new RegistryWrites(datasetLifecycle, gate));
    }

    @AfterEach
    void tearDown() {
        lifecycle.shutDownAll();
    }

    /** Fresh, valid opaque identity - every test picks its own so ids never collide. */
    private static DatasetKey freshId() {
        return new DatasetKey(UUID.randomUUID().toString());
    }

    private static Anchor pathAnchor(String value) {
        return new Anchor(value, AnchorType.PATH);
    }

    @Test
    void registersAndFindsADatasetByIdAndByAnchor() {
        Anchor anchor = pathAnchor("/home/dev/arknet");
        Dataset dataset = new Dataset(freshId(), "arknet", List.of(anchor));

        registry.register(dataset, null, null, null, null);

        assertEquals(Optional.of(dataset), registry.findById(dataset.id()));
        assertEquals(Optional.of(dataset), registry.findByAnchor(anchor));
        assertEquals(List.of(dataset), registry.findAll());
    }

    @Test
    void anAnchorRoundTripsWithItsFullType() {
        Anchor anchor = new Anchor("https://example.org/repo", AnchorType.URL);
        Dataset dataset = new Dataset(freshId(), "remote-project", List.of(anchor));

        registry.register(dataset, null, null, null, null);

        Dataset found = registry.findById(dataset.id()).orElseThrow();
        assertEquals(1, found.anchors().size());
        assertEquals(AnchorType.URL, found.anchors().get(0).type());
        assertEquals("https://example.org/repo", found.anchors().get(0).value());
    }

    @Test
    void bothAnchorsOfADatasetWithTwoAnchorsResolveToTheSameDataset() {
        Anchor mainCheckout = pathAnchor("/home/dev/arknet");
        Anchor worktree = pathAnchor("/home/dev/arknet-worktree");
        Dataset dataset = new Dataset(freshId(), "arknet", List.of(mainCheckout, worktree));

        registry.register(dataset, null, null, null, null);

        assertEquals(Optional.of(dataset), registry.findByAnchor(mainCheckout));
        assertEquals(Optional.of(dataset), registry.findByAnchor(worktree));
    }

    @Test
    void findByAnchorIsEmptyForAnUnknownAnchor() {
        assertTrue(registry.findByAnchor(pathAnchor("/nowhere")).isEmpty());
    }

    @Test
    void findByIdIsEmptyForAnUnknownIdentity() {
        assertTrue(registry.findById(freshId()).isEmpty());
    }

    @Test
    void registerRejectsAnAnchorAlreadyOwnedByAnotherDatasetAndNamesTheOwner() {
        Anchor sharedAnchor = pathAnchor("/home/dev/arknet");
        Dataset first = new Dataset(freshId(), "arknet", List.of(sharedAnchor));
        registry.register(first, null, null, null, null);

        Dataset second = new Dataset(freshId(), "arknet-copy", List.of(sharedAnchor));

        AnchorAlreadyRegisteredException thrown = assertThrows(AnchorAlreadyRegisteredException.class,
                () -> registry.register(second, null, null, null, null));
        assertEquals(first.id(), thrown.owner());
        assertEquals(sharedAnchor, thrown.anchor());

        // The rejected write must not have touched the store: the second dataset must not exist,
        // and the anchor must still resolve to the first dataset only.
        assertTrue(registry.findById(second.id()).isEmpty());
        assertEquals(Optional.of(first), registry.findByAnchor(sharedAnchor));
    }

    @Test
    void compareAndUpdateRejectsAttachingAnAnchorAlreadyOwnedByAnotherDataset() {
        Anchor foreignAnchor = pathAnchor("/home/dev/other-project");
        Dataset owner = new Dataset(freshId(), "other-project", List.of(foreignAnchor));
        registry.register(owner, null, null, null, null);

        Anchor ownAnchor = pathAnchor("/home/dev/mine");
        Dataset mine = new Dataset(freshId(), "mine", List.of(ownAnchor));
        registry.register(mine, null, null, null, null);
        RevisionToken head = registry.findCurrentById(mine.id()).orElseThrow().head();

        Dataset attemptsToStealAnchor = new Dataset(mine.id(), "mine", List.of(ownAnchor, foreignAnchor));

        AnchorAlreadyRegisteredException thrown = assertThrows(AnchorAlreadyRegisteredException.class,
                () -> registry.compareAndUpdate(head, attemptsToStealAnchor));
        assertEquals(owner.id(), thrown.owner());

        // The rejected write must not have touched "mine": it must still carry only its own
        // anchor, and the foreign anchor must still resolve to its true owner.
        assertEquals(List.of(ownAnchor), registry.findById(mine.id()).orElseThrow().anchors());
        assertEquals(Optional.of(owner), registry.findByAnchor(foreignAnchor));
    }

    /**
     * Anchor identity is the value alone, not the (value, type) pair (see {@link Anchor}'s
     * javadoc and {@link RegistrationGraphs}'s class javadoc): a second dataset registering the same
     * value under a different type must be rejected exactly as if it had used the same type.
     */
    @Test
    void registerRejectsTheSameAnchorValueUnderADifferentTypeAsAlreadyOwnedByAnotherDataset() {
        Anchor sharedValueAsPath = pathAnchor("/home/dev/arknet");
        Dataset first = new Dataset(freshId(), "arknet", List.of(sharedValueAsPath));
        registry.register(first, null, null, null, null);

        Anchor sameValueAsUrl = new Anchor("/home/dev/arknet", AnchorType.URL);
        Dataset second = new Dataset(freshId(), "arknet-copy", List.of(sameValueAsUrl));

        AnchorAlreadyRegisteredException thrown = assertThrows(AnchorAlreadyRegisteredException.class,
                () -> registry.register(second, null, null, null, null));
        assertEquals(first.id(), thrown.owner());
    }

    @Test
    void registerRejectsADuplicateLabelOnADifferentIdentity() {
        registry.register(new Dataset(freshId(), "arknet", List.of(pathAnchor("/a"))), null, null, null, null);

        assertThrows(DuplicateDatasetLabelException.class,
                () -> registry.register(new Dataset(freshId(), "arknet", List.of(pathAnchor("/b"))), null, null, null, null));
    }

    @Test
    void compareAndUpdateRejectsRenamingToALabelAlreadyUsedByAnotherDataset() {
        registry.register(new Dataset(freshId(), "taken", List.of(pathAnchor("/a"))), null, null, null, null);

        Dataset mine = new Dataset(freshId(), "mine", List.of(pathAnchor("/b")));
        registry.register(mine, null, null, null, null);
        RevisionToken head = registry.findCurrentById(mine.id()).orElseThrow().head();

        Dataset renamed = new Dataset(mine.id(), "taken", mine.anchors());

        assertThrows(DuplicateDatasetLabelException.class, () -> registry.compareAndUpdate(head, renamed));
    }

    /**
     * Replace-by-identity regression (see the class javadoc's "leaves no orphaned anchor nodes"
     * section): switching a dataset from one anchor to another must not leave the old anchor node
     * behind as a dangling {@code arkprj:Anchor} with no incoming {@code arkprj:anchor} edge.
     */
    @Test
    void replaceByIdentitySwitchingAnchorsLeavesNoOrphanedAnchorNode() {
        Anchor oldAnchor = pathAnchor("/home/dev/old-checkout");
        Dataset dataset = new Dataset(freshId(), "arknet", List.of(oldAnchor));
        registry.register(dataset, null, null, null, null);
        RevisionToken head = registry.findCurrentById(dataset.id()).orElseThrow().head();

        Anchor newAnchor = pathAnchor("/home/dev/new-checkout");
        Dataset switched = new Dataset(dataset.id(), "arknet", List.of(newAnchor));
        registry.compareAndUpdate(head, switched);

        assertTrue(registry.findByAnchor(oldAnchor).isEmpty(), "the old anchor must no longer resolve");
        assertEquals(Optional.of(switched), registry.findByAnchor(newAnchor));

        String orphanCheck = "SELECT ?anchor WHERE { GRAPH <" + ExampleIris.REGISTRY.registryGraph() + "> { "
                + "?anchor a <" + ArkprjVocabulary.ANCHOR_CLASS + "> . "
                + "FILTER NOT EXISTS { ?dataset <" + ArkprjVocabulary.ANCHOR + "> ?anchor } } }";
        try (DatasetHandle handle = lifecycle.acquire(new DatasetId(DatasetKey.RESERVED_REGISTRY_DATASET))) {
            assertEquals(0, handle.sparqlQuery().select(orphanCheck).count(),
                    "no arkprj:Anchor node may exist without an incoming arkprj:anchor edge");
        }
    }

    // ---- maintained language set (kogn-io/arknet#412) --------------------------------------

    @Test
    void registerStoresTheMaintainedLanguageSetCanonicalizedAndReadsItBackSorted() {
        DatasetKey id = freshId();
        Dataset dataset = new Dataset(id, "arknet-langs", List.of(pathAnchor("/home/dev/arknet-langs")));

        registry.register(dataset, null, null, "de", List.of("EN", "de"));

        assertEquals(List.of("de", "en"), registry.findById(id).orElseThrow().maintainedLanguages(),
                "stored canonicalized, read back in a deterministic order - RDF gives none");
        assertEquals(List.of("de", "en"),
                registry.findCurrentById(id).orElseThrow().dataset().maintainedLanguages());
        assertEquals(List.of("de", "en"), registry.findAll().stream()
                .filter(candidate -> candidate.id().equals(id)).findFirst().orElseThrow()
                .maintainedLanguages(),
                "findAll's bulk read must agree with the single-dataset reads");
    }

    @Test
    void updateAttributesReplacesTheWholeMaintainedSetRatherThanAddingToIt() {
        DatasetKey id = freshId();
        registry.register(new Dataset(id, "arknet-langs-2", List.of(pathAnchor("/home/dev/arknet-langs-2"))),
                null, null, "de", List.of("de", "en"));

        RevisionToken head = registry.findCurrentById(id).orElseThrow().head();
        Dataset updated = registry.updateAttributes(id, head, null, null, null, List.of("de", "fr"));

        assertEquals(List.of("de", "fr"), updated.maintainedLanguages());
        assertEquals(List.of("de", "fr"), registry.findById(id).orElseThrow().maintainedLanguages(),
                "the old 'en' triple must be gone, not merged with the new set");
    }

    @Test
    void updateAttributesWithAnEmptyListRemovesTheSetAndWithNullLeavesItAlone() {
        DatasetKey id = freshId();
        registry.register(new Dataset(id, "arknet-langs-3", List.of(pathAnchor("/home/dev/arknet-langs-3"))),
                null, null, "de", List.of("de", "en"));

        RevisionToken head = registry.findCurrentById(id).orElseThrow().head();
        registry.updateAttributes(id, head, "eine Beschreibung", "de", null, null);
        assertEquals(List.of("de", "en"), registry.findById(id).orElseThrow().maintainedLanguages(),
                "null means unchanged, the same as for every other argument of this patch");

        RevisionToken nextHead = registry.findCurrentById(id).orElseThrow().head();
        registry.updateAttributes(id, nextHead, null, null, null, List.of());
        assertEquals(List.of(), registry.findById(id).orElseThrow().maintainedLanguages(),
                "an empty list is the deliberate way back to no commitment");
    }

    /**
     * The regression the description field already has a test for: {@code compareAndUpdate} is a
     * replace-by-identity write, so anything it neither excludes from its delete nor re-adds is
     * silently wiped by the next rename or attached anchor.
     */
    @Test
    void aRenameLeavesTheMaintainedLanguageSetUntouched() {
        DatasetKey id = freshId();
        registry.register(new Dataset(id, "arknet-langs-4", List.of(pathAnchor("/home/dev/arknet-langs-4"))),
                null, null, "de", List.of("de", "en"));

        RevisionToken head = registry.findCurrentById(id).orElseThrow().head();
        registry.compareAndUpdate(head,
                new Dataset(id, "arknet-langs-renamed", List.of(pathAnchor("/home/dev/arknet-langs-4"))));

        assertEquals(List.of("de", "en"), registry.findById(id).orElseThrow().maintainedLanguages(),
                "a rename must not collapse a dataset's declared language set");
    }

    /** A malformed tag has to be refused by the shipped shape, not only by the Java write path. */
    @Test
    void theShaclGateRejectsAMalformedMaintainedLanguageTag() {
        RDF rdf = new SimpleRdf();
        DatasetKey id = freshId();
        IRI subject = rdf.createIRI("https://example.org/registry/project/" + id.value());
        IRI anchor = rdf.createIRI("https://example.org/registry/anchor/" + UUID.randomUUID());
        Graph candidate = rdf.createGraph();
        candidate.add(subject, VocabRdf.TYPE, rdf.createIRI(ArkprjVocabulary.PROJECT_TYPE));
        candidate.add(subject, VocabDct.IDENTIFIER, rdf.createLiteral("arknet-bad-tag"));
        candidate.add(subject, rdf.createIRI(ArkprjVocabulary.ANCHOR), anchor);
        candidate.add(anchor, VocabRdf.TYPE, rdf.createIRI(ArkprjVocabulary.ANCHOR_CLASS));
        candidate.add(anchor, rdf.createIRI(ArkprjVocabulary.ANCHOR_VALUE), rdf.createLiteral("/home/dev/bad"));
        candidate.add(anchor, rdf.createIRI(ArkprjVocabulary.ANCHOR_TYPE),
                rdf.createIRI(ArkprjVocabulary.PATH_ANCHOR));
        candidate.add(subject, rdf.createIRI(ArkprjVocabulary.MAINTAINED_LANGUAGE),
                rdf.createLiteral("de_DE"));

        assertThrows(WriteConstraintViolationException.class,
                () -> DATASETS.buildGate(DisplayLocale.DEFAULT).enforce(candidate));
    }

    // ---- concurrency (CAS) ---------------------------------------------------------------

    @Test
    void findCurrentByIdReturnsAHeadAfterRegistration() {
        Dataset dataset = new Dataset(freshId(), "arknet", List.of(pathAnchor("/a")));
        registry.register(dataset, null, null, null, null);

        DatasetRegistry.CurrentDataset current = registry.findCurrentById(dataset.id()).orElseThrow();
        assertEquals(dataset, current.dataset());
        assertTrue(current.head() != null && !((String) current.head().value()).isBlank());
    }

    @Test
    void compareAndUpdateSucceedsWithTheCurrentHead() {
        Dataset dataset = new Dataset(freshId(), "arknet", List.of(pathAnchor("/a")));
        registry.register(dataset, null, null, null, null);
        RevisionToken head = registry.findCurrentById(dataset.id()).orElseThrow().head();

        Dataset renamed = new Dataset(dataset.id(), "renamed", dataset.anchors());
        registry.compareAndUpdate(head, renamed);

        assertEquals(Optional.of(renamed), registry.findById(dataset.id()));
    }

    @Test
    void compareAndUpdateRejectsAStaleHead() {
        Dataset dataset = new Dataset(freshId(), "arknet", List.of(pathAnchor("/a")));
        registry.register(dataset, null, null, null, null);
        RevisionToken staleHead = registry.findCurrentById(dataset.id()).orElseThrow().head();

        Dataset firstRename = new Dataset(dataset.id(), "renamed-once", dataset.anchors());
        registry.compareAndUpdate(staleHead, firstRename);

        Dataset secondRename = new Dataset(dataset.id(), "renamed-twice", dataset.anchors());
        assertThrows(StaleDatasetException.class, () -> registry.compareAndUpdate(staleHead, secondRename));
    }

    @Test
    void compareAndUpdateRejectsAMissingIdentity() {
        Dataset missing = new Dataset(freshId(), "ghost", List.of(pathAnchor("/a")));

        assertThrows(DatasetNotRegisteredException.class, () -> registry.compareAndUpdate(null, missing));
    }

    // ---- SHACL write-gate -----------------------------------------------------------------

    @Test
    void writeRejectsADatasetWithABlankLabelViaTheShaclGate() {
        RDF rdf = new SimpleRdf();
        IRI subject = rdf.createIRI("https://example.org/registry/project/" + UUID.randomUUID());
        IRI anchor = rdf.createIRI("https://example.org/registry/anchor/" + UUID.randomUUID());
        Graph candidate = rdf.createGraph();
        candidate.add(subject, VocabRdf.TYPE, rdf.createIRI(ArkprjVocabulary.PROJECT_TYPE));
        candidate.add(subject, VocabDct.IDENTIFIER, rdf.createLiteral(""));
        candidate.add(subject, rdf.createIRI(ArkprjVocabulary.ANCHOR), anchor);
        candidate.add(anchor, VocabRdf.TYPE, rdf.createIRI(ArkprjVocabulary.ANCHOR_CLASS));
        candidate.add(anchor, rdf.createIRI(ArkprjVocabulary.ANCHOR_VALUE), rdf.createLiteral("/a"));
        candidate.add(anchor, rdf.createIRI(ArkprjVocabulary.ANCHOR_TYPE), rdf.createIRI(ArkprjVocabulary.PATH_ANCHOR));

        ShaclWriteGate gate = DATASETS.buildGate(DisplayLocale.DEFAULT);
        assertThrows(WriteConstraintViolationException.class, () -> gate.enforce(candidate));
    }

    @Test
    void writeRejectsAnAnchorWithoutAValueViaTheShaclGate() {
        RDF rdf = new SimpleRdf();
        IRI subject = rdf.createIRI("https://example.org/registry/project/" + UUID.randomUUID());
        IRI anchor = rdf.createIRI("https://example.org/registry/anchor/" + UUID.randomUUID());
        Graph candidate = rdf.createGraph();
        candidate.add(subject, VocabRdf.TYPE, rdf.createIRI(ArkprjVocabulary.PROJECT_TYPE));
        candidate.add(subject, VocabDct.IDENTIFIER, rdf.createLiteral("arknet"));
        candidate.add(subject, rdf.createIRI(ArkprjVocabulary.ANCHOR), anchor);
        candidate.add(anchor, VocabRdf.TYPE, rdf.createIRI(ArkprjVocabulary.ANCHOR_CLASS));
        candidate.add(anchor, rdf.createIRI(ArkprjVocabulary.ANCHOR_TYPE), rdf.createIRI(ArkprjVocabulary.PATH_ANCHOR));

        ShaclWriteGate gate = DATASETS.buildGate(DisplayLocale.DEFAULT);
        assertThrows(WriteConstraintViolationException.class, () -> gate.enforce(candidate));
    }

    // ---- description language-scoped delete (PR #230 review) --------------------------------

    /**
     * P0 regression (PR #230 review comment): {@code deleteDescriptionOfLanguage}'s
     * {@code FILTER(lang(?o) = "tag")} compared the raw, unnormalized BCP-47 tag
     * case-sensitively - a later correction spelling the same language with a different case
     * (e.g. {@code "DE"} where the description was originally written with {@code "de"}) missed
     * the existing literal and inserted a second, differently-cased one instead of replacing it,
     * defeating {@code sh:uniqueLang}. Fixed by canonicalizing every tag through
     * {@code canonicalLanguageTag} before both writing a literal and building the delete filter,
     * so the two calls always agree on one case.
     */
    @Test
    void updateAttributesWithADifferentlyCasedLanguageTagReplacesTheSameStoredVariantInsteadOfDuplicatingIt() {
        DatasetKey id = freshId();
        Dataset dataset = new Dataset(id, "arknet", List.of(pathAnchor("/home/dev/arknet")));
        registry.register(dataset, "Architekturmodelle, die Maschinen verstehen.", "de", null, null);

        DatasetRegistry.CurrentDataset current = registry.findCurrentById(id).orElseThrow();
        Dataset updated = registry.updateAttributes(id, current.head(),
                "Architecture models machines understand.", "DE", null, null);

        assertEquals("Architecture models machines understand.", updated.description());
        assertTrue(subjectHasDescriptionTaggedAs(id, "Architecture models machines understand.", "de"));
        assertFalse(subjectHasDescriptionWithRawLanguageTag(id, "DE"),
                "a case-differing language argument must not leave a duplicate, differently-cased literal behind");
    }

    /**
     * A region-subtagged language (kogn-io/arknet#711): kognio-rdf 0.4.0 lower-cases every language
     * tag on the way into the store, so a description written under arknet's canonical
     * {@code de-CH} is stored as {@code @de-ch}. A delete filter comparing {@code lang(?o)} against
     * {@code "de-CH"} case-sensitively missed it, and {@code sh:uniqueLang} then rejected the update.
     */
    @Test
    void updatingARegionTaggedDescriptionTwiceLeavesExactlyOneLiteralOfThatLanguage() {
        DatasetKey id = freshId();
        registry.register(new Dataset(id, "arknet-region", List.of(pathAnchor("/home/dev/arknet-region"))),
                "Erste Fassung.", "de-CH", null, null);

        registry.updateAttributes(id, registry.findCurrentById(id).orElseThrow().head(),
                "Zweite Fassung.", "de-CH", null, null);
        registry.updateAttributes(id, registry.findCurrentById(id).orElseThrow().head(),
                "Dritte Fassung.", "de-CH", null, null);

        assertEquals(List.of("Dritte Fassung."), descriptionsOf(id));
    }

    /**
     * Data written before kognio-rdf 0.4.0 kept the tag as written ({@code @de-CH}); data written
     * since is lower-cased ({@code @de-ch}). The language-scoped delete must catch the old spelling
     * too, or the first update after the upgrade leaves the old description next to the new one
     * (kogn-io/arknet#711).
     */
    @Test
    void updatingADescriptionStoredUnderTheOldMixedCaseRegionTagReplacesIt() {
        DatasetKey id = freshId();
        registry.register(new Dataset(id, "arknet-legacy", List.of(pathAnchor("/home/dev/arknet-legacy"))),
                "New version.", "en", null, null);
        String legacyDescription = "INSERT DATA { GRAPH <" + ExampleIris.REGISTRY.registryGraph() + "> { <"
                + "https://example.org/registry/project/" + id.value() + "> <" + ArkprjVocabulary.DESCRIPTION
                + "> \"Alte Fassung.\"@de-CH } }";
        try (DatasetHandle handle = lifecycle.acquire(new DatasetId(DatasetKey.RESERVED_REGISTRY_DATASET))) {
            handle.transactor().inTransaction(tx -> {
                tx.update(legacyDescription);
                return null;
            });
            assertTrue(handle.sparqlQuery().ask("ASK { GRAPH ?g { ?s ?p ?o FILTER(lang(?o) = \"de-CH\") } }"),
                    "precondition: the legacy literal must really carry the mixed-case tag");
        }

        registry.updateAttributes(id, registry.findCurrentById(id).orElseThrow().head(),
                "Zweite Fassung.", "de-CH", null, null);

        assertEquals(List.of("New version.", "Zweite Fassung."), descriptionsOf(id).stream().sorted().toList());
    }

    /** Every {@code dcterms:description} value of the registered dataset {@code id}, whatever its tag. */
    private List<String> descriptionsOf(DatasetKey id) {
        String datasetSubject = "https://example.org/registry/project/" + id.value();
        String query = "SELECT ?o WHERE { GRAPH <" + ExampleIris.REGISTRY.registryGraph() + "> { <" + datasetSubject
                + "> <" + ArkprjVocabulary.DESCRIPTION + "> ?o } }";
        try (DatasetHandle handle = lifecycle.acquire(new DatasetId(DatasetKey.RESERVED_REGISTRY_DATASET))) {
            return handle.sparqlQuery().select(query)
                    .map(row -> ((Literal) row.getValue("o").orElseThrow()).getLexicalForm())
                    .toList();
        }
    }

    /** Whether the registered dataset {@code id} carries this exact {@code dcterms:description} literal+tag. */
    private boolean subjectHasDescriptionTaggedAs(DatasetKey id, String value, String tag) {
        String datasetSubject = "https://example.org/registry/project/" + id.value();
        String query = "ASK { GRAPH <" + ExampleIris.REGISTRY.registryGraph() + "> { <" + datasetSubject
                + "> <" + ArkprjVocabulary.DESCRIPTION + "> \"" + value + "\"@" + tag + " } }";
        try (DatasetHandle handle = lifecycle.acquire(new DatasetId(DatasetKey.RESERVED_REGISTRY_DATASET))) {
            return handle.sparqlQuery().ask(query);
        }
    }

    /**
     * Whether {@code id} carries a {@code dcterms:description} literal whose RAW, unnormalized
     * language tag is exactly {@code rawTag} - bypasses the {@code "value"@tag} triple-pattern
     * matching {@link #subjectHasDescriptionTaggedAs} relies on (RDF term equality may treat
     * differently-cased tags as the same term) and instead mirrors production's own
     * {@code deleteDescriptionOfLanguage} filter ({@code FILTER(lang(?o) = "tag")}, a
     * case-sensitive string comparison against the tag exactly as stored).
     */
    private boolean subjectHasDescriptionWithRawLanguageTag(DatasetKey id, String rawTag) {
        String datasetSubject = "https://example.org/registry/project/" + id.value();
        String query = "ASK { GRAPH <" + ExampleIris.REGISTRY.registryGraph() + "> { <" + datasetSubject
                + "> <" + ArkprjVocabulary.DESCRIPTION + "> ?o . FILTER(lang(?o) = \"" + rawTag + "\") } }";
        try (DatasetHandle handle = lifecycle.acquire(new DatasetId(DatasetKey.RESERVED_REGISTRY_DATASET))) {
            return handle.sparqlQuery().ask(query);
        }
    }

    // ---- description locale merge (issue #296) -----------------------------------------------

    /**
     * Regression test for issue #296: {@code selectDescription} used to select purely via the
     * injected, process-wide {@link DisplayLocale} ({@code setUp()} wires {@link
     * DisplayLocale#DEFAULT}, requested English) - not merged with the very dataset's own
     * registered {@code arkprj:defaultLanguage}, even though both are read from the same query.
     * A dataset configured with German as its default language, but carrying both a German and
     * an English description, must surface the German one - the same merge {@code store_overview}
     * already applies to the report body (issue #276), which this read path feeds via {@code
     * FindDataset} for the report's header.
     */
    @Test
    void findByIdSelectsTheDescriptionInTheDatasetsOwnDefaultLanguageNotTheProcessWideLocale() {
        DatasetKey id = freshId();
        Dataset dataset = new Dataset(id, "arknet-de-default", List.of(pathAnchor("/home/dev/arknet-de-default")));
        registry.register(dataset, "Architekturmodelle, die Maschinen verstehen.", "de", "de", null);
        DatasetRegistry.CurrentDataset current = registry.findCurrentById(id).orElseThrow();
        registry.updateAttributes(id, current.head(), "Architecture models machines understand.", "en", null, null);

        Dataset found = registry.findById(id).orElseThrow();

        assertEquals("Architekturmodelle, die Maschinen verstehen.", found.description());
    }

    /** {@link #findAll()} must apply the same per-dataset merge, not just the single-dataset reads. */
    @Test
    void findAllSelectsEachDatasetsDescriptionInItsOwnDefaultLanguage() {
        DatasetKey id = freshId();
        Dataset dataset = new Dataset(id, "arknet-de-default-2", List.of(pathAnchor("/home/dev/arknet-de-default-2")));
        registry.register(dataset, "Architekturmodelle, die Maschinen verstehen.", "de", "de", null);
        DatasetRegistry.CurrentDataset current = registry.findCurrentById(id).orElseThrow();
        registry.updateAttributes(id, current.head(), "Architecture models machines understand.", "en", null, null);

        Dataset found = registry.findAll().stream()
                .filter(candidate -> candidate.id().equals(id)).findFirst().orElseThrow();

        assertEquals("Architekturmodelle, die Maschinen verstehen.", found.description());
    }

    /** {@link #findCurrentById} feeds {@code dataset_update}'s read-modify-write path and must merge too. */
    @Test
    void findCurrentByIdSelectsTheDescriptionInTheDatasetsOwnDefaultLanguage() {
        DatasetKey id = freshId();
        Dataset dataset = new Dataset(id, "arknet-de-default-3", List.of(pathAnchor("/home/dev/arknet-de-default-3")));
        registry.register(dataset, "Architekturmodelle, die Maschinen verstehen.", "de", "de", null);
        DatasetRegistry.CurrentDataset current = registry.findCurrentById(id).orElseThrow();
        registry.updateAttributes(id, current.head(), "Architecture models machines understand.", "en", null, null);

        DatasetRegistry.CurrentDataset reread = registry.findCurrentById(id).orElseThrow();

        assertEquals("Architekturmodelle, die Maschinen verstehen.", reread.dataset().description());
    }

    /**
     * A dataset without a configured default language must keep degrading exactly as before this
     * merge existed: {@link DisplayLocale#withRequestedOverride} is a no-op for a {@code null}
     * override, so the process-wide {@link DisplayLocale} decides alone.
     */
    @Test
    void findByIdFallsBackToTheProcessWideLocaleWhenTheDatasetHasNoDefaultLanguage() {
        DatasetKey id = freshId();
        Dataset dataset = new Dataset(id, "arknet-no-default", List.of(pathAnchor("/home/dev/arknet-no-default")));
        registry.register(dataset, "Architekturmodelle, die Maschinen verstehen.", "de", null, null);
        DatasetRegistry.CurrentDataset current = registry.findCurrentById(id).orElseThrow();
        registry.updateAttributes(id, current.head(), "Architecture models machines understand.", "en", null, null);

        Dataset found = registry.findById(id).orElseThrow();

        assertEquals("Architecture models machines understand.", found.description());
    }

    // ---- self-description -------------------------------------------------------------------

    @Test
    void describeWritesIntoTheDatasetsOwnDatasetNotTheRegistryDataset() {
        ShaclWriteGate gate = DATASETS.buildGate(DisplayLocale.DEFAULT);
        KognioRdfDatasetSelfDescription selfDescription = new KognioRdfDatasetSelfDescription(lifecycle,
                ExampleIris.REGISTRY, gate);

        Dataset dataset = new Dataset(freshId(), "arknet", List.of(pathAnchor("/home/dev/arknet")));
        selfDescription.describe(dataset);

        String datasetSubject = "https://example.org/registry/project/" + dataset.id().value();
        String ask = "ASK { GRAPH <" + ExampleIris.REGISTRY.identityGraph() + "> { <" + datasetSubject
                + "> a <" + ArkprjVocabulary.PROJECT_TYPE + "> } }";

        try (DatasetHandle ownDataset = lifecycle.acquire(new DatasetId(dataset.id().value()))) {
            assertTrue(ownDataset.sparqlQuery().ask(ask), "self-description must land in the dataset itself");
        }
        try (DatasetHandle registryDataset = lifecycle.acquire(new DatasetId(DatasetKey.RESERVED_REGISTRY_DATASET))) {
            assertFalse(registryDataset.sparqlQuery().ask(ask), "self-description must not land in the registry dataset");
        }
    }

    @Test
    void describingTheSameDatasetTwiceIsIdempotent() {
        ShaclWriteGate gate = DATASETS.buildGate(DisplayLocale.DEFAULT);
        KognioRdfDatasetSelfDescription selfDescription = new KognioRdfDatasetSelfDescription(lifecycle,
                ExampleIris.REGISTRY, gate);
        IRI identityGraph = new SimpleRdf().createIRI(ExampleIris.REGISTRY.identityGraph());

        Dataset dataset = new Dataset(freshId(), "arknet",
                List.of(pathAnchor("/home/dev/arknet"), pathAnchor("/home/dev/arknet-worktree")));
        selfDescription.describe(dataset);

        long countAfterFirst;
        try (DatasetHandle handle = lifecycle.acquire(new DatasetId(dataset.id().value()))) {
            countAfterFirst = handle.graphStore().count(identityGraph);
        }

        selfDescription.describe(dataset);

        try (DatasetHandle handle = lifecycle.acquire(new DatasetId(dataset.id().value()))) {
            long countAfterSecond = handle.graphStore().count(identityGraph);
            assertEquals(countAfterFirst, countAfterSecond, "describing twice must not change the triple count");
        }
    }

    @Test
    void deleteRemovesTheWholeRegistryEntryIncludingDescriptionLanguagesAndAnchorNodes() {
        Anchor main = pathAnchor("/home/dev/arknet-plugin");
        Anchor worktree = pathAnchor("/home/dev/arknet-plugin-worktree");
        Dataset dataset = new Dataset(freshId(), "arknet-plugin", List.of(main, worktree));
        registry.register(dataset, "The plugin", "en", "en", List.of("en", "de"));
        registry.updateAttributes(dataset.id(), registry.findCurrentById(dataset.id()).orElseThrow().head(),
                "Das Plugin", "de", null, null);

        registry.delete(dataset.id());

        assertEquals(Optional.empty(), registry.findById(dataset.id()));
        assertEquals(Optional.empty(), registry.findByAnchor(main));
        assertEquals(Optional.empty(), registry.findByAnchor(worktree));
        assertEquals(List.of(), registry.findAll());
        String leftovers = "SELECT ?s ?p ?o WHERE { GRAPH <" + ExampleIris.REGISTRY.registryGraph()
                + "> { ?s ?p ?o } }";
        try (DatasetHandle handle = lifecycle.acquire(new DatasetId(DatasetKey.RESERVED_REGISTRY_DATASET))) {
            assertEquals(0, handle.sparqlQuery().select(leftovers).count(),
                    "neither the dataset subject nor any of its anchor nodes may survive in the registry");
        }
    }

    @Test
    void deleteLeavesEveryOtherDatasetRegistered() {
        Dataset kept = new Dataset(freshId(), "arknet", List.of(pathAnchor("/home/dev/arknet")));
        Dataset deleted = new Dataset(freshId(), "arknet-plugin", List.of(pathAnchor("/home/dev/arknet-plugin")));
        registry.register(kept, "The service", "en", "en", List.of("en"));
        registry.register(deleted, null, null, null, null);

        registry.delete(deleted.id());

        Dataset stillThere = registry.findById(kept.id()).orElseThrow();
        assertEquals(List.of(pathAnchor("/home/dev/arknet")), stillThere.anchors());
        assertEquals("The service", stillThere.description());
        assertEquals(List.of("en"), stillThere.maintainedLanguages());
    }

    /** Once the entry is gone, its label and its anchors are free for a new registration. */
    @Test
    void aDeletedDatasetsLabelAndAnchorCanBeRegisteredAgain() {
        Anchor anchor = pathAnchor("/home/dev/arknet-plugin");
        Dataset first = new Dataset(freshId(), "arknet-plugin", List.of(anchor));
        registry.register(first, null, null, null, null);
        registry.delete(first.id());

        Dataset second = new Dataset(freshId(), "arknet-plugin", List.of(anchor));
        registry.register(second, null, null, null, null);

        assertEquals(Optional.of(second), registry.findByAnchor(anchor));
    }

    @Test
    void deleteOfAnUnregisteredDatasetIsRejected() {
        DatasetKey unknown = freshId();

        DatasetNotRegisteredException ex = assertThrows(DatasetNotRegisteredException.class, () -> registry.delete(unknown));

        assertEquals(unknown, ex.id());
    }
}
