// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package io.kogn.resourceengine.dataset.application.port.in;

import java.util.List;

import io.kogn.resourceengine.kernel.DatasetKey;

/**
 * Driving port: which datasets hold data but are not registered yet.
 *
 * <p>{@link AdoptDataset} needs the caller to name a dataset exactly, and a caller who has to guess
 * one will guess wrong - the ids in question are old directory slugs nobody wrote down. This is
 * what makes the answer available without guessing; it is the natural companion of
 * {@link ListDatasets} and rendered alongside it rather than as a tool of its own, because "what is
 * here" is one question, not two.</p>
 *
 * <p>The list shrinks to empty as adoption proceeds and stays empty afterwards, which makes it
 * self-limiting: it is not a permanent inventory of the store but a to-do list that disappears when
 * it is done.</p>
 */
public interface ListAdoptableDatasets {

    /**
     * Returns every dataset present in the store that is not registered.
     *
     * @return the adoptable dataset identities, ordered by value for a stable rendering, never
     *         {@code null}
     */
    List<DatasetKey> adoptable();
}
