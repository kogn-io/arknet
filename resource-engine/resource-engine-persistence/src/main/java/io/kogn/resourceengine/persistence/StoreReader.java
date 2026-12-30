// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package io.kogn.resourceengine.persistence;

import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;

import io.kogn.rdf.dataset.BindingSet;
import io.kogn.rdf.dataset.DatasetTx;
import io.kogn.rdf.dataset.SparqlQuery;
import io.kogn.rdf.dataset.hosting.DatasetHandle;
import io.kogn.rdf.dataset.hosting.DatasetId;
import io.kogn.rdf.dataset.hosting.DatasetLifecycle;
import io.kogn.rdf.terms.BlankNode;
import io.kogn.rdf.terms.IRI;
import io.kogn.rdf.terms.Literal;
import io.kogn.rdf.terms.RDFTerm;
import io.kogn.rdf.terms.ReadableGraph;
import io.kogn.rdf.terms.SimpleRdf;
import io.kogn.rdf.terms.vocab.VocabDct;
import io.kogn.rdf.versioning.EntryKind;
import io.kogn.rdf.versioning.HistoryEntry;
import io.kogn.rdf.versioning.PublishState;
import io.kogn.rdf.versioning.ResourceVersioning;
import io.kogn.rdf.versioning.ResourceVersioningNamedGraphs;
import io.kogn.rdf.versioning.VersioningGraphs;
import io.kogn.rdf.versioning.VocabVersioning;

import io.kogn.resourceengine.kernel.DatasetKey;

/**
 * The single generic read path into a dataset: one {@code SELECT ?s ?p ?o} over the
 * dataset's {@link StoreIris#contentGraph() content graph} on the kognio-rdf substrate.
 *
 * <p>Domain-agnostic by construction - it never mentions a requirement, term or any type,
 * so it feeds the store report for every bounded context alike. It is also the only class on
 * this model read path that touches the kognio-rdf dataset API ({@code KognioRdfDatasetContents} touches
 * it too, but for the backup/export path, not for reading the model); every result term is
 * mapped onto the neutral {@link Triple} / {@link RdfNode} model so the snapshot and renderers
 * stay free of backend types. This class depends solely on the technology-neutral kognio-rdf
 * ports, never on RDF4J.</p>
 *
 * <p><strong>Every model read names the content graph.</strong> Every model resource of a dataset
 * lives in its one content graph, the draft view of the library versioning (ADR-61, ADR-63);
 * {@link #readSnapshot}, {@link #findByIdentifier}, {@link #literalContaining} and {@link #draft}
 * read it and nothing else. Every other graph of the dataset is machinery, not model: the
 * published view and the history the library keeps, the retained codes of deleted resources
 * (listed in {@link StoreIris#infrastructureGraphs()}) and whatever graph another component keeps there.
 * Naming the content graph in every model query is what keeps a published copy of a resource from showing up
 * twice.</p>
 *
 * <p><strong>Three deliberate exceptions</strong> read outside a dataset's content graph:
 * {@link #history}, {@link #publishState} and {@link #findDeleted} read the library's history of
 * one resource - the publish entries, tombstones and the versions they name, never a draft;
 * {@link #findDeletedByCode}, and {@link #findDeleted} and {@link #publishState} for a deletion
 * before versioning, read the retained codes; and {@link #languageTagsByField} reads the graph its caller names.</p>
 */
public final class StoreReader {

    private final DatasetLifecycle lifecycle;
    private final LabelPredicates labelPredicates;
    private final StoreIris iris;
    private final ResourceVersioning versioning;

    /**
     * A reader whose snapshots label resources by the {@linkplain LabelPredicates#generic() generic}
     * predicates only.
     *
     * @param lifecycle the shared kognio-rdf dataset lifecycle (must not be {@code null})
     * @param iris      names the graphs to read and the base the application's resources lie under
     */
    public StoreReader(DatasetLifecycle lifecycle, StoreIris iris) {
        this(lifecycle, iris, LabelPredicates.generic());
    }

    /**
     * @param lifecycle       the shared kognio-rdf dataset lifecycle (must not be {@code null})
     * @param iris            names the graphs to read and the base the application's resources lie under
     * @param labelPredicates the predicates the resources of a snapshot read their label from
     */
    public StoreReader(DatasetLifecycle lifecycle, StoreIris iris, LabelPredicates labelPredicates) {
        this.lifecycle = Objects.requireNonNull(lifecycle, "lifecycle");
        this.iris = Objects.requireNonNull(iris, "iris");
        this.versioning = new ResourceVersioningNamedGraphs(new SimpleRdf().createIRI(iris.contentGraph()));
        this.labelPredicates = Objects.requireNonNull(labelPredicates, "labelPredicates");
    }

    /**
     * Reads every statement of the dataset and assembles a {@link StoreSnapshot}.
     *
     * @param datasetKey the dataset to read
     * @return the snapshot over all statements
     */
    public StoreSnapshot readSnapshot(DatasetKey datasetKey) {
        Objects.requireNonNull(datasetKey, "datasetKey");
        String query = "SELECT DISTINCT ?s ?p ?o WHERE { " + inContentGraph("?s ?p ?o") + " }";
        try (DatasetHandle handle = acquire(datasetKey)) {
            List<Triple> triples = handle.sparqlQuery().select(query)
                    .map(StoreReader::toTriple)
                    .filter(Optional::isPresent)
                    .map(Optional::get)
                    .toList();
            return StoreSnapshot.of(iris.resourceBase(), triples, labelPredicates);
        }
    }

    /**
     * {@code true} if {@code handle} is a blank-node reference ({@code "_:" + label}) rather than
     * an absolute IRI - see {@link Triple#subject()}. Only a subject's own IRI is versioned, so the
     * history reads answer such a handle without asking the library.
     */
    private static boolean isBlankNodeReference(String handle) {
        return handle.startsWith("_:");
    }

    /**
     * Resolves subjects carrying a given {@code dcterms:identifier} literal (the bare
     * business id, e.g. {@code FR-1}). Returns all matches so the caller can reject an
     * ambiguous id spanning bounded contexts instead of guessing.
     *
     * <p>A subject may be a blank node - a store-first resource with no minted IRI is
     * RDF-legal and does carry a {@code dcterms:identifier} like any other resource - so a match
     * is mapped through {@link #subjectReference} rather than filtered down to {@link IRI}
     * subjects only; a blank-node match comes back as the same {@code "_:" + reference} handle
     * {@link #toNode} already renders for one (issue #299). Before
     * this, such a subject was silently dropped: {@code DigestRenderer} still printed its
     * identifier as a drill-down handle, but resolving that handle here found nothing.
     *
     * <p>Scoped to the content graph like every other read here: the retained code of a deleted
     * resource and a published copy both carry the identifier too, and neither is a resource
     * to resolve.</p>
     *
     * @param datasetKey the dataset to read
     * @param identifier  the {@code dcterms:identifier} lexical value
     * @return the matching subject references (distinct) - absolute IRIs, or blank-node
     *         references as rendered by {@link #toNode}
     */
    public List<String> findByIdentifier(DatasetKey datasetKey, String identifier) {
        Objects.requireNonNull(datasetKey, "datasetKey");
        Objects.requireNonNull(identifier, "identifier");
        try (DatasetHandle handle = acquire(datasetKey)) {
            return findByIdentifier(handle.sparqlQuery(), identifier);
        }
    }

    /**
     * {@link #findByIdentifier(DatasetKey, String)} over a given query endpoint - a transaction of
     * {@link #read}.
     *
     * @param query      the endpoint to ask, e.g. the read transaction
     * @param identifier the {@code dcterms:identifier} lexical value
     * @return the matching subject references (distinct)
     */
    public List<String> findByIdentifier(SparqlQuery query, String identifier) {
        Objects.requireNonNull(query, "query");
        Objects.requireNonNull(identifier, "identifier");
        String literal = "\"" + SparqlTerms.escape(identifier) + "\"";
        String select = "SELECT DISTINCT ?s WHERE { "
                + inContentGraph("?s <" + VocabDct.IDENTIFIER.getIRIString() + "> " + literal)
                + " }";
        return query.select(select)
                .map(row -> row.getValue("s").orElse(null))
                .map(StoreReader::subjectReference)
                .filter(Objects::nonNull)
                .distinct()
                .toList();
    }

    /**
     * Finds every statement whose literal object contains {@code needle}, case-insensitively,
     * regardless of language tag or datatype - the free-text search behind {@code text_search}
     * (kogn-io/arknet#594 Part 1). {@code impact_analysis} answers "what references this
     * resource" over a fixed set of edges; this answers "where does this text occur" over every
     * literal the dataset holds, a question the edge-only tools cannot answer at all.
     *
     * <p><strong>{@code needle} is bound, never concatenated.</strong> Unlike {@link
     * #findByIdentifier}, which validates a caller-typed handle against the narrow {@code
     * dcterms:identifier} shape before splicing it into the query text, this method's input is
     * unconstrained free text an agent chooses - so the match itself runs as {@code
     * FILTER(CONTAINS(LCASE(STR(?o)), LCASE(?q)))} with {@code ?q} substituted through {@link
     * io.kogn.rdf.dataset.SparqlQuery#select(String, Map)}'s pre-bound-variable overload, the
     * same discipline that overload's own Javadoc recommends for exactly this case.</p>
     *
     * <p>Runs over a given query endpoint, a transaction of {@link #read}.</p>
     *
     * @param query     the endpoint to ask, e.g. the read transaction
     * @param needle    the substring to search for; must not be blank (an empty needle would
     *                  match every literal in the dataset, which answers no question a caller
     *                  could have meant to ask)
     * @return every matching statement (subject, predicate, literal object), in no particular
     *         order
     * @throws IllegalArgumentException if {@code needle} is blank
     */
    public List<Triple> literalContaining(SparqlQuery query, String needle) {
        Objects.requireNonNull(query, "query");
        Objects.requireNonNull(needle, "needle");
        if (needle.isBlank()) {
            throw new IllegalArgumentException("needle must not be blank");
        }
        String pattern = "?s ?p ?o . FILTER(isLiteral(?o) && CONTAINS(LCASE(STR(?o)), LCASE(?q)))";
        String select = "SELECT DISTINCT ?s ?p ?o WHERE { " + inContentGraph(pattern) + " }";
        Map<String, RDFTerm> bindings = Map.of("q", new SimpleRdf().createLiteral(needle));
        return query.select(select, bindings)
                .map(StoreReader::toTriple)
                .filter(Optional::isPresent)
                .map(Optional::get)
                .toList();
    }

    /**
     * The language tags each field of one resource carries - the store side of the
     * stale-translation signal every {@code *_update} tool appends after a single-language write
     * (kogn-io/arknet#474; contract and key vocabulary in {@link
     * io.kogn.resourceengine.mcpsupport.FieldLanguageLookup}).
     *
     * <p><strong>Addressed by {@link DatasetId}, not by {@link DatasetKey}</strong>, unlike every
     * other read here: {@code dataset_update} needs the very same answer for a dataset's registry
     * record, which lives in the reserved registry dataset - an id {@link DatasetKey} refuses to hold
     * by construction. Rather than a second, near-identical query method, the one method takes the
     * dataset and the graph directly and its callers name which ones they mean.</p>
     *
     * <p><strong>One query, two hops.</strong> The second hop reaches the owned child resources
     * whose text is as multilingual as the parent's own fields - an acceptance criterion, a
     * use-case step, an ADR consequence - and pools them under the local name of the edge that
     * owns them, because a caller writes such a list wholesale. It is deliberately not restricted
     * to owned children: an edge to a neighbouring first-class resource (a linked term, an
     * addressed requirement) is followed too, and that neighbour's tags land under that edge's
     * name. Telling the two apart would take type knowledge this read path does not have and does
     * not want; the extra keys are inert, because a caller asks only for the fields it wrote and
     * never writes a neighbour through this tool.</p>
     *
     * <p><strong>One graph.</strong> For a model resource the caller names the {@link StoreIris#contentGraph()
     * content graph} - a published copy of a resource can carry an
     * older set of languages than its draft, and the draft is what a write just changed.</p>
     *
     * @param dataset    the dataset holding the resource
     * @param graph      the absolute IRI of the named graph holding it
     * @param identifier the resource's {@code dcterms:identifier} lexical value (e.g. {@code FR-1},
     *                   or a dataset label for a registry record)
     * @return field key (predicate local name, or owning-edge local name for a child's fields) to
     *         the language tags found for it; empty for an identifier nothing carries
     */
    public Map<String, Set<String>> languageTagsByField(DatasetId dataset, String graph, String identifier) {
        Objects.requireNonNull(dataset, "dataset");
        Objects.requireNonNull(graph, "graph");
        Objects.requireNonNull(identifier, "identifier");
        String literal = "\"" + SparqlTerms.escape(identifier) + "\"";
        String query = "SELECT DISTINCT ?p ?lang WHERE { GRAPH " + SparqlTerms.iriRef(graph) + " { "
                + "?s <" + VocabDct.IDENTIFIER.getIRIString() + "> " + literal + " . "
                + "{ ?s ?p ?o . BIND(lang(?o) AS ?lang) FILTER(BOUND(?lang) && ?lang != \"\") } "
                + "UNION "
                + "{ ?s ?p ?child . ?child ?cp ?o . BIND(lang(?o) AS ?lang) "
                + "FILTER(BOUND(?lang) && ?lang != \"\") } } }";
        Map<String, Set<String>> byField = new LinkedHashMap<>();
        try (DatasetHandle handle = lifecycle.acquire(dataset)) {
            handle.sparqlQuery().select(query).forEach(row -> {
                RDFTerm predicate = row.getValue("p").orElse(null);
                RDFTerm language = row.getValue("lang").orElse(null);
                if (predicate instanceof IRI predicateIri && language instanceof Literal languageLiteral) {
                    byField.computeIfAbsent(StoreResource.localName(predicateIri.getIRIString()),
                            key -> new LinkedHashSet<>()).add(languageLiteral.getLexicalForm());
                }
            });
        }
        return byField;
    }

    /**
     * Runs {@code work} in one read transaction of the dataset, so that every read it
     * makes through the transaction-scoped methods of this class ({@link #draft}, {@link
     * #history(DatasetTx, String)}, {@link #publishState(DatasetTx, String)}, {@link
     * #findDeleted(DatasetTx, String)}, {@link #findDeletedByCode(SparqlQuery, String)}, {@link
     * #findByIdentifier(SparqlQuery, String)}, {@link #literalContaining(SparqlQuery, String)})
     * sees the same state. A lost commit runs {@code work} again ({@link ReadTransactions}).
     *
     * @param datasetKey the dataset to read
     * @param work      the reads; they must not write, since they may run more than once
     * @param <T>       the result type
     * @return what {@code work} returned in the attempt that committed
     */
    public <T> T read(DatasetKey datasetKey, Function<DatasetTx, T> work) {
        Objects.requireNonNull(datasetKey, "datasetKey");
        Objects.requireNonNull(work, "work");
        try (DatasetHandle handle = acquire(datasetKey)) {
            return ReadTransactions.read(handle, work);
        }
    }

    /**
     * The current draft slice of a resource in {@code tx}: its own statements, those of its owned
     * children and of the blank nodes it reaches - the slice a write replaces as a whole.
     *
     * @param tx  a read transaction from {@link #read}
     * @param iri the resource's IRI, without a {@code #}
     * @return the slice, empty if the resource has no draft
     */
    public ReadableGraph draft(DatasetTx tx, String iri) {
        Objects.requireNonNull(tx, "tx");
        Objects.requireNonNull(iri, "iri");
        return versioning.readDraft(tx, new SimpleRdf().createIRI(iri)).triples();
    }

    /**
     * Reads a resource's history: the library's publish entries and tombstones for it, oldest
     * first. Every write through the tools publishes, so only a resource written store-first has
     * no entry, and an empty list is not an error; telling that apart from "no such resource" is the
     * caller's job. A blank-node handle (see {@link #isBlankNodeReference(String)}) yields an empty
     * list: only a subject's own IRI is versioned.
     *
     * @param tx  a read transaction from {@link #read}
     * @param iri the resource's IRI, exactly as {@link HandleResolver} resolves it
     * @return the history entries, oldest first
     */
    public List<VersionEntry> history(DatasetTx tx, String iri) {
        Objects.requireNonNull(tx, "tx");
        Objects.requireNonNull(iri, "iri");
        if (isBlankNodeReference(iri)) {
            return List.of();
        }
        return versioning.history(tx, new SimpleRdf().createIRI(iri)).stream()
                .map(StoreReader::toVersionEntry)
                .toList();
    }

    /**
     * Tells whether a resource's draft was ever published and whether it changed since. Every
     * write through the tools publishes, so a resource they wrote reads {@code PUBLISHED_UNCHANGED}
     * or {@code DELETED}; the other two states remain for a store-first edit. An IRI on which the
     * startup migration retained the code of a resource deleted before versioning reads
     * {@code DELETED} as well, see {@link #findDeleted}.
     *
     * @param tx  a read transaction from {@link #read}
     * @param iri the resource's IRI, exactly as {@link HandleResolver} resolves it
     * @return the publish state; {@code NEVER_PUBLISHED} for a blank-node handle
     */
    public PublishState publishState(DatasetTx tx, String iri) {
        Objects.requireNonNull(tx, "tx");
        Objects.requireNonNull(iri, "iri");
        if (isBlankNodeReference(iri)) {
            return PublishState.NEVER_PUBLISHED;
        }
        PublishState state = versioning.publishState(tx, new SimpleRdf().createIRI(iri));
        // a deletion before versioning left no history the library could read the state from
        if (state == PublishState.NEVER_PUBLISHED && retainedBeforeVersioning(tx, iri).isPresent()) {
            return PublishState.DELETED;
        }
        return state;
    }

    /**
     * Reads what the store still knows of a deleted resource: when its latest history entry is
     * a tombstone, its deletion instant, comment and the last version that entry names - the whole
     * slice (root, {@code #fragment} children, reachable blank nodes), re-keyed from its content id
     * to {@code iri} in subject and object position. An IRI without history on which the startup migration retained the code of a
     * resource deleted before versioning yields a record carrying only that code. A resource that
     * was never deleted, or recreated since, or never existed yields empty. A blank-node handle
     * yields empty.
     *
     * @param tx  a read transaction from {@link #read}
     * @param iri the resource's IRI, exactly as {@link HandleResolver} resolves it
     * @return the deleted resource, or empty if the resource is not currently deleted
     */
    public Optional<DeletedResource> findDeleted(DatasetTx tx, String iri) {
        Objects.requireNonNull(tx, "tx");
        Objects.requireNonNull(iri, "iri");
        if (isBlankNodeReference(iri)) {
            return Optional.empty();
        }
        IRI subject = new SimpleRdf().createIRI(iri);
        List<HistoryEntry> entries = versioning.history(tx, subject);
        if (entries.isEmpty()) {
            return retainedBeforeVersioning(tx, iri);
        }
        HistoryEntry last = entries.get(entries.size() - 1);
        if (last.kind() != EntryKind.TOMBSTONE) {
            return Optional.empty();
        }
        List<Triple> statements = last.cid()
                .flatMap(cid -> versioning.readVersionByCID(tx, cid).map(graph -> graph.stream()
                        .map(triple -> reKeyed(triple, cid.getIRIString(), iri))
                        .toList()))
                .orElse(List.of());
        return Optional.of(DeletedResource.fromTombstone(iri, last.created().toString(),
                last.comment().orElse(null), statements));
    }

    /**
     * Finds the resource a deleted business code belonged to: the code a delete retained sits on
     * the tombstone entry, which the history graph ties back to the resource's IRI. A code the
     * startup migration retained for a resource deleted before versioning has no tombstone; it
     * resolves to the IRI it is recorded on, which {@link #findDeleted} reads as such a deletion.
     * Empty when no deleted resource retained the code.
     *
     * @param datasetKey the dataset to read
     * @param code      the business code, e.g. {@code TERM-12}
     * @return the IRI of the deleted resource (or of its retained code's record), or empty
     */
    public Optional<String> findDeletedByCode(DatasetKey datasetKey, String code) {
        Objects.requireNonNull(datasetKey, "datasetKey");
        Objects.requireNonNull(code, "code");
        try (DatasetHandle handle = acquire(datasetKey)) {
            return findDeletedByCode(handle.sparqlQuery(), code);
        }
    }

    /**
     * {@link #findDeletedByCode(DatasetKey, String)} over a given query endpoint - a transaction of
     * {@link #read}.
     *
     * @param query the endpoint to ask, e.g. the read transaction
     * @param code  the business code
     * @return the IRI of the deleted resource (or of its retained code's record), or empty
     */
    public Optional<String> findDeletedByCode(SparqlQuery query, String code) {
        Objects.requireNonNull(query, "query");
        Objects.requireNonNull(code, "code");
        String select = "SELECT DISTINCT ?holder ?s WHERE { GRAPH <" + iris.retainedCodesGraph()
                + "> { ?holder <" + VocabDct.IDENTIFIER.getIRIString() + "> \"" + SparqlTerms.escape(code) + "\" }"
                + " OPTIONAL { GRAPH <" + VersioningGraphs.HISTORY.getIRIString() + "> { ?s <"
                + VocabVersioning.ENTRY.getIRIString() + "> ?holder } } }";
        return query.select(select)
                .map(row -> row.getValue("s").or(() -> row.getValue("holder")).orElse(null))
                .filter(IRI.class::isInstance)
                .map(term -> ((IRI) term).getIRIString())
                .findFirst();
    }

    /**
     * The record of a resource deleted before versioning: {@code iri} carries a retained code and is
     * no tombstone entry of the history graph, so the startup migration recorded it for a deletion
     * of which nothing else survives.
     */
    private Optional<DeletedResource> retainedBeforeVersioning(DatasetTx tx, String iri) {
        SimpleRdf rdf = new SimpleRdf();
        IRI subject = rdf.createIRI(iri);
        if (tx.snapshot(VersioningGraphs.HISTORY).stream(null, VocabVersioning.ENTRY, subject).findAny().isPresent()) {
            return Optional.empty();
        }
        return tx.snapshot(rdf.createIRI(iris.retainedCodesGraph()))
                .stream(subject, VocabDct.IDENTIFIER, null)
                .map(statement -> statement.getObject())
                .filter(Literal.class::isInstance)
                .map(code -> DeletedResource.beforeVersioning(iri, ((Literal) code).getLexicalForm()))
                .findFirst();
    }

    /**
     * A statement of a stored version, its content-id IRIs ({@code cid} and {@code cid#fragment})
     * rewritten to the resource's own IRI ({@code iri} and {@code iri#fragment}) in subject and
     * object position - the version names its own resource by its content id, see {@link
     * ResourceVersioning#readVersionByCID}.
     */
    private static Triple reKeyed(io.kogn.rdf.terms.Triple triple, String cid, String iri) {
        String subject = subjectReference(triple.getSubject());
        RdfNode object = toNode(triple.getObject());
        if (object instanceof RdfNode.Resource resource) {
            object = new RdfNode.Resource(reKeyed(resource.iri(), cid, iri));
        }
        return new Triple(reKeyed(subject, cid, iri), triple.getPredicate().getIRIString(), object);
    }

    private static String reKeyed(String reference, String cid, String iri) {
        if (reference.equals(cid)) {
            return iri;
        }
        if (reference.startsWith(cid + "#")) {
            return iri + reference.substring(cid.length());
        }
        return reference;
    }

    private static VersionEntry toVersionEntry(HistoryEntry entry) {
        return new VersionEntry(entry.iri().getIRIString(), entry.sequence(),
                entry.kind() == EntryKind.TOMBSTONE, entry.created().toString(),
                entry.cid().map(IRI::getIRIString).orElse(null), entry.comment().orElse(null),
                entry.creator().map(IRI::getIRIString).orElse(null));
    }

    /** Acquires the dataset - the one line every read method here shares. */
    private DatasetHandle acquire(DatasetKey datasetKey) {
        return lifecycle.acquire(new DatasetId(datasetKey.value()));
    }

    /**
     * Wraps a triple pattern into the content graph - the one helper every model read here shares,
     * so no read can forget to name its graph.
     *
     * @param pattern a triple pattern
     * @return the pattern inside {@code GRAPH <content graph>}
     */
    private String inContentGraph(String pattern) {
        return "GRAPH " + SparqlTerms.iriRef(iris.contentGraph()) + " { " + pattern + " }";
    }

    private static Optional<Triple> toTriple(BindingSet row) {
        RDFTerm subject = row.getValue("s").orElse(null);
        RDFTerm predicate = row.getValue("p").orElse(null);
        RDFTerm object = row.getValue("o").orElse(null);
        String subjectRef = subjectReference(subject);
        if (subjectRef == null || !(predicate instanceof IRI predicateIri) || object == null) {
            return Optional.empty();
        }
        return Optional.of(new Triple(subjectRef, predicateIri.getIRIString(), toNode(object)));
    }

    /**
     * Resolves a subject term to the same reference {@link #toNode} would render for it - an
     * IRI string, or {@code "_:" + reference} for a blank node, which is RDF-legal in subject
     * position (e.g. a store-first SKOS concept with no minted IRI) and must surface here exactly
     * like it does in object position, instead of being silently dropped.
     *
     * @param term the subject term, or {@code null} if the row bound nothing
     * @return the reference, or {@code null} if the term is neither an IRI nor a blank node
     *         (a literal cannot appear as an RDF subject, but the row is still skipped rather
     *         than trusted)
     */
    private static String subjectReference(RDFTerm term) {
        if (term instanceof IRI || term instanceof BlankNode) {
            return ((RdfNode.Resource) toNode(term)).iri();
        }
        return null;
    }

    private static RdfNode toNode(RDFTerm term) {
        if (term instanceof IRI iri) {
            return new RdfNode.Resource(iri.getIRIString());
        }
        if (term instanceof BlankNode blankNode) {
            return new RdfNode.Resource("_:" + blankNode.uniqueReference());
        }
        if (term instanceof Literal literal) {
            String datatype = literal.getDatatype() == null ? null : literal.getDatatype().getIRIString();
            return new RdfNode.Literal(literal.getLexicalForm(), datatype,
                    literal.getLanguageTag().orElse(null));
        }
        throw new IllegalStateException("unexpected RDF term: " + term);
    }
}
