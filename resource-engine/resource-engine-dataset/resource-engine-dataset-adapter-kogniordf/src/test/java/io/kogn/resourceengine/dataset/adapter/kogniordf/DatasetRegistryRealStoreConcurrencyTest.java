// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package io.kogn.resourceengine.dataset.adapter.kogniordf;

import static io.kogn.resourceengine.dataset.adapter.kogniordf.OnRdf4j.DATASETS;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.BrokenBarrierException;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Function;
import java.util.stream.Stream;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import io.kogn.rdf.dataset.BindingSet;
import io.kogn.rdf.dataset.ConcurrencyConflictException;
import io.kogn.rdf.dataset.DatasetExport;
import io.kogn.rdf.dataset.DatasetTransactor;
import io.kogn.rdf.dataset.DatasetTx;
import io.kogn.rdf.dataset.GraphStore;
import io.kogn.rdf.dataset.SparqlQuery;
import io.kogn.rdf.dataset.SparqlUpdate;
import io.kogn.rdf.dataset.hosting.DatasetHandle;
import io.kogn.rdf.dataset.hosting.DatasetId;
import io.kogn.rdf.dataset.hosting.DatasetLifecycle;
import io.kogn.rdf.dataset.hosting.DatasetShutdownOutcome;
import io.kogn.rdf.dataset.hosting.DatasetStoreConfig;
import io.kogn.rdf.rdf4j.dataset.hosting.DatasetLifecycleRdf4j;
import io.kogn.rdf.terms.BlankNodeOrIRI;
import io.kogn.rdf.terms.IRI;
import io.kogn.rdf.terms.RDFTerm;
import io.kogn.rdf.terms.ReadableGraph;

import io.kogn.resourceengine.kernel.DisplayLocale;
import io.kogn.resourceengine.dataset.application.port.out.DatasetRegistry;
import io.kogn.resourceengine.dataset.application.port.out.RevisionToken;
import io.kogn.resourceengine.dataset.domain.Anchor;
import io.kogn.resourceengine.dataset.domain.AnchorAlreadyRegisteredException;
import io.kogn.resourceengine.dataset.domain.AnchorType;
import io.kogn.resourceengine.dataset.domain.DuplicateDatasetLabelException;
import io.kogn.resourceengine.dataset.domain.Dataset;
import io.kogn.resourceengine.kernel.DatasetKey;
import io.kogn.resourceengine.dataset.domain.StaleDatasetException;
import io.kogn.resourceengine.dataset.domain.UnattributedRegistrationConflictException;

/**
 * Regression tests for {@link KognioRdfDatasetRegistry#register} and
 * {@link KognioRdfDatasetRegistry#compareAndUpdate} against a real RDF4J-backed store (on-disk
 * {@code NativeStore}) with real threads: transactions whose writers genuinely <em>overlap</em>,
 * so that both pass their in-transaction guards before either commits and only the second commit
 * is rejected - by the store, not by a guard, the {@code resource-engine-dataset} counterpart of the submit
 * engine's {@code Submit*RealStoreConcurrencyTest}s.
 *
 * <p><strong>What the {@code register} races prove.</strong> Two things the submit engine's tests cannot cover,
 * because this context differs from it in two ways. First: it guards <em>two</em> uniqueness
 * rules, the label (through {@link RegistryWrites#create}'s {@code code}
 * parameter) and the anchor ({@link KognioRdfDatasetRegistry#checkAnchorUniqueness}
 * decision 4) - so "you lost the commit race" does not by itself say which rule was broken.
 * Second: there is no code-collision rerun, as {@code SubmitService} does for a lost code race, to
 * heal the loser (there is no {@code PRJ-N} code to recompute), so whatever the loser is thrown is
 * what a caller actually reads. The proof is therefore not only that the invariant holds - one
 * anchor, one dataset, even under a genuinely overlapping race - but that the losing caller is told
 * <em>which</em> collision cost it the write.</p>
 *
 * <p><strong>What the {@code compareAndUpdate} races prove (issue #178).</strong> The register
 * race above is the create-path counterpart of the code-collision contests of the submit engine; the
 * read-modify-write path behind {@code dataset_attach_anchor}/{@code dataset_rename} had no real
 * -store, real-thread proof of its own before this class. Two {@code compareAndUpdate} calls
 * against the very same, already-registered dataset, both reading the same
 * {@code RevisionToken}: both pass {@link RegistryWrites}' synchronous state-token check because
 * neither sees the other's uncommitted write, and only the second commit is rejected by the store -
 * {@code RegistryWrites}
 * translates that lost {@code SERIALIZABLE} conflict into the identical {@link StaleDatasetException}
 * a synchronously stale caller would already get from the token comparison itself (see
 * {@link RegistryWrites#compareAndUpdate}: a stale token and a lost commit race both throw the
 * same signal). The proof is that this second, harder-to-reach interleaving
 * collapses onto the same signal rather than surfacing a raw store exception or, worse, silently
 * losing one writer's change - and that the loser's whole transaction, including its
 * {@link KognioRdfDatasetRegistry#deleteDatasetAndItsAnchors} deletes, rolls back rather than
 * leaving an orphaned or half-written anchor behind.</p>
 *
 * <p><strong>Why the on-disk sail.</strong> Every race here is decided by the store's commit-time
 * conflict detection, and that lives in each sail rather than in a shared layer above them:
 * {@code rdf4j-sail-memory} and {@code rdf4j-sail-nativerdf} are two separate code paths. The
 * daemon runs on the {@code NativeStore}, so this store is built {@code PERSISTENT} - with the very
 * {@link DatasetStoreConfig#persistentDefault()} configuration the composition root uses.
 * {@link KognioRdfDatasetRegistryTest} stays {@code IN_MEMORY} on purpose: what it asserts
 * sits above the store, where the faster sail is the legitimate choice.</p>
 *
 * <p><strong>Driven at the out-port, not through {@code DatasetService}.</strong> The service's
 * {@code register} runs a {@code findByAnchor} pre-check outside any transaction, which catches the
 * <em>non</em>-parallel case and would only dilute what these tests pin down. For {@code attach}/
 * {@code rename} there is a second, stronger reason: {@code DatasetService#withDatasetLock}
 * serialises every writer of the <em>same</em> {@link DatasetKey} through one JVM-local monitor
 * (issue #173), so two overlapping {@code compareAndUpdate} calls against one dataset could never
 * be provoked through the service at all in a single JVM. The race lives below the service, in the
 * adapter, so that is where every test in this class drives it.</p>
 *
 * <p><strong>How the overlap is forced deterministically.</strong> A {@link DatasetLifecycle}
 * decorator wraps each caller's {@link DatasetTx} so that it blocks on a two-party
 * {@link CyclicBarrier} right before its first {@code add} - the moment every guard of that
 * transaction has passed and nothing has been written yet. The hook deliberately hangs on the
 * first write rather than on a counted {@code contains} call: this write path issues four such guards
 * ({@link RegistryWrites}' identity and label checks, then the body's own label and per-anchor checks), and
 * a count would silently stop pinning the intended moment the day one of them is added or dropped.
 * "The last guard has passed" is what matters, and "about to write" says exactly that. The same
 * decorator serves the {@code compareAndUpdate} races unchanged: that path's own last guard
 * ({@link KognioRdfDatasetRegistry#checkAnchorUniqueness}, reached after {@code RegistryWrites}' subject and
 * state-token checks and after {@link KognioRdfDatasetRegistry#deleteDatasetAndItsAnchors}'s deletes)
 * also sits immediately before that transaction's first {@code add}. A
 * {@link CountDownLatch} then holds the loser until the winner's transaction has fully committed,
 * so which of the two loses is deterministic instead of flaky. The decorator disarms itself after
 * firing once, so nothing that follows the race is synchronised.</p>
 *
 * <p><strong>Timeout.</strong> {@link CyclicBarrier#await()}/{@link CountDownLatch#await()} block
 * indefinitely by default; a future regression that stops one caller from ever reaching its
 * barrier/latch would hang {@code join()} forever, so neither {@code @AfterEach} nor
 * {@code shutDownAll()} would ever run - the build would hang instead of failing. The project sets
 * no class-level timeouts: the backstop is project-wide,
 * {@code junit.jupiter.execution.timeout.default} in the root POM's Surefire
 * {@code configurationParameters}, sized to catch a hang rather than to police runtime
 * (kogn-io/arknet#458); each interleaving itself normally resolves in well under a second.</p>
 */
class DatasetRegistryRealStoreConcurrencyTest {

    /**
     * The {@code NativeStore}'s on-disk home, managed by JUnit rather than by
     * {@code Files.createTempDirectory}: a persistent store fills its directory, and JUnit deletes
     * this one after {@link #tearDown()} has shut the store down.
     */
    @TempDir
    Path storageRoot;

    private DatasetLifecycleRdf4j realLifecycle;
    private DatasetRegistry straightThrough;

    @BeforeEach
    void setUp() {
        realLifecycle = new DatasetLifecycleRdf4j(DatasetStoreConfig.persistentDefault(), storageRoot);
        straightThrough = DATASETS.registryOver(realLifecycle, DisplayLocale.DEFAULT);
    }

    @AfterEach
    void tearDown() {
        realLifecycle.shutDownAll();
    }

    /**
     * The anchor uniqueness invariant itself under a genuinely overlapping race: one anchor
     * ends up owned by exactly one dataset - and the loser is told about the <em>anchor</em>.
     *
     * <p>Before the {@code commitConflict} translator existed, the loser was thrown
     * {@link DuplicateDatasetLabelException} for a label no dataset had ever registered, because
     * the registry's create path reported every lost commit as a code collision. Both
     * callers deliberately register a different label here, so nothing but the anchor can be the
     * real cause and a label complaint cannot be right by accident.</p>
     */
    @Test
    void concurrentRegistrationsOfTheSameAnchor_leaveOneOwnerAndTellTheLoserAboutTheAnchor()
            throws InterruptedException {
        Anchor contested = pathAnchor("/home/dev/arknet");
        Dataset winner = new Dataset(freshId(), "winner-label", List.of(contested));
        Dataset loser = new Dataset(freshId(), "loser-label", List.of(contested));

        Race race = raceRegistrations(winner, loser);

        assertNull(race.winnerFailure(), "the winner commits first and must not fail");
        AnchorAlreadyRegisteredException rejected = assertInstanceOf(AnchorAlreadyRegisteredException.class,
                race.loserFailure(), "the loser lost on the anchor, so that is what it must be told");
        assertEquals(contested, rejected.anchor());
        assertEquals(winner.id(), rejected.owner(), "the message must name the dataset that actually owns it");

        assertEquals(List.of(winner), straightThrough.findAll(),
                "the loser's whole transaction must have rolled back - one anchor, one dataset");
    }

    /**
     * The precedence itself (issue #179): a genuine <em>double</em> collision, where the losing
     * write breaks <em>both</em> uniqueness rules at once - same anchor <em>and</em> same label -
     * so the two tests above cannot tell the precedence apart from a coincidence. Only this test
     * pins {@link KognioRdfDatasetRegistry#attributeLostRegistration}'s documented "anchor before
     * label" ordering: were the check ever swapped, this is the only test in the class that would
     * notice, because the two single-rule tests above would keep passing regardless of which rule
     * is checked first.
     */
    @Test
    void concurrentRegistrationsOfTheSameAnchorAndTheSameLabel_leaveOneOwnerAndTellTheLoserAboutTheAnchor()
            throws InterruptedException {
        Anchor contested = pathAnchor("/home/dev/arknet");
        Dataset winner = new Dataset(freshId(), "arknet", List.of(contested));
        Dataset loser = new Dataset(freshId(), "arknet", List.of(contested));

        Race race = raceRegistrations(winner, loser);

        assertNull(race.winnerFailure(), "the winner commits first and must not fail");
        AnchorAlreadyRegisteredException rejected = assertInstanceOf(AnchorAlreadyRegisteredException.class,
                race.loserFailure(),
                "both rules are genuinely broken, and the documented precedence names the anchor");
        assertEquals(contested, rejected.anchor());
        assertEquals(winner.id(), rejected.owner());

        assertEquals(List.of(winner), straightThrough.findAll(),
                "the loser's whole transaction must have rolled back - one anchor, one dataset");
    }

    /**
     * The label rule under the same overlapping race: both callers pass {@link RegistryWrites}' synchronous
     * {@code dcterms:identifier} check because neither sees the other's uncommitted write, and the
     * loser must still be told its label is taken - here it genuinely is.
     */
    @Test
    void concurrentRegistrationsOfTheSameLabel_leaveOneHolderAndTellTheLoserAboutTheLabel()
            throws InterruptedException {
        Dataset winner = new Dataset(freshId(), "arknet", List.of(pathAnchor("/home/dev/arknet")));
        Dataset loser = new Dataset(freshId(), "arknet", List.of(pathAnchor("/home/dev/arknet-worktree")));

        Race race = raceRegistrations(winner, loser);

        assertNull(race.winnerFailure());
        assertInstanceOf(DuplicateDatasetLabelException.class, race.loserFailure(),
                "the loser lost on the label, and that is a collision a human can cause and fix");
        assertEquals(List.of(winner), straightThrough.findAll());
    }

    /**
     * The self-exclusion of {@link KognioRdfDatasetRegistry}'s label attribution: two writers
     * register the <em>same</em> identity under the same label - the {@code adopt} shape, where
     * the id is caller-chosen rather than freshly minted - and the loser's commit is lost to the
     * winner's. The only holder of that label is the winner's entry, which is the loser's own
     * identity, so no <em>other</em> dataset holds it and the loss must stay unattributed instead
     * of being reported as a label collision with a dataset that does not exist. The anchors
     * differ, so no anchor rule can explain the loss either and the label check is the only
     * thing left to decide it.
     */
    @Test
    void concurrentRegistrationsOfTheSameIdentityAndLabel_loserIsNotToldAnotherDatasetHoldsTheLabel()
            throws InterruptedException {
        DatasetKey sharedId = freshId();
        Dataset winner = new Dataset(sharedId, "arknet", List.of(pathAnchor("/home/dev/arknet")));
        Dataset loser = new Dataset(sharedId, "arknet", List.of(pathAnchor("/home/dev/arknet-other")));

        Race race = raceRegistrations(winner, loser);

        assertNull(race.winnerFailure(), "the winner commits first and must not fail");
        assertInstanceOf(UnattributedRegistrationConflictException.class, race.loserFailure(),
                "the label is held by the loser's own identity, not by another dataset");
        assertEquals(List.of(winner), straightThrough.findAll());
    }

    /**
     * The same overlap, but between two registrations that share <em>nothing</em> - different
     * label, different anchor: both commit. The uniqueness guards cost concurrent registrations of
     * unrelated datasets nothing, even though every one of them reads {@code dcterms:identifier}
     * with an unbound subject: the store's conflict detection is finer than the graph the guard
     * scans, so one new dataset's identifier triple does not invalidate another's read.
     *
     * <p>Measured, not assumed - and it is the reason the two tests above may assert a
     * <em>specific</em> collision at all. Were an unrelated writer enough to lose the race, the
     * loser's rejection would no longer identify what it collided with, and any collision named
     * for it would be a guess dressed up as a diagnosis.</p>
     */
    @Test
    void twoUnrelatedRegistrationsOverlapWithoutCostingEitherOfThemTheWrite() throws InterruptedException {
        Dataset first = new Dataset(freshId(), "alpha", List.of(pathAnchor("/home/dev/alpha")));
        Dataset second = new Dataset(freshId(), "beta", List.of(pathAnchor("/home/dev/beta")));

        Race race = raceRegistrations(first, second, false);

        assertNull(race.winnerFailure());
        assertNull(race.loserFailure(), "nothing collided, so neither write may be rejected");
        assertEquals(Set.of(first, second), Set.copyOf(straightThrough.findAll()));
    }

    /**
     * The residual case, and the reason {@link KognioRdfDatasetRegistry} wraps the store's own
     * exception instead of inventing a rule violation: a lost commit that none of this context's
     * uniqueness rules explains. The test above shows the real store does not produce one today
     * for two unrelated registrations, so the conflict is injected here rather than raced - which
     * is the honest way to pin a fallback whose trigger is, by definition, something the adapter
     * does not know about (a future guard, a different sail, a store that detects conflicts more
     * coarsely - the store behind the port stays swappable).
     *
     * <p>What must not happen is the adapter inventing an explanation: reporting
     * {@link DuplicateDatasetLabelException} for a label that is demonstrably free - a defect
     * uncovered before the {@code commitConflict} translator existed - would send the caller
     * after a collision that never existed. Wrapping the raw conflict in
     * {@link UnattributedRegistrationConflictException} is not that: it invents no collision, it
     * only makes the residual signal catchable by {@code DatasetService#register}'s retry loop -
     * {@code resource-engine-dataset-core} must stay free of the store's own exception type (see
     * {@code arknet-architecture-tests}' dependency rules), so this out-port cannot surface it
     * directly (issue #67).</p>
     */
    @Test
    void aLostCommitNoRuleExplainsSurfacesAsAnUnattributedRegistrationConflict() {
        ConcurrencyConflictException storeConflict = new ConcurrencyConflictException("lost the commit", null);
        DatasetRegistry failingCommits =
                DATASETS.registryOver(new GuardedLifecycle(realLifecycle,
                        tx -> tx, storeConflict), DisplayLocale.DEFAULT);
        Dataset dataset = new Dataset(freshId(), "free-label", List.of(pathAnchor("/home/dev/free")));

        UnattributedRegistrationConflictException thrown = assertThrows(
                UnattributedRegistrationConflictException.class, () -> failingCommits.register(dataset, null, null, null, null));

        assertSame(storeConflict, thrown.getCause(),
                "with no rule broken there is nothing truthful to translate into - the raw conflict "
                        + "must still be reachable, not swallowed");
        assertTrue(straightThrough.findAll().isEmpty(), "the rejected write must have left nothing behind");
    }

    /**
     * The {@code compareAndUpdate} counterpart of the {@code register} races above (issue #178):
     * two {@code dataset_attach_anchor}-shaped writes against the very same, already-registered
     * dataset, both reading the same {@code RevisionToken}, held open until both have passed the
     * {@link RegistryWrites}' synchronous state-token check. Only the second commit is rejected by the
     * store, and {@code RegistryWrites} must translate that genuine {@code SERIALIZABLE} conflict into the same
     * {@link StaleDatasetException} a synchronously stale caller already gets - not a raw store
     * exception, and not a silent merge that would keep the loser's anchor around as an orphan
     * with no owner.
     */
    @Test
    void concurrentAttachesOfDifferentAnchorsToTheSameDataset_leaveOneWinnerAndTellTheLoserItsHeadIsStale()
            throws InterruptedException {
        Anchor original = pathAnchor("/home/dev/arknet");
        Dataset initial = new Dataset(freshId(), "arknet", List.of(original));
        straightThrough.register(initial, null, null, null, null);
        RevisionToken headBeforeRace = straightThrough.findCurrentById(initial.id()).orElseThrow().head();

        Anchor winnerAnchor = pathAnchor("/home/dev/arknet-winner");
        Anchor loserAnchor = pathAnchor("/home/dev/arknet-loser");
        Dataset winnerUpdate = new Dataset(initial.id(), initial.label(), List.of(original, winnerAnchor));
        Dataset loserUpdate = new Dataset(initial.id(), initial.label(), List.of(original, loserAnchor));

        Race race = raceCompareAndUpdates(headBeforeRace, winnerUpdate, loserUpdate);

        assertNull(race.winnerFailure(), "the winner commits first and must not fail");
        assertInstanceOf(StaleDatasetException.class, race.loserFailure(),
                "the loser lost a genuine SERIALIZABLE conflict at commit, which compareAndUpdate must "
                        + "translate into the same signal a synchronously stale caller would get");

        Dataset stored = straightThrough.findById(initial.id()).orElseThrow();
        assertEquals(Set.of(original, winnerAnchor), Set.copyOf(stored.anchors()),
                "only the winner's attach may be visible");
        assertTrue(straightThrough.findByAnchor(loserAnchor).isEmpty(),
                "the loser's whole transaction must have rolled back - its anchor must not exist as an "
                        + "orphan with no owning dataset");
    }

    /**
     * The {@code dataset_rename} shape of the same {@code compareAndUpdate} race: both renames
     * read the same head, only the winner's commit succeeds, and the loser's label must not
     * survive anywhere in the registry - not as this dataset's label, and not dangling on some
     * other subject.
     */
    @Test
    void concurrentRenamesOfTheSameDataset_leaveOneWinnerAndTellTheLoserItsHeadIsStale()
            throws InterruptedException {
        Dataset initial = new Dataset(freshId(), "arknet", List.of(pathAnchor("/home/dev/arknet")));
        straightThrough.register(initial, null, null, null, null);
        RevisionToken headBeforeRace = straightThrough.findCurrentById(initial.id()).orElseThrow().head();

        Dataset winnerUpdate = new Dataset(initial.id(), "arknet-winner", initial.anchors());
        Dataset loserUpdate = new Dataset(initial.id(), "arknet-loser", initial.anchors());

        Race race = raceCompareAndUpdates(headBeforeRace, winnerUpdate, loserUpdate);

        assertNull(race.winnerFailure(), "the winner commits first and must not fail");
        assertInstanceOf(StaleDatasetException.class, race.loserFailure(),
                "the loser lost a genuine SERIALIZABLE conflict at commit, which compareAndUpdate must "
                        + "translate into the same signal a synchronously stale caller would get");

        Dataset stored = straightThrough.findById(initial.id()).orElseThrow();
        assertEquals("arknet-winner", stored.label(), "only the winner's rename may be visible");
        assertTrue(straightThrough.findAll().stream().noneMatch(p -> p.label().equals("arknet-loser")),
                "the loser's whole transaction must have rolled back - its label must not exist anywhere");
    }

    /**
     * The {@code updateAttributes} counterpart of the two {@code compareAndUpdate} races above
     * (issue #230 review) - proof that {@code RevisionToken} is a concurrency token per
     * <em>resource</em>, not per <em>predicate</em>, even though {@link
     * KognioRdfDatasetRegistry#updateAttributes} is a targeted patch that never touches
     * {@code label}/{@code arkprj:anchor} at all. Both calls here patch the very same field
     * ({@code arkprj:defaultLanguage}) with a different value, both read the very same head, and
     * both pass {@link RegistryWrites}' synchronous state-token check because neither sees the
     * other's uncommitted write - only the second commit is rejected by the store, exactly like {@link
     * #concurrentRenamesOfTheSameDataset_leaveOneWinnerAndTellTheLoserItsHeadIsStale}. Were the
     * two calls patching genuinely disjoint predicates instead (e.g. one {@code description}, the
     * other {@code defaultLanguage}), the store's finer-grained conflict detection could let both
     * survive the way {@link #twoUnrelatedRegistrationsOverlapWithoutCostingEitherOfThemTheWrite}
     * shows for unrelated datasets - this test pins the CAS guarantee on the case that actually
     * matters: two writers correcting the <em>same</em> attribute.
     */
    @Test
    void concurrentUpdateAttributesOfTheSameDataset_leaveOneWinnerAndTellTheLoserItsHeadIsStale()
            throws InterruptedException {
        Dataset initial = new Dataset(freshId(), "arknet", List.of(pathAnchor("/home/dev/arknet")));
        straightThrough.register(initial, null, null, null, null);
        RevisionToken headBeforeRace = straightThrough.findCurrentById(initial.id()).orElseThrow().head();

        Race race = raceUpdateAttributes(initial.id(), headBeforeRace, "de", "fr");

        assertNull(race.winnerFailure(), "the winner commits first and must not fail");
        assertInstanceOf(StaleDatasetException.class, race.loserFailure(),
                "the loser lost a genuine SERIALIZABLE conflict at commit, which compareAndUpdate must "
                        + "translate into the same signal a synchronously stale caller would get");

        Dataset stored = straightThrough.findById(initial.id()).orElseThrow();
        assertTrue(Set.of("de", "fr").contains(stored.defaultLanguage()),
                "only the winner's defaultLanguage may be visible - not both merged, not neither");
    }

    // ---- the race itself -----------------------------------------------------------------

    /** What both callers came out of a race with: the winner's outcome and the loser's. */
    private record Race(Throwable winnerFailure, Throwable loserFailure) {
    }

    /** Races two registrations that are expected to collide, so the loser must be rejected. */
    private Race raceRegistrations(Dataset winner, Dataset loser) throws InterruptedException {
        return raceRegistrations(winner, loser, true);
    }

    /**
     * Registers both datasets concurrently through two separate registries, holding each caller at
     * its first write until both have passed every guard, and the loser additionally until the
     * winner has committed.
     *
     * @param expectLoserRejected whether the second committer must come back with a failure - the
     *                            guard that a test claiming to have raced actually raced, rather
     *                            than having run two writes that never overlapped
     */
    private Race raceRegistrations(Dataset winner, Dataset loser, boolean expectLoserRejected)
            throws InterruptedException {
        CyclicBarrier bothGuardsPassed = new CyclicBarrier(2);
        CountDownLatch winnerCommitted = new CountDownLatch(1);

        DatasetRegistry winnerRegistry = guardedRegistry(() -> awaitBarrier(bothGuardsPassed));
        DatasetRegistry loserRegistry = guardedRegistry(() -> {
            awaitBarrier(bothGuardsPassed);
            awaitLatch(winnerCommitted);
        });

        AtomicReference<Throwable> winnerFailure = new AtomicReference<>();
        AtomicReference<Throwable> loserFailure = new AtomicReference<>();

        Thread winnerThread = new Thread(() -> {
            try {
                winnerRegistry.register(winner, null, null, null, null);
            } catch (Throwable t) {
                // Throwable, not RuntimeException: a broken harness (a missing method, an
                // assertion inside the decorator) must surface as a failed assertion below
                // rather than as a silently absent failure.
                winnerFailure.set(t);
            } finally {
                winnerCommitted.countDown();
            }
        });
        Thread loserThread = new Thread(() -> {
            try {
                loserRegistry.register(loser, null, null, null, null);
            } catch (Throwable t) {
                loserFailure.set(t);
            }
        });

        winnerThread.start();
        loserThread.start();
        winnerThread.join();
        loserThread.join();

        if (expectLoserRejected) {
            assertNotNull(loserFailure.get(),
                    "the loser must not have committed - the race was not raced otherwise");
        }
        return new Race(winnerFailure.get(), loserFailure.get());
    }

    /**
     * Runs two {@code compareAndUpdate} calls against the same {@code expectedHead} concurrently
     * through two separate registries, holding each caller at its first write until both have
     * passed every guard, and the loser additionally until the winner has committed - the
     * {@code compareAndUpdate} counterpart of {@link #raceRegistrations}.
     */
    private Race raceCompareAndUpdates(RevisionToken expectedHead, Dataset winner, Dataset loser)
            throws InterruptedException {
        CyclicBarrier bothGuardsPassed = new CyclicBarrier(2);
        CountDownLatch winnerCommitted = new CountDownLatch(1);

        DatasetRegistry winnerRegistry = guardedRegistry(() -> awaitBarrier(bothGuardsPassed));
        DatasetRegistry loserRegistry = guardedRegistry(() -> {
            awaitBarrier(bothGuardsPassed);
            awaitLatch(winnerCommitted);
        });

        AtomicReference<Throwable> winnerFailure = new AtomicReference<>();
        AtomicReference<Throwable> loserFailure = new AtomicReference<>();

        Thread winnerThread = new Thread(() -> {
            try {
                winnerRegistry.compareAndUpdate(expectedHead, winner);
            } catch (Throwable t) {
                winnerFailure.set(t);
            } finally {
                winnerCommitted.countDown();
            }
        });
        Thread loserThread = new Thread(() -> {
            try {
                loserRegistry.compareAndUpdate(expectedHead, loser);
            } catch (Throwable t) {
                loserFailure.set(t);
            }
        });

        winnerThread.start();
        loserThread.start();
        winnerThread.join();
        loserThread.join();

        assertNotNull(loserFailure.get(), "the loser must not have committed - the race was not raced otherwise");
        return new Race(winnerFailure.get(), loserFailure.get());
    }

    /**
     * Runs two {@code updateAttributes} calls against the same {@code expectedHead} concurrently
     * through two separate registries, holding each caller at its first write until both have
     * passed every guard, and the loser additionally until the winner has committed - the
     * {@code updateAttributes} counterpart of {@link #raceCompareAndUpdates}. Both callers patch
     * {@code defaultLanguage} with a different value, so a wrongly merged result (both values
     * ending up stored) would be as visible a failure as neither losing.
     */
    private Race raceUpdateAttributes(DatasetKey datasetKey, RevisionToken expectedHead,
            String winnerDefaultLanguage, String loserDefaultLanguage) throws InterruptedException {
        CyclicBarrier bothGuardsPassed = new CyclicBarrier(2);
        CountDownLatch winnerCommitted = new CountDownLatch(1);

        DatasetRegistry winnerRegistry = guardedRegistry(() -> awaitBarrier(bothGuardsPassed));
        DatasetRegistry loserRegistry = guardedRegistry(() -> {
            awaitBarrier(bothGuardsPassed);
            awaitLatch(winnerCommitted);
        });

        AtomicReference<Throwable> winnerFailure = new AtomicReference<>();
        AtomicReference<Throwable> loserFailure = new AtomicReference<>();

        Thread winnerThread = new Thread(() -> {
            try {
                winnerRegistry.updateAttributes(datasetKey, expectedHead, null, null, winnerDefaultLanguage, null);
            } catch (Throwable t) {
                winnerFailure.set(t);
            } finally {
                winnerCommitted.countDown();
            }
        });
        Thread loserThread = new Thread(() -> {
            try {
                loserRegistry.updateAttributes(datasetKey, expectedHead, null, null, loserDefaultLanguage, null);
            } catch (Throwable t) {
                loserFailure.set(t);
            }
        });

        winnerThread.start();
        loserThread.start();
        winnerThread.join();
        loserThread.join();

        assertNotNull(loserFailure.get(), "the loser must not have committed - the race was not raced otherwise");
        return new Race(winnerFailure.get(), loserFailure.get());
    }

    private static DatasetKey freshId() {
        return new DatasetKey(UUID.randomUUID().toString());
    }

    private static Anchor pathAnchor(String value) {
        return new Anchor(value, AnchorType.PATH);
    }

    /**
     * A registry whose first write transaction runs {@code beforeFirstWrite} right before its
     * first {@code add} - after every guard of that transaction has passed and before anything is
     * written. Disarms itself afterwards, so the store's own read paths and any later write run
     * unsynchronised.
     */
    private DatasetRegistry guardedRegistry(Runnable beforeFirstWrite) {
        AtomicBoolean armed = new AtomicBoolean(true);
        DatasetLifecycle guarded = new GuardedLifecycle(realLifecycle, tx -> {
            if (armed.compareAndSet(true, false)) {
                return new PausingTx(tx, beforeFirstWrite);
            }
            return tx;
        }, null);
        return DATASETS.registryOver(guarded, DisplayLocale.DEFAULT);
    }

    // ---- synchronisation helpers ---------------------------------------------------------

    private static void awaitBarrier(CyclicBarrier barrier) {
        try {
            barrier.await();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(e);
        } catch (BrokenBarrierException e) {
            throw new IllegalStateException(e);
        }
    }

    private static void awaitLatch(CountDownLatch latch) {
        try {
            latch.await();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(e);
        }
    }

    // ---- DatasetLifecycle decoration -----------------------------------------------------

    /**
     * Wraps a real {@link DatasetLifecycle}, decorating every acquired transaction's
     * {@link DatasetTx} and - if {@code failCommitWith} is given - rejecting every write
     * transaction with it once the body has run, the way a store rejects a commit it found in
     * conflict. The real transactor still sees the exception, so it rolls its transaction back:
     * nothing is written, exactly as in a genuinely lost race.
     */
    private static final class GuardedLifecycle implements DatasetLifecycle {

        private final DatasetLifecycle delegate;
        private final Function<DatasetTx, DatasetTx> txDecorator;
        private final RuntimeException failCommitWith;

        GuardedLifecycle(DatasetLifecycle delegate, Function<DatasetTx, DatasetTx> txDecorator,
                RuntimeException failCommitWith) {
            this.delegate = delegate;
            this.txDecorator = txDecorator;
            this.failCommitWith = failCommitWith;
        }

        @Override
        public DatasetHandle acquire(DatasetId id) {
            return new GuardedHandle(delegate.acquire(id), txDecorator, failCommitWith);
        }

        @Override
        public DatasetShutdownOutcome shutDown(DatasetId id) {
            return delegate.shutDown(id);
        }

        @Override
        public void shutDownAll() {
            delegate.shutDownAll();
        }

        @Override
        public void delete(DatasetId id) {
            delegate.delete(id);
        }

        @Override
        public Set<DatasetId> list() {
            return delegate.list();
        }
    }

    private static final class GuardedHandle implements DatasetHandle {

        private final DatasetHandle delegate;
        private final Function<DatasetTx, DatasetTx> txDecorator;
        private final RuntimeException failCommitWith;

        GuardedHandle(DatasetHandle delegate, Function<DatasetTx, DatasetTx> txDecorator,
                RuntimeException failCommitWith) {
            this.delegate = delegate;
            this.txDecorator = txDecorator;
            this.failCommitWith = failCommitWith;
        }

        @Override
        public GraphStore graphStore() {
            return delegate.graphStore();
        }

        @Override
        public SparqlQuery sparqlQuery() {
            return delegate.sparqlQuery();
        }

        @Override
        public SparqlUpdate sparqlUpdate() {
            return delegate.sparqlUpdate();
        }

        @Override
        public DatasetExport datasetExport() {
            return delegate.datasetExport();
        }

        @Override
        public DatasetTransactor transactor() {
            DatasetTransactor real = delegate.transactor();
            return new DatasetTransactor() {
                @Override
                public <T> T inTransaction(Function<DatasetTx, T> fn) {
                    return real.inTransaction(tx -> {
                        T result = fn.apply(txDecorator.apply(tx));
                        if (failCommitWith != null) {
                            throw failCommitWith;
                        }
                        return result;
                    });
                }
            };
        }

        @Override
        public void close() {
            delegate.close();
        }
    }

    /**
     * Runs {@code beforeFirstWrite} once, immediately before its delegate's first
     * {@link GraphStore#add} call - the point in {@link KognioRdfDatasetRegistry}'s write body
     * where every uniqueness guard has passed and no triple has been written yet.
     */
    private static final class PausingTx implements DatasetTx {

        private final DatasetTx delegate;
        private final Runnable beforeFirstWrite;
        private boolean pending = true;

        PausingTx(DatasetTx delegate, Runnable beforeFirstWrite) {
            this.delegate = delegate;
            this.beforeFirstWrite = beforeFirstWrite;
        }

        @Override
        public long add(IRI graph, ReadableGraph data) {
            if (pending) {
                pending = false;
                beforeFirstWrite.run();
            }
            return delegate.add(graph, data);
        }

        @Override
        public ReadableGraph match(IRI graph, BlankNodeOrIRI subject, IRI predicate, RDFTerm object) {
            return delegate.match(graph, subject, predicate, object);
        }

        @Override
        public boolean contains(IRI graph, BlankNodeOrIRI subject, IRI predicate, RDFTerm object) {
            return delegate.contains(graph, subject, predicate, object);
        }

        @Override
        public boolean ask(String query) {
            return delegate.ask(query);
        }

        @Override
        public boolean ask(String query, Map<String, RDFTerm> bindings) {
            return delegate.ask(query, bindings);
        }

        @Override
        public long remove(IRI graph, ReadableGraph data) {
            return delegate.remove(graph, data);
        }

        @Override
        public void clear(IRI graph) {
            delegate.clear(graph);
        }

        @Override
        public ReadableGraph snapshot(IRI graph) {
            return delegate.snapshot(graph);
        }

        @Override
        public long count(IRI graph) {
            return delegate.count(graph);
        }

        @Override
        public long count() {
            return delegate.count();
        }

        @Override
        public void update(String sparqlUpdate) {
            delegate.update(sparqlUpdate);
        }

        @Override
        public void update(String sparqlUpdate, Map<String, RDFTerm> bindings) {
            delegate.update(sparqlUpdate, bindings);
        }

        @Override
        public Stream<BindingSet> select(String query) {
            return delegate.select(query);
        }

        @Override
        public Stream<BindingSet> select(String query, Map<String, RDFTerm> bindings) {
            return delegate.select(query, bindings);
        }

        @Override
        public ReadableGraph construct(String query) {
            return delegate.construct(query);
        }

        @Override
        public ReadableGraph construct(String query, Map<String, RDFTerm> bindings) {
            return delegate.construct(query, bindings);
        }
    }
}
