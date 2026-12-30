// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package io.kogn.resourceengine.mcpsupport;

import java.util.List;
import java.util.Objects;

import io.kogn.resourceengine.kernel.DatasetKey;

/**
 * The result of resolving a client-supplied anchor (see {@link DatasetResolver}): the
 * {@link DatasetKey} a tool call routes to, together with that dataset's default display
 * language, if it has one.
 *
 * <p>Bundled into one result rather than two separate lookups because both values come from the
 * very same registry read that {@link DatasetResolver#resolve(String)} already performs on
 * every tool call - a bounded context that needs the default language (today, ubiquitous-language,
 * for picking a term's write/display language when a caller does not state one explicitly) gets it
 * "for free" alongside the routing id, rather than the composition root's dataset component being
 * borrowed a second time just to ask a question the anchor resolution already had the
 * answer to.</p>
 *
 * @param id                  the dataset a tool call routes to, never {@code null}
 * @param defaultLanguage     the dataset's configured default display language, as a BCP-47
 *                            language tag (e.g. {@code "de"}), or {@code null} if the dataset has
 *                            none configured. A <em>fallback</em>: which language a call that
 *                            names none is written and read under
 * @param maintainedLanguages the BCP-47 tags of the languages the dataset undertakes to maintain
 *                            its model in (kogn-io/arknet#412), never {@code null} but empty for a
 *                            dataset that declares no such set. A <em>commitment</em>, and
 *                            therefore the only thing against which a field carrying some
 *                            languages but not others can be called incomplete at all - which is
 *                            why {@code store_check} reads it from here rather than asking the
 *                            dataset component a second time
 * @param label               the registered dataset's human-readable name, or {@code null} if this
 *                            result was built by a call site that has none to give. The third
 *                            answer the very same registry read already holds, carried along for
 *                            the same reason the two language fields are: a writing tool has to
 *                            name the dataset it hit (kogn-io/arknet#597), and asking the dataset
 *                            component a second time would be one more store read per write.
 *                            Read through {@link #displayName()}, never raw
 */
public record ResolvedDataset(DatasetKey id, String defaultLanguage, List<String> maintainedLanguages,
        String label) {

    public ResolvedDataset {
        Objects.requireNonNull(id, "id");
        maintainedLanguages = maintainedLanguages == null ? List.of() : List.copyOf(maintainedLanguages);
    }

    /**
     * Creates a resolution result without the registered name - the shape every call site had
     * before kogn-io/arknet#597 added one, kept as a secondary constructor for the same reason the
     * one below is: a caller that never cared about the name does not have to start passing
     * {@code null}.
     */
    public ResolvedDataset(DatasetKey id, String defaultLanguage, List<String> maintainedLanguages) {
        this(id, defaultLanguage, maintainedLanguages, null);
    }

    /**
     * How this dataset is named back to a caller: its registered label, or its opaque id when no
     * label came along. The fallback is deliberate and lives here rather than at each of the
     * thirteen writing adapters: a response naming no dataset at all would be exactly the blind
     * spot kogn-io/arknet#597 closes, so an unnamed dataset is still named - by the only thing
     * that is always there.
     *
     * @return the dataset's registered label, or its id's value if it carries none; never
     *         {@code null}
     */
    public String displayName() {
        return label == null || label.isBlank() ? id.value() : label;
    }

    /**
     * Resolution result of a dataset that declares no maintained language set - the shape every
     * call site had before kogn-io/arknet#412 added one, kept as a secondary constructor so a
     * caller that only ever cared about the routing id and the fallback language did not have to
     * start passing an empty list.
     */
    public ResolvedDataset(DatasetKey id, String defaultLanguage) {
        this(id, defaultLanguage, List.of(), null);
    }
}
