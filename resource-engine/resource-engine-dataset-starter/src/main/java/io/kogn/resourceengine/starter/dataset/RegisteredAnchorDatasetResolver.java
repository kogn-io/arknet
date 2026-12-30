// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package io.kogn.resourceengine.starter.dataset;

import java.util.Objects;

import io.kogn.resourceengine.dataset.application.port.in.ResolveDataset;
import io.kogn.resourceengine.dataset.domain.Anchor;
import io.kogn.resourceengine.dataset.domain.AnchorType;
import io.kogn.resourceengine.dataset.domain.Dataset;
import io.kogn.resourceengine.dataset.domain.UnknownAnchorException;
import io.kogn.resourceengine.mcpsupport.DatasetResolver;
import io.kogn.resourceengine.mcpsupport.ResolvedDataset;
import io.kogn.resourceengine.mcpsupport.UnresolvedDatasetAnchorException;

/**
 * The resource store's {@link DatasetResolver}: answers every tool call's routing question by
 * looking the caller's anchor up in the dataset registry.
 *
 * <p><strong>Nothing is computed from the anchor.</strong> It arrives opaque, is matched whole
 * against what was registered, and either hits exactly one dataset or fails. A {@code DatasetKey}
 * derived from the caller's directory would map two identically named directories in different
 * places onto one dataset; a lookup cannot.</p>
 *
 * <p><strong>Where the bounded contexts meet.</strong> This is a wiring class of the resource store
 * starter, outside every bounded context, adapting the
 * neutral {@link DatasetResolver} port onto the dataset component's {@link ResolveDataset} in-port
 * - the same in-adapter-as-gateway role the Borrowed In-Port pattern grants, here for routing
 * rather than for display. The other components (resource access, model analysis and its store
 * report) stay unaware of it: they depend on the neutral port, never on {@code resource-engine-dataset}.
 * That direction matters, because the dataset component is what answers the routing question and
 * therefore cannot itself sit behind an answer to it.</p>
 *
 * <p><strong>Deliberately uncached.</strong> Resolution is a local store read on a subject the
 * registry indexes directly; a staleness window pays off only against a cost on the order of a
 * process start. Caching it would buy little and cost correctness at the edge that matters most: a
 * dataset registered or adopted a moment ago must resolve on the very next call, or the remedy the
 * error message just named would appear not to work.</p>
 */
public final class RegisteredAnchorDatasetResolver implements DatasetResolver {

    /**
     * Remedy for a call that carried no anchor at all. Names both entry points, because the caller
     * may or may not already own a dataset: {@code dataset_add} for a new dataset,
     * {@code dataset_adopt} for data written before the registered-anchor model.
     */
    static final String NO_ANCHOR_MESSAGE =
            "This call carries no dataset anchor, so the dataset it belongs to cannot be "
                    + "determined. There is no default dataset and no fallback to a server-side "
                    + "working directory. Either send the '" + ResourceStoreDatasetAutoConfiguration.ANCHOR_HEADER
                    + "' header, or pass the tool's optional 'datasetAnchor' parameter with an anchor "
                    + "already registered for your dataset. Use dataset_list to see the registered "
                    + "datasets, dataset_add to register a new one, or dataset_adopt to claim a "
                    + "dataset that existed before datasets were registered.";

    private final ResolveDataset datasets;

    /**
     * @param datasets the dataset component's driving port that resolves an anchor to its dataset
     */
    public RegisteredAnchorDatasetResolver(final ResolveDataset datasets) {
        this.datasets = Objects.requireNonNull(datasets, "datasets");
    }

    @Override
    public ResolvedDataset resolve(final String anchor) {
        if (anchor == null || anchor.isBlank()) {
            throw new UnresolvedDatasetAnchorException(null, NO_ANCHOR_MESSAGE);
        }
        try {
            final Dataset dataset = datasets.resolve(new Anchor(anchor, AnchorType.PATH));
            // The label rides along on this very read (kogn-io/arknet#597): every writing tool
            // closes its answer with the name of the dataset it hit, and resolving that name
            // through a second lookup would cost one more store read per write for an answer this
            // one already held.
            return new ResolvedDataset(dataset.id(), dataset.defaultLanguage(),
                    dataset.maintainedLanguages(), dataset.label());
        } catch (final UnknownAnchorException e) {
            // Translated at the port boundary rather than propagated: the other
            // components see only the neutral port, and an exception from resource-engine-dataset's domain
            // crossing into them would make them depend on the very component they must not know.
            //
            // Deliberately not passed as this exception's cause: Spring AI's MCP tool callback
            // renders the deepest exception in the getCause() chain, not this one - chaining e here
            // would let resource-engine-dataset's raw "not registered" message win over the composed remedy
            // that names dataset_add/dataset_adopt/dataset_list (#137). Kept as a suppressed
            // exception instead, so the original is still on the stack trace without being able to
            // win the walk.
            final UnresolvedDatasetAnchorException translated =
                    new UnresolvedDatasetAnchorException(anchor, unknownAnchorMessage(anchor));
            translated.addSuppressed(e);
            throw translated;
        }
    }

    /**
     * The remedy for an anchor nobody registered. Deliberately distinct from
     * {@link #NO_ANCHOR_MESSAGE}: the caller here <em>did</em> send something, so telling it to
     * send an anchor would read as if the server had not received one, and it would look for a
     * transport fault instead of registering the dataset it is actually missing.
     *
     * <p>The {@link AnchorType#PATH} {@link #resolve} builds its lookup anchor with is not part of
     * the lookup: an anchor's identity is its value alone (see {@code Anchor#equals}), so the type
     * never influences which dataset is hit and is only a constructor requirement there.</p>
     */
    private static String unknownAnchorMessage(final String anchor) {
        return "No dataset is registered for anchor '" + anchor + "'. An unknown anchor is an error, "
                + "not a route to a default dataset - arknet will not guess which dataset this call "
                + "belongs to. Call dataset_add to register this anchor as a new dataset, or "
                + "dataset_adopt to attach it to an unregistered dataset that already holds your data. "
                + "dataset_list shows what is registered.";
    }
}
