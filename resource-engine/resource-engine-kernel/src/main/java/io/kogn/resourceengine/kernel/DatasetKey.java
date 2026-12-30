// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package io.kogn.resourceengine.kernel;

import java.util.Objects;

/**
 * Opaque, unchanging identity of a dataset, i.e. which architecture model a piece of knowledge
 * belongs to.
 *
 * <p>Value object wrapping the routing key used to address a dataset's store. It is a
 * <strong>shared kernel</strong> concept: several bounded contexts (requirements,
 * ubiquitous-language, use-cases, bounded-context) all persist into the same dataset
 * and therefore share this identity rather than each inventing its own. The dataset component
 * ({@code resource-engine-dataset}) manages the lifecycle of the thing this identifies, but the identity
 * itself has to be nameable by every context that routes on it - which is why it lives here and
 * not in that component's core, on which no sibling {@code *-core} is allowed to depend.</p>
 *
 * <p><strong>Not a {@link ResourceId}.</strong> A {@code ResourceId} is a subject IRI addressing a
 * resource inside a dataset; a {@code DatasetKey} instead <em>becomes</em> the id the store
 * holds the dataset under (one dataset holds exactly one model). Conflating the two would
 * make a dataset's identity depend on the very store it identifies, which is backwards: the id has
 * to exist before the dataset it names does. A {@code DatasetKey} is therefore a bare opaque
 * string, minted directly by the dataset component's application service, never derived from
 * anything a client sends, never interpreted.</p>
 *
 * <p><strong>Not the storage library's dataset id.</strong> That id ({@code DatasetId} of kognio-rdf) can name
 * any dataset of the store; a {@code DatasetKey} never names the registry dataset.</p>
 *
 * <p><strong>Registered, not derived.</strong> Until the registered-anchor model this value was computed from the
 * calling client's directory name (the slugged git top-level), which made two identically named
 * directories in different places collapse onto one store. It is now minted once and
 * reached through the registered anchors a client presents, see {@code DatasetResolver}. Because
 * it is opaque, its <em>form</em> is deliberately unconstrained beyond non-blankness: ids that
 * grew out of that old slug-based derivation (e.g. {@code "arknet"}) remain valid values and are
 * never migrated or reshaped - they simply gain the anchors they were always
 * reached by.</p>
 *
 * @param value the opaque identity value, never {@code null} or blank, and never the reserved
 *              {@link #RESERVED_REGISTRY_DATASET} value
 */
public record DatasetKey(String value) {

    /**
     * The dataset id the dataset registry itself lives in.
     *
     * <p>A dataset registered under this id would write its own data into the registry's
     * dataset, corrupting the very index that is supposed to describe it. This
     * constant lives on the domain type rather than in an out-adapter: whether a value is
     * reserved is an invariant that must hold on every construction path, not a serialisation
     * detail an adapter happens to know about. An adapter that mapped {@code DatasetKey} to a
     * dataset id would otherwise have to duplicate this check - or worse, omit it - to keep the
     * invariant true.</p>
     */
    public static final String RESERVED_REGISTRY_DATASET = "urn:arknet:system";

    public DatasetKey {
        Objects.requireNonNull(value, "value");
        if (value.isBlank()) {
            throw new IllegalArgumentException("DatasetKey must not be blank");
        }
        if (value.equals(RESERVED_REGISTRY_DATASET)) {
            throw new IllegalArgumentException(
                    "DatasetKey must not be the reserved registry dataset id '" + RESERVED_REGISTRY_DATASET + "'");
        }
    }
}
