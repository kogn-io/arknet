// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package de.hauschel.arknet.mcp.dataset;

import static de.hauschel.arknet.mcp.dataset.LegacyLayoutVocabulary.ACCEPTANCE_CRITERION;
import static de.hauschel.arknet.mcp.dataset.LegacyLayoutVocabulary.ACCEPTANCE_CRITERION_TYPE;
import static de.hauschel.arknet.mcp.dataset.LegacyLayoutVocabulary.CHILD_KINDS;
import static de.hauschel.arknet.mcp.dataset.LegacyLayoutVocabulary.CORE_POSITION;
import static de.hauschel.arknet.mcp.dataset.LegacyLayoutVocabulary.CRITERION_TEXT;
import static de.hauschel.arknet.mcp.dataset.LegacyLayoutVocabulary.GRAPHS;
import static de.hauschel.arknet.mcp.dataset.LegacyLayoutVocabulary.INVALIDATED_AT_TIME;
import static de.hauschel.arknet.mcp.dataset.LegacyLayoutVocabulary.OBJECT_PROPERTIES;
import static de.hauschel.arknet.mcp.dataset.LegacyLayoutVocabulary.PART_OF;
import static de.hauschel.arknet.mcp.dataset.LegacyLayoutVocabulary.PROVENANCE_GRAPH;
import static de.hauschel.arknet.mcp.dataset.LegacyLayoutVocabulary.REQUIREMENTS_POSITION;
import static de.hauschel.arknet.mcp.dataset.LegacyLayoutVocabulary.RESOURCE_TYPES;
import static de.hauschel.arknet.mcp.dataset.LegacyLayoutVocabulary.RETIRED_PROPERTIES;
import static de.hauschel.arknet.mcp.dataset.LegacyLayoutVocabulary.SUBDOMAIN_FRAGMENT;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;

import de.hauschel.arknet.persistence.ChildFragments;
import de.hauschel.arknet.persistence.ChildIdSource;
import de.hauschel.arknet.persistence.SchemaMigrationStep;
import de.hauschel.arknet.persistence.VersionedWriteFunnel;
import io.kogn.rdf.dataset.DatasetTx;
import io.kogn.rdf.terms.BlankNode;
import io.kogn.rdf.terms.BlankNodeOrIRI;
import io.kogn.rdf.terms.Graph;
import io.kogn.rdf.terms.IRI;
import io.kogn.rdf.terms.Literal;
import io.kogn.rdf.terms.RDF;
import io.kogn.rdf.terms.RDFTerm;
import io.kogn.rdf.terms.ReadableGraph;
import io.kogn.rdf.terms.SimpleRdf;
import io.kogn.rdf.terms.Triple;
import io.kogn.rdf.terms.vocab.VocabDct;
import io.kogn.rdf.terms.vocab.VocabRdf;
import io.kogn.rdf.terms.vocab.VocabXsd;

/**
 * Step 0 of the {@link de.hauschel.arknet.persistence.SchemaMigration}: moves a project dataset from
 * the storage layout up to v0.12.0 - one named graph per component - to the content graph of the
 * versioned write path (ADR-61, ADR-63, ADR-64).
 *
 * <p>A step like any other: the schema migration backs the dataset up once before it runs, runs it
 * with every later step in one transaction, checks the end state against the gate over every current
 * shape, publishes each moved resource once and records the step. This class only reshapes; it lives
 * in {@code arknet-app} as a time-limited exception to ADR-70 and reads the earlier layout through
 * its own frozen {@link LegacyLayoutVocabulary}, never through a live vocabulary constant.</p>
 *
 * <p><strong>What is moved.</strong> Every triple of the component graphs of the earlier layout
 * becomes part of the slice of the resource it describes in the working copy of the content graph:
 * a subject typed as one of the resource types is a resource, and the objects of its child edges are
 * its children. A child gets the fragment IRI {@code <resource>#<kind>-<id>} from the same
 * {@link ChildFragments} naming a regular write uses, a subdomain node the fixed
 * {@code <bounded context>#Subdomain}; every edge pointing at an old child IRI, from any resource, is
 * rewritten to the new one, and the position triples keep the order.</p>
 *
 * <p><strong>What is reshaped.</strong> An acceptance criterion an earlier version stored as a
 * literal (v0.3.8 to v0.6.0) becomes a criterion resource like a regular write creates, with the
 * literal's text and language tag unchanged, numbered after any criterion resource the requirement
 * already has, in the lexical order the earlier read path showed them in; the report lists every
 * reshaped text.</p>
 *
 * <p><strong>What is not moved.</strong> The revision trail of the provenance graph has no content
 * and is dropped (ADR-61); only the business code a deletion hung on its last revision is kept,
 * through {@link VersionedWriteFunnel#retainCode}, so a code counter never hands it out again. An
 * edge whose object is a blank node, a literal on a property whose shape requires another resource,
 * or an edge on a property the current model no longer has (the actor edges of a use case written
 * before v0.8.0) is dropped and listed with its value, as is every triple on a blank-node subject and
 * every subject that is neither a resource nor a child of one - nothing is lost without a line in the
 * report. The graphs of the earlier layout are cleared in the migration's transaction.</p>
 *
 * <p><strong>Past the gate.</strong> A resource whose stored form the current gate rejects - a form
 * an earlier version wrote or kept past its own gate, such as a requirement without an acceptance
 * criterion or a use case without a primary role - is carried over unchanged by the schema
 * migration and listed in its report with the violation. The tools read it with a placeholder for
 * the missing part and refuse any write that would keep the placeholder, so its next regular update
 * has to close the gap.</p>
 *
 * <p>A dataset without a graph of the earlier layout is left as it is: the step changes nothing on
 * data in the current layout. A resource stored both in the earlier layout and in the content graph -
 * a mix only an intermediate build could leave - fails the dataset's migration, which rolls back.</p>
 */
public final class LegacyLayoutMigration implements SchemaMigrationStep {

    /** The step id; frozen, it is recorded in every dataset the step ran on. */
    public static final String ID = "0000-legacy-layout";

    private final RDF rdf = new SimpleRdf();
    private final ChildIdSource childIds;

    /** The step as the classpath index names it, minting child ids at random like a regular write. */
    public LegacyLayoutMigration() {
        this(ChildIdSource.random());
    }

    LegacyLayoutMigration(ChildIdSource childIds) {
        this.childIds = Objects.requireNonNull(childIds, "childIds");
    }

    @Override
    public String id() {
        return ID;
    }

    @Override
    public void apply(Work work) {
        move(work.content(), work.tx()).lines().forEach(work::note);
    }

    /**
     * Moves the earlier layout of one dataset into {@code content} and clears its graphs through
     * {@code tx}.
     *
     * @param content the working copy of the content graph, changed in place
     * @param tx      the dataset's open write transaction
     * @return what was moved, reshaped and dropped
     */
    LegacyLayoutMigrationReport move(Graph content, DatasetTx tx) {
        List<Triple> legacy = new ArrayList<>();
        boolean holdsLayout = false;
        for (String graph : GRAPHS) {
            List<Triple> triples = tx.snapshot(rdf.createIRI(graph)).stream().toList();
            holdsLayout |= !triples.isEmpty();
            if (!graph.equals(PROVENANCE_GRAPH)) {
                legacy.addAll(triples);
            }
        }
        if (!holdsLayout) {
            return LegacyLayoutMigrationReport.nothingToMove();
        }
        List<LegacyLayoutMigrationReport.DroppedEdge> droppedEdges = new ArrayList<>();
        Graph kept = rdf.createGraph();
        Map<BlankNodeOrIRI, Integer> blankSubjects = new LinkedHashMap<>();
        Map<IRI, List<Literal>> literalCriteria = new TreeMap<>(Comparator.comparing(IRI::getIRIString));
        for (Triple triple : legacy) {
            if (triple.getSubject() instanceof BlankNode) {
                blankSubjects.merge(triple.getSubject(), 1, Integer::sum);
            } else if (isLiteralCriterion(triple)) {
                literalCriteria.computeIfAbsent((IRI) triple.getSubject(), subject -> new ArrayList<>())
                        .add((Literal) triple.getObject());
            } else {
                Optional<LegacyLayoutMigrationReport.DropReason> dropped = dropReason(triple);
                if (dropped.isPresent()) {
                    droppedEdges.add(new LegacyLayoutMigrationReport.DroppedEdge(
                            ((IRI) triple.getSubject()).getIRIString(), code(legacy, triple.getSubject()),
                            triple.getPredicate().getIRIString(), dropped.get(), droppedValue(legacy, triple)));
                } else {
                    kept.add(triple);
                }
            }
        }
        List<String> convertedCriteria = new ArrayList<>();
        literalCriteria.forEach((requirement, literals) ->
                convertedCriteria.add(toCriterionResources(kept, legacy, requirement, literals)));

        Map<IRI, String> resourceType = classify(kept);
        Map<IRI, IRI> renamed = new HashMap<>();
        Map<IRI, Set<IRI>> childrenOf = new TreeMap<>(Comparator.comparing(IRI::getIRIString));
        for (IRI resource : resourceType.keySet()) {
            childrenOf.put(resource, nameChildren(kept, resource, renamed));
        }

        Graph rewritten = rdf.createGraph();
        kept.stream().forEach(triple -> rewritten.add(rename(triple.getSubject(), renamed),
                triple.getPredicate(), rename(triple.getObject(), renamed)));

        Set<BlankNodeOrIRI> owned = new HashSet<>(resourceType.keySet());
        childrenOf.values().forEach(children -> children.forEach(child -> owned.add(renamed.get(child))));
        List<String> droppedSubjects = new ArrayList<>();
        blankSubjects.forEach((subject, count) -> droppedSubjects.add(render(subject) + " (" + count + " triples)"));
        countBySubject(rewritten).forEach((subject, count) -> {
            if (!owned.contains(subject)) {
                droppedSubjects.add(render(subject) + " (" + count + " triples)");
            }
        });

        for (IRI resource : resourceType.keySet()) {
            if (content.stream(resource, null, null).findAny().isPresent()) {
                throw new IllegalStateException(resource.getIRIString() + " is stored both in the earlier layout"
                        + " and in the content graph; the move only creates");
            }
        }
        rewritten.stream().filter(triple -> owned.contains(triple.getSubject())).forEach(content::add);
        Map<String, Integer> counts = new TreeMap<>();
        resourceType.values().forEach(type -> counts.merge(type, 1, Integer::sum));

        List<String> retainedCodes = retainCodes(tx, rewritten);
        for (String graph : GRAPHS) {
            tx.clear(rdf.createIRI(graph));
        }
        return new LegacyLayoutMigrationReport(counts, droppedEdges, droppedSubjects, retainedCodes,
                convertedCriteria);
    }

    /**
     * Whether an edge is dropped, and why: a blank node on any property, the versioned write path
     * cannot name it; a literal on a property whose shape requires another resource
     * ({@link LegacyLayoutVocabulary#OBJECT_PROPERTIES}, whatever the shape's severity), since no
     * reference can be read from it; a property of {@link LegacyLayoutVocabulary#RETIRED_PROPERTIES}. A literal acceptance criterion never gets
     * here, it is reshaped (see {@link #toCriterionResources}).
     */
    private Optional<LegacyLayoutMigrationReport.DropReason> dropReason(Triple triple) {
        if (triple.getObject() instanceof BlankNode) {
            return Optional.of(LegacyLayoutMigrationReport.DropReason.BLANK_NODE);
        }
        String property = triple.getPredicate().getIRIString();
        if (RETIRED_PROPERTIES.contains(property)) {
            return Optional.of(LegacyLayoutMigrationReport.DropReason.RETIRED_PROPERTY);
        }
        if (triple.getObject() instanceof Literal && OBJECT_PROPERTIES.contains(property)) {
            return Optional.of(LegacyLayoutMigrationReport.DropReason.LITERAL);
        }
        return Optional.empty();
    }

    private static boolean isLiteralCriterion(Triple triple) {
        return triple.getObject() instanceof Literal
                && ACCEPTANCE_CRITERION.equals(triple.getPredicate().getIRIString());
    }

    /** The dropped object in N-Triples form, an IRI followed by the code of what it names. */
    private static String droppedValue(List<Triple> legacy, Triple triple) {
        String value = triple.getObject().ntriplesString();
        if (triple.getObject() instanceof IRI target) {
            String code = code(legacy, target);
            return code == null ? value : value + " (" + code + ")";
        }
        return value;
    }

    /**
     * Turns the literal acceptance criteria of one requirement into criterion resources in
     * {@code kept}, as the regular write path shapes them: each gets a provisional IRI, which
     * {@link #nameChildren} then replaces by the regular fragment name, its position after the
     * highest one the requirement's criterion resources already hold, and the literal unchanged as
     * its text. The order is the lexical one the earlier read path listed the literals in.
     *
     * @return the report line of the requirement
     */
    private String toCriterionResources(Graph kept, List<Triple> legacy, IRI requirement, List<Literal> literals) {
        List<Literal> ordered = literals.stream()
                .sorted(Comparator.comparing(Literal::getLexicalForm).thenComparing(Literal::ntriplesString))
                .toList();
        int position = childrenByPosition(kept, requirement, rdf.createIRI(ACCEPTANCE_CRITERION))
                .stream()
                .mapToInt(child -> position(kept, child))
                .filter(stored -> stored != Integer.MAX_VALUE)
                .max()
                .orElse(0);
        List<String> texts = new ArrayList<>();
        for (Literal literal : ordered) {
            position++;
            IRI criterion = rdf.createIRI("urn:uuid:" + UUID.nameUUIDFromBytes(
                    (requirement.getIRIString() + " " + literal.ntriplesString()).getBytes(StandardCharsets.UTF_8)));
            kept.add(requirement, rdf.createIRI(ACCEPTANCE_CRITERION), criterion);
            kept.add(criterion, VocabRdf.TYPE, rdf.createIRI(ACCEPTANCE_CRITERION_TYPE));
            kept.add(criterion, rdf.createIRI(REQUIREMENTS_POSITION),
                    rdf.createLiteral(Integer.toString(position), VocabXsd.INTEGER));
            kept.add(criterion, rdf.createIRI(CRITERION_TEXT), literal);
            texts.add(position + ". " + literal.ntriplesString());
        }
        String code = code(legacy, requirement);
        return (code == null ? "" : code + " ") + "(" + requirement.getIRIString() + "): " + ordered.size()
                + " literal acceptance criteria became criterion resources: " + String.join(", ", texts);
    }

    private static String code(List<Triple> legacy, BlankNodeOrIRI subject) {
        return legacy.stream()
                .filter(triple -> triple.getSubject().equals(subject)
                        && VocabDct.IDENTIFIER.equals(triple.getPredicate()))
                .map(Triple::getObject)
                .filter(Literal.class::isInstance)
                .map(code -> ((Literal) code).getLexicalForm())
                .findFirst()
                .orElse(null);
    }

    private Map<IRI, String> classify(ReadableGraph graph) {
        Map<String, String> typeLabelByClass = new HashMap<>();
        RESOURCE_TYPES.forEach((label, classes) -> classes.forEach(type -> typeLabelByClass.putIfAbsent(type, label)));
        List<String> labelOrder = List.copyOf(RESOURCE_TYPES.keySet());
        Map<IRI, String> resourceType = new TreeMap<>(Comparator.comparing(IRI::getIRIString));
        graph.stream(null, VocabRdf.TYPE, null).forEach(triple -> {
            String label = triple.getObject() instanceof IRI type ? typeLabelByClass.get(type.getIRIString()) : null;
            if (label == null || !(triple.getSubject() instanceof IRI subject)) {
                return;
            }
            resourceType.merge(subject, label,
                    (first, second) -> labelOrder.indexOf(first) <= labelOrder.indexOf(second) ? first : second);
        });
        return resourceType;
    }

    /**
     * Names the children of one resource, kind by kind in stored position order, and records each
     * old child IRI's new name in {@code renamed}.
     *
     * @return the old IRIs of the resource's children
     */
    private Set<IRI> nameChildren(ReadableGraph graph, IRI resource, Map<IRI, IRI> renamed) {
        Set<IRI> children = new LinkedHashSet<>();
        ChildFragments fragments = ChildFragments.of(resource, rdf.createGraph(), childIds);
        for (Map.Entry<String, String> kind : new TreeMap<>(CHILD_KINDS).entrySet()) {
            List<IRI> stored = childrenByPosition(graph, resource, rdf.createIRI(kind.getKey()));
            Map<Integer, IRI> names = fragments.name(kind.getValue(), stored.size(), Map.of());
            for (int index = 0; index < stored.size(); index++) {
                IRI child = stored.get(index);
                if (children.add(child)) {
                    renamed.put(child, names.get(index + 1));
                }
            }
        }
        graph.stream(resource, rdf.createIRI(PART_OF), null)
                .map(Triple::getObject)
                .filter(IRI.class::isInstance)
                .map(IRI.class::cast)
                .findFirst()
                .ifPresent(subdomain -> {
                    children.add(subdomain);
                    renamed.put(subdomain, rdf.createIRI(resource.getIRIString() + "#" + SUBDOMAIN_FRAGMENT));
                });
        return children;
    }

    private List<IRI> childrenByPosition(ReadableGraph graph, IRI resource, IRI edge) {
        return graph.stream(resource, edge, null)
                .map(Triple::getObject)
                .filter(IRI.class::isInstance)
                .map(IRI.class::cast)
                .distinct()
                .sorted(Comparator.comparingInt((IRI child) -> position(graph, child))
                        .thenComparing(IRI::getIRIString))
                .toList();
    }

    private int position(ReadableGraph graph, IRI child) {
        for (String property : List.of(REQUIREMENTS_POSITION, CORE_POSITION)) {
            Optional<Integer> position = graph.stream(child, rdf.createIRI(property), null)
                    .map(Triple::getObject)
                    .filter(Literal.class::isInstance)
                    .map(object -> ((Literal) object).getLexicalForm())
                    .filter(lexical -> lexical.matches("[0-9]{1,9}"))
                    .map(Integer::parseInt)
                    .findFirst();
            if (position.isPresent()) {
                return position.get();
            }
        }
        return Integer.MAX_VALUE;
    }

    private List<String> retainCodes(DatasetTx tx, ReadableGraph migrated) {
        ReadableGraph provenance = tx.snapshot(rdf.createIRI(PROVENANCE_GRAPH));
        Set<String> liveCodes = new HashSet<>();
        migrated.stream(null, VocabDct.IDENTIFIER, null)
                .map(Triple::getObject)
                .filter(Literal.class::isInstance)
                .forEach(code -> liveCodes.add(((Literal) code).getLexicalForm()));
        Map<String, String> holderByCode = new TreeMap<>();
        provenance.stream(null, rdf.createIRI(INVALIDATED_AT_TIME), null)
                .map(Triple::getSubject)
                .filter(IRI.class::isInstance)
                .forEach(revision -> provenance.stream(revision, VocabDct.IDENTIFIER, null)
                        .map(Triple::getObject)
                        .filter(Literal.class::isInstance)
                        .map(code -> ((Literal) code).getLexicalForm())
                        .filter(code -> !liveCodes.contains(code))
                        .forEach(code -> holderByCode.putIfAbsent(code, ((IRI) revision).getIRIString())));
        holderByCode.forEach((code, holder) -> VersionedWriteFunnel.retainCode(tx, holder, code));
        return List.copyOf(holderByCode.keySet());
    }

    private static Map<BlankNodeOrIRI, Integer> countBySubject(ReadableGraph graph) {
        Map<BlankNodeOrIRI, Integer> counts = new TreeMap<>(Comparator.comparing(LegacyLayoutMigration::render));
        graph.stream().forEach(triple -> counts.merge(triple.getSubject(), 1, Integer::sum));
        return counts;
    }

    private static BlankNodeOrIRI rename(BlankNodeOrIRI term, Map<IRI, IRI> renamed) {
        return term instanceof IRI iri ? renamed.getOrDefault(iri, iri) : term;
    }

    private static RDFTerm rename(RDFTerm term, Map<IRI, IRI> renamed) {
        return term instanceof IRI iri ? renamed.getOrDefault(iri, iri) : term;
    }

    private static String render(RDFTerm term) {
        return term instanceof IRI iri ? "<" + iri.getIRIString() + ">" : String.valueOf(term);
    }
}
