// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package de.hauschel.arknet.persistence;

import java.time.Clock;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;
import java.util.function.Predicate;
import java.util.function.Supplier;
import java.util.function.UnaryOperator;
import java.util.stream.Collectors;

import io.kogn.rdf.cid.sexpr.ContentAddressedIRIGeneratorSexpr;
import io.kogn.rdf.dataset.ConcurrencyConflictException;
import io.kogn.rdf.dataset.DatasetTx;
import io.kogn.rdf.dataset.hosting.DatasetHandle;
import io.kogn.rdf.dataset.hosting.DatasetId;
import io.kogn.rdf.dataset.hosting.DatasetLifecycle;
import io.kogn.rdf.terms.Graph;
import io.kogn.rdf.terms.IRI;
import io.kogn.rdf.terms.RDF;
import io.kogn.rdf.terms.ReadableGraph;
import io.kogn.rdf.terms.SimpleRdf;
import io.kogn.rdf.terms.vocab.VocabDct;
import io.kogn.rdf.versioning.DeleteResult;
import io.kogn.rdf.versioning.DraftSlice;
import io.kogn.rdf.versioning.EntryDetails;
import io.kogn.rdf.versioning.PublishResult;
import io.kogn.rdf.versioning.ResourceVersioning;
import io.kogn.rdf.versioning.ResourceVersioningNamedGraphs;
import io.kogn.rdf.versioning.RevisionConflictException;
import io.kogn.rdf.versioning.RevisionToken;

/**
 * The versioned write path of every model resource (ADR-61..63): each resource is the draft
 * slice of its subject IRI in the one content graph of its project dataset, written only through
 * the slice operations of kognio-rdf's {@link ResourceVersioning}, and published by the same
 * write into an immutable, content-addressed version.
 *
 * <p><strong>Two ways in.</strong> {@link #writeAll} is the write path of every regular write: any
 * mix of creates, updates and deletes in one transaction, all or nothing, published together at
 * the end. {@link #migratePublished} is the one write past the gate, inside a transaction the
 * {@link SchemaMigration} owns.</p>
 *
 * <p><strong>Shape of a write.</strong> Each write named on a {@link Batch} reads the subject's
 * draft slice, runs the caller's existence and code checks, lets the caller's {@link SliceBuilder}
 * produce the complete new slice (it sees the transaction and the current draft, so it can keep
 * what an update must preserve and ask the store whatever a reference check needs), validates
 * exactly that slice through the {@link ShaclWriteGate} and hands it to
 * {@link ResourceVersioning#replaceDraft}. What is validated is therefore what is written, not a
 * candidate a later body still merges into. A slice holds the subject IRI, its {@code #fragment}
 * IRIs and the blank nodes reachable from them; a triple on any other subject is rejected by the
 * library with an {@link IllegalArgumentException} and nothing is written. The fragment names of
 * new children come from {@link #childFragments}, minted from the funnel's {@link ChildIdSource};
 * the funnel keeps no record of them beside the slice.</p>
 *
 * <p><strong>Every write publishes.</strong> One publish at the end of the batch turns every
 * written draft into a version, so the published view always equals the draft and no write leaves
 * an unpublished change behind. A write that changes nothing creates no history entry; every other
 * one adds exactly one. A delete removes the draft and the published slice and records a
 * tombstone; a business code handed in is kept on that tombstone in {@link #RETAINED_CODES_GRAPH},
 * where the read path finds it to keep it out of circulation.</p>
 *
 * <p><strong>Concurrency.</strong> Reads and writes of a batch share its transaction; a concurrent
 * writer that changes what the batch read makes one of the two commits fail. That lost commit is
 * recognised by the {@code isWriteConflict} predicate, which by default matches
 * {@link ConcurrencyConflictException} and with it the library's {@link RevisionConflictException},
 * and reported through the caller's {@code commitConflict} translator.</p>
 *
 * <p>Context differences are parameters: signals arrive as {@link Supplier}s, the slice as a
 * {@link SliceBuilder}. All instances of a dataset must name the same content graph, or the
 * library rejects the second with a {@link io.kogn.rdf.versioning.ContentGraphMismatchException}.
 * RDF4J-free: only the kognio-rdf ports are used.</p>
 */
public final class VersionedWriteFunnel {

    /**
     * Recognises a lost write as the kognio-rdf ports report it: a commit-time {@code SERIALIZABLE}
     * conflict and a stale {@link RevisionToken} are both a {@link ConcurrencyConflictException}.
     */
    public static final Predicate<RuntimeException> DEFAULT_WRITE_CONFLICT =
            ConcurrencyConflictException.class::isInstance;

    /**
     * The named graph holding the business code of each deleted resource, as
     * {@code <tombstone entry> dcterms:identifier "code"}. It lies beside the library's graphs and
     * carries no model resource.
     */
    public static final String RETAINED_CODES_GRAPH = "https://w3id.org/arknet/model/retained-codes";

    /**
     * Produces the complete new draft slice of the subject being written.
     */
    @FunctionalInterface
    public interface SliceBuilder {

        /**
         * Builds the new slice.
         *
         * @param tx           the live write transaction, after all checks of the funnel passed;
         *                     for reads (reference checks, preserved neighbours), not for writes to
         *                     the content graph
         * @param currentDraft the subject's current draft slice, empty for a create
         * @return the new slice: triples on the subject IRI, its {@code #fragment} IRIs and blank
         *         nodes reachable from them; never {@code null}
         */
        ReadableGraph build(DatasetTx tx, ReadableGraph currentDraft);
    }

    private final DatasetLifecycle lifecycle;
    private final ShaclWriteGate gate;
    private final ResourceVersioning versioning;
    private final Predicate<RuntimeException> isWriteConflict;
    private final ChildIdSource childIds;
    private final RDF rdf = new SimpleRdf();
    private final Set<DatasetId> boundDatasets = ConcurrentHashMap.newKeySet();

    /**
     * Creates the funnel on the system UTC clock.
     *
     * @param lifecycle       the dataset lifecycle to acquire datasets from (must not be {@code null})
     * @param gate            the SHACL write-gate validating every new slice (must not be {@code null})
     * @param contentGraphIri the content graph of every dataset this funnel writes (must not be
     *                        {@code null})
     * @param isWriteConflict recognises a lost write - pass {@link #DEFAULT_WRITE_CONFLICT} for the
     *                        kognio-rdf-backed store (must not be {@code null})
     */
    public VersionedWriteFunnel(DatasetLifecycle lifecycle, ShaclWriteGate gate, String contentGraphIri,
            Predicate<RuntimeException> isWriteConflict) {
        this(lifecycle, gate, contentGraphIri, isWriteConflict, Clock.systemUTC());
    }

    /**
     * Creates the funnel on an explicit clock - the one each history entry's creation instant is
     * read from.
     *
     * @param lifecycle       the dataset lifecycle to acquire datasets from (must not be {@code null})
     * @param gate            the SHACL write-gate validating every new slice (must not be {@code null})
     * @param contentGraphIri the content graph of every dataset this funnel writes (must not be
     *                        {@code null})
     * @param isWriteConflict recognises a lost write - pass {@link #DEFAULT_WRITE_CONFLICT} for the
     *                        kognio-rdf-backed store (must not be {@code null})
     * @param clock           the clock of history entries (must not be {@code null})
     */
    public VersionedWriteFunnel(DatasetLifecycle lifecycle, ShaclWriteGate gate, String contentGraphIri,
            Predicate<RuntimeException> isWriteConflict, Clock clock) {
        this(lifecycle, gate, contentGraphIri, isWriteConflict, clock, ChildIdSource.random());
    }

    /**
     * Creates the funnel on an explicit clock and an explicit source of child ids - the seam a test
     * uses to know or to provoke the fragment names a write mints.
     *
     * @param lifecycle       the dataset lifecycle to acquire datasets from (must not be {@code null})
     * @param gate            the SHACL write-gate validating every new slice (must not be {@code null})
     * @param contentGraphIri the content graph of every dataset this funnel writes (must not be
     *                        {@code null})
     * @param isWriteConflict recognises a lost write - pass {@link #DEFAULT_WRITE_CONFLICT} for the
     *                        kognio-rdf-backed store (must not be {@code null})
     * @param clock           the clock of history entries (must not be {@code null})
     * @param childIds        the source of the opaque ids of new child resources (must not be
     *                        {@code null})
     */
    public VersionedWriteFunnel(DatasetLifecycle lifecycle, ShaclWriteGate gate, String contentGraphIri,
            Predicate<RuntimeException> isWriteConflict, Clock clock, ChildIdSource childIds) {
        this.childIds = Objects.requireNonNull(childIds, "childIds");
        this.lifecycle = Objects.requireNonNull(lifecycle, "lifecycle");
        this.gate = Objects.requireNonNull(gate, "gate");
        this.isWriteConflict = Objects.requireNonNull(isWriteConflict, "isWriteConflict");
        Objects.requireNonNull(contentGraphIri, "contentGraphIri");
        Objects.requireNonNull(clock, "clock");
        this.versioning = new ResourceVersioningNamedGraphs(rdf.createIRI(contentGraphIri),
                new ContentAddressedIRIGeneratorSexpr(), clock);
    }

    /**
     * The properties whose object this funnel's gate requires to be another resource, see
     * {@link ShaclWriteGate#objectProperties()}.
     *
     * @return the property IRIs
     */
    public Set<String> objectProperties() {
        return gate.objectProperties();
    }

    /**
     * The naming state of a parent's child resources for one write (ADR-64), minting new names from
     * this funnel's {@link ChildIdSource}.
     *
     * @param parent       the parent's IRI, without a {@code #}
     * @param currentDraft the parent's current draft slice, an empty graph for a create
     * @return the naming state, for this one write
     */
    public ChildFragments childFragments(IRI parent, ReadableGraph currentDraft) {
        return ChildFragments.of(parent, currentDraft, childIds);
    }

    /**
     * Returns the content graph this funnel writes; read paths name it explicitly, because a query
     * without {@code GRAPH} also sees the published view and the library's graphs.
     *
     * @return the content graph IRI
     */
    public String contentGraph() {
        return versioning.contentGraph().getIRIString();
    }

    /**
     * Writes several resources - created, updated and deleted in any mix - in one transaction, all
     * or nothing. {@code writes} names them one by one on the {@link Batch} it is handed; each
     * write runs its guards and the gate at once, so a later write reads what an earlier one left
     * in the transaction. Once {@code writes} returns, one
     * publish turns every created or updated draft into a version, carrying {@code details} like
     * every tombstone of the batch: each resource the batch changes gets exactly one history entry,
     * one that changes nothing gets none. Any exception - a caller's signal, a gate violation, a
     * triple outside a slice - rolls the whole transaction back, so the store keeps no part of the
     * batch.
     *
     * <p>An update in a batch carries no token: its read and its write share the batch's
     * transaction, and a concurrent writer that changes the same state makes one of the two commits
     * fail, which {@code commitConflict} translates. Each subject may appear at most once per
     * batch.</p>
     *
     * @param dataset        the dataset (project) to write into
     * @param details        creator and comment of every history entry the batch adds
     * @param commitConflict translates a lost commit race into the signal to throw; a {@code null}
     *                       result leaves the conflict untranslated
     * @param writes         names the writes on the batch; must not keep the batch past its return
     * @return the token of each created or updated resource and the tombstone entry of each deleted
     *         one
     */
    public BatchResult writeAll(DatasetId dataset, EntryDetails details,
            UnaryOperator<RuntimeException> commitConflict, Consumer<Batch> writes) {
        Objects.requireNonNull(dataset, "dataset");
        Objects.requireNonNull(details, "details");
        Objects.requireNonNull(commitConflict, "commitConflict");
        Objects.requireNonNull(writes, "writes");

        try (DatasetHandle handle = lifecycle.acquire(dataset)) {
            ensureBound(dataset, handle);
            try {
                return handle.transactor().inTransaction(tx -> {
                    versioning.bindContentGraph(tx);
                    Batch batch = new Batch(tx, details);
                    try {
                        writes.accept(batch);
                        return batch.publishAll();
                    } finally {
                        batch.close();
                    }
                });
            } catch (RuntimeException e) {
                if (isWriteConflict.test(e)) {
                    throw translateConflict(commitConflict, e);
                }
                throw e;
            }
        }
    }

    /**
     * The writes of one {@link #writeAll} call, bound to its transaction. Every method runs its
     * checks and writes the draft at once; the publish follows when the batch is complete. Used
     * after its transaction ended, every method throws {@link IllegalStateException}.
     */
    public final class Batch {

        private final DatasetTx tx;
        private final EntryDetails details;
        private final Set<IRI> subjects = new HashSet<>();
        private final Map<IRI, RevisionToken> drafts = new LinkedHashMap<>();
        private final Map<String, String> tombstones = new LinkedHashMap<>();
        private boolean open = true;

        private Batch(DatasetTx tx, EntryDetails details) {
            this.tx = tx;
            this.details = details;
        }

        /**
         * The batch's transaction, for the reads a caller needs before naming a write (an asserted
         * context, a reference check); never for writes to the content graph.
         *
         * @return the live transaction
         */
        public DatasetTx tx() {
            requireOpen();
            return tx;
        }

        /**
         * The current draft slice of a subject in the batch's transaction - what an earlier write of
         * this batch left included - for the reads a caller needs before naming a write: the state
         * an update starts from, or a neighbour the asserted context of another write carries. The
         * read joins the transaction, so a concurrent writer that changes what it saw makes one of
         * the two commits fail.
         *
         * @param subjectIri the subject's IRI, without a {@code #}
         * @return the draft slice, empty if the subject has none
         */
        public ReadableGraph draft(String subjectIri) {
            requireOpen();
            Objects.requireNonNull(subjectIri, "subjectIri");
            return versioning.readDraft(tx, rdf.createIRI(subjectIri)).triples();
        }

        /**
         * Creates a resource: the subject must have an empty draft and a given code must be free in
         * the content graph, codes taken earlier in this batch included.
         *
         * @param subjectIri      the subject's opaque IRI, without a {@code #}
         * @param code            the business code to check, or {@code null} for a resource without one
         * @param assertedContext validation-only context triples for the gate, or {@code null}
         * @param signals         what to throw when a guard fails
         * @param slice           builds the new slice
         */
        public void create(String subjectIri, String code, ReadableGraph assertedContext, CreateSignals signals,
                SliceBuilder slice) {
            Objects.requireNonNull(signals, "signals");
            Objects.requireNonNull(slice, "slice");
            IRI subject = claim(subjectIri);
            DraftSlice draft = versioning.readDraft(tx, subject);
            requireAbsent(tx, draft, code, signals);
            stage(subject, draft, assertedContext, slice);
        }

        /**
         * Updates a resource: the subject must have a non-empty draft, which {@code slice} sees.
         *
         * @param subjectIri      the subject's opaque IRI, without a {@code #}
         * @param assertedContext validation-only context triples for the gate, or {@code null}
         * @param notFound        the signal for a subject with an empty draft
         * @param slice           builds the new slice from the current draft
         */
        public void update(String subjectIri, ReadableGraph assertedContext, Supplier<RuntimeException> notFound,
                SliceBuilder slice) {
            Objects.requireNonNull(notFound, "notFound");
            Objects.requireNonNull(slice, "slice");
            IRI subject = claim(subjectIri);
            DraftSlice draft = versioning.readDraft(tx, subject);
            requirePresent(draft, notFound);
            stage(subject, draft, assertedContext, slice);
        }

        /**
         * Deletes a resource: the subject must have a non-empty draft, {@code guard} runs next, then
         * draft and published slice go and a tombstone carrying the batch's details is recorded; a non-{@code null} {@code code} is kept on it in
         * {@link #RETAINED_CODES_GRAPH}.
         *
         * @param subjectIri the subject's opaque IRI, without a {@code #}
         * @param code       the business code to keep out of circulation, or {@code null}
         * @param notFound   the signal for a subject with an empty draft
         * @param guard      checks run before the deletion, given the transaction
         */
        public void delete(String subjectIri, String code, Supplier<RuntimeException> notFound,
                Consumer<DatasetTx> guard) {
            Objects.requireNonNull(notFound, "notFound");
            Objects.requireNonNull(guard, "guard");
            IRI subject = claim(subjectIri);
            DraftSlice draft = versioning.readDraft(tx, subject);
            requirePresent(draft, notFound);
            guard.accept(tx);
            DeleteResult tombstone = versioning.delete(tx, subject, draft.token(), details);
            if (code != null) {
                retainCode(tx, tombstone.entryIRI().getIRIString(), code);
            }
            tombstones.put(subjectIri, tombstone.entryIRI().getIRIString());
        }

        private IRI claim(String subjectIri) {
            requireOpen();
            Objects.requireNonNull(subjectIri, "subjectIri");
            IRI subject = rdf.createIRI(subjectIri);
            if (!subjects.add(subject)) {
                throw new IllegalArgumentException(subjectIri + " is written twice in one batch");
            }
            return subject;
        }

        private void stage(IRI subject, DraftSlice draft, ReadableGraph assertedContext, SliceBuilder slice) {
            ReadableGraph next = validated(tx, draft, assertedContext, slice);
            drafts.put(subject, versioning.replaceDraft(tx, subject, next, draft.token()));
        }

        private BatchResult publishAll() {
            if (drafts.isEmpty()) {
                return new BatchResult(Map.of(), tombstones);
            }
            PublishResult published = versioning.publish(tx, drafts.values(), details);
            return new BatchResult(drafts.keySet().stream().collect(Collectors.toMap(IRI::getIRIString,
                    subject -> published.results().get(subject).token())), tombstones);
        }

        private void requireOpen() {
            if (!open) {
                throw new IllegalStateException("the batch's transaction has ended");
            }
        }

        private void close() {
            open = false;
        }
    }

    /**
     * The signals of a failed create guard, named so the two cannot be swapped unnoticed.
     *
     * @param alreadyExists the signal for a subject whose draft is not empty
     * @param duplicateCode the signal for a code already held in the content graph
     */
    public record CreateSignals(Supplier<RuntimeException> alreadyExists, Supplier<RuntimeException> duplicateCode) {

        /**
         * Requires both signals.
         *
         * @param alreadyExists the signal for a subject whose draft is not empty
         * @param duplicateCode the signal for a code already held in the content graph
         */
        public CreateSignals {
            Objects.requireNonNull(alreadyExists, "alreadyExists");
            Objects.requireNonNull(duplicateCode, "duplicateCode");
        }
    }

    /**
     * What a {@link #writeAll} committed.
     *
     * @param tokens     the token for the next write of each created or updated resource, by
     *                   subject IRI
     * @param tombstones the tombstone entry IRI of each deleted resource, by subject IRI
     */
    public record BatchResult(Map<String, RevisionToken> tokens, Map<String, String> tombstones) {

        /**
         * Copies both maps.
         *
         * @param tokens     the tokens by subject IRI
         * @param tombstones the tombstone entry IRIs by subject IRI
         */
        public BatchResult {
            tokens = Map.copyOf(tokens);
            tombstones = Map.copyOf(tombstones);
        }
    }

    /**
     * Writes and publishes a resource inside a transaction the caller owns, without the gate, for
     * the one caller that brings stored data to a later ontology: the {@link SchemaMigration}. The
     * slice replaces the subject's draft, or creates it if there is none, and is published with
     * {@code comment} on the one history entry it adds; a slice equal to the draft adds none. The
     * migration checks the end state of a whole dataset against the gate itself and lists every
     * violation, so a resource the gate rejects is still carried over; the next regular write of it
     * faces the gate. Package-private, since its one caller lives here; every other class of the
     * package is barred by an architecture rule ({@code DependencyRulesTest}, rule 15).
     *
     * @param tx         the caller's open write transaction
     * @param subjectIri the subject's IRI, without a {@code #}
     * @param slice      the complete new slice of the subject
     * @param comment    the comment of the history entry
     */
    void migratePublished(DatasetTx tx, String subjectIri, ReadableGraph slice, String comment) {
        Objects.requireNonNull(tx, "tx");
        Objects.requireNonNull(subjectIri, "subjectIri");
        Objects.requireNonNull(slice, "slice");
        Objects.requireNonNull(comment, "comment");
        IRI subject = rdf.createIRI(subjectIri);
        publish(tx, subject, openDraft(tx, subject), slice, EntryDetails.NONE.withComment(comment));
    }

    /**
     * Keeps a business code out of circulation inside a transaction the caller owns, for a resource
     * deleted before this write path existed and therefore without a tombstone of its own: the code
     * lands in {@link #RETAINED_CODES_GRAPH} on {@code holderIri}, where the read path finds it
     * like the code of a tombstone.
     *
     * @param tx        the caller's open write transaction
     * @param holderIri the IRI the code is recorded on, for instance the deleted resource's last
     *                  revision in the earlier layout
     * @param code      the business code
     */
    public static void retainCode(DatasetTx tx, String holderIri, String code) {
        Objects.requireNonNull(tx, "tx");
        Objects.requireNonNull(holderIri, "holderIri");
        Objects.requireNonNull(code, "code");
        RDF terms = new SimpleRdf();
        Graph retained = terms.createGraph();
        retained.add(terms.createIRI(holderIri), VocabDct.IDENTIFIER, terms.createLiteral(code));
        tx.add(terms.createIRI(RETAINED_CODES_GRAPH), retained);
    }

    /**
     * Commits the content-graph binding in a transaction of its own, once per dataset and funnel.
     * The library records the binding on first use; two first writes on a fresh dataset would
     * otherwise both record it and one would lose at commit - reported by a create as a
     * false {@code duplicateCode}. A binding lost to a concurrent binder is read back on the one
     * retry. Should a dataset be dropped and created anew, the cache only skips this step: every
     * library operation still binds itself inside the write transaction.
     */
    private void ensureBound(DatasetId dataset, DatasetHandle handle) {
        if (boundDatasets.contains(dataset)) {
            return;
        }
        try {
            bind(handle);
        } catch (RuntimeException e) {
            if (!isWriteConflict.test(e)) {
                throw e;
            }
            bind(handle);
        }
        boundDatasets.add(dataset);
    }

    private void bind(DatasetHandle handle) {
        handle.transactor().inTransaction(tx -> {
            versioning.bindContentGraph(tx);
            return null;
        });
    }

    private DraftSlice openDraft(DatasetTx tx, IRI subject) {
        versioning.bindContentGraph(tx);
        return versioning.readDraft(tx, subject);
    }

    private ReadableGraph validated(DatasetTx tx, DraftSlice draft, ReadableGraph assertedContext,
            SliceBuilder slice) {
        ReadableGraph next = Objects.requireNonNull(slice.build(tx, draft.triples()), "slice");
        if (assertedContext == null) {
            gate.enforce(next);
        } else {
            gate.enforce(next, assertedContext);
        }
        return next;
    }

    private RevisionToken publish(DatasetTx tx, IRI subject, DraftSlice draft, ReadableGraph next,
            EntryDetails details) {
        RevisionToken written = versioning.replaceDraft(tx, subject, next, draft.token());
        PublishResult published = versioning.publish(tx, List.of(written), details);
        return published.results().get(subject).token();
    }

    /**
     * The guard of every create: the subject's draft must be empty, and a given code must be free in
     * the content graph.
     */
    private void requireAbsent(DatasetTx tx, DraftSlice draft, String code, CreateSignals signals) {
        if (!draft.triples().isEmpty()) {
            throw signals.alreadyExists().get();
        }
        if (code != null && codeTaken(tx, code)) {
            throw signals.duplicateCode().get();
        }
    }

    /** The guard of every update and delete: the subject's draft must not be empty. */
    private static void requirePresent(DraftSlice draft, Supplier<RuntimeException> notFound) {
        if (draft.triples().isEmpty()) {
            throw notFound.get();
        }
    }

    private boolean codeTaken(DatasetTx tx, String code) {
        return tx.contains(versioning.contentGraph(), null, VocabDct.IDENTIFIER, rdf.createLiteral(code));
    }

    private static RuntimeException translateConflict(UnaryOperator<RuntimeException> translator,
            RuntimeException conflict) {
        RuntimeException translated;
        try {
            translated = translator.apply(conflict);
        } catch (RuntimeException attributionFailed) {
            if (attributionFailed != conflict) {
                attributionFailed.addSuppressed(conflict);
            }
            return attributionFailed;
        }
        return Objects.requireNonNullElse(translated, conflict);
    }
}
