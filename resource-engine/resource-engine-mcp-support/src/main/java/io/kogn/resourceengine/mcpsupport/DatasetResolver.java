// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package io.kogn.resourceengine.mcpsupport;

/**
 * Resolves which {@link io.kogn.resourceengine.kernel.DatasetKey} a single tool call targets, from
 * the opaque anchor the calling client supplied.
 *
 * <p>arknet-app runs as one shared server for every dataset on the machine: a single
 * process, a single port, no per-dataset daemon. There is therefore no single
 * {@link io.kogn.resourceengine.kernel.DatasetKey} per process to inject as a singleton; instead
 * every in-adapter resolves the dataset <em>per call</em> from the anchor the request
 * carries.</p>
 *
 * <p><strong>Looked up, never derived.</strong> An anchor is an opaque string a client
 * registered beforehand - the server matches it against the dataset registry and does not
 * interpret it. It used to be the client's working directory, from which the server
 * <em>computed</em> an id by slugging its git top-level's basename; two identically named
 * directories in different places therefore collapsed onto one store, silently mixing two
 * datasets' data. The slug was not invertible, so no amount of care at the call site
 * could have caught that. Resolution is now a registry lookup on a value nothing shortens, which
 * makes the collision structurally impossible rather than unlikely.</p>
 *
 * <p><strong>No default, no fallback.</strong> A missing or unregistered
 * anchor raises {@link UnresolvedDatasetAnchorException}; it never routes to a server-side working
 * directory or to some implicit default dataset. There is deliberately no "resolve or return
 * empty" variant: a call site handed an {@link java.util.Optional} would be tempted to invent
 * exactly the silent fallback this design removes, and a write whose dataset is unclear is the
 * very failure this closes off.</p>
 *
 * <p><strong>Why this module and not the shared kernel.</strong> Resolving an anchor is
 * mechanics of the tool adapters, not a model concept: no {@code *-core} names it, only the
 * driving MCP adapters of every bounded context and the composition root that implements it.
 * The shared kernel takes a term only if at least two contexts' cores carry it (ADR-56), which
 * this one does not - the thing the cores do carry is the
 * {@link io.kogn.resourceengine.kernel.DatasetKey} this port yields. Every driving adapter resolves
 * the dataset the same way rather than inventing its own, and the implementation - which
 * registry answers the lookup - stays in the composition root; an adapter depends only on this
 * neutral port, never on the transport and never on the dataset component whose registry
 * ultimately answers.</p>
 */
public interface DatasetResolver {

    /**
     * Key under which the calling client's anchor travels in the MCP transport context. Both the
     * server-side context extractor (which reads it off the request header) and the in-adapters
     * (which pass it to {@link #resolve(String)}) must agree on this name, so it lives on the
     * shared port both sides see.
     */
    String ANCHOR_KEY = "arknet.dataset.anchor";

    /**
     * Resolves the dataset a tool call targets from the {@code anchor} the client supplied.
     *
     * @param anchor the opaque, registered anchor identifying the calling client's dataset, or
     *               {@code null}/blank if the call carried none
     * @return the resolved dataset identity, together with its configured default display
     *         language if it has one (see {@link ResolvedDataset}); never {@code null}
     * @throws UnresolvedDatasetAnchorException if {@code anchor} is {@code null}, blank, or not
     *                                          registered with any dataset - both are caller
     *                                          errors, never a route to a default
     */
    ResolvedDataset resolve(String anchor);
}
