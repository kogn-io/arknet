// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package io.kogn.resourceengine.resource.rendering.application.port.in;

import io.kogn.resourceengine.kernel.DatasetKey;
import io.kogn.resourceengine.permission.User;

/**
 * Finds a text in every literal of a dataset, in any field, language and datatype, and names the
 * resource each match belongs to. It sees what a reference-following analysis cannot: a mention
 * with no edge to back it.
 *
 * <p>A match in a child an owned field holds is reported under the resource owning the child; a
 * search never cuts silently - the result carries the total and the limit it was cut at.</p>
 */
public interface FindText {

    /** The most matches one search shows. */
    int LIMIT = 200;

    /**
     * Searches a dataset.
     *
     * @param datasetKey the dataset to read
     * @param user       the user on whose behalf the call reads, {@link User#NOT_NAMED} if there is none.
     *                   It has no effect yet: it is not checked, resolved or stored
     * @param query      the substring to find, matched case-insensitively; must not be blank
     * @param type       a prefixed name or the label of a resource class to keep the matches of,
     *                   {@code null} or blank for every resource
     * @return the matches, at most {@link #LIMIT}
     * @throws IllegalArgumentException if the query is blank or the type names no resource class
     */
    TextSearchResult find(DatasetKey datasetKey, User user, String query, String type);
}
