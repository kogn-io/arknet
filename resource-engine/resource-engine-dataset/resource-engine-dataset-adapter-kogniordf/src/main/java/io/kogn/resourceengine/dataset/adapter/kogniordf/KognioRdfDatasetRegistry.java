// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package io.kogn.resourceengine.dataset.adapter.kogniordf;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Function;
import java.util.stream.Stream;

import io.kogn.rdf.dataset.BindingSet;
import io.kogn.rdf.dataset.DatasetTx;
import io.kogn.rdf.dataset.hosting.DatasetHandle;
import io.kogn.rdf.dataset.hosting.DatasetId;
import io.kogn.rdf.dataset.hosting.DatasetLifecycle;
import io.kogn.rdf.terms.Graph;
import io.kogn.rdf.terms.IRI;
import io.kogn.rdf.terms.Literal;
import io.kogn.rdf.terms.RDF;
import io.kogn.rdf.terms.RDFTerm;
import io.kogn.rdf.terms.SimpleRdf;
import io.kogn.rdf.terms.vocab.VocabDct;
import io.kogn.rdf.terms.vocab.VocabRdf;

import io.kogn.resourceengine.kernel.DisplayLocale;
import io.kogn.resourceengine.kernel.LanguageTag;
import io.kogn.resourceengine.kernel.LocalizedLiteral;
import io.kogn.resourceengine.persistence.SparqlTerms;
import io.kogn.resourceengine.persistence.WriteConstraintViolationException;
import io.kogn.resourceengine.dataset.application.port.out.DatasetRegistry;
import io.kogn.resourceengine.dataset.application.port.out.RevisionToken;
import io.kogn.resourceengine.dataset.domain.Anchor;
import io.kogn.resourceengine.dataset.domain.AnchorAlreadyRegisteredException;
import io.kogn.resourceengine.dataset.domain.DuplicateDatasetLabelException;
import io.kogn.resourceengine.dataset.domain.Dataset;
import io.kogn.resourceengine.kernel.DatasetKey;
import io.kogn.resourceengine.dataset.domain.DatasetNotRegisteredException;
import io.kogn.resourceengine.dataset.domain.ResourceAlreadyExistsException;
import io.kogn.resourceengine.dataset.domain.StaleDatasetException;
import io.kogn.resourceengine.dataset.domain.UnattributedRegistrationConflictException;

/**
 * Out-adapter: {@link DatasetRegistry} backed by the kognio-rdf substrate ({@code io.kogn.rdf},
 * embeddable RDF store).
 *
 * <p><strong>Every method addresses the one reserved registry dataset - always.</strong> Unlike
 * every other bounded context's out-adapter in this codebase, no method here takes a
 * {@code DatasetKey}/{@code DatasetKey} routing parameter: {@link DatasetRegistry}'s own javadoc
 * explains why - there is exactly one registry, and it lives permanently in
 * {@link DatasetKey#RESERVED_REGISTRY_DATASET}. This class hard-codes that one
 * dataset id ({@link #REGISTRY_DATASET}) rather than accepting it as a parameter, so a caller
 * cannot accidentally point the registry at an ordinary dataset.</p>
 *
 * <p>Maps a {@link Dataset} to its RDF triples via the shared {@link RegistrationGraphs} helper (see
 * that class's javadoc for the deterministic anchor-identity design this adapter's central
 * invariant rests on), stored in {@link RegistryIris#registryGraph()}. This class depends only
 * on the neutral kognio-rdf ports ({@code terms} + {@code dataset}) and {@link SimpleRdf} - it
 * never imports RDF4J. The backend ({@link DatasetLifecycle} implementation) is supplied by the
 * composition root.</p>
 *
 * <p><strong>Register vs. compare-and-update (opaque identity).</strong> Identity is opaque and
 * minted once ({@link DatasetKey}'s javadoc), so "insert or replace by identity" is not one
 * coherent operation, the same reasoning the requirements adapter follows: an identity either
 * already exists (an update) or it does not (a create). The transactional mechanics - the
 * in-transaction {@code contains} existence check, the label-uniqueness check (via
 * {@code dcterms:identifier}, since the label <em>is</em> {@code dcterms:identifier} - see the
 * ontology's "identity vs. label" note, no separate label property), the SHACL gate and the
 * commit-conflict translation - live in the shared {@link RegistryWrites}, not here.
 * {@link #register} rejects an existing identity with {@link ResourceAlreadyExistsException} and
 * a label collision with {@link DuplicateDatasetLabelException}; {@link #compareAndUpdate}
 * rejects a missing identity with {@link DatasetNotRegisteredException} and a stale
 * {@code expectedHead} with {@link StaleDatasetException}. There is no unconditional update:
 * every correction to an already-registered dataset goes through the compare-and-set guard.</p>
 *
 * <p><strong>Anchor uniqueness is enforced inside the write transaction, not via a SPARQL
 * {@code ASK} guard.</strong> The anchor model's central invariant - an anchor belongs to at
 * most one dataset - is checked in {@link #checkAnchorUniqueness} using
 * {@code DatasetTx#contains(graph, anchorIri, null, null)} against the write's own
 * {@link DatasetTx}, the same pattern the shared {@link RegistryWrites} already uses for its own
 * existence checks: an {@code ASK} query on a not-yet-known IRI is not
 * conflict-protected under {@code SERIALIZABLE} the way {@code contains} is. This is exactly why
 * {@link RegistrationGraphs}'s deterministic anchor IRI matters - the check needs a concrete subject to
 * ask {@code contains} about <em>before</em> the write commits, which a randomly minted anchor
 * identity could never offer.</p>
 *
 * <p><strong>Two uniqueness rules, so a lost race needs attributing.</strong> Both
 * guards above pass when two registrations genuinely overlap - neither transaction sees the other's
 * uncommitted write under {@code SERIALIZABLE} - and the loser is rejected by the store at commit
 * time, which reveals only that it lost, not what it collided with. Unlike the model
 * resources, whose submit engine reruns the whole document after a lost race, this registry has two
 * rules a write can break (label, anchor) and no retry inside the write that would absorb the
 * signal, so {@link #attributeLostRegistration} re-reads the committed
 * state and names the actual collision, wrapping the residual case in
 * {@link io.kogn.resourceengine.dataset.domain.UnattributedRegistrationConflictException} for
 * {@code DatasetService}'s {@code register} and {@code adopt} to retry rather than leaving it to
 * the caller. The shared
 * {@link RegistryWrites} takes that decision as a parameter for exactly this reason.</p>
 *
 * <p><strong>Replace-by-identity leaves no orphaned anchor nodes.</strong> {@link #replaceExistingDataset}
 * first deletes the dataset subject's own triples <em>and</em> the triples of every
 * anchor node the dataset held <em>before</em> the update (read via {@link #deleteDatasetAndItsAnchors}
 * before anything is deleted), then runs the anchor-uniqueness check, then re-adds the candidate
 * graph. An anchor kept across the update maps to the same deterministic node (see
 * {@link RegistrationGraphs}), so it is deleted and immediately re-added bit-identical - not retired
 * and re-minted. An anchor dropped from the dataset has its node's triples deleted and nothing
 * re-adds them, so it disappears cleanly rather than lingering as a dangling {@code arkprj:Anchor}
 * with no incoming {@code arkprj:anchor} edge. A foreign anchor - one belonging to a
 * <em>different</em> dataset - was never among this dataset's own anchors, so it is never touched
 * by the delete step; it still exists when {@link #checkAnchorUniqueness} runs immediately after,
 * so the collision is still caught and the whole transaction (including the delete) rolls back.</p>
 *
 * <p><strong>SHACL write-gate.</strong> The gate mechanics - validate the candidate instance graph
 * against the dataset SHACL shapes before the write transaction opens, throw
 * {@link WriteConstraintViolationException} on a violation, persist nothing - live in the shared
 * {@link RegistryWrites}. No validation-only asserted context is needed: unlike the
 * requirements adapter's {@code arkreq:usesTerm}, nothing in this candidate graph references a
 * subject outside of it.</p>
 */
public class KognioRdfDatasetRegistry implements DatasetRegistry {

    private static final DatasetId REGISTRY_DATASET = new DatasetId(DatasetKey.RESERVED_REGISTRY_DATASET);

    private final DatasetLifecycle lifecycle;
    private final RegistryIris iris;
    private final DisplayLocale displayLocale;
    private final RegistryWrites funnel;
    private final RDF rdf = new SimpleRdf();

    /**
     * Creates the adapter.
     *
     * @param lifecycle     the kognio-rdf dataset lifecycle to acquire the reserved registry
     *                      dataset from - read paths only, the write path goes through
     *                      {@code funnel} (must not be {@code null})
     * @param iris          names datasets, anchors and the registry graph (must not be {@code null})
     * @param displayLocale the display-language preference selecting which {@code
     *                      dcterms:description} the read paths surface for a multilingual
     *                      dataset (must not be {@code null})
     * @param funnel        the registry's own {@link RegistryWrites} running the SHACL gate, dataset
     *                      acquisition and existence/state-token checks for every {@link #register}/
     *                      {@link #compareAndUpdate}/{@link #updateAttributes} (must not be
     *                      {@code null})
     */
    KognioRdfDatasetRegistry(DatasetLifecycle lifecycle, RegistryIris iris, DisplayLocale displayLocale,
            RegistryWrites funnel) {
        this.lifecycle = Objects.requireNonNull(lifecycle, "lifecycle");
        this.iris = Objects.requireNonNull(iris, "iris");
        this.displayLocale = Objects.requireNonNull(displayLocale, "displayLocale");
        this.funnel = Objects.requireNonNull(funnel, "funnel");
    }

    @Override
    public void register(Dataset dataset, String description, String descriptionLanguage,
            String defaultLanguage, List<String> maintainedLanguages) {
        Objects.requireNonNull(dataset, "dataset");
        String datasetIriString = iris.datasetIri(dataset.id());
        IRI datasetIri = rdf.createIRI(datasetIriString);
        IRI graphIri = rdf.createIRI(iris.registryGraph());
        Graph candidate = RegistrationGraphs.buildGraph(iris, dataset);
        // description/defaultLanguage are never part of RegistrationGraphs#buildGraph (see that
        // class's javadoc and this class's javadoc on updateAttributes): they are written here,
        // additively, only because this is a brand-new identity with nothing to preserve or
        // corrupt yet - compareAndUpdate's replace-by-identity write must never do the same.
        if (description != null) {
            candidate.add(datasetIri, rdf.createIRI(ArkprjVocabulary.DESCRIPTION),
                    literalOf(description, canonicalLanguageTag(descriptionLanguage)));
        }
        if (defaultLanguage != null) {
            candidate.add(datasetIri, rdf.createIRI(ArkprjVocabulary.DEFAULT_LANGUAGE),
                    rdf.createLiteral(canonicalLanguageTag(defaultLanguage)));
        }
        for (String maintained : canonicalLanguageTags(maintainedLanguages)) {
            candidate.add(datasetIri, rdf.createIRI(ArkprjVocabulary.MAINTAINED_LANGUAGE),
                    rdf.createLiteral(maintained));
        }

        funnel.create(REGISTRY_DATASET, iris.registryGraph(), datasetIriString, dataset.label(),
                candidate,
                () -> new ResourceAlreadyExistsException(dataset.id()),
                () -> new DuplicateDatasetLabelException(dataset.label()),
                conflict -> attributeLostRegistration(dataset, conflict),
                tx -> insertNewDataset(tx, graphIri, dataset, candidate));
    }

    @Override
    public void compareAndUpdate(RevisionToken expectedHead, Dataset dataset) {
        Objects.requireNonNull(dataset, "dataset");
        String datasetIriString = iris.datasetIri(dataset.id());
        String datasetSubject = SparqlTerms.iriRef(datasetIriString);
        IRI graphIri = rdf.createIRI(iris.registryGraph());
        Graph candidate = RegistrationGraphs.buildGraph(iris, dataset);

        funnel.compareAndUpdate(REGISTRY_DATASET, iris.registryGraph(), datasetIriString,
                expectedHead == null ? null : (String) expectedHead.value(), candidate, null,
                () -> new DatasetNotRegisteredException(dataset.id()),
                () -> new StaleDatasetException(dataset.id()),
                tx -> replaceExistingDataset(tx, graphIri, datasetSubject, dataset, candidate));
    }

    /**
     * Targeted patch of {@code dcterms:description}/{@code arkprj:defaultLanguage}, sharing
     * {@link #compareAndUpdate}'s CAS token but never its replace-by-identity write - see {@link
     * DatasetRegistry#updateAttributes} and {@link #deleteDatasetAndItsAnchors}'s javadoc for why
     * these two predicates must stay outside that write entirely. Reads the dataset's current label/anchors (needed
     * only to assert them to the SHACL gate - {@code prjshapes:ProjectShape} requires
     * {@code dcterms:identifier}/{@code arkprj:anchor} unconditionally, and this write never
     * touches either) before the write transaction, then deletes-and-reinserts only the
     * predicate(s) actually being replaced - {@code description}'s delete scoped to the same
     * language tag as the new value, exactly like {@code TermRepository#update}'s
     * {@code skos:prefLabel}/{@code skos:definition} patch.
     */
    @Override
    public Dataset updateAttributes(DatasetKey datasetKey, RevisionToken expectedHead, String description,
            String descriptionLanguage, String defaultLanguage, List<String> maintainedLanguages) {
        Objects.requireNonNull(datasetKey, "datasetKey");
        String descriptionTag = canonicalLanguageTag(descriptionLanguage);
        String defaultLanguageTag = canonicalLanguageTag(defaultLanguage);
        List<String> maintainedTags = canonicalLanguageTags(maintainedLanguages);

        DatasetRegistry.CurrentDataset current = findCurrentById(datasetKey)
                .orElseThrow(() -> new DatasetNotRegisteredException(datasetKey));
        Dataset currentDataset = current.dataset();

        String datasetIriString = iris.datasetIri(datasetKey);
        IRI datasetIri = rdf.createIRI(datasetIriString);
        String datasetSubject = SparqlTerms.iriRef(datasetIriString);
        IRI graphIri = rdf.createIRI(iris.registryGraph());

        // Only the predicate(s) actually being replaced go into the gate's candidate; the
        // dataset's own type, identifier and anchors - untouched by this method, but required by
        // prjshapes:ProjectShape - are asserted instead, validation-only.
        Graph writeCandidate = rdf.createGraph();
        Graph assertedContext = rdf.createGraph();
        assertedContext.add(datasetIri, VocabRdf.TYPE, rdf.createIRI(ArkprjVocabulary.PROJECT_TYPE));
        assertedContext.add(datasetIri, VocabDct.IDENTIFIER, rdf.createLiteral(currentDataset.label()));
        for (Anchor anchor : currentDataset.anchors()) {
            assertedContext.add(datasetIri, rdf.createIRI(ArkprjVocabulary.ANCHOR),
                    rdf.createIRI(iris.anchorIri(anchor)));
        }
        if (description != null) {
            writeCandidate.add(datasetIri, rdf.createIRI(ArkprjVocabulary.DESCRIPTION),
                    literalOf(description, descriptionTag));
        }
        if (defaultLanguage != null) {
            writeCandidate.add(datasetIri, rdf.createIRI(ArkprjVocabulary.DEFAULT_LANGUAGE),
                    rdf.createLiteral(defaultLanguageTag));
        }
        for (String maintained : maintainedTags) {
            writeCandidate.add(datasetIri, rdf.createIRI(ArkprjVocabulary.MAINTAINED_LANGUAGE),
                    rdf.createLiteral(maintained));
        }

        funnel.compareAndUpdate(REGISTRY_DATASET, iris.registryGraph(), datasetIriString,
                expectedHead == null ? null : (String) expectedHead.value(), writeCandidate, assertedContext,
                () -> new DatasetNotRegisteredException(datasetKey),
                () -> new StaleDatasetException(datasetKey),
                tx -> {
                    if (description != null) {
                        tx.update(deleteDescriptionOfLanguage(datasetSubject, descriptionTag));
                        tx.add(graphIri, singleTriple(datasetIri, ArkprjVocabulary.DESCRIPTION,
                                literalOf(description, descriptionTag)));
                    }
                    if (defaultLanguage != null) {
                        tx.update(deleteAllTriplesOf(datasetSubject, ArkprjVocabulary.DEFAULT_LANGUAGE));
                        tx.add(graphIri, singleTriple(datasetIri, ArkprjVocabulary.DEFAULT_LANGUAGE,
                                rdf.createLiteral(defaultLanguageTag)));
                    }
                    if (maintainedLanguages != null) {
                        // Replaced wholesale, not scoped by tag the way description is: this is a
                        // set, and the caller states the set it wants. That is also what makes an
                        // empty list reach the store as a removal - the delete runs, the re-add
                        // loop below does not.
                        tx.update(deleteAllTriplesOf(datasetSubject, ArkprjVocabulary.MAINTAINED_LANGUAGE));
                        for (String maintained : maintainedTags) {
                            tx.add(graphIri, singleTriple(datasetIri, ArkprjVocabulary.MAINTAINED_LANGUAGE,
                                    rdf.createLiteral(maintained)));
                        }
                    }
                });

        return new Dataset(datasetKey, currentDataset.label(), currentDataset.anchors(),
                description != null ? description : currentDataset.description(),
                defaultLanguage != null ? defaultLanguageTag : currentDataset.defaultLanguage(),
                maintainedLanguages != null ? maintainedTags : currentDataset.maintainedLanguages());
    }

    /**
     * Canonicalizes every tag of a maintained-language set through {@link #canonicalLanguageTag},
     * or yields an empty list for {@code null} - so the stored literals carry the same normalized
     * form the single {@code arkprj:defaultLanguage} literal does and the two can be compared
     * without a case-insensitive special case anywhere downstream.
     */
    private static List<String> canonicalLanguageTags(List<String> languages) {
        if (languages == null) {
            return List.of();
        }
        return languages.stream().map(KognioRdfDatasetRegistry::canonicalLanguageTag).distinct().toList();
    }

    /** Deletes every existing triple of {@code subject} on {@code predicateIri} - a no-op if none exists. */
    private String deleteAllTriplesOf(String subject, String predicateIri) {
        return "DELETE WHERE { GRAPH <" + iris.registryGraph() + "> { "
                + subject + " <" + predicateIri + "> ?o } }";
    }

    /**
     * Canonicalizes a BCP-47 tag (e.g. {@code "DE"} -&gt; {@code "de"}), or {@code null} unchanged
     * - and rejects one that is not well-formed at all, via the shared kernel {@link LanguageTag}
     * (see that class's javadoc for why {@link Locale#forLanguageTag} is the wrong tool here: it
     * never throws, silently degrading a typo like {@code "de_DE"} to {@code "und"}).
     *
     * <p>{@link #deleteDescriptionOfLanguage} originally compared {@code lang(?o)} case-sensitively
     * against this method's {@code tag} argument, so an un-normalized case mismatch between two
     * calls (e.g. a {@code dataset_add} with {@code language="de"} followed by a
     * {@code dataset_update} with {@code language="DE"}) leaves the existing {@code @de} literal undeleted
     * and inserts a second {@code @DE} one instead of correcting it - the same class of bug as one
     * a language tag of differing case causes anywhere else a literal is replaced per language.
     * Canonicalizing every tag through this method before both writing a literal and building the
     * delete filter keeps stored tags in one consistent case - the same guarantee
     * {@code DisplayLocale#matching} already gives the read side by comparing tags case-insensitively.
     * Since kognio-rdf 0.4.0 lower-cases every tag on the way into the store ({@code de-CH} is
     * stored as {@code @de-ch}), the delete filter itself compares case-insensitively too;
     * canonicalizing stays, because it is also what rejects a malformed tag.</p>
     */
    private static String canonicalLanguageTag(String language) {
        return LanguageTag.canonicalize(language);
    }

    /**
     * Deletes only the existing {@code dcterms:description} triple(s) of {@code subject} whose
     * literal carries the same language tag as {@code language} - every other language-tagged (or
     * untagged) variant survives untouched. {@code lang(?o)} is {@code ""} for a plain, untagged
     * literal, which is exactly what {@code language == null} maps {@code tag} to below.
     */
    private String deleteDescriptionOfLanguage(String subject, String language) {
        // The DELETE WHERE {...} shorthand only accepts quad patterns, no FILTER - the general
        // DELETE {...} WHERE {...} form is required to scope the delete by language.
        // LCASE: kognio-rdf 0.4.0 stores every tag lower-cased (de-CH -> de-ch), while older data
        // and arknet's canonical form keep the region upper-case - compare case-insensitively.
        String tag = language == null ? "" : SparqlTerms.escape(language.toLowerCase(Locale.ROOT));
        return "DELETE { GRAPH <" + iris.registryGraph() + "> { "
                + subject + " <" + ArkprjVocabulary.DESCRIPTION + "> ?o } } "
                + "WHERE { GRAPH <" + iris.registryGraph() + "> { "
                + subject + " <" + ArkprjVocabulary.DESCRIPTION + "> ?o . "
                + "FILTER(LCASE(lang(?o)) = \"" + tag + "\") } }";
    }

    /** A one-triple graph, for the common "insert exactly one new value" case in {@link #updateAttributes}. */
    private Graph singleTriple(IRI subject, String predicateIri, RDFTerm object) {
        Graph graph = rdf.createGraph();
        graph.add(subject, rdf.createIRI(predicateIri), object);
        return graph;
    }

    /** Builds a language-tagged literal, or a plain untagged one when {@code language} is {@code null}. */
    private Literal literalOf(String value, String language) {
        return language == null ? rdf.createLiteral(value) : rdf.createLiteral(value, language);
    }

    /**
     * {@inheritDoc}
     *
     * <p>Runs through {@link RegistryWrites#delete} like every other {@code *_delete} in this
     * codebase: the existence check sits inside the write transaction, and the entry's triples are
     * removed there. The registry dataset lies outside the library versioning, so no tombstone and
     * no history entry is written. No business code is retained - a dataset has none, and its label is free for reuse the moment
     * the entry is gone.</p>
     */
    @Override
    public void delete(DatasetKey datasetKey) {
        Objects.requireNonNull(datasetKey, "datasetKey");
        String datasetIriString = iris.datasetIri(datasetKey);
        String datasetSubject = SparqlTerms.iriRef(datasetIriString);
        funnel.delete(REGISTRY_DATASET, iris.registryGraph(), datasetIriString,
                () -> new DatasetNotRegisteredException(datasetKey),
                tx -> deleteEntirely(tx, datasetSubject));
    }

    /**
     * Names what a registration that lost a commit race actually collided with.
     *
     * <p>{@link RegistryWrites#create}'s own conflict translation cannot do this: a lost commit tells
     * it only that somebody wrote first, and this context guards <em>two</em> uniqueness rules, not
     * one - the label via the funnel's {@code code} parameter, the anchor via
     * {@link #checkAnchorUniqueness} inside the body. Reporting every lost
     * race as a label collision would tell a caller who lost on an <em>anchor</em> that its label
     * is taken, when that label may never have been used. Model resources are not exposed
     * to this: a business code is the only thing that can collide there, and the submit engine
     * ({@code SubmitService}) reruns the whole document against the new state before any caller sees
     * the loss - {@link #register} has no read-modify-write to
     * retry with a fresh read, but a plain repeat of the same, fully rolled-back create is honest
     * here (see {@link UnattributedRegistrationConflictException}'s javadoc) - so what this method
     * cannot attribute becomes the residual signal {@code DatasetService}'s {@code register} and
     * {@code adopt} retry on.</p>
     *
     * <p>Runs after the write transaction was rolled back, so these reads see committed state
     * only - the winner's write included. The anchor is checked before the label: it is the rule
     * whose violation crosses the dataset boundary, so when both collide it is the one worth
     * naming. Attributing nothing, the store's own conflict is wrapped in
     * {@link UnattributedRegistrationConflictException} rather than dressed up as a collision that
     * did not happen - the wrapping names no invented rule, it only makes the residual case
     * catchable by a core that must stay free of the store's own exception type (see that
     * exception's javadoc). That residual case is not what today's store does to two unrelated
     * registrations - {@code DatasetRegistryRealStoreConcurrencyTest} shows those overlap without
     * either losing - but the fallback stays: which writes a store finds in conflict is a property
     * of the store behind the port, and it is swappable.</p>
     */
    private RuntimeException attributeLostRegistration(Dataset dataset, RuntimeException conflict) {
        for (Anchor anchor : dataset.anchors()) {
            Optional<DatasetKey> owner = findByAnchor(anchor).map(Dataset::id);
            if (owner.isPresent() && !owner.get().equals(dataset.id())) {
                return new AnchorAlreadyRegisteredException(anchor, owner.get());
            }
        }
        if (labelHeldByAnotherDataset(dataset)) {
            return new DuplicateDatasetLabelException(dataset.label());
        }
        return new UnattributedRegistrationConflictException(conflict);
    }

    /**
     * Whether {@code dataset}'s label is {@code dcterms:identifier} of some <em>other</em>
     * registered dataset - the label half of {@link #attributeLostRegistration}'s attribution.
     *
     * <p>The {@code FILTER (?other != <datasetIri>)} is load-bearing. {@link #attributeLostRegistration}
     * runs from {@link #register}'s {@code commitConflict} translator, and {@link #register} serves
     * two callers: {@code DatasetService#register} with a freshly minted {@link DatasetKey} (a UUID,
     * never reused), and {@code DatasetService#adopt} with a caller-chosen, pre-existing dataset
     * id. On the adopt path a writer outside the service's dataset lock can commit an entry with
     * the same id and the same label first; without the filter that winner's own label would be
     * misread as another dataset's, and the lost race would surface as a wrong
     * {@link DuplicateDatasetLabelException} instead of an unattributed conflict, whose retry then
     * meets {@link RegistryWrites#create}'s {@code alreadyExists} guard and is rejected as an existing
     * resource.</p>
     */
    private boolean labelHeldByAnotherDataset(Dataset dataset) {
        String query = "ASK { GRAPH <" + iris.registryGraph() + "> { "
                + "?other <" + VocabDct.IDENTIFIER.getIRIString() + "> \""
                + SparqlTerms.escape(dataset.label()) + "\" "
                + "FILTER (?other != " + SparqlTerms.iriRef(iris.datasetIri(dataset.id())) + ") } }";

        try (DatasetHandle handle = lifecycle.acquire(REGISTRY_DATASET)) {
            return handle.sparqlQuery().ask(query);
        }
    }

    /**
     * Writes a freshly minted dataset's triples inside an already-open write transaction - the
     * tail of {@link #register}, reached once the funnel's own existence check has decided the
     * write may proceed. Unlike {@link #replaceExistingDataset}, there is nothing under this
     * identity yet, so there is nothing to delete first.
     */
    private void insertNewDataset(DatasetTx tx, IRI graphIri, Dataset dataset, Graph candidate) {
        checkLabelUniqueness(tx, graphIri, dataset);
        checkAnchorUniqueness(tx, graphIri, dataset);
        tx.add(graphIri, candidate);
    }

    /**
     * Replaces an already-registered dataset's triples inside an already-open write transaction -
     * the tail of {@link #compareAndUpdate}, reached once the funnel's own head comparison has
     * decided the write may proceed. See the class javadoc's "replace-by-identity leaves no
     * orphaned anchor nodes" section for the ordering this relies on: delete this dataset's own
     * old state first, check label and anchor uniqueness against what is left, only then add the
     * new candidate.
     */
    private void replaceExistingDataset(DatasetTx tx, IRI graphIri, String datasetSubject, Dataset dataset,
            Graph candidate) {
        deleteDatasetAndItsAnchors(tx, graphIri, datasetSubject);
        checkLabelUniqueness(tx, graphIri, dataset);
        checkAnchorUniqueness(tx, graphIri, dataset);
        tx.add(graphIri, candidate);
    }

    /**
     * Deletes the dataset subject's own triples and the triples of every anchor node it held
     * before this write - both read <em>before</em> anything is deleted, inside this same write
     * transaction, so nothing is lost if a later step in {@link #replaceExistingDataset} rejects
     * the write.
     *
     * <p><strong>{@code dcterms:description}, {@code arkprj:defaultLanguage} and {@code
     * arkprj:maintainedLanguage} are deliberately excluded from this delete.</strong> All three
     * are written only through {@link
     * #updateAttributes}'s targeted, language-scoped patch, never through this replace-by-identity
     * write - if this delete touched them too, every rename or attached anchor would silently
     * wipe a dataset's description (and every one of its language variants) and the set of
     * languages it maintains, the same way an earlier glossary update used to wipe a term's
     * {@code skos:prefLabel} (issue #228). The candidate {@link #replaceExistingDataset} re-adds
     * after this delete ({@code RegistrationGraphs#buildGraph}) never contains any of the three
     * predicates either, so they stay symmetric: neither deleted here nor re-added there.</p>
     */
    private void deleteDatasetAndItsAnchors(DatasetTx tx, IRI graphIri, String datasetSubject) {
        List<IRI> previousAnchors = anchorsOf(tx, datasetSubject);

        // The DELETE WHERE {...} shorthand only accepts quad patterns, no FILTER - the general
        // DELETE {...} WHERE {...} form is required to exclude
        // description/defaultLanguage/maintainedLanguage.
        tx.update("DELETE { GRAPH <" + iris.registryGraph() + "> { " + datasetSubject + " ?p ?o } } "
                + "WHERE { GRAPH <" + iris.registryGraph() + "> { "
                + datasetSubject + " ?p ?o . "
                + "FILTER(?p != <" + ArkprjVocabulary.DESCRIPTION + "> && ?p != <"
                + ArkprjVocabulary.DEFAULT_LANGUAGE + "> && ?p != <"
                + ArkprjVocabulary.MAINTAINED_LANGUAGE + ">) } }");
        deleteAnchorNodes(tx, previousAnchors);
    }

    /**
     * Removes a dataset's registry entry without exception: every triple of the dataset subject -
     * unlike {@link #deleteDatasetAndItsAnchors}, description, default language and maintained
     * language set included, since nothing is re-added afterwards - and every anchor node it held.
     * Runs as the body of {@link RegistryWrites#delete}, so its existence check has already passed in
     * the same transaction; the registry dataset keeps no version history, so nothing of the entry
     * remains.
     */
    private void deleteEntirely(DatasetTx tx, String datasetSubject) {
        List<IRI> anchors = anchorsOf(tx, datasetSubject);
        tx.update("DELETE WHERE { GRAPH <" + iris.registryGraph() + "> { " + datasetSubject
                + " ?p ?o } }");
        deleteAnchorNodes(tx, anchors);
    }

    /** Reads the anchor nodes a dataset holds - before its {@code arkprj:anchor} edges are deleted. */
    private List<IRI> anchorsOf(DatasetTx tx, String datasetSubject) {
        String selectAnchors = "SELECT ?a WHERE { GRAPH <" + iris.registryGraph() + "> { "
                + datasetSubject + " <" + ArkprjVocabulary.ANCHOR + "> ?a } }";
        return tx.select(selectAnchors).map(row -> iriOf(row, "a")).toList();
    }

    private void deleteAnchorNodes(DatasetTx tx, List<IRI> anchors) {
        for (IRI anchor : anchors) {
            tx.update("DELETE WHERE { GRAPH <" + iris.registryGraph() + "> { "
                    + SparqlTerms.iriRef(anchor.getIRIString()) + " ?p ?o } }");
        }
    }

    /**
     * Enforces label uniqueness inside the write transaction. Redundant, but harmless, on the
     * {@link #register} path - {@link RegistryWrites#create} already runs the identical check via
     * its {@code code} parameter (here bound to {@code dataset.label()}) before this body ever
     * runs. It is not redundant on the {@link #compareAndUpdate} path: unlike {@link RegistryWrites#create},
     * {@link RegistryWrites#compareAndUpdate} takes no business-code parameter and therefore performs
     * no such check itself - {@link DatasetRegistry}'s own contract nonetheless promises
     * {@link DuplicateDatasetLabelException} on a rename that collides with a different dataset's
     * label, so this adapter enforces it itself, here, after {@link #deleteDatasetAndItsAnchors}
     * has already removed this dataset's own previous {@code dcterms:identifier} triple - an
     * unchanged label therefore no longer matches its own, now-deleted triple and is not mistaken
     * for a collision with itself.
     */
    private void checkLabelUniqueness(DatasetTx tx, IRI graphIri, Dataset dataset) {
        IRI identifierPredicate = rdf.createIRI(VocabDct.IDENTIFIER.getIRIString());
        Literal labelLiteral = rdf.createLiteral(dataset.label());
        if (tx.contains(graphIri, null, identifierPredicate, labelLiteral)) {
            throw new DuplicateDatasetLabelException(dataset.label());
        }
    }

    /**
     * Enforces the anchor uniqueness invariant inside the write transaction - see the class javadoc for why
     * {@code contains} rather than {@code ASK}. Any anchor of {@code dataset} that already has
     * triples at this point in the transaction belongs to a different, still-existing dataset (an
     * update has already cleared this dataset's own previous anchors in
     * {@link #deleteDatasetAndItsAnchors}), so the write is rejected.
     */
    private void checkAnchorUniqueness(DatasetTx tx, IRI graphIri, Dataset dataset) {
        for (Anchor anchor : dataset.anchors()) {
            IRI anchorIri = rdf.createIRI(iris.anchorIri(anchor));
            if (tx.contains(graphIri, anchorIri, null, null)) {
                throw new AnchorAlreadyRegisteredException(anchor, ownerOf(tx, anchorIri));
            }
        }
    }

    /**
     * Resolves the dataset that already owns {@code anchorIri}, for the collision message. No
     * conflict protection is needed here (unlike {@link #checkAnchorUniqueness}'s
     * {@code contains} call): the write is already doomed to fail once this method is reached, so
     * a plain {@code tx.select} suffices.
     */
    private DatasetKey ownerOf(DatasetTx tx, IRI anchorIri) {
        String query = "SELECT ?dataset WHERE { GRAPH <" + iris.registryGraph() + "> { "
                + "?dataset <" + ArkprjVocabulary.ANCHOR + "> " + SparqlTerms.iriRef(anchorIri.getIRIString())
                + " } }";
        return tx.select(query)
                .findFirst()
                .map(row -> iris.datasetKeyOf(iriOf(row, "dataset").getIRIString()))
                .orElseThrow(() -> new IllegalStateException(
                        "anchor " + anchorIri.getIRIString() + " exists but has no owning dataset - "
                                + "registry graph is inconsistent"));
    }

    @Override
    public Optional<Dataset> findByAnchor(Anchor anchor) {
        Objects.requireNonNull(anchor, "anchor");

        String anchorIriString = iris.anchorIri(anchor);
        String query = "SELECT ?dataset WHERE { GRAPH <" + iris.registryGraph() + "> { "
                + "?dataset <" + ArkprjVocabulary.ANCHOR + "> " + SparqlTerms.iriRef(anchorIriString) + " } }";

        try (DatasetHandle handle = lifecycle.acquire(REGISTRY_DATASET)) {
            Optional<String> datasetIriString = handle.sparqlQuery().select(query)
                    .map(row -> iriOf(row, "dataset").getIRIString())
                    .findFirst();
            if (datasetIriString.isEmpty()) {
                return Optional.empty();
            }
            return readDataset(handle, datasetIriString.get());
        }
    }

    @Override
    public Optional<Dataset> findById(DatasetKey id) {
        Objects.requireNonNull(id, "id");

        try (DatasetHandle handle = lifecycle.acquire(REGISTRY_DATASET)) {
            return readDataset(handle, iris.datasetIri(id));
        }
    }

    /**
     * Lists every registered dataset.
     *
     * <p>Deliberately looks up each dataset's anchors in {@code anchorsByDataset} with
     * {@link Map#get} rather than {@link Map#getOrDefault} with an empty list: the {@link Dataset}
     * constructor rejects an empty anchor list with {@link IllegalArgumentException}, so a default
     * would not make a dataset without anchors survive here - it would only move the failure one
     * line down and dress it up as if it were handled. On the normal write path this case cannot
     * arise at all: the dataset SHACL shape's {@code sh:minCount 1} on {@code arkprj:anchor}
     * rejects an anchor-less dataset before it is ever written (see the SHACL write-gate tests in
     * this class). A missing entry here would mean the registry graph itself is inconsistent, and
     * {@link Dataset}'s constructor rejects the resulting {@code null} with the very message that
     * names the invariant ("a dataset must hold at least one anchor") - a louder and more useful
     * failure than silently returning a dataset that violates the domain's own invariant.</p>
     */
    @Override
    public List<Dataset> findAll() {
        String query = "SELECT ?dataset ?label WHERE { GRAPH <" + iris.registryGraph() + "> { "
                + "?dataset a <" + ArkprjVocabulary.PROJECT_TYPE + "> ; <" + VocabDct.IDENTIFIER.getIRIString()
                + "> ?label } }";

        try (DatasetHandle handle = lifecycle.acquire(REGISTRY_DATASET)) {
            Map<String, List<Anchor>> anchorsByDataset = readAnchorsByDataset(handle);
            Map<String, List<LocalizedLiteral>> descriptionsByDataset = readDescriptionsByDataset(handle);
            Map<String, String> defaultLanguagesByDataset = readDefaultLanguagesByDataset(handle);
            Map<String, List<String>> maintainedByDataset = readMaintainedLanguagesByDataset(handle);
            return handle.sparqlQuery().select(query)
                    .map(row -> {
                        String datasetIriString = iriOf(row, "dataset").getIRIString();
                        String defaultLanguage = defaultLanguagesByDataset.get(datasetIriString);
                        String description = selectDescription(
                                descriptionsByDataset.getOrDefault(datasetIriString, List.of()), defaultLanguage);
                        return new Dataset(iris.datasetKeyOf(datasetIriString),
                                literalOf(row, "label").getLexicalForm(),
                                anchorsByDataset.get(datasetIriString),
                                description,
                                defaultLanguage,
                                maintainedByDataset.getOrDefault(datasetIriString, List.of()));
                    })
                    .toList();
        }
    }

    /**
     * Reads a dataset's current state together with its concurrency token, mirroring the
     * requirements adapter's {@code findCurrentByCode}: the head must come from the same read as
     * the label, or it would already be stale by the time the caller observes it. The anchors
     * themselves are read afterwards, by a separate query ({@link #readAnchors}) - safe by the
     * same ordering argument the requirements adapter documents for its own follow-up reads: the
     * head is read first, so it is never fresher than any part of the state paired with it.
     */
    @Override
    public Optional<DatasetRegistry.CurrentDataset> findCurrentById(DatasetKey id) {
        Objects.requireNonNull(id, "id");

        String datasetIriString = iris.datasetIri(id);
        String datasetSubject = SparqlTerms.iriRef(datasetIriString);
        String query = "SELECT ?label ?description ?defaultLanguage WHERE { GRAPH <"
                + iris.registryGraph() + "> { "
                + datasetSubject + " <" + VocabDct.IDENTIFIER.getIRIString() + "> ?label . "
                + "OPTIONAL { " + datasetSubject + " <" + ArkprjVocabulary.DESCRIPTION + "> ?description } "
                + "OPTIONAL { " + datasetSubject + " <" + ArkprjVocabulary.DEFAULT_LANGUAGE + "> ?defaultLanguage } } }";

        try (DatasetHandle handle = lifecycle.acquire(REGISTRY_DATASET)) {
            // The token is read first, the state after it, so it is never fresher than the state.
            RevisionToken head = new RevisionToken(
                    RegistryWrites.stateToken(iris.registryGraph(), handle.sparqlQuery()::select, datasetIriString));
            List<BindingSet> rows = handle.sparqlQuery().select(query).toList();
            if (rows.isEmpty()) {
                return Optional.empty();
            }
            String label = literalOf(rows.get(0), "label").getLexicalForm();
            String defaultLanguage = defaultLanguageOf(rows);
            String description = selectDescription(descriptionCandidates(rows), defaultLanguage);
            List<Anchor> anchors = readAnchors(handle.sparqlQuery()::select, datasetSubject);
            List<String> maintained = readMaintainedLanguages(handle.sparqlQuery()::select, datasetSubject);
            Dataset dataset = new Dataset(id, label, anchors, description, defaultLanguage, maintained);
            return Optional.of(new DatasetRegistry.CurrentDataset(dataset, head));
        }
    }

    /** Shared single-dataset read for {@link #findByAnchor} and {@link #findById}. */
    private Optional<Dataset> readDataset(DatasetHandle handle, String datasetIriString) {
        String datasetSubject = SparqlTerms.iriRef(datasetIriString);
        String query = "SELECT ?label ?description ?defaultLanguage WHERE { GRAPH <"
                + iris.registryGraph() + "> { "
                + datasetSubject + " <" + VocabDct.IDENTIFIER.getIRIString() + "> ?label . "
                + "OPTIONAL { " + datasetSubject + " <" + ArkprjVocabulary.DESCRIPTION + "> ?description } "
                + "OPTIONAL { " + datasetSubject + " <" + ArkprjVocabulary.DEFAULT_LANGUAGE
                + "> ?defaultLanguage } } }";

        List<BindingSet> rows = handle.sparqlQuery().select(query).toList();
        if (rows.isEmpty()) {
            return Optional.empty();
        }
        String label = literalOf(rows.get(0), "label").getLexicalForm();
        String defaultLanguage = defaultLanguageOf(rows);
        String description = selectDescription(descriptionCandidates(rows), defaultLanguage);
        List<Anchor> anchors = readAnchors(handle.sparqlQuery()::select, datasetSubject);
        List<String> maintained = readMaintainedLanguages(handle.sparqlQuery()::select, datasetSubject);
        return Optional.of(new Dataset(iris.datasetKeyOf(datasetIriString), label, anchors,
                description, defaultLanguage, maintained));
    }

    /** Extracts every {@code ?description} binding across {@code rows} as {@link LocalizedLiteral} candidates. */
    private static List<LocalizedLiteral> descriptionCandidates(List<BindingSet> rows) {
        return rows.stream()
                .flatMap(row -> row.getValue("description").filter(Literal.class::isInstance)
                        .map(Literal.class::cast).stream())
                .map(literal -> new LocalizedLiteral(literal.getLexicalForm(), literal.getLanguageTag().orElse(null)))
                .distinct()
                .toList();
    }

    /**
     * Selects the description to surface from a set of candidates via the injected {@link
     * #displayLocale}, merged per call with {@code defaultLanguage} - the very same dataset's own
     * registered {@code arkprj:defaultLanguage}, read from the same query as {@code candidates} -
     * or {@code null} if {@code candidates} is empty - unlike {@code skos:prefLabel}, {@code
     * dcterms:description} is optional, so an absent description is a legal {@code null} value on
     * {@link Dataset}, never a reason to drop the dataset itself.
     *
     * <p>Without this merge, every reader of this class ({@code dataset_list}, and - borrowed via
     * {@link io.kogn.resourceengine.dataset.application.port.in.FindDataset} - the
     * {@code store_overview} digest/HTML headers) would show the description in the process-wide
     * {@link #displayLocale}, while the very same page's body already merges in the dataset's own
     * default language (issue #276) - a dataset whose default language differs from the daemon's
     * could show its header in one language and its body in another. {@link
     * DisplayLocale#withRequestedOverride} is a no-op for a {@code null}/blank
     * {@code defaultLanguage}, so an unconfigured dataset degrades exactly as before this method
     * existed (issue #296).</p>
     *
     * @param candidates      the language-tagged (and/or untagged) description literals found for
     *                        one dataset
     * @param defaultLanguage the same dataset's own {@code arkprj:defaultLanguage}, or
     *                        {@code null} if it has none configured
     */
    private String selectDescription(List<LocalizedLiteral> candidates, String defaultLanguage) {
        return displayLocale.withRequestedOverride(defaultLanguage).select(candidates)
                .map(LocalizedLiteral::value).orElse(null);
    }

    /**
     * Extracts {@code ?defaultLanguage} from {@code rows} - functionally single-valued (
     * {@code prjshapes:Project-defaultLanguage} carries {@code sh:maxCount 1}), so the first
     * binding seen suffices; a store-first dataset breaking that constraint deterministically
     * picks the first row's value rather than throwing.
     */
    private static String defaultLanguageOf(List<BindingSet> rows) {
        return rows.stream()
                .flatMap(row -> row.getValue("defaultLanguage").filter(Literal.class::isInstance)
                        .map(Literal.class::cast).stream())
                .map(Literal::getLexicalForm)
                .findFirst()
                .orElse(null);
    }

    /**
     * Reads one dataset's anchors, ordered by anchor value (deterministically - RDF carries no
     * intrinsic statement order and {@link Dataset} compares its {@code anchors} list
     * positionally).
     */
    private List<Anchor> readAnchors(Function<String, Stream<BindingSet>> selectFn, String datasetSubject) {
        String query = "SELECT ?value ?type WHERE { GRAPH <" + iris.registryGraph() + "> { "
                + datasetSubject + " <" + ArkprjVocabulary.ANCHOR + "> ?a . "
                + "?a <" + ArkprjVocabulary.ANCHOR_VALUE + "> ?value . "
                + "?a <" + ArkprjVocabulary.ANCHOR_TYPE + "> ?type } } ORDER BY ?value";
        return selectFn.apply(query)
                .map(row -> new Anchor(literalOf(row, "value").getLexicalForm(),
                        RegistrationGraphs.anchorTypeFromIri(iriOf(row, "type").getIRIString())))
                .toList();
    }

    /**
     * Reads one dataset's maintained language set, ordered by tag - deterministically, for the
     * same reason {@link #readAnchors} orders its result: RDF carries no intrinsic statement
     * order, and {@link Dataset} compares its {@code maintainedLanguages} list positionally, so an
     * unordered read would make two reads of an unchanged dataset compare unequal.
     *
     * <p>Its own query rather than another {@code OPTIONAL} on the single-dataset read: {@code
     * arkprj:maintainedLanguage} is multi-valued, and joining a second multi-valued optional next
     * to the already multi-valued {@code dcterms:description} would multiply the two into a cross
     * product of rows that every extraction below would then have to de-duplicate.</p>
     */
    private List<String> readMaintainedLanguages(Function<String, Stream<BindingSet>> selectFn,
            String datasetSubject) {
        String query = "SELECT ?maintained WHERE { GRAPH <" + iris.registryGraph() + "> { "
                + datasetSubject + " <" + ArkprjVocabulary.MAINTAINED_LANGUAGE + "> ?maintained } } "
                + "ORDER BY ?maintained";
        return selectFn.apply(query)
                .map(row -> literalOf(row, "maintained").getLexicalForm())
                .distinct()
                .toList();
    }

    /** Bulk variant of {@link #readMaintainedLanguages}: every dataset's set, for {@link #findAll}. */
    private Map<String, List<String>> readMaintainedLanguagesByDataset(DatasetHandle handle) {
        String query = "SELECT ?dataset ?maintained WHERE { GRAPH <" + iris.registryGraph() + "> { "
                + "?dataset <" + ArkprjVocabulary.MAINTAINED_LANGUAGE + "> ?maintained } } "
                + "ORDER BY ?dataset ?maintained";
        Map<String, List<String>> byDataset = new LinkedHashMap<>();
        handle.sparqlQuery().select(query).forEach(row -> byDataset
                .computeIfAbsent(iriOf(row, "dataset").getIRIString(), key -> new ArrayList<>())
                .add(literalOf(row, "maintained").getLexicalForm()));
        return byDataset;
    }

    /** Bulk variant of {@link #readAnchors}: every dataset's anchors in one query, for {@link #findAll}. */
    private Map<String, List<Anchor>> readAnchorsByDataset(DatasetHandle handle) {
        String query = "SELECT ?dataset ?value ?type WHERE { GRAPH <" + iris.registryGraph() + "> { "
                + "?dataset <" + ArkprjVocabulary.ANCHOR + "> ?a . "
                + "?a <" + ArkprjVocabulary.ANCHOR_VALUE + "> ?value . "
                + "?a <" + ArkprjVocabulary.ANCHOR_TYPE + "> ?type } } ORDER BY ?dataset ?value";
        Map<String, List<Anchor>> byDataset = new LinkedHashMap<>();
        handle.sparqlQuery().select(query).forEach(row -> byDataset
                .computeIfAbsent(iriOf(row, "dataset").getIRIString(), key -> new ArrayList<>())
                .add(new Anchor(literalOf(row, "value").getLexicalForm(),
                        RegistrationGraphs.anchorTypeFromIri(iriOf(row, "type").getIRIString()))));
        return byDataset;
    }

    /** Bulk variant of {@link #descriptionCandidates}: every dataset's description candidates, for {@link #findAll}. */
    private Map<String, List<LocalizedLiteral>> readDescriptionsByDataset(DatasetHandle handle) {
        String query = "SELECT ?dataset ?description WHERE { GRAPH <" + iris.registryGraph() + "> { "
                + "?dataset <" + ArkprjVocabulary.DESCRIPTION + "> ?description } }";
        Map<String, List<LocalizedLiteral>> byDataset = new LinkedHashMap<>();
        handle.sparqlQuery().select(query).forEach(row -> byDataset
                .computeIfAbsent(iriOf(row, "dataset").getIRIString(), key -> new ArrayList<>())
                .add(new LocalizedLiteral(literalOf(row, "description").getLexicalForm(),
                        literalOf(row, "description").getLanguageTag().orElse(null))));
        return byDataset;
    }

    /** Bulk variant of {@link #defaultLanguageOf}: every dataset's default language, for {@link #findAll}. */
    private Map<String, String> readDefaultLanguagesByDataset(DatasetHandle handle) {
        String query = "SELECT ?dataset ?defaultLanguage WHERE { GRAPH <" + iris.registryGraph() + "> { "
                + "?dataset <" + ArkprjVocabulary.DEFAULT_LANGUAGE + "> ?defaultLanguage } }";
        Map<String, String> byDataset = new LinkedHashMap<>();
        handle.sparqlQuery().select(query).forEach(row -> byDataset
                .putIfAbsent(iriOf(row, "dataset").getIRIString(), literalOf(row, "defaultLanguage").getLexicalForm()));
        return byDataset;
    }

    // ---- helpers -----------------------------------------------------------------------

    private static IRI iriOf(BindingSet row, String name) {
        return (IRI) row.getValue(name)
                .orElseThrow(() -> new IllegalStateException("missing binding '" + name + "'"));
    }

    private static Literal literalOf(BindingSet row, String name) {
        return (Literal) row.getValue(name)
                .orElseThrow(() -> new IllegalStateException("missing binding '" + name + "'"));
    }
}
