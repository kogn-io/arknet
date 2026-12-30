// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package io.kogn.resourceengine.dataset.adapter.mcp;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

import io.kogn.resourceengine.mcpsupport.ResolvedDataset;
import io.kogn.resourceengine.mcpsupport.StaleTranslationHint;

/**
 * The shapes a writing MCP tool's answer can be built from: the closing dataset line and the
 * per-list-field diff line.
 *
 * <p><strong>Why here.</strong> The dataset registry's writing tools are the only callers, so
 * the shapes live beside them in this adapter. Should a second driving adapter need the same
 * answer, it moves to the support module of the driving adapters, next to {@link
 * StaleTranslationHint}: each shape has to read the same in every adapter that uses it, or an
 * agent cannot learn it once.</p>
 *
 * <p><strong>The dataset line (kogn-io/arknet#597).</strong> A tool call whose
 * {@code datasetAnchor} was forgotten falls back to the anchor the transport carried and writes
 * into the session's dataset - correctly, silently, and into the wrong model. Nothing in the
 * answer used to say which dataset was hit. An answer built with {@link #withDataset} ends with
 * {@code dataset: <name>}, so a wrong hit is visible in the same turn it happened rather than at
 * the next {@code store_overview}. The dataset registry's writing tools use it; {@code submit}
 * does not, its answer lists the written resources without a dataset line.</p>
 *
 * <p><strong>The diff line (kogn-io/arknet#598).</strong> A wholesale list field (a dataset's
 * maintained languages) replaces what was there, so a caller restating an incomplete set silently
 * drops the rest. The diff is computed from the field's state before and after the write,
 * never from the request: the request only says what was asked for, and what actually left or
 * joined the field is the thing that was invisible.</p>
 */
final class WriteResponse {

    /** Separates the dataset line from the body, so it reads as a trailer rather than as content. */
    private static final String DATASET_SEPARATOR = "\n\n";

    private WriteResponse() {
    }

    /**
     * Closes a writing tool's answer with the dataset it hit.
     *
     * @param body    the answer as the tool rendered it, never {@code null} (an empty body yields
     *                the dataset line alone, which is still an answer that names its dataset)
     * @param dataset the dataset this call resolved to, never {@code null}
     * @return {@code body}, followed by a blank line and {@code dataset: <name>}
     */
    static String withDataset(final String body, final ResolvedDataset dataset) {
        Objects.requireNonNull(body, "body");
        Objects.requireNonNull(dataset, "dataset");
        return body.isEmpty()
                ? "dataset: " + dataset.displayName()
                : body + DATASET_SEPARATOR + "dataset: " + dataset.displayName();
    }

    /**
     * The diff line for one wholesale list field, e.g.
     * {@code maintainedLanguage: removed fr, added de} - empty when the field came out of the write
     * holding exactly what it held before, so an unchanged field costs no line.
     *
     * <p>Both sides are compared as sets while each reported side keeps the order it was given in:
     * what left is named in the order the field held it, what joined in the order the field holds
     * it now. A duplicate entry on either side is one entry - a list field is a set, and reporting
     * {@code de} twice would claim a change that did not happen.</p>
     *
     * @param field  the field's model name, the local name of the predicate behind it - the same
     *               vocabulary {@code store_check} and {@link StaleTranslationHint} name fields in
     * @param before the entries the field held before the write, never {@code null}
     * @param after  the entries it holds after it, never {@code null}
     * @return the diff line, or an empty string if nothing changed
     */
    static String listFieldDiff(final String field, final Collection<String> before,
            final Collection<String> after) {
        Objects.requireNonNull(field, "field");
        Objects.requireNonNull(before, "before");
        Objects.requireNonNull(after, "after");
        final Set<String> previous = new LinkedHashSet<>(before);
        final Set<String> current = new LinkedHashSet<>(after);
        final List<String> removed = previous.stream().filter(entry -> !current.contains(entry)).toList();
        final List<String> added = current.stream().filter(entry -> !previous.contains(entry)).toList();
        if (removed.isEmpty() && added.isEmpty()) {
            return "";
        }
        final List<String> parts = new ArrayList<>();
        if (!removed.isEmpty()) {
            parts.add("removed " + String.join(", ", removed));
        }
        if (!added.isEmpty()) {
            parts.add("added " + String.join(", ", added));
        }
        return field + ": " + String.join(", ", parts);
    }
}
