// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package io.kogn.resourceengine.dataset.adapter.mcp;

import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import org.springframework.ai.mcp.annotation.McpTool;
import org.springframework.ai.mcp.annotation.McpToolParam;
import org.springframework.ai.mcp.annotation.context.McpSyncRequestContext;

import io.modelcontextprotocol.common.McpTransportContext;

import io.kogn.resourceengine.mcpsupport.DatasetResolver;
import io.kogn.resourceengine.kernel.DatasetKey;
import io.kogn.resourceengine.mcpsupport.ResolvedDataset;
import io.kogn.resourceengine.mcpsupport.StaleTranslationHint;
import io.kogn.resourceengine.mcpsupport.WriteResponse;
import io.kogn.resourceengine.mcpsupport.ToolParameterDescriptions;
import io.kogn.resourceengine.dataset.application.port.in.AdoptDataset;
import io.kogn.resourceengine.dataset.application.port.in.AttachAnchor;
import io.kogn.resourceengine.dataset.application.port.in.DeleteDataset;
import io.kogn.resourceengine.dataset.application.port.in.ListAdoptableDatasets;
import io.kogn.resourceengine.dataset.application.port.in.ListDatasets;
import io.kogn.resourceengine.dataset.application.port.in.RegisterDataset;
import io.kogn.resourceengine.dataset.application.port.in.RenameDataset;
import io.kogn.resourceengine.dataset.application.port.in.ResolveDataset;
import io.kogn.resourceengine.dataset.application.port.in.UpdateDataset;
import io.kogn.resourceengine.dataset.domain.Anchor;
import io.kogn.resourceengine.dataset.domain.AnchorType;
import io.kogn.resourceengine.dataset.domain.Dataset;

/**
 * Driving (in) adapter of the dataset component: exposes the dataset registry use cases as MCP
 * tools ({@code dataset_add}, {@code dataset_adopt}, {@code dataset_attach_anchor},
 * {@code dataset_rename}, {@code dataset_update}, {@code dataset_delete}, {@code dataset_list}) and
 * delegates each tool call to the corresponding in-port.
 *
 * <p>This adapter belongs to the dataset hexagon (symmetric to the out-adapter
 * {@code resource-engine-dataset-adapter-kogniordf}). Tools are declared Spring-AI-style via
 * {@link McpTool}/{@link McpToolParam} on plain methods - the tool name, description and JSON
 * input schema are derived from the annotations and method signature, not hand-written. This
 * adapter does <strong>not</strong> bootstrap an MCP server or wire any transport; that remains
 * the concern of the composition root (arknet-app).</p>
 *
 * <p><strong>No business code, unlike every other model bounded context.</strong> {@code BC-1},
 * {@code REQ-1}, {@code TERM-1} and {@code UC-1} are short, typeable, ratable addresses that work
 * precisely because they only ever have to be unique <em>inside</em> one dataset - an
 * agent guessing a nearby number can only ever land on a resource of the very dataset it is
 * already working in. A dataset identity has no such boundary: it is the boundary. A short,
 * guessable {@code PRJ-1}-style code shared across every dataset on the machine would invite a
 * language model that mistypes or extrapolates one digit to silently address a <em>different</em>
 * dataset's data - exactly the cross-dataset bleed the anchor model exists to close. Datasets are
 * therefore addressed only by the {@link Anchor}s a client actually presented and registered
 * (never by a short code a human could mistype into someone else's dataset), and rendered with
 * their full opaque {@link io.kogn.resourceengine.kernel.DatasetKey} so a later surface without an
 * anchor of its own (a web UI without a client working directory of its own) still has a stable,
 * tool-addressable value to hold onto. {@link #adopt} and {@link #delete} are the two tools that
 * take such a value - a dataset id, respectively a full id or a label - because what they act on is
 * not the dataset the caller's anchor resolves to: an unclaimed dataset, respectively any dataset
 * but the caller's own. Neither accepts a short code.</p>
 *
 * <p><strong>No {@link DatasetResolver} here, on purpose.</strong> Every other bounded context's
 * MCP adapter turns the caller's anchor into a {@code DatasetKey} through {@link DatasetResolver},
 * whose composition-root implementation answers by consulting <em>this</em> component's registry.
 * That is the reason this adapter cannot use it: the component answering the routing question
 * cannot itself sit behind an answer to it. It therefore imports {@link DatasetResolver} only for
 * its {@link DatasetResolver#ANCHOR_KEY} constant - the key under which the calling client's anchor
 * travels in the MCP transport context - and never calls {@link DatasetResolver#resolve(String)}.
 * The raw value read under that key is wrapped directly as an {@link Anchor} and looked up here.</p>
 *
 * <p><strong>No default, no fallback.</strong> A call whose transport context
 * carries no anchor, and which was not given an explicit anchor parameter either, is a caller error
 * - never a silent fallback to some server-side working directory. Such a call would have no way to
 * know which dataset it belongs to, and inventing an answer is precisely the failure mode this
 * bounded context exists to close off. {@link #add}, {@link #adopt}, {@link #attachAnchor} and
 * {@link #rename} all throw {@link IllegalArgumentException} in that situation, rather than
 * guessing.</p>
 *
 * <p><strong>{@link #adopt} exists because the server cannot repair the past on its own.</strong>
 * Datasets written before the registered-anchor model sit under ids derived from a directory name
 * ({@code slug(basename(git-common-dir))}), and that derivation is not invertible: the server
 * cannot know which directory the dataset {@code arknet} once meant, and guessing is the thing
 * registered anchors remove. Only the person at the keyboard knows, so adoption is a tool rather than a
 * migration that runs at startup - the anchor arrives from the calling client as it always does,
 * and the dataset is named explicitly. {@link #list} renders the adoptable datasets alongside the
 * registered datasets so that name never has to be guessed either.</p>
 *
 * <p><strong>Both anchor paths open to every tool.</strong> This is not a
 * relaxation of the paragraph above - a missing anchor is still a hard error - but the anchor
 * model is explicit that the transport-context path and the explicit-parameter path "are both open to
 * every MCP client", not just to one tool. {@link #add} has always accepted an explicit first
 * anchor via its {@code anchor} parameter. {@link #attachAnchor} and {@link #rename} resolve a
 * second dataset identity beyond their own primary parameter - the caller's <em>own</em> dataset,
 * the one a new anchor is attached to or whose label changes - and for that reason accept the same
 * explicit path under a distinct name, {@code callerAnchor}, so it is never confused with the
 * primary anchor parameter those two tools already carry ({@code anchor} on
 * {@link #attachAnchor}). A client without transport-context control can therefore reach all three
 * writing tools by passing an explicit anchor every time, never just the first one.</p>
 *
 * <p><strong>What a writing answer says (kogn-io/arknet#597/#598).</strong> Every writing tool
 * closes its answer with {@code dataset: <name>} - naming the dataset the call actually
 * registered, adopted or changed, not necessarily the session's own anchor dataset, since a
 * caller of {@link #attachAnchor}/{@link #rename}/{@link #update} may not yet know what it is
 * called. Rendered from the very {@link Dataset} the in-port already returned - this hexagon has
 * no {@link DatasetResolver} of its own to build a {@link ResolvedDataset} from (see above), and
 * none is needed: the returned {@link Dataset} already carries everything {@link ResolvedDataset}
 * does (id, label, default language, maintained-language set). {@link #update} additionally
 * prefixes its answer with a diff line whenever the maintained-language set came out holding
 * something else than it held before, e.g. {@code maintainedLanguage: removed de, added fr} - the
 * one wholesale list field this hexagon has. All three tools that mint or reuse an identity
 * ({@link #add}, {@link #adopt}, {@link #attachAnchor}) and {@link #rename}/{@link #update} render
 * it through {@link WriteResponse#withDataset}; {@link #list} is read-only and carries no dataset
 * line.</p>
 *
 * <p><strong>{@link #delete} is the one writing tool that does not act on the caller's own
 * dataset.</strong> It takes the dataset to delete as an explicit {@code dataset} parameter (id or
 * label, as {@link #list} renders them), and the caller's own anchor reaches the in-port only so
 * that deleting the caller's own dataset can be refused - never to choose the target. Both anchors
 * a call can carry count: the header and the optional {@code datasetAnchor}; the dataset either
 * resolves to is refused. A call with neither is not refused: it has no dataset to protect. Its answer
 * closes with the deleted dataset's name, the dataset the call actually hit. A value that names no
 * registered dataset but an unregistered one removes that one; the answer then says no
 * registry entry existed and carries no dataset line.</p>
 */
public final class DatasetMcpTools {

    /**
     * The model name of the list field {@code dataset_update}'s {@code languages} replaces - the
     * local name of {@code arkprj:maintainedLanguage}, the same vocabulary {@code store_check}
     * names fields in. Used only for the diff line's own label; the field's actual state is read
     * straight off {@link Dataset#maintainedLanguages()} before and after the write.
     */
    private static final String MAINTAINED_LANGUAGE_FIELD = "maintainedLanguage";

    /**
     * Used by {@link #add} only: at this call site, no dataset has been registered yet, so the
     * remedy is to supply {@code dataset_add}'s own {@code anchor} parameter instead of relying on
     * the transport context.
     */
    private static final String NO_CONTEXT_ANCHOR_MESSAGE_ADD =
            "No anchor available: the calling client's transport supplied no origin directory, so "
                    + "the dataset this call belongs to cannot be determined. There is no default and no "
                    + "fallback to a server-side working directory. dataset_add also accepts an explicit "
                    + "'anchor' parameter for clients that cannot supply an origin directory via their "
                    + "transport context - pass that instead.";

    /**
     * Used by {@link #attachAnchor} and {@link #rename} only: both already presuppose a registered
     * dataset, so the remedy is never "register with dataset_add" - it is their own
     * {@code callerAnchor} parameter, which names an anchor already registered for the caller's
     * dataset.
     */
    private static final String NO_CONTEXT_ANCHOR_MESSAGE_CALLER =
            "No anchor available: the calling client's transport supplied no origin directory, and "
                    + "no explicit 'callerAnchor' parameter was given either, so the dataset this call "
                    + "belongs to cannot be determined. There is no default and no fallback to a "
                    + "server-side working directory. Pass the 'callerAnchor' parameter with an anchor "
                    + "already registered for this dataset instead, for clients that cannot supply an "
                    + "origin directory via their transport context.";

    /**
     * Used by {@link #adopt} only: like {@link #add} the caller owns no registered anchor yet, but
     * the remedy names {@code dataset_adopt}'s own {@code anchor} parameter rather than
     * {@code dataset_add}'s - sending it to the wrong tool would create a second, empty dataset
     * beside the data it is trying to reach.
     */
    private static final String NO_CONTEXT_ANCHOR_MESSAGE_ADOPT =
            "No anchor available: the calling client's transport supplied no anchor, so the anchor "
                    + "to adopt the dataset under cannot be determined. There is no default "
                    + "and no fallback to a server-side working directory. dataset_adopt also accepts "
                    + "an explicit 'anchor' parameter for clients that cannot supply one via their "
                    + "transport context - pass that instead.";

    /**
     * Shared by {@code dataset_add} and {@code dataset_update}. States what the default language
     * is <em>for</em> - both halves of it, since issue #258 made it the write-time fallback too -
     * and, since kogn-io/arknet#412, what it is not: a statement about which languages the dataset
     * keeps. Only the tool schema reliably reaches an agent, so the distinction has to be here and
     * not only in the documentation.
     */
    private static final String DEFAULT_LANGUAGE_DESCRIPTION =
            "The dataset's default display/write language, as a BCP-47 tag (e.g. 'de'). It is a "
                    + "FALLBACK, not a commitment: a call that names no language of its own is written "
                    + "under it, and a read without an explicit displayLocale prefers it. It says "
                    + "nothing about which languages the dataset keeps its model in - that is the "
                    + "'languages' parameter.";

    /** Shared by {@code dataset_add} and {@code dataset_update}; the two differ only in their tri-state. */
    private static final String LANGUAGES_DESCRIPTION =
            "The set of languages this dataset undertakes to maintain its model in, as BCP-47 tags "
                    + "(e.g. ['de','en']). A COMMITMENT, unlike defaultLanguage: it is the target state "
                    + "a completeness check compares the store against, so a field carrying only some of these "
                    + "languages can be reported as incomplete at all. If the set is non-empty, "
                    + "defaultLanguage has to be one of its members - the call is refused otherwise.";

    /**
     * The stale-translation signal, announced on every update tool that writes a multilingual
     * field (kogn-io/arknet#474). It belongs in the tool description rather than only in the docs:
     * the writing agent reads the tool schema and nothing else, and a signal it does not expect is
     * a signal it does not act on.
     */
    private static final String STALE_TRANSLATION_NOTE = " If the dataset maintains several languages,"
            + " the answer names the fields that still carry a maintained language this call did not"
            + " write; repeat the call under each of those languages to keep the translations in step."
            + " A field that did not carry the written language yet is being translated, not corrected,"
            + " and is not reported.";

    private static final String DESCRIPTION_FIELD = "description";

    /**
     * The multilingual fields {@code dataset_update} can write, as {@code FieldLanguageLookup} keys - the
     * local names of the predicates behind them, or of the edge owning a child resource's text.
     * {@code arknet-architecture-tests} reads this list reflectively and holds it against the
     * {@code sh:uniqueLang} properties the shipped shapes declare for this resource, so a typo or
     * a renamed predicate fails a build instead of silently muting the signal for that field.
     */
    private static final List<String> MULTILINGUAL_FIELDS = List.of(DESCRIPTION_FIELD);

    private final RegisterDataset registerDataset;
    private final AdoptDataset adoptDataset;
    private final AttachAnchor attachAnchor;
    private final RenameDataset renameDataset;
    private final UpdateDataset updateDataset;
    private final DeleteDataset deleteDataset;
    private final ListDatasets listDatasets;
    private final ListAdoptableDatasets listAdoptableDatasets;
    private final ResolveDataset resolveDataset;
    private final StaleTranslationHint staleTranslations;

    /**
     * Creates the adapter with its nine driving in-ports.
     *
     * @param registerDataset       in-port backing {@code dataset_add}
     * @param adoptDataset          in-port backing {@code dataset_adopt}
     * @param attachAnchor          in-port backing {@code dataset_attach_anchor}
     * @param renameDataset         in-port backing {@code dataset_rename}
     * @param updateDataset         in-port backing {@code dataset_update}
     * @param deleteDataset         in-port backing {@code dataset_delete}
     * @param listDatasets          in-port backing {@code dataset_list}
     * @param listAdoptableDatasets in-port backing {@code dataset_list}'s second section
     * @param resolveDataset        in-port used to resolve the caller's own dataset from its context
     *                              anchor, so {@code dataset_attach_anchor}, {@code dataset_rename}
     *                              and {@code dataset_update} never need a dataset identity as a
     *                              caller-facing parameter
     * @param staleTranslations     renders {@code dataset_update}'s stale-translation signal
     *                              (kogn-io/arknet#474)
     */
    public DatasetMcpTools(
            final RegisterDataset registerDataset,
            final AdoptDataset adoptDataset,
            final AttachAnchor attachAnchor,
            final RenameDataset renameDataset,
            final UpdateDataset updateDataset,
            final DeleteDataset deleteDataset,
            final ListDatasets listDatasets,
            final ListAdoptableDatasets listAdoptableDatasets,
            final ResolveDataset resolveDataset,
            final StaleTranslationHint staleTranslations) {
        this.registerDataset = Objects.requireNonNull(registerDataset, "registerDataset");
        this.adoptDataset = Objects.requireNonNull(adoptDataset, "adoptDataset");
        this.attachAnchor = Objects.requireNonNull(attachAnchor, "attachAnchor");
        this.renameDataset = Objects.requireNonNull(renameDataset, "renameDataset");
        this.updateDataset = Objects.requireNonNull(updateDataset, "updateDataset");
        this.deleteDataset = Objects.requireNonNull(deleteDataset, "deleteDataset");
        this.listDatasets = Objects.requireNonNull(listDatasets, "listDatasets");
        this.listAdoptableDatasets = Objects.requireNonNull(listAdoptableDatasets, "listAdoptableDatasets");
        this.resolveDataset = Objects.requireNonNull(resolveDataset, "resolveDataset");
        this.staleTranslations = Objects.requireNonNull(staleTranslations, "staleTranslations");
    }

    /**
     * Extracts the calling client's origin directory from the per-call transport context.
     * Null-tolerant on every hop: a call without a context, without a transport context, or
     * without the key resolves to {@code null}. Unlike every other bounded context's adapter,
     * this value is never handed to a {@link DatasetResolver} - see the class Javadoc.
     */
    private static String contextAnchor(final McpSyncRequestContext context) {
        if (context == null) {
            return null;
        }
        final McpTransportContext transport = context.transportContext();
        final Object dir = transport == null ? null : transport.get(DatasetResolver.ANCHOR_KEY);
        return dir == null ? null : dir.toString();
    }

    /**
     * Resolves the calling client's own anchor from its transport context, as a {@link
     * AnchorType#PATH} anchor - never invented, never defaulted.
     *
     * @param noAnchorMessage call-site-specific remedy, since the right advice differs between
     *                        {@link #add} (register via its own {@code anchor} parameter) and
     *                        {@link #attachAnchor}/{@link #rename} (resolve the caller via their
     *                        {@code callerAnchor} parameter)
     * @throws IllegalArgumentException if the context carried no origin directory
     */
    private static Anchor requireContextAnchor(final McpSyncRequestContext context, final String noAnchorMessage) {
        final String origin = contextAnchor(context);
        if (origin == null || origin.isBlank()) {
            throw new IllegalArgumentException(noAnchorMessage);
        }
        return new Anchor(origin, AnchorType.PATH);
    }

    /**
     * Resolves the dataset the current call comes from: the explicit {@code callerAnchor}
     * parameter if the caller supplied one, otherwise the transport context's origin-directory
     * anchor (both paths are open to every MCP client, not only to
     * {@link #add}). Shared by {@link #attachAnchor} and {@link #rename}, the two tools that need
     * to know which dataset the call itself belongs to before they can act on it.
     *
     * <p><strong>There is deliberately no {@code callerAnchorType} parameter</strong>, unlike
     * {@link #add}'s {@code anchor}/{@code anchorType} pair. The difference is what happens to the
     * anchor: {@link #add} <em>persists</em> the anchor it is given, so the type it carries is
     * stored and has to come from the caller. A caller anchor is only ever <em>looked up</em> and
     * never written, and lookup resolves on the anchor's value alone - the storage identity is a
     * digest over the value ({@code RegistrationGraphs}) and {@link Anchor} compares on the value for
     * exactly that reason. A type parameter here would therefore change no outcome whatsoever
     * while implying to a language model reading the tool schema that the caller has to get the
     * type right for the lookup to hit, which is the very misconception the value-only anchor
     * identity removes. The {@link AnchorType#PATH} below is an arbitrary, unused placeholder that
     * the {@link Anchor} constructor requires.</p>
     *
     * @throws IllegalArgumentException if neither an explicit {@code callerAnchor} nor a context
     *                                   anchor was available
     */
    private Dataset resolveCaller(final McpSyncRequestContext context, final String callerAnchor) {
        final Anchor callerHandle = isBlank(callerAnchor)
                ? requireContextAnchor(context, NO_CONTEXT_ANCHOR_MESSAGE_CALLER)
                : new Anchor(callerAnchor, AnchorType.PATH);
        return resolveDataset.resolve(callerHandle);
    }

    // --- Tools: Spring-AI-style, delegate to the in-ports ----------------------

    @McpTool(name = "dataset_add", description = "Register a new dataset. The calling client's "
            + "origin directory becomes the dataset's first anchor; every later call from that "
            + "directory resolves to this dataset.")
    public String add(
            final McpSyncRequestContext context,
            @McpToolParam(description = "The dataset's human-readable name, unique across all datasets.")
            final String label,
            @McpToolParam(description = "Optional explicit first anchor, used INSTEAD of the calling "
                    + "client's origin directory. Only needed for a client that cannot supply an origin "
                    + "directory via its transport context - most callers should omit this and "
                    + "let their calling directory become the anchor.", required = false)
            final String anchor,
            @McpToolParam(description = "Type of the explicit 'anchor' parameter above: 'path', 'url' "
                    + "or 'uuid'. Defaults to 'path'. Ignored when 'anchor' is omitted.", required = false)
            final String anchorType,
            @McpToolParam(description = "Optional free-text description of the dataset (issue #110). May be "
                    + "written in several languages over time via dataset_update - each call replaces only "
                    + "the variant carrying the same 'language' tag.", required = false)
            final String description,
            @McpToolParam(description = "Optional: BCP-47 language tag (e.g. 'de') the 'description' is "
                    + "written in, or omitted for a plain, untagged literal. Ignored if 'description' is "
                    + "omitted.", required = false)
            final String language,
            @McpToolParam(description = DEFAULT_LANGUAGE_DESCRIPTION, required = false)
            final String defaultLanguage,
            @McpToolParam(description = LANGUAGES_DESCRIPTION + " Omit it to declare no set at all, "
                    + "which is how every dataset behaved before this parameter existed.", required = false)
            final List<String> languages) {
        final Anchor resolvedAnchor = isBlank(anchor)
                ? requireContextAnchor(context, NO_CONTEXT_ANCHOR_MESSAGE_ADD)
                : new Anchor(anchor, parseAnchorType(anchorType));
        final Dataset created = registerDataset.register(label, resolvedAnchor, blankToNull(description),
                blankToNull(language), blankToNull(defaultLanguage), languages);
        return WriteResponse.withDataset(format(created), toResolvedDataset(created));
    }

    @McpTool(name = "dataset_attach_anchor", description = "Attach a further anchor to the dataset "
            + "the call comes from. Use this when the same dataset is worked on from a second "
            + "directory (a git worktree, another checkout, another IDE workspace).")
    public String attachAnchor(
            final McpSyncRequestContext context,
            @McpToolParam(description = "The NEW anchor to attach to the caller's own dataset - not "
                    + "the calling directory itself, and not the 'callerAnchor' parameter below. This is "
                    + "the anchor being added to whichever dataset the call belongs to.")
            final String anchor,
            @McpToolParam(description = "Type of the 'anchor' parameter above: 'path', 'url' or "
                    + "'uuid'. Defaults to 'path'.", required = false)
            final String anchorType,
            @McpToolParam(description = "Optional anchor ALREADY REGISTERED for the caller's own "
                    + "dataset, used INSTEAD of the calling client's transport context to find which "
                    + "dataset the new anchor above is attached to. Only needed for a client that cannot "
                    + "supply an origin directory via its transport context; most callers should "
                    + "omit this and let their calling directory identify the dataset. Not the anchor "
                    + "being attached - that is the 'anchor' parameter above. No type is needed: a "
                    + "caller anchor is only looked up, and lookup matches on its value alone.",
                    required = false)
            final String callerAnchor) {
        final Dataset caller = resolveCaller(context, callerAnchor);
        final Dataset updated = attachAnchor.attach(caller.id(), new Anchor(anchor, parseAnchorType(anchorType)));
        return WriteResponse.withDataset(format(updated), toResolvedDataset(updated));
    }

    @McpTool(name = "dataset_rename", description = "Rename the dataset the call comes from. The "
            + "dataset's identity and its anchors are unaffected - only its human-readable label "
            + "changes.")
    public String rename(
            final McpSyncRequestContext context,
            @McpToolParam(description = "The dataset's new human-readable name, unique across all datasets.")
            final String label,
            @McpToolParam(description = "Optional anchor ALREADY REGISTERED for the caller's own "
                    + "dataset, used INSTEAD of the calling client's transport context to find which "
                    + "dataset to rename. Only needed for a client that cannot supply an origin directory "
                    + "via its transport context; most callers should omit this and let their "
                    + "calling directory identify the dataset. No type is needed: a caller anchor is only "
                    + "looked up, and lookup matches on its value alone.", required = false)
            final String callerAnchor) {
        final Dataset caller = resolveCaller(context, callerAnchor);
        final Dataset updated = renameDataset.rename(caller.id(), label);
        return WriteResponse.withDataset(format(updated), toResolvedDataset(updated));
    }

    @McpTool(name = "dataset_update", description = "Correct the dataset the call comes from: its "
            + "optional description, its default display language and/or the set of languages it "
            + "maintains. Every argument is optional - an omitted one leaves that field unchanged; "
            + "'languages' is the one argument whose EMPTY list is a change rather than an omission, "
            + "removing the declared set. Unlike dataset_rename, this never touches the dataset's label "
            + "or anchors. A default language and a maintained set cannot contradict each other: if the "
            + "resulting set is non-empty, the resulting default language has to be one of its members, "
            + "and a call that would break that is refused whichever of the two it moves."
            + STALE_TRANSLATION_NOTE)
    public String update(
            final McpSyncRequestContext context,
            @McpToolParam(description = "New description (optional, unchanged if omitted). Replaces only "
                    + "the variant carrying the same 'language' tag as this call - a description written in "
                    + "another language survives untouched.", required = false)
            final String description,
            @McpToolParam(description = "Optional: BCP-47 language tag (e.g. 'de') the new 'description' "
                    + "is written in, or omitted for a plain, untagged literal. Ignored if 'description' is "
                    + "omitted.", required = false)
            final String language,
            @McpToolParam(description = "New default display/write language, as a BCP-47 tag (e.g. 'de') "
                    + "(optional, unchanged if omitted). " + DEFAULT_LANGUAGE_DESCRIPTION, required = false)
            final String defaultLanguage,
            @McpToolParam(description = LANGUAGES_DESCRIPTION + " Passing a list replaces the current "
                    + "set wholesale, passing an EMPTY list removes it, omitting it leaves it "
                    + "untouched.", required = false)
            final List<String> languages,
            @McpToolParam(description = "Optional anchor ALREADY REGISTERED for the caller's own "
                    + "dataset, used INSTEAD of the calling client's transport context to find which "
                    + "dataset to correct. Only needed for a client that cannot supply an origin directory "
                    + "via its transport context; most callers should omit this and let their "
                    + "calling directory identify the dataset. No type is needed: a caller anchor is only "
                    + "looked up, and lookup matches on its value alone.", required = false)
            final String callerAnchor) {
        final Dataset caller = resolveCaller(context, callerAnchor);
        final String staleHint = staleTranslationHint(caller, blankToNull(description), blankToNull(language),
                languages);
        final Dataset updated = updateDataset.update(caller.id(), blankToNull(description), blankToNull(language),
                blankToNull(defaultLanguage), languages);
        final String diff = WriteResponse.listFieldDiff(MAINTAINED_LANGUAGE_FIELD, caller.maintainedLanguages(),
                updated.maintainedLanguages());
        final String body = (diff.isEmpty() ? "" : diff + "\n") + format(updated) + staleHint;
        return WriteResponse.withDataset(body, toResolvedDataset(updated));
    }

    @McpTool(name = "dataset_adopt", description = "Register an EXISTING, unregistered dataset as the one "
            + "this call comes from - for data written before datasets were registered, or for a dataset "
            + "restored from a backup. The calling client's anchor becomes the dataset's first "
            + "anchor; the dataset keeps its identity and all its data. Use dataset_list to see "
            + "which datasets are available for adoption. For a new, empty dataset use dataset_add.")
    public String adopt(
            final McpSyncRequestContext context,
            @McpToolParam(description = "Identity of the existing dataset to adopt, exactly as "
                    + "dataset_list reports it under 'unregistered datasets' (e.g. 'arknet'). It "
                    + "becomes this dataset's identity unchanged - nothing is renamed or migrated.")
            final String datasetId,
            @McpToolParam(description = "The dataset's human-readable name, unique across all datasets.")
            final String label,
            @McpToolParam(description = "Optional explicit anchor to adopt the dataset under, used "
                    + "INSTEAD of the calling client's own anchor. Only needed for a client that cannot "
                    + "supply an anchor via its transport context - most callers should omit this and "
                    + "let their calling directory become the anchor.", required = false)
            final String anchor,
            @McpToolParam(description = "Type of the explicit 'anchor' parameter above: 'path', 'url' "
                    + "or 'uuid'. Defaults to 'path'. Ignored when 'anchor' is omitted.", required = false)
            final String anchorType) {
        final Anchor resolvedAnchor = isBlank(anchor)
                ? requireContextAnchor(context, NO_CONTEXT_ANCHOR_MESSAGE_ADOPT)
                : new Anchor(anchor, parseAnchorType(anchorType));
        final Dataset adopted = adoptDataset.adopt(new DatasetKey(datasetId), label, resolvedAnchor);
        return WriteResponse.withDataset(format(adopted), toResolvedDataset(adopted));
    }

    @McpTool(name = "dataset_delete", description = "Delete a registered dataset completely: its "
            + "registry entry, all its anchors and every resource in it with their "
            + "version history. Name the dataset explicitly by "
            + "its id or label as dataset_list shows them; the dataset the call itself comes from cannot "
            + "be deleted. The id of an unregistered dataset from dataset_list's second section is "
            + "accepted too and removes just that dataset, e.g. one left behind by a failed deletion. "
            + "A dataset, registered or not, that still holds model resources or version history is only "
            + "deleted with confirm=true - without it, the call is refused and names how many "
            + "resources of which type and how many history entries would be lost. This cannot be undone.")
    public String delete(
            final McpSyncRequestContext context,
            @McpToolParam(description = "The dataset to delete: its id or its label, exactly as "
                    + "dataset_list shows them, or the id of an unregistered dataset. Never the "
                    + "calling dataset itself.")
            final String dataset,
            @McpToolParam(description = "Set to true to delete a dataset, registered or not, that still holds "
                    + "model resources or version history, after a call without it has named what "
                    + "would be lost. Omitted or false: such a dataset is not deleted. One without "
                    + "either needs no confirmation.", required = false)
            final Boolean confirm,
            // Deliberately not ToolParameterDescriptions' shared datasetAnchor text: here the anchor
            // never selects the target, it only shields the session's own dataset from deletion.
            @McpToolParam(description = "Optional: dataset anchor of the calling session. Not the "
                    + "dataset to delete - it only protects the dataset this session works in from "
                    + "being deleted. Omit unless your client cannot send the request header.",
                    required = false)
            final String datasetAnchor) {
        // Both anchors a call can carry name a dataset the session may be working in - the header
        // and the datasetAnchor override - so both go to the own-dataset guard; guarding only one
        // would let the other one delete the dataset the session works in.
        final List<Anchor> callerAnchors = Stream.of(contextAnchor(context), datasetAnchor)
                .filter(value -> !isBlank(value))
                .map(value -> new Anchor(value, AnchorType.PATH))
                .distinct()
                .toList();
        final DeleteDataset.Deletion deletion =
                deleteDataset.delete(dataset, callerAnchors, Boolean.TRUE.equals(confirm));
        final String removed = describeRemoved(deletion);
        final Dataset deleted = deletion.registration();
        if (deleted == null) {
            // No registry entry existed, so there is no dataset to name: the answer carries no
            // dataset line, and says so.
            return "Deleted the unregistered dataset %s (no registry entry existed). %s"
                    .formatted(deletion.datasetKey().value(), removed);
        }
        final String body = "Deleted dataset %s (id: %s) with its anchors and its model. %s"
                .formatted(deleted.label(), deleted.id().value(), removed);
        return WriteResponse.withDataset(body, toResolvedDataset(deleted));
    }

    /**
     * What went with the dataset, as it was found when counted - concurrent writers of other
     * contexts are not held back, so this never claims the dataset was empty at the moment of
     * removal.
     */
    private static String describeRemoved(final DeleteDataset.Deletion deletion) {
        final Stream<String> resources = deletion.removedResources().entrySet().stream()
                .map(entry -> entry.getValue() + " " + entry.getKey());
        final long removed = deletion.removedHistoryEntries();
        final Stream<String> history = removed > 0
                ? Stream.of(removed == 1 ? "1 history entry" : removed + " history entries")
                : Stream.empty();
        final String found = Stream.concat(resources, history).collect(Collectors.joining(", "));
        return found.isEmpty()
                ? "It held no model resources and no history entries when counted."
                : "Removed with it, as counted: " + found + ".";
    }

    @McpTool(name = "dataset_list", description = "List all registered datasets, and any "
            + "unregistered datasets in the store (adoptable with dataset_adopt, or removable by "
            + "passing the id to dataset_delete).",
            annotations = @McpTool.McpAnnotations(readOnlyHint = true))
    public String list() {
        final List<Dataset> all = listDatasets.list();
        final List<DatasetKey> adoptable = listAdoptableDatasets.adoptable();
        final String datasets = all.isEmpty()
                ? "(no datasets)"
                : all.stream().map(DatasetMcpTools::format).collect(Collectors.joining("\n"));
        if (adoptable.isEmpty()) {
            return datasets;
        }
        // Rendered here rather than as a tool of its own: a caller asking what exists should not
        // have to know that "registered" and "present in the store" can differ before it can find
        // out that they do. The section disappears once everything is adopted.
        return datasets + "\n\n# Unregistered datasets (adoptable with dataset_adopt, removable with "
                + "dataset_delete)\n"
                + adoptable.stream().map(DatasetKey::value).collect(Collectors.joining("\n"));
    }

    /**
     * Renders a dataset as its label, every anchor it is reachable by (value first, type as a
     * trailing annotation, e.g. {@code /home/f/DEV/arknet (path)}), its opaque identity, and its
     * description, default language and maintained language set if any of them is set - the
     * identity is not a caller-facing tool parameter anywhere in this adapter, but a later surface
     * without an anchor of its own needs a stable value to address a dataset by.
     *
     * <p><strong>The type trails the value on purpose (issue #386).</strong> Every tool's
     * {@code datasetAnchor} parameter (and {@code callerAnchor} above) matches on
     * {@link Anchor#value()} alone - the type is a display annotation, never part of the lookup
     * key ({@code Anchor#equals}). A {@code type:value} rendering put the
     * type where it looked like part of the copyable value, so pasting a listed anchor straight
     * into {@code datasetAnchor} silently sent the type along and failed to resolve. Rendering
     * the value first and the type in trailing parentheses keeps the anchor typed for a human
     * reader while making the copyable substring exactly what {@code datasetAnchor} expects - no
     * parsing is added anywhere to strip a prefix, which would have made the server start
     * interpreting anchor values, precisely what the anchor model rules out.</p>
     */
    private static String format(final Dataset dataset) {
        final String anchors = dataset.anchors().stream()
                .map(DatasetMcpTools::formatAnchor)
                .collect(Collectors.joining(", "));
        final StringBuilder rendered = new StringBuilder(
                "%s [%s] (id: %s)".formatted(dataset.label(), anchors, dataset.id().value()));
        if (dataset.description() != null) {
            rendered.append(" - ").append(dataset.description());
        }
        if (dataset.defaultLanguage() != null) {
            rendered.append(" [defaultLanguage: ").append(dataset.defaultLanguage()).append(']');
        }
        if (!dataset.maintainedLanguages().isEmpty()) {
            rendered.append(" [languages: ").append(String.join(", ", dataset.maintainedLanguages()))
                    .append(']');
        }
        return rendered.toString();
    }

    /**
     * Builds the {@link ResolvedDataset} a writing tool's {@code dataset: <name>} trailer is
     * rendered from, straight off the {@link Dataset} the in-port just returned - no store read of
     * its own and no {@link DatasetResolver} involved (see the class Javadoc). {@code label} rides
     * along unconditionally: unlike a resolution built from an anchor lookup elsewhere in the
     * codebase, this one is always built from a {@link Dataset} that just proved it has one.
     */
    private static ResolvedDataset toResolvedDataset(final Dataset dataset) {
        return new ResolvedDataset(dataset.id(), dataset.defaultLanguage(), dataset.maintainedLanguages(),
                dataset.label());
    }

    private static String formatAnchor(final Anchor anchor) {
        return anchor.value() + " (" + anchor.type().name().toLowerCase(Locale.ROOT) + ")";
    }

    private static AnchorType parseAnchorType(final String anchorType) {
        if (isBlank(anchorType)) {
            return AnchorType.PATH;
        }
        try {
            return AnchorType.valueOf(anchorType.trim().toUpperCase(Locale.ROOT));
        } catch (final IllegalArgumentException e) {
            throw new IllegalArgumentException("Unknown anchor type '" + anchorType
                    + "': expected one of 'path', 'url', 'uuid'.", e);
        }
    }

    private static boolean isBlank(final String value) {
        return value == null || value.isBlank();
    }

    private static String blankToNull(final String value) {
        return isBlank(value) ? null : value;
    }

    /**
     * The stale-translation signal for a {@code dataset_update} (kogn-io/arknet#474): whether the
     * description this call corrected still carries a maintained language it did not write.
     *
     * <p>Two things are unlike every other bounded context's version of this. The record read is
     * the dataset's <em>registry</em> record, which lives in the reserved registry dataset rather
     * than in the dataset itself (see {@link StaleTranslationHint#forDatasetRegistration}). And an
     * omitted {@code language} means an untagged write here, not a fall back to the dataset's
     * default the way every model-writing tool resolves it - so such a call names no language and
     * gets no signal, which is exactly what an untagged literal deserves.</p>
     *
     * <p>Asked before the write and appended after it, because only the state before tells a
     * correction from a translation (see {@link StaleTranslationHint}). The language set compared
     * against is nevertheless the one this very call leaves in force, because that is the only
     * promise a reader can act on - read off {@link Dataset#maintainedLanguagesAfter}, the same
     * call {@code DatasetService#update} checks its own invariant against, so the two cannot drift
     * apart into two spellings of one rule.</p>
     */
    private String staleTranslationHint(final Dataset caller, final String description, final String language,
            final List<String> languages) {
        if (description == null) {
            return "";
        }
        final List<String> languagesInForce =
                Dataset.maintainedLanguagesAfter(caller.maintainedLanguages(), languages);
        return staleTranslations.forDatasetRegistration(caller.label(), language, languagesInForce,
                MULTILINGUAL_FIELDS);
    }

}
