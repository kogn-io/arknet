// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package de.hauschel.arknet.mcp.dataset;

import de.hauschel.arknet.kernel.ProjectId;
import de.hauschel.arknet.mcp.SubmitSeed;
import de.hauschel.arknet.persistence.ArkarchVocabulary;
import de.hauschel.arknet.persistence.ArkdddVocabulary;
import de.hauschel.arknet.persistence.ArkprocVocabulary;
import de.hauschel.arknet.persistence.ArkreqVocabulary;
import de.hauschel.arknet.persistence.ContentGraph;
import de.hauschel.arknet.persistence.MappingTableStep;
import de.hauschel.arknet.persistence.SchemaMigration;
import de.hauschel.arknet.persistence.SchemaMigrationSteps;
import de.hauschel.arknet.persistence.VersionedWriteFunnel;
import io.kogn.rdf.dataset.DatasetTx;
import io.kogn.rdf.dataset.hosting.DatasetHandle;
import io.kogn.rdf.dataset.hosting.DatasetId;
import io.kogn.rdf.dataset.hosting.DatasetLifecycle;
import io.kogn.rdf.terms.BlankNodeOrIRI;
import io.kogn.rdf.terms.Graph;
import io.kogn.rdf.terms.IRI;
import io.kogn.rdf.terms.Literal;
import io.kogn.rdf.terms.RDF;
import io.kogn.rdf.terms.RDFTerm;
import io.kogn.rdf.terms.ReadableGraph;
import io.kogn.rdf.terms.SimpleRdf;
import io.kogn.rdf.terms.vocab.VocabRdf;
import io.kogn.rdf.versioning.VersioningGraphs;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Turns a dataset written by this version back into the storage layout of the earlier one, the
 * input of the migration tests.
 *
 * <p>The write paths just before the funnel switch built the same triples per resource as the
 * versioned one - only the graph and the child IRIs differ (compare the adapters on the commit
 * before the funnel switch). That covers what those paths produce, not every form an older version
 * wrote or a store-first edit left behind; those are frozen as hand-written triples in
 * {@link #legacyOnlyForms()}. The rest is written through this version's {@code submit}
 * ({@link #writeModel}) and then rewritten: every resource
 * moves into the named graph of its component, every child fragment {@code <resource>#<kind>-<id>}
 * becomes an opaque {@code urn:uuid:} IRI of its own, the library's version graphs and the
 * retained codes are dropped, and a provenance graph with one revision and head per resource is
 * added, the way the earlier {@code WriteFunnel} recorded it. The vocabulary goes back too: every IRI
 * that step {@code 0900-vocabulary-renames} renames is written under its v0.12.0 name, read from
 * that step's table in reverse.</p>
 */
final class LegacyLayoutFixture {

    static final String BASE = "https://w3id.org/arknet/model/";
    static final String PROVENANCE = BASE + "provenance";
    static final String PROV = "http://www.w3.org/ns/prov#";
    static final String ARKPROV = "https://w3id.org/arknet/provenance#";

    /** The base the earlier write paths minted child IRIs under, like any resource IRI. */
    static final String LEGACY_CHILD_BASE = "https://w3id.org/arknet/id/";

    private static final Map<String, String> GRAPH_BY_TYPE = graphByType();

    private static final MappingTableStep VOCABULARY_RENAMES = (MappingTableStep) SchemaMigrationSteps
            .fromClasspath(LegacyLayoutFixture.class.getClassLoader()).steps().stream()
            .filter(step -> step.id().equals("0900-vocabulary-renames"))
            .findFirst()
            .orElseThrow();
    private static final Map<String, String> EARLIER_NAMES = VOCABULARY_RENAMES.renames().entrySet().stream()
            .collect(Collectors.toUnmodifiableMap(Map.Entry::getValue, Map.Entry::getKey));

    private final RDF rdf = new SimpleRdf();

    /**
     * Writes one resource of every type, with every child kind, through {@code submit}, one resource
     * per document so the codes are assigned in this order: TERM-1, TERM-2, ACTOR-1, ROLE-1, TCON-1,
     * FR-1, NFR-1, FR-2 (deleted again), UC1, UC2, BC-1, BC-2, the relationship from BC-1 to BC-2 and
     * ADR-1 - thirteen living resources.
     *
     * @param seed    submit over the dataset lifecycle of the store
     * @param project the project whose dataset is written
     */
    static void writeModel(SubmitSeed seed, ProjectId project) {
        seed.create(project, "a skos:Concept ; skos:prefLabel \"Order\"@en ;"
                + " skos:definition \"A customer's request to buy.\"@en");
        seed.create(project, "a skos:Concept ; skos:prefLabel \"Orderline\"@en ;"
                + " skos:definition \"One item of an order.\"@en ; skos:broader <TERM-1>");
        seed.create(project, "a arkact:HumanActor ; arknet:name \"Customer\"@en ;"
                + " arknet:description \"Buys things.\"@en");
        seed.create(project, "a arkact:Role ; arknet:name \"Buyer\"@en ; arknet:description \"Places orders.\"@en ;"
                + " arkact:filledBy <ACTOR-1>");
        seed.create(project, "a arkreq:TechnicalConstraint ; dcterms:title \"Runs on the JVM\"@en ;"
                + " arkreq:statement \"The system runs on Java 25.\"@en");
        seed.create(project, "a arkreq:FunctionalRequirement ; dcterms:title \"Customer places an order\"@en ;"
                + " dcterms:description \"The system shall let a customer place an order.\"@en ;"
                + " arkreq:rationale \"Core business.\"@en ; arkreq:priority arkreq:MustHave ;"
                + " arkreq:usesTerm <TERM-1> ; oslc_rm:constrainedBy <TCON-1> ;"
                + " arkreq:acceptanceCriterion [ arknet:position 1 ; arkreq:criterionText \"An order is placed\"@en ] ,"
                + " [ arknet:position 2 ; arkreq:criterionText \"The order is confirmed\"@en ]");
        seed.create(project, "a arkreq:NonFunctionalRequirement ; dcterms:title \"Fast checkout\"@en ;"
                + " dcterms:description \"Checkout completes quickly.\"@en ; arkreq:priority arkreq:ShouldHave ;"
                + " arkreq:qualityCategory \"performance\" ;"
                + " arkreq:acceptanceCriterion [ arknet:position 1 ; arkreq:criterionText \"Checkout under two seconds\"@en ]");
        seed.create(project, "a arkreq:FunctionalRequirement ; dcterms:title \"Discarded\"@en ;"
                + " dcterms:description \"Removed again.\"@en ;"
                + " arkreq:acceptanceCriterion [ arknet:position 1 ; arkreq:criterionText \"Removed\"@en ]");
        seed.submit(project, "[] a arkres:Delete ; arkres:object <FR-2> .\n");
        seed.create(project, "a arkreq:UseCase ; dcterms:title \"Place order\"@en ;"
                + " arkreq:goal \"Customer places an order\"@en ; arkreq:primaryRole <ROLE-1> ;"
                + " arkreq:precondition \"Logged in\"@en ; arkreq:postcondition \"Order stored\"@en ;"
                + " arkreq:usesTerm <TERM-1> ; oslc_rm:satisfies <FR-1> ;"
                + " arkreq:mainStep [ arknet:position 1 ; arkreq:stepText \"Customer selects items\"@en ;"
                + " arkreq:realises <FR-1> ] , [ arknet:position 2 ; arkreq:stepText \"Customer confirms\"@en ] ;"
                + " arkreq:extensionStep [ arknet:position 1 ; arkreq:stepText \"1a. Item out of stock\"@en ] ,"
                + " [ arknet:position 2 ; arkreq:stepText \"2a. Payment fails\"@en ]");
        seed.create(project, "a arkreq:UseCase ; dcterms:title \"Cancel order\"@en ;"
                + " arkreq:goal \"Customer cancels an order\"@en ; arkreq:primaryRole <ROLE-1> ;"
                + " arkreq:mainStep [ arknet:position 1 ; arkreq:stepText \"Customer cancels\"@en ]");
        seed.create(project, "a arkddd:BoundedContext ; arknet:name \"Ordering\"@en ;"
                + " arkddd:domainVision \"Takes orders.\"@en ; arkddd:subdomainType arkddd:CoreDomain ;"
                + " arkddd:ubiquitousLanguageTerm <TERM-1>");
        seed.create(project, "a arkddd:BoundedContext ; arknet:name \"Billing\"@en ;"
                + " arkddd:domainVision \"Bills orders.\"@en");
        seed.create(project, "a arkddd:ContextRelationship ; arkddd:upstream <BC-1> ; arkddd:downstream <BC-2> ;"
                + " arkddd:relationshipType arkddd:CustomerSupplier");
        seed.create(project, "a arkarch:ADR ; arknet:name \"Use a triple store\"@en ; arkarch:status arkarch:Proposed ;"
                + " arkarch:context \"We need a graph.\"@en ; arkarch:decision \"We store the model as RDF.\"@en ;"
                + " arkarch:addressesRequirement <FR-1> ; arkarch:affectsContext <BC-1> ; arkarch:usesTerm <TERM-1> ;"
                + " arkarch:consequence [ arknet:position 1 ; arkarch:statement \"Queries are flexible.\"@en ;"
                + " arkarch:consequenceType arkarch:Positive ] ,"
                + " [ arknet:position 2 ; arkarch:statement \"A new technology to learn.\"@en ;"
                + " arkarch:consequenceType arkarch:Negative ] ;"
                + " arkarch:consideredOption [ arknet:position 1 ; arknet:name \"RDF store\"@en ;"
                + " arkarch:rationale \"Fits the graph.\"@en ; arkarch:outcome arkarch:Chosen ] ,"
                + " [ arknet:position 2 ; arknet:name \"Relational\"@en ;"
                + " arkarch:rationale \"Joins get heavy.\"@en ; arkarch:outcome arkarch:OptionRejected ]");
    }

    /**
     * Rewrites the content graph of {@code dataset} into the earlier layout.
     *
     * @param lifecycle an unguarded lifecycle over the storage root
     * @param dataset   the project dataset
     * @param untagged  resources whose language tags are dropped, as before multilingual fields
     */
    void legacify(DatasetLifecycle lifecycle, DatasetId dataset, Set<String> untagged) {
        try (DatasetHandle handle = lifecycle.acquire(dataset)) {
            handle.transactor().inTransaction(tx -> {
                rewrite(tx, untagged);
                return null;
            });
        }
    }

    private void rewrite(DatasetTx tx, Set<String> untagged) {
        IRI content = rdf.createIRI(ContentGraph.GRAPH_IRI);
        ReadableGraph current = tx.snapshot(content);
        Map<String, String> graphOfResource = new HashMap<>();
        current.stream(null, VocabRdf.TYPE, null).forEach(typing -> {
            String graph = GRAPH_BY_TYPE.get(((IRI) typing.getObject()).getIRIString());
            String subject = ((IRI) typing.getSubject()).getIRIString();
            if (graph != null && !subject.contains("#")) {
                graphOfResource.put(subject, graph);
            }
        });
        Map<String, IRI> legacyChild = new HashMap<>();
        Map<String, Graph> graphs = new LinkedHashMap<>();
        current.stream().forEach(triple -> {
            String subject = ((IRI) triple.getSubject()).getIRIString();
            String owner = subject.contains("#") ? subject.substring(0, subject.indexOf('#')) : subject;
            String graph = graphOfResource.get(owner);
            RDFTerm object = triple.getObject();
            if (untagged.contains(owner) && object instanceof Literal literal && literal.getLanguageTag().isPresent()) {
                object = rdf.createLiteral(literal.getLexicalForm());
            }
            graphs.computeIfAbsent(graph, key -> rdf.createGraph())
                    .add(child(triple.getSubject(), legacyChild, graphOfResource),
                            earlierName(current, triple.getSubject(), triple.getPredicate()),
                            child(earlierName(current, triple.getSubject(), object), legacyChild, graphOfResource));
        });
        for (IRI graph : VersioningGraphs.ALL) {
            tx.clear(graph);
        }
        tx.clear(content);
        tx.clear(rdf.createIRI(VersionedWriteFunnel.RETAINED_CODES_GRAPH));
        // a v0.12.0 store records no schema state; the daemon that wrote the model stamped one
        tx.clear(rdf.createIRI(SchemaMigration.SCHEMA_GRAPH));
        graphs.forEach((graph, triples) -> tx.add(rdf.createIRI(graph), triples));
        Graph provenance = rdf.createGraph();
        graphOfResource.keySet().forEach(resource -> {
            IRI revision = rdf.createIRI("https://w3id.org/arknet/revision/" + UUID.randomUUID());
            provenance.add(revision, VocabRdf.TYPE, rdf.createIRI(ARKPROV + "Revision"));
            provenance.add(revision, rdf.createIRI(PROV + "specializationOf"), rdf.createIRI(resource));
            provenance.add(revision, rdf.createIRI(PROV + "generatedAtTime"),
                    rdf.createLiteral("2026-10-01T10:00:00Z", rdf.createIRI("http://www.w3.org/2001/XMLSchema#dateTime")));
            provenance.add(rdf.createIRI(resource), rdf.createIRI(ARKPROV + "head"), revision);
        });
        tx.add(rdf.createIRI(PROVENANCE), provenance);
    }

    /** A requirement written before {@code arkreq:acceptanceCriterion} existed (before 2026-07-17). */
    static final String WITHOUT_CRITERION = LEGACY_CHILD_BASE + "6f0c1d2e-0000-4000-8000-000000000010";
    /** A requirement whose criteria are plain untagged literals, as v0.3.8 to v0.6.0 wrote them. */
    static final String LITERAL_CRITERION = LEGACY_CHILD_BASE + "6f0c1d2e-0000-4000-8000-000000000011";
    /** A requirement whose {@code usesTerm} object is a literal, a store-first edit the earlier adapter kept. */
    static final String LITERAL_TERM_EDGE = LEGACY_CHILD_BASE + "6f0c1d2e-0000-4000-8000-000000000012";
    /** A requirement with a language-tagged literal criterion, a store-first edit of the literal form. */
    static final String TAGGED_LITERAL_CRITERION = LEGACY_CHILD_BASE + "6f0c1d2e-0000-4000-8000-000000000013";
    /** A use case as v0.3.8 to v0.7.0 wrote it: {@code arkreq:primaryActor}, no {@code arkreq:primaryRole}. */
    static final String ACTOR_USE_CASE = LEGACY_CHILD_BASE + "6f0c1d2e-0000-4000-8000-000000000020";
    /** The actor {@link #ACTOR_USE_CASE} names as its primary and supporting actor. */
    static final String LEGACY_ACTOR = LEGACY_CHILD_BASE + "6f0c1d2e-0000-4000-8000-000000000021";

    /** The two literal criteria of FR-11, in the lexical order the earlier read path showed them in. */
    static final List<String> LITERAL_CRITERIA = List.of("Approved by the owner", "Done when it is shown");
    /** The literal criterion of FR-13, stored under {@code @de}. */
    static final String TAGGED_CRITERION_TEXT = "Wird angezeigt";

    /**
     * The record forms an earlier version wrote or kept past its own gate and the current gate
     * rejects or the migration has to reshape, frozen as the triples the earlier adapters stored
     * them and not derived from this version's write paths, which never produce them:
     * <ul>
     *   <li>FR-10 without any criterion (carried past the gate);</li>
     *   <li>FR-11 with two untagged literal criteria, as {@code KognioRdfRequirementRepository}
     *       wrote them from v0.3.8 to v0.6.0 ({@code rdf.createLiteral(criterion)}), and FR-13 with
     *       one {@code @de} literal criterion, a store-first edit of that form (both reshaped into
     *       criterion resources);</li>
     *   <li>FR-12 with a proper criterion resource but a literal {@code usesTerm} object (the edge
     *       is dropped, the record passes the gate);</li>
     *   <li>UC9 as {@code KognioRdfUseCaseRepository} wrote it from v0.3.8 to v0.7.0: untagged
     *       title, goal and step text, {@code arkreq:primaryActor} and {@code arkreq:supportingActor}
     *       pointing at an actor of the actor register, no {@code arkreq:primaryRole} (both actor
     *       edges are dropped, the record is carried past the gate), with ACTOR-9 as v0.7.0's actor
     *       register stored it.</li>
     * </ul>
     */
    static String legacyOnlyForms() {
        String req = "https://w3id.org/arknet/requirements#";
        String dct = "http://purl.org/dc/terms/";
        String integer = "^^<http://www.w3.org/2001/XMLSchema#integer>";
        String head = " a <" + req + "FunctionalRequirement> ; <" + req + "status> <" + req + "Proposed> ; ";
        return "INSERT DATA { GRAPH <" + BASE + "requirements> { "
                + "<" + WITHOUT_CRITERION + ">" + head + "<" + dct + "identifier> \"FR-10\" ; <" + dct
                + "title> \"Legacy without criterion\" ; <" + dct + "description> \"Written before criteria.\" . "
                + "<" + LITERAL_CRITERION + ">" + head + "<" + dct + "identifier> \"FR-11\" ; <" + dct
                + "title> \"Legacy literal criterion\" ; <" + dct + "description> \"Criterion as a literal.\" ; <"
                + req + "acceptanceCriterion> \"" + LITERAL_CRITERIA.get(1) + "\" , \"" + LITERAL_CRITERIA.get(0)
                + "\" . "
                + "<" + LITERAL_TERM_EDGE + ">" + head + "<" + dct + "identifier> \"FR-12\" ; <" + dct
                + "title> \"Legacy literal term edge\" ; <" + dct + "description> \"Term edge as a literal.\" ; <"
                + req + "usesTerm> \"Kunde\"@de ; <" + req + "acceptanceCriterion> <" + LITERAL_TERM_EDGE + "-ac> . "
                + "<" + LITERAL_TERM_EDGE + "-ac> a <" + req + "AcceptanceCriterion> ; <" + req
                + "position> \"1\"" + integer + " ; <" + req + "criterionText> \"It is linked\"@en . "
                + "<" + TAGGED_LITERAL_CRITERION + ">" + head + "<" + dct + "identifier> \"FR-13\" ; <" + dct
                + "title> \"Legacy tagged literal criterion\" ; <" + dct + "description> \"Tagged literal.\" ; <"
                + req + "acceptanceCriterion> \"" + TAGGED_CRITERION_TEXT + "\"@de . } "
                + "GRAPH <" + BASE + "use-cases> { "
                + "<" + ACTOR_USE_CASE + "> a <" + req + "UseCase> ; <" + dct + "identifier> \"UC9\" ; <" + dct
                + "title> \"Legacy actor use case\" ; <" + req + "useCaseGoal> \"Clerk files an order\" ; <" + req
                + "primaryActor> <" + LEGACY_ACTOR + "> ; <" + req + "supportingActor> <" + LEGACY_ACTOR + "> ; <"
                + req + "mainStep> <" + ACTOR_USE_CASE + "-s1> . "
                + "<" + ACTOR_USE_CASE + "-s1> a <" + req + "Step> ; <" + req + "position> \"1\"" + integer
                + " ; <" + req + "stepText> \"Clerk files the order\" . } "
                + "GRAPH <" + BASE + "actors> { "
                + "<" + LEGACY_ACTOR + "> a <https://w3id.org/arknet/process#HumanActor> ; <" + dct
                + "identifier> \"ACTOR-9\" ; <https://w3id.org/arknet/core#name> \"Legacy clerk\" . } }";
    }

    /** A requirement holding a criterion resource and a literal criterion side by side, a store-first edit. */
    static final String MIXED_CRITERION = LEGACY_CHILD_BASE + "6f0c1d2e-0000-4000-8000-000000000014";
    /** The text of FR-14's criterion resource at position 1. */
    static final String MIXED_RESOURCE_CRITERION_TEXT = "Already a resource";
    /** The text of FR-14's literal criterion. */
    static final String MIXED_LITERAL_CRITERION_TEXT = "Still a literal";

    /**
     * FR-14, which no released write path leaves behind: a criterion resource at position 1 next to
     * an untagged literal criterion. The migration has to place the literal after the resource.
     */
    static String mixedCriterionForm() {
        String req = "https://w3id.org/arknet/requirements#";
        String dct = "http://purl.org/dc/terms/";
        return "INSERT DATA { GRAPH <" + BASE + "requirements> { "
                + "<" + MIXED_CRITERION + "> a <" + req + "FunctionalRequirement> ; <" + req + "status> <" + req
                + "Proposed> ; <" + dct + "identifier> \"FR-14\" ; <" + dct + "title> \"Mixed criteria\" ; <"
                + dct + "description> \"Resource and literal.\" ; <" + req + "acceptanceCriterion> <"
                + MIXED_CRITERION + "-ac> , \"" + MIXED_LITERAL_CRITERION_TEXT + "\" . "
                + "<" + MIXED_CRITERION + "-ac> a <" + req + "AcceptanceCriterion> ; <" + req
                + "position> \"1\"^^<http://www.w3.org/2001/XMLSchema#integer> ; <" + req + "criterionText> \""
                + MIXED_RESOURCE_CRITERION_TEXT + "\"@en . } }";
    }

    /** Records, in the earlier funnel's form, that a resource with {@code code} was deleted. */
    static String deletedRevision(String code) {
        String revision = "https://w3id.org/arknet/revision/" + UUID.randomUUID();
        return "INSERT DATA { GRAPH <" + PROVENANCE + "> { <" + revision + "> a <" + ARKPROV + "Revision> ; <"
                + PROV + "specializationOf> <urn:uuid:" + UUID.randomUUID() + "> ; <" + PROV
                + "invalidatedAtTime> \"2026-10-02T10:00:00Z\"^^<http://www.w3.org/2001/XMLSchema#dateTime> ; <"
                + "http://purl.org/dc/terms/identifier> \"" + code + "\" } }";
    }

    private <T extends RDFTerm> T child(T term, Map<String, IRI> legacyChild, Map<String, String> resources) {
        if (term instanceof IRI iri && iri.getIRIString().contains("#")
                && resources.containsKey(iri.getIRIString().substring(0, iri.getIRIString().indexOf('#')))) {
            @SuppressWarnings("unchecked")
            T renamed = (T) legacyChild.computeIfAbsent(iri.getIRIString(),
                    key -> rdf.createIRI(LEGACY_CHILD_BASE + UUID.randomUUID()));
            return renamed;
        }
        return term;
    }

    private BlankNodeOrIRI child(BlankNodeOrIRI term, Map<String, IRI> legacyChild, Map<String, String> resources) {
        return child((RDFTerm) term, legacyChild, resources) instanceof BlankNodeOrIRI renamed ? renamed : term;
    }

    /**
     * {@code term} under its v0.12.0 name: the reverse of step 0900's table. A row restricted to
     * classes (the position of steps and criteria) applies only to a subject of one of them.
     */
    @SuppressWarnings("unchecked")
    private <T extends RDFTerm> T earlierName(ReadableGraph current, BlankNodeOrIRI subject, T term) {
        if (!(term instanceof IRI iri)) {
            return term;
        }
        String earlier = EARLIER_NAMES.get(iri.getIRIString());
        if (earlier == null) {
            return term;
        }
        Set<String> classes = VOCABULARY_RENAMES.oldWins().get(earlier);
        if (classes != null && current.stream(subject, VocabRdf.TYPE, null)
                .noneMatch(typing -> classes.contains(((IRI) typing.getObject()).getIRIString()))) {
            return term;
        }
        return (T) rdf.createIRI(earlier);
    }

    private static Map<String, String> graphByType() {
        Map<String, String> graphs = new HashMap<>();
        graphs.put(ArkreqVocabulary.FUNCTIONAL_REQUIREMENT_TYPE, BASE + "requirements");
        graphs.put(ArkreqVocabulary.NON_FUNCTIONAL_REQUIREMENT_TYPE, BASE + "requirements");
        graphs.put(ArkreqVocabulary.TECHNICAL_CONSTRAINT_TYPE, BASE + "constraints");
        graphs.put(ArkreqVocabulary.BUSINESS_CONSTRAINT_TYPE, BASE + "constraints");
        graphs.put(ArkreqVocabulary.REGULATORY_CONSTRAINT_TYPE, BASE + "constraints");
        graphs.put(ArkreqVocabulary.USE_CASE_TYPE, BASE + "use-cases");
        graphs.put(ArkreqVocabulary.CONCEPT_TYPE, BASE + "ubiquitous-language");
        graphs.put(ArkdddVocabulary.BOUNDED_CONTEXT_TYPE, BASE + "bounded-context");
        graphs.put(ArkdddVocabulary.CONTEXT_RELATIONSHIP_TYPE, BASE + "bounded-context");
        graphs.put(ArkarchVocabulary.ADR_TYPE, BASE + "adr");
        graphs.put(ArkprocVocabulary.HUMAN_ACTOR_TYPE, BASE + "actors");
        graphs.put(ArkprocVocabulary.SYSTEM_ACTOR_TYPE, BASE + "actors");
        graphs.put(ArkprocVocabulary.LEGAL_ACTOR_TYPE, BASE + "actors");
        graphs.put(ArkprocVocabulary.GROUP_ACTOR_TYPE, BASE + "actors");
        graphs.put(ArkprocVocabulary.ROLE_TYPE, BASE + "roles");
        return graphs;
    }

}
