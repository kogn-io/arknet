// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package de.hauschel.arknet.report.application;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

import de.hauschel.arknet.modelanalysis.ArkreqVocabulary;
import io.kogn.resourceengine.kernel.DatasetKey;
import io.kogn.resourceengine.kernel.DisplayLocale;
import io.kogn.resourceengine.persistence.Prefixes;
import io.kogn.resourceengine.persistence.RdfNode;
import io.kogn.resourceengine.persistence.StoreResource;
import io.kogn.resourceengine.persistence.StoreSnapshot;
import io.kogn.resourceengine.persistence.Triple;

/**
 * Renders the compact, token-cheap text digest an agent gets back from {@code
 * store_overview}: dataset header with counters, a prefix legend, per-{@code rdf:type}
 * counts, one line per resource with a {@code -> resource_get(...)} drill-down affordance,
 * a next-step block and an integrity hint.
 *
 * <p>Pure and domain-agnostic: it consumes only a {@link StoreSnapshot} plus a
 * {@link Prefixes} resolver, so it is fully unit-testable and renders any bounded context's
 * data the same way. The handle it prints is never the label - see {@link ResourceHandles} for
 * the preference order. A blank-node subject - written past the
 * tools, with no IRI - gets no drill-down: {@code resource_get} reads resources by code or IRI
 * only, so its line says so instead of promising a call that answers NOT FOUND. A named child - an
 * IRI with a {@code #}, such as a considered option of a decision - is no handle either:
 * {@code resource_get} reads the resource holding it, so its line names that one.</p>
 *
 * <p><strong>Unlabeled, id-less resources are collapsed, not listed.</strong> A resource that
 * carries neither a {@link StoreResource#label(DisplayLocale)} nor a {@code dcterms:identifier}
 * has no readable handle at all - its line would be a bare, unclickable-looking IRI, and a use
 * case's dozens of {@code arkreq:Step}s or a requirement's {@code arkreq:AcceptanceCriterion}s
 * are exactly that (issue #600): opaque value objects meant to be read through their owning
 * resource's {@code resource_get}, never addressed on their own. Per {@code rdf:type} bucket,
 * such resources are counted into one trailing summary line instead of one line each - a purely
 * structural rule (label present? identifier present?) that names no type, so it applies the same
 * way to a future bounded context's own opaque children.</p>
 */
final class DigestRenderer {

    private static final String BLANK_NODE_PREFIX = "_:";
    private static final char FRAGMENT = '#';

    private final Prefixes prefixes;

    /**
     * @param prefixes the CURIE resolver used to shorten IRIs for display
     */
    public DigestRenderer(Prefixes prefixes) {
        this.prefixes = Objects.requireNonNull(prefixes, "prefixes");
    }

    /**
     * Renders the digest for a dataset snapshot.
     *
     * @param datasetKey    the dataset the snapshot was read from
     * @param label         the dataset's registered label, or {@link Optional#empty()}
     *                      if {@code datasetKey} is not (or no longer) found in the registry - the
     *                      header then falls back to the raw id, exactly as before this label was
     *                      available
     * @param description   the dataset's optional free-text description (issue #110), already
     *                      selected for {@code displayLocale} if the dataset carries it in several
     *                      languages, or {@link Optional#empty()} if it has none
     * @param snapshot      the snapshot to render
     * @param displayLocale the display language to select among a resource's language-tagged
     *                      labels, resolved per call rather than baked into this renderer, so the
     *                      caller can merge in the target dataset's own default language first
     *                      (issue #276)
     * @return the digest text
     */
    public String render(DatasetKey datasetKey, Optional<String> label, Optional<String> description,
            StoreSnapshot snapshot, DisplayLocale displayLocale) {
        Objects.requireNonNull(datasetKey, "datasetKey");
        Objects.requireNonNull(label, "label");
        Objects.requireNonNull(description, "description");
        Objects.requireNonNull(snapshot, "snapshot");
        Objects.requireNonNull(displayLocale, "displayLocale");

        StringBuilder out = new StringBuilder();
        out.append("# Dataset ").append(headerName(datasetKey, label))
                .append(" -- ").append(snapshot.resourceCount()).append(" resources, ")
                .append(snapshot.tripleCount()).append(" triples, ")
                .append(snapshot.typeCount()).append(" types\n");
        description.ifPresent(value -> out.append("# ").append(value).append('\n'));

        appendPrefixLegend(out, snapshot);
        out.append("# Handle for resource_get: the bare business id, or the full IRI when it has none or"
                + " shares it;"
                + " a child names the resource holding it. NEVER the label.\n\n");

        appendTypeCounts(out, snapshot);
        out.append('\n');

        final Set<String> ambiguousIdentifiers = ambiguousIdentifiers(snapshot);
        appendResources(out, snapshot, ambiguousIdentifiers, displayLocale);

        appendNextSteps(out);
        appendIntegrity(out, snapshot);
        return out.toString();
    }

    /**
     * The dataset name shown in the header: the registered label with its id alongside (matching
     * {@code dataset_list}'s own {@code "label (id: ...)"} rendering), or the raw id alone when no
     * label is available.
     */
    private static String headerName(DatasetKey datasetKey, Optional<String> label) {
        return label.map(value -> value + " (id: " + datasetKey.value() + ")").orElseGet(datasetKey::value);
    }

    private void appendPrefixLegend(StringBuilder out, StoreSnapshot snapshot) {
        List<Prefixes.Prefix> used = usedPrefixes(snapshot);
        if (used.isEmpty()) {
            return;
        }
        int width = used.stream().mapToInt(p -> p.prefix().length()).max().orElse(0);
        out.append("# Prefixes:\n");
        for (Prefixes.Prefix prefix : used) {
            out.append("#   ").append(padRight(prefix.prefix() + ":", width + 1))
                    .append(" = ").append(prefix.namespace()).append('\n');
        }
    }

    private List<Prefixes.Prefix> usedPrefixes(StoreSnapshot snapshot) {
        Set<String> iris = new LinkedHashSet<>();
        for (Triple triple : allTriples(snapshot)) {
            iris.add(triple.subject());
            iris.add(triple.predicate());
            if (triple.object() instanceof RdfNode.Resource resource) {
                iris.add(resource.iri());
            }
        }
        List<Prefixes.Prefix> used = new ArrayList<>();
        for (Prefixes.Prefix prefix : prefixes.bindings()) {
            if (iris.stream().anyMatch(iri -> iri.startsWith(prefix.namespace()))) {
                used.add(prefix);
            }
        }
        return used;
    }

    private static List<Triple> allTriples(StoreSnapshot snapshot) {
        List<Triple> all = new ArrayList<>();
        snapshot.resources().forEach(resource -> all.addAll(resource.outgoing()));
        return all;
    }

    private void appendTypeCounts(StringBuilder out, StoreSnapshot snapshot) {
        Map<String, Integer> counts = snapshot.typeCounts();
        counts.forEach((type, count) -> out.append(count).append(' ')
                .append(displayType(type)).append('\n'));
    }

    private void appendResources(StringBuilder out, StoreSnapshot snapshot, Set<String> ambiguousIdentifiers,
            DisplayLocale displayLocale) {
        Map<String, StoreResource> byIri = new HashMap<>();
        snapshot.resources().forEach(resource -> byIri.put(resource.iri(), resource));
        snapshot.byPrimaryType().forEach((type, members) -> {
            out.append("## ").append(displayType(type)).append(" (").append(members.size()).append(")\n");
            int collapsed = 0;
            for (StoreResource resource : members) {
                if (isUnlabeledAndIdLess(resource, displayLocale)) {
                    collapsed++;
                    continue;
                }
                out.append(renderResourceLine(resource, byIri, ambiguousIdentifiers, displayLocale))
                        .append('\n');
            }
            if (collapsed > 0) {
                out.append(collapsed).append(" more without a label or business id"
                        + " (not listed individually - reachable via their owning resource's"
                        + " resource_get)\n");
            }
            out.append('\n');
        });
    }

    /**
     * @return {@code true} if {@code resource} carries neither a label nor a
     *         {@code dcterms:identifier} - see the class Javadoc for why such a resource is
     *         collapsed into a summary line rather than printed on its own.
     */
    private static boolean isUnlabeledAndIdLess(StoreResource resource, DisplayLocale displayLocale) {
        return resource.label(displayLocale).isEmpty() && resource.identifier().isEmpty();
    }

    private String renderResourceLine(StoreResource resource, Map<String, StoreResource> byIri,
            Set<String> ambiguousIdentifiers, DisplayLocale displayLocale) {
        String handle = ResourceHandles.of(resource.iri(), resource.identifier(), ambiguousIdentifiers);
        StringBuilder line = new StringBuilder(handle);
        String types = String.join(",", resource.types().stream().map(StoreResource::localName).toList());
        if (!types.isEmpty()) {
            line.append(" [").append(types).append(']');
        }
        resource.label(displayLocale).ifPresent(label -> line.append(" \"").append(label).append('"'));
        resource.objectLocalName(ArkreqVocabulary.STATUS).ifPresent(status -> line.append(' ').append(status));
        resource.objectLocalName(ArkreqVocabulary.PRIORITY).ifPresent(priority -> line.append(' ').append(priority));
        if (handle.startsWith(BLANK_NODE_PREFIX)) {
            line.append("  (blank node written past the tools: no handle resource_get reads)");
            return line.toString();
        }
        int fragment = resource.iri().indexOf(FRAGMENT);
        if (fragment >= 0) {
            String holderIri = resource.iri().substring(0, fragment);
            StoreResource holder = byIri.get(holderIri);
            if (holder == null) {
                line.append("  (part of ").append(holderIri)
                        .append(", which is not in the store: no handle resource_get reads)");
                return line.toString();
            }
            String holderHandle = ResourceHandles.of(holderIri, holder.identifier(), ambiguousIdentifiers);
            line.append("  (part of ").append(holderHandle).append(") -> resource_get(\"").append(holderHandle)
                    .append("\")");
            return line.toString();
        }
        line.append("  -> resource_get(\"").append(handle).append("\")");
        return line.toString();
    }

    /**
     * Every {@code dcterms:identifier} lexical form carried by more than one resource in
     * {@code snapshot} - printing one of those as a handle would promise a
     * {@code resource_get} drill-down that the bare-code rule of {@code resource_get} rejects as
     * ambiguous (a code held by several resources names none of them).
     */
    private static Set<String> ambiguousIdentifiers(StoreSnapshot snapshot) {
        Map<String, Integer> counts = new HashMap<>();
        for (StoreResource resource : snapshot.resources()) {
            resource.identifier().ifPresent(identifier -> counts.merge(identifier, 1, Integer::sum));
        }
        Set<String> ambiguous = new HashSet<>();
        counts.forEach((identifier, count) -> {
            if (count > 1) {
                ambiguous.add(identifier);
            }
        });
        return ambiguous;
    }

    private void appendNextSteps(StringBuilder out) {
        out.append("# Next step (for the agent)\n");
        out.append("- Details of resources  : resource_get(\"<code-or-iri>, ...\")"
                + " -> fields, owned children, in/out links; several handles per call\n");
        out.append("- Neighbours / what points here: resource_get(...) also lists incoming refs\n");
        out.append("- Human view              : the written HTML report (path returned below)\n");
    }

    private void appendIntegrity(StringBuilder out, StoreSnapshot snapshot) {
        out.append("\n# Integrity\n");
        List<StoreSnapshot.DanglingRef> dangling = snapshot.danglingReferences();
        if (dangling.isEmpty()) {
            out.append("- no dangling references\n");
            return;
        }
        out.append("- ").append(dangling.size()).append(" dangling reference(s):\n");
        for (StoreSnapshot.DanglingRef ref : dangling) {
            out.append("  ").append(prefixes.toCurie(ref.subject()))
                    .append(" ").append(prefixes.toCurie(ref.predicate()))
                    .append(" -> ").append(prefixes.toCurie(ref.target())).append(" (missing)\n");
        }
    }

    private String displayType(String typeIri) {
        return typeIri.isEmpty() ? "(untyped)" : prefixes.toCurie(typeIri);
    }

    private static String padRight(String value, int width) {
        if (value.length() >= width) {
            return value;
        }
        return value + " ".repeat(width - value.length());
    }
}
