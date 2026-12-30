// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package io.kogn.resourceengine.dataset.adapter.kogniordf;

import io.kogn.rdf.terms.Graph;
import io.kogn.rdf.terms.IRI;
import io.kogn.rdf.terms.RDF;
import io.kogn.rdf.terms.SimpleRdf;
import io.kogn.rdf.terms.vocab.VocabDct;
import io.kogn.rdf.terms.vocab.VocabRdf;

import io.kogn.resourceengine.dataset.domain.Anchor;
import io.kogn.resourceengine.dataset.domain.AnchorType;
import io.kogn.resourceengine.dataset.domain.Dataset;

/**
 * Shared serialisation of a {@link Dataset} to RDF triples, over the IRI mappings of
 * {@link RegistryIris}. The single place both {@link KognioRdfDatasetRegistry} (the
 * registry, in the reserved registry dataset) and {@link KognioRdfDatasetSelfDescription} (the
 * self-description, in the dataset itself) build the identical triple shape from - so the
 * two write paths the anchor model deliberately keeps separate cannot drift apart
 * triple-by-triple the way two near-identical read/write paths in sibling out-adapters already
 * have.
 *
 * <p><strong>Deterministic anchor identity is the load-bearing decision of this adapter.</strong>
 * An anchor's subject IRI is not minted (no {@code ResourceIdFactory}, no
 * {@code UUID.randomUUID()}) but derived, deterministically, as the application's registry
 * base and {@code anchor/}, followed by the SHA-256 hex digest of the anchor's opaque value -
 * the value <em>alone</em>; the anchor's
 * {@code AnchorType} plays no part in {@link RegistryIris#anchorIri}. This is not an oversight: it is exactly
 * why {@link Anchor#equals} and {@link Anchor#hashCode} are likewise overridden to compare the
 * value alone (see that record's javadoc). Storage identity here and domain equality there must
 * stay cut the same way - if the domain ever considered the same value under two different types
 * to be two distinct anchors while this method still mapped them onto one storage node, a caller
 * attaching an already-registered value under a different type would look new to the domain, sail
 * past the in-transaction uniqueness check in {@link KognioRdfDatasetRegistry}, and collide only
 * once the resulting duplicate anchor node reaches the SHACL gate.</p>
 *
 * <ul>
 *   <li><strong>The same anchor value always names the same node.</strong> A replace-by-identity
 *       rewrite that keeps an anchor across an update (see {@link KognioRdfDatasetRegistry}'s
 *       class javadoc) deletes and re-adds bit-identical triples for it, rather than retiring an
 *       old node and minting a fresh one - there is no orphaned "previous anchor node" a rewrite
 *       could ever leave behind in the first place, because the node a kept anchor writes to
 *       never changes.</li>
 *   <li><strong>Cross-dataset uniqueness becomes an existence check.</strong> The anchor model's
 *       central invariant - an anchor belongs to at most one dataset - reduces to
 *       {@code DatasetTx#contains(graph, anchorIri, null, null)} on this one, predictable
 *       subject: "does any dataset already have triples for the node this exact anchor value
 *       would produce". {@code contains} is conflict-protected under {@code SERIALIZABLE} in a
 *       way a SPARQL {@code ASK} guard on a not-yet-known IRI is not - a
 *       property that only holds because the node's identity is knowable <em>before</em> the
 *       write runs, which a randomly minted IRI could never offer.</li>
 *   <li><strong>Not a security control.</strong> SHA-256 here is a stable, collision-resistant
 *       mapping from an arbitrary opaque string (a filesystem path can contain spaces or
 *       characters such as {@code <}/{@code >} that are not IRIREF-safe) onto an IRIREF-safe
 *       suffix - nothing about the hash is meant to hide or authenticate the anchor value, which
 *       is why {@link RegistryIris#anchorIri} hashes it in the clear and {@link ArkprjVocabulary#ANCHOR_VALUE}
 *       still stores the original string in full, unhashed.</li>
 * </ul>
 *
 * <p>A {@code DatasetKey} becomes a subject IRI the same way {@code ResourceId} does elsewhere in
 * this codebase, but the mapping is adapter-only serialisation, not domain knowledge: the dataset
 * core never sees an IRI at all (its identity is opaque, see {@code DatasetKey}'s own javadoc), so
 * both {@link RegistryIris#datasetIri} and its inverse {@link RegistryIris#datasetKeyOf} live in this adapter, not in
 * the core.</p>
 */
final class RegistrationGraphs {

    private static final RDF RDF_FACTORY = new SimpleRdf();

    private RegistrationGraphs() {
    }

    /**
     * Builds the RDF graph {@code dataset}'s current state maps to: the dataset's own type,
     * {@code dcterms:identifier} (the label, see the ontology's "identity vs. label" note - there
     * is deliberately no separate label property) and {@code arkprj:anchor} edges, plus each
     * anchor node's own {@code arkprj:Anchor} type, {@code arkprj:anchorValue} and
     * {@code arkprj:anchorType} triples.
     *
     * <p>Identical for both write paths (see class javadoc): the returned graph is written into
     * different named graphs of different datasets by its two callers, but never differs in
     * shape - both simply hand this graph to {@code tx.add}.</p>
     */
    static Graph buildGraph(RegistryIris iris, Dataset dataset) {
        Graph graph = RDF_FACTORY.createGraph();
        IRI datasetIri = RDF_FACTORY.createIRI(iris.datasetIri(dataset.id()));
        graph.add(datasetIri, VocabRdf.TYPE, RDF_FACTORY.createIRI(ArkprjVocabulary.PROJECT_TYPE));
        graph.add(datasetIri, VocabDct.IDENTIFIER, RDF_FACTORY.createLiteral(dataset.label()));
        for (Anchor anchor : dataset.anchors()) {
            IRI anchorIri = RDF_FACTORY.createIRI(iris.anchorIri(anchor));
            graph.add(datasetIri, RDF_FACTORY.createIRI(ArkprjVocabulary.ANCHOR), anchorIri);
            graph.add(anchorIri, VocabRdf.TYPE, RDF_FACTORY.createIRI(ArkprjVocabulary.ANCHOR_CLASS));
            graph.add(anchorIri, RDF_FACTORY.createIRI(ArkprjVocabulary.ANCHOR_VALUE),
                    RDF_FACTORY.createLiteral(anchor.value()));
            graph.add(anchorIri, RDF_FACTORY.createIRI(ArkprjVocabulary.ANCHOR_TYPE),
                    RDF_FACTORY.createIRI(anchorTypeIri(anchor.type())));
        }
        return graph;
    }

    static String anchorTypeIri(AnchorType type) {
        return switch (type) {
            case PATH -> ArkprjVocabulary.PATH_ANCHOR;
            case URL -> ArkprjVocabulary.URL_ANCHOR;
            case UUID -> ArkprjVocabulary.UUID_ANCHOR;
        };
    }

    static AnchorType anchorTypeFromIri(String iri) {
        if (ArkprjVocabulary.PATH_ANCHOR.equals(iri)) {
            return AnchorType.PATH;
        }
        if (ArkprjVocabulary.URL_ANCHOR.equals(iri)) {
            return AnchorType.URL;
        }
        if (ArkprjVocabulary.UUID_ANCHOR.equals(iri)) {
            return AnchorType.UUID;
        }
        throw new IllegalStateException("unexpected anchor type " + iri);
    }
}
