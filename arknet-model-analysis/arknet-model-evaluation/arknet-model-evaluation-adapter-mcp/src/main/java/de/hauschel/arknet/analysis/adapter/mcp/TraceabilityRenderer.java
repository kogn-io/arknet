// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package de.hauschel.arknet.analysis.adapter.mcp;

import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Collectors;

import de.hauschel.arknet.analysis.domain.LabelMentions;
import de.hauschel.arknet.analysis.domain.TraceabilityGraph;
import io.kogn.resourceengine.kernel.DatasetKey;
import io.kogn.resourceengine.persistence.Prefixes;
import io.kogn.resourceengine.persistence.StoreResource;

/**
 * Renders the compact, token-cheap text digests {@code trace_matrix}/{@code impact_analysis}/
 * {@code role_usecase_matrix} (ADR-37/kogn-io/arknet#405 Part C, formerly {@code
 * actor_usecase_matrix})/{@code term_cooccurrence} return, given a {@link TraceabilityGraph}
 * already built over one dataset's statements. The orphan check moved out with kogn-io/arknet#473
 * - {@code store_check ORPHAN}'s section (and the deprecated {@code orphan_check} alias that
 * mirrors it) is rendered by {@link StoreCheckRenderer#orphanSection} instead, from an {@link
 * de.hauschel.arknet.analysis.domain.OrphanCheck.Result} rather than a raw graph.
 *
 * <p>Pure: it consumes only a {@link TraceabilityGraph} plus a {@link Prefixes} resolver, so it
 * is unit-testable without any store I/O - the same split the store report's {@code DigestRenderer}
 * and {@link io.kogn.resourceengine.persistence.StoreReader} establish for {@code store_overview}. The handle printed for a resource prefers its
 * {@code dcterms:identifier} (business code, e.g. {@code FR-1}) - the whole point of these
 * tools is reporting business codes, not opaque IRIs - falling back to a CURIE, then the full
 * IRI, for the rare resource that carries neither (store-first data).</p>
 */
public final class TraceabilityRenderer {

    private final Prefixes prefixes;

    /**
     * @param prefixes the CURIE resolver used for the identifier-less fallback
     */
    public TraceabilityRenderer(Prefixes prefixes) {
        this.prefixes = Objects.requireNonNull(prefixes, "prefixes");
    }

    private static final String TRACE_MATRIX_NOT_SEEN =
            "Not seen here: whether a listed term or use case covers the requirement's content "
                    + "(a filled line says an edge exists, nothing more); realises edges on extension steps, "
                    + "which carry none at tool level today (kogn-io/arknet#317), so none appears here; "
                    + "acceptance criteria, constraints and architecture decisions.";

    /**
     * Scope note of {@code trace_matrix}: an empty "none" line reads as a verdict, a filled one as
     * coverage; neither is what the matrix measures.
     */
    static final String TRACE_MATRIX_SCOPE =
            "Checked here: which glossary terms (arkreq:usesTerm) each requirement uses and which use "
                    + "cases realise it through arkreq:realises on any of their steps "
                    + "(main flow or extension).\n"
                    + TRACE_MATRIX_NOT_SEEN;

    /**
     * Scope note of {@code trace_matrix} with {@code withTerms=false}: says that the term lines were
     * left out on request, so their absence does not read as "no requirement uses a term".
     */
    static final String TRACE_MATRIX_SCOPE_WITHOUT_TERMS =
            "Checked here: which use cases realise each requirement through arkreq:realises on any "
                    + "of their steps (main flow or extension). The glossary terms each requirement uses "
                    + "(arkreq:usesTerm) are left out (withTerms=false).\n"
                    + TRACE_MATRIX_NOT_SEEN;

    /**
     * Renders {@code trace_matrix} in full: one block per requirement (FR and NFR alike) listing the
     * glossary terms it uses and the use case(s) realising it.
     *
     * @param datasetKey the dataset the graph was read from
     * @param graph       the traceability graph to report on
     * @return the digest text
     */
    public String traceMatrix(DatasetKey datasetKey, TraceabilityGraph graph) {
        return traceMatrix(datasetKey, graph, true);
    }

    /**
     * Renders {@code trace_matrix}: one block per requirement (FR and NFR alike) listing the use
     * case(s) realising it and, with {@code withTerms}, the glossary terms it uses.
     *
     * <p>A requirement with a business code is headed by code and label only: the code already
     * says FR or NFR, and on a large dataset the repeated type tag was a tenth of the answer
     * (kogn-io/arknet#725). A requirement without a code keeps the tag, as its shortened IRI does
     * not show its type. The term lists are the largest part of the answer (about half on the
     * largest measured dataset), hence the switch.</p>
     *
     * @param datasetKey the dataset the graph was read from
     * @param graph     the traceability graph to report on
     * @param withTerms {@code false} to leave out the "uses terms" lines
     * @return the digest text
     */
    public String traceMatrix(DatasetKey datasetKey, TraceabilityGraph graph, boolean withTerms) {
        return traceMatrixLines(datasetKey, graph, withTerms) + "\n"
                + (withTerms ? TRACE_MATRIX_SCOPE : TRACE_MATRIX_SCOPE_WITHOUT_TERMS);
    }

    private String traceMatrixLines(DatasetKey datasetKey, TraceabilityGraph graph, boolean withTerms) {
        Objects.requireNonNull(datasetKey, "datasetKey");
        Objects.requireNonNull(graph, "graph");
        List<String> requirementIris = graph.requirementIris();

        StringBuilder out = new StringBuilder();
        out.append("# Traceability matrix -- dataset ").append(datasetKey.value())
                .append(" -- ").append(requirementIris.size()).append(" requirement(s)\n\n");
        if (requirementIris.isEmpty()) {
            out.append("- no requirements in this dataset\n");
            return out.toString();
        }
        for (String requirementIri : requirementIris) {
            out.append(requirementLine(graph, requirementIri)).append('\n');
            if (withTerms) {
                out.append("    uses terms  : ").append(codesOrNone(graph, graph.usedTerms(requirementIri)))
                        .append('\n');
            }
            out.append("    realised by : ")
                    .append(codesOrNone(graph, graph.realisingUseCases(requirementIri))).append('\n');
        }
        return out.toString();
    }

    private String requirementLine(TraceabilityGraph graph, String requirementIri) {
        return graph.identifierOf(requirementIri)
                .map(code -> code + graph.labelOf(requirementIri).map(label -> " \"" + label + '"').orElse(""))
                .orElseGet(() -> displayLine(graph, requirementIri));
    }

    /**
     * Renders {@code impact_analysis}: every resource transitively affected if {@code
     * targetIri} changes (see {@link TraceabilityGraph#dependents(String, boolean)}), or, with
     * {@code directOnly}, only the resources one hop away (issue #594).
     *
     * <p>{@link HandleResolver} only expands a CURIE/bare-id syntactically or via a store lookup
     * that can itself go stale between resolution and read - it never guarantees {@code
     * targetIri} actually carries a statement. Reporting "Transitively affected (0)" for such a
     * handle would read as "nothing depends on this" when the truth is "no such resource exists",
     * so such a target gets a not-found notice instead.</p>
     *
     * @param datasetKey the dataset the graph was read from
     * @param graph      the traceability graph to report on
     * @param targetIri  the already-resolved target resource IRI
     * @param directOnly {@code true} to report only direct (depth-1) dependents instead of the
     *                   full transitive closure
     * @return the digest text
     */
    public String impactAnalysis(DatasetKey datasetKey, TraceabilityGraph graph, String targetIri,
            boolean directOnly) {
        Objects.requireNonNull(datasetKey, "datasetKey");
        Objects.requireNonNull(graph, "graph");
        Objects.requireNonNull(targetIri, "targetIri");

        if (!graph.knows(targetIri)) {
            return notFoundMessage(targetIri);
        }

        List<String> affected = graph.dependents(targetIri, directOnly);
        StringBuilder out = new StringBuilder();
        out.append("# Impact analysis -- dataset ").append(datasetKey.value())
                .append(" -- target: ").append(displayLine(graph, targetIri)).append('\n');
        String sectionTitle = directOnly ? "## Directly affected (" : "## Transitively affected (";
        out.append('\n').append(sectionTitle).append(affected.size()).append(")\n");
        appendLines(out, graph, affected);
        return out.toString();
    }

    /**
     * Renders {@code role_usecase_matrix} (ADR-37/kogn-io/arknet#405 Part C, formerly {@code
     * actor_usecase_matrix}): the raw bipartite view of which role is played
     * (primary or supporting) in which use case, in both directions - no clustering, no verdict
     * about bounded-context boundaries, just the {@code arkreq:primaryRole}/{@code
     * supportingRole} edges as data for a human or agent to draw that boundary themselves
     * (issue #108). The "Roles" section lists <em>every</em> role in the dataset ({@link
     * TraceabilityGraph#roleIris()}), not only the ones a use case happens to reference - a
     * role no use case references yet is exactly the strongest signal for "a use case is
     * missing here" or "this role belongs in a different bounded context", so it must not go
     * missing from an inventory whose own description promises "for every role" (issue #147). The
     * "Actors" section applies the same promise one hop further out, to the carrier side: since
     * ADR-37/kogn-io/arknet#405 Part B a Role and an Actor are separate resources, connected only
     * by {@code arkact:filledBy} (Role -&gt; Actor), so this section is not the "Roles" section
     * under a different name - it lists <em>every</em> actor in the dataset ({@link
     * TraceabilityGraph#actorIris()}) with the role(s) that occupy it ({@link
     * TraceabilityGraph#rolesFilledBy(String)}), including an actor no role fills yet. Re-wires
     * {@link TraceabilityGraph#actorIris()}, which lost its last production caller when Part C
     * repointed {@code primaryRole}/{@code supportingRole} away from {@code arkact:Actor} at
     * {@code arkact:Role} (kogn-io/arknet#524 review finding).
     *
     * @param datasetKey the dataset the graph was read from
     * @param graph       the traceability graph to report on
     * @return the digest text
     */
    public String roleUseCaseMatrix(DatasetKey datasetKey, TraceabilityGraph graph) {
        Objects.requireNonNull(datasetKey, "datasetKey");
        Objects.requireNonNull(graph, "graph");
        List<String> useCaseIris = graph.useCaseIris();
        List<String> actorIris = graph.actorIris();
        Set<String> roleIris = new TreeSet<>(graph.roleIris());
        for (String useCaseIri : useCaseIris) {
            roleIris.addAll(graph.rolesOf(useCaseIri));
        }

        StringBuilder out = new StringBuilder();
        out.append("# Role/use-case matrix -- dataset ").append(datasetKey.value()).append('\n');
        out.append("\n## Roles (").append(roleIris.size()).append(")\n");
        if (roleIris.isEmpty()) {
            out.append("- none\n");
        }
        for (String roleIri : roleIris) {
            out.append("- ").append(displayLine(graph, roleIri)).append('\n');
            out.append("    use cases : ").append(codesOrNone(graph, graph.useCasesOf(roleIri))).append('\n');
        }
        out.append("\n## Use cases (").append(useCaseIris.size()).append(")\n");
        if (useCaseIris.isEmpty()) {
            out.append("- none\n");
        }
        for (String useCaseIri : useCaseIris) {
            out.append("- ").append(displayLine(graph, useCaseIri)).append('\n');
            out.append("    roles     : ").append(codesOrNone(graph, graph.rolesOf(useCaseIri))).append('\n');
        }
        out.append("\n## Actors (").append(actorIris.size()).append(")\n");
        if (actorIris.isEmpty()) {
            out.append("- none\n");
        }
        for (String actorIri : actorIris) {
            out.append("- ").append(displayLine(graph, actorIri)).append('\n');
            out.append("    roles     : ").append(codesOrNone(graph, graph.rolesFilledBy(actorIri))).append('\n');
        }
        return out.toString();
    }

    /**
     * Renders {@code term_cooccurrence}: which glossary terms are named together in the same
     * requirement or use-case text - literal text co-occurrence, no comparison against the model's
     * edges. Raw data for the question "is this one term or two homonyms with a different meaning
     * per context?", deliberately stopping short of any clustering verdict (issue #108).
     *
     * @param datasetKey the dataset the graph was read from
     * @param graph       the traceability graph to report on
     * @return the digest text
     */
    public String termCooccurrence(DatasetKey datasetKey, TraceabilityGraph graph) {
        Objects.requireNonNull(datasetKey, "datasetKey");
        Objects.requireNonNull(graph, "graph");
        List<Cooccurrence> pairs = termCooccurrences(graph);

        StringBuilder out = new StringBuilder();
        out.append("# Term co-occurrence -- dataset ").append(datasetKey.value()).append('\n');
        out.append("\n## Term pairs named together in the same text (").append(pairs.size()).append(")\n");
        if (pairs.isEmpty()) {
            out.append("- none\n");
            return out.toString();
        }
        for (Cooccurrence pair : pairs) {
            out.append("- ").append(displayLine(graph, pair.firstTermIri()))
                    .append(" + ").append(displayLine(graph, pair.secondTermIri()))
                    .append(" -- ").append(pair.sourceIris().size()).append(" text(s): ")
                    .append(pair.sourceIris().stream()
                            .map(iri -> handle(graph, iri))
                            .sorted()
                            .collect(Collectors.joining(", ")))
                    .append('\n');
        }
        return out.toString();
    }

    /**
     * Scans every requirement's prose ({@link TraceabilityGraph#requirementFieldTexts(String)})
     * and every use case's goal ({@link TraceabilityGraph#useCaseFieldTexts(String)}) for term
     * mentions via the same {@link LabelMentions} engine {@code orphan_check} uses, and pairs up
     * every two terms found anywhere across one resource's prose fields - the resource is the
     * unit of "co-occurrence" (issue #108), not the individual field: a requirement's description
     * naming one term and its acceptance criterion naming another still counts as that
     * requirement mentioning both. Each text is matched under its own language tag, so the
     * capitalisation and hyphen rules of {@link LabelMentions} (kogn-io/arknet#696) are the
     * ones {@code store_check ORPHAN} applies.
     *
     * <p>Two same-length competing labels (a homonym, e.g. two terms sharing one
     * {@code skos:prefLabel}) break their matching tie by business code ({@link
     * TraceabilityGraph#identifierOf(String)}), not by term IRI - the identical key {@link
     * TraceabilityGraph#unlinkedMentions()} already sorts by (issue #141) before handing terms to
     * the same engine. Sorting by IRI here instead would let the two matching passes pick
     * different terms for the same ambiguous mention, so {@code term_cooccurrence} and {@code
     * orphan_check} could silently disagree about which homonym a text actually names
     * (issue #298).</p>
     */
    private List<Cooccurrence> termCooccurrences(TraceabilityGraph graph) {
        Map<String, String> termLabels = graph.termLabels();
        if (termLabels.isEmpty()) {
            return List.of();
        }
        LabelMentions<String> matcher = LabelMentions.of(
                termLabels.keySet().stream()
                        .sorted(Comparator.comparing(iri -> graph.identifierOf(iri).orElse(iri)))
                        .toList(),
                termLabels::get);

        Map<TermPair, Set<String>> sourcesByPair = new LinkedHashMap<>();
        for (String requirementIri : graph.requirementIris()) {
            recordCooccurrences(matcher, graph.requirementFieldTexts(requirementIri), requirementIri, sourcesByPair);
        }
        for (String useCaseIri : graph.useCaseIris()) {
            recordCooccurrences(matcher, graph.useCaseFieldTexts(useCaseIri), useCaseIri, sourcesByPair);
        }

        return sourcesByPair.entrySet().stream()
                .map(entry -> new Cooccurrence(
                        entry.getKey().firstTermIri(), entry.getKey().secondTermIri(), Set.copyOf(entry.getValue())))
                .sorted(Comparator.comparing(Cooccurrence::firstTermIri).thenComparing(Cooccurrence::secondTermIri))
                .toList();
    }

    private void recordCooccurrences(
            LabelMentions<String> matcher, List<TraceabilityGraph.FieldText> texts, String sourceIri,
            Map<TermPair, Set<String>> sourcesByPair) {
        Set<String> found = new LinkedHashSet<>();
        for (TraceabilityGraph.FieldText text : texts) {
            matcher.in(text.text(), text.languageTag()).forEach(mention -> found.add(mention.item()));
        }
        List<String> mentioned = found.stream().sorted().toList();
        for (int i = 0; i < mentioned.size(); i++) {
            for (int j = i + 1; j < mentioned.size(); j++) {
                TermPair pair = new TermPair(mentioned.get(i), mentioned.get(j));
                sourcesByPair.computeIfAbsent(pair, key -> new LinkedHashSet<>()).add(sourceIri);
            }
        }
    }

    private void appendLines(StringBuilder out, TraceabilityGraph graph, List<String> iris) {
        if (iris.isEmpty()) {
            out.append("- none\n");
            return;
        }
        for (String iri : iris) {
            out.append("- ").append(displayLine(graph, iri)).append('\n');
        }
    }

    /** The notice for a target that carries no statement: its CURIE, then its full IRI. */
    private String notFoundMessage(String iri) {
        return "Resource not found (no statements): " + prefixes.toCurie(iri) + "\n<" + iri + ">";
    }

    private String codesOrNone(TraceabilityGraph graph, List<String> iris) {
        if (iris.isEmpty()) {
            return "(none)";
        }
        return iris.stream().map(iri -> handle(graph, iri)).collect(Collectors.joining(", "));
    }

    private String displayLine(TraceabilityGraph graph, String iri) {
        StringBuilder line = new StringBuilder(handle(graph, iri));
        String type = primaryDisplayType(graph, iri);
        if (!type.isEmpty()) {
            line.append(" [").append(type).append(']');
        }
        graph.labelOf(iri).ifPresent(label -> line.append(" \"").append(label).append('"'));
        return line.toString();
    }

    private String primaryDisplayType(TraceabilityGraph graph, String iri) {
        // Local name, not the full CURIE - matches DigestRenderer's per-resource type display
        // (StoreResource#types()/DigestRenderer.renderResourceLine); the CURIE prefix legend
        // already establishes the namespace once, repeating it per line would be noise.
        return graph.typesOf(iri).stream().sorted().findFirst().map(StoreResource::localName).orElse("");
    }

    private String handle(TraceabilityGraph graph, String iri) {
        return graph.identifierOf(iri).orElseGet(() -> prefixes.toCurie(iri));
    }

    /** An unordered pair of term IRIs, canonicalised {@code firstTermIri < secondTermIri} by the caller. */
    private record TermPair(String firstTermIri, String secondTermIri) {
    }

    /**
     * @param firstTermIri  the lexicographically smaller of the two co-occurring term IRIs
     * @param secondTermIri the lexicographically larger of the two co-occurring term IRIs
     * @param sourceIris    every requirement/use-case IRI whose text names both terms
     */
    private record Cooccurrence(String firstTermIri, String secondTermIri, Set<String> sourceIris) {
    }
}
