// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package io.kogn.resourceengine.project.adapter.mcp;

import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import org.springframework.ai.mcp.annotation.McpTool;
import org.springframework.ai.mcp.annotation.McpToolParam;
import org.springframework.ai.mcp.annotation.context.McpSyncRequestContext;

import io.modelcontextprotocol.common.McpTransportContext;

import io.kogn.resourceengine.mcpsupport.ProjectResolver;
import io.kogn.resourceengine.kernel.ProjectId;
import io.kogn.resourceengine.mcpsupport.ResolvedProject;
import io.kogn.resourceengine.mcpsupport.StaleTranslationHint;
import io.kogn.resourceengine.mcpsupport.ToolParameterDescriptions;
import io.kogn.resourceengine.project.application.port.in.AdoptProject;
import io.kogn.resourceengine.project.application.port.in.AttachAnchor;
import io.kogn.resourceengine.project.application.port.in.DeleteProject;
import io.kogn.resourceengine.project.application.port.in.ListAdoptableDatasets;
import io.kogn.resourceengine.project.application.port.in.ListProjects;
import io.kogn.resourceengine.project.application.port.in.RegisterProject;
import io.kogn.resourceengine.project.application.port.in.RenameProject;
import io.kogn.resourceengine.project.application.port.in.ResolveProject;
import io.kogn.resourceengine.project.application.port.in.UpdateProject;
import io.kogn.resourceengine.project.domain.Anchor;
import io.kogn.resourceengine.project.domain.AnchorType;
import io.kogn.resourceengine.project.domain.Project;

/**
 * Driving (in) adapter of the project component: exposes the project-registry use-cases as MCP
 * tools ({@code project_add}, {@code project_adopt}, {@code project_attach_anchor},
 * {@code project_rename}, {@code project_update}, {@code project_delete}, {@code project_list}) and
 * delegates each tool call to the corresponding in-port.
 *
 * <p>This adapter belongs to the project hexagon (symmetric to the out-adapter
 * {@code resource-engine-project-adapter-kogniordf}). Tools are declared Spring-AI-style via
 * {@link McpTool}/{@link McpToolParam} on plain methods - the tool name, description and JSON
 * input schema are derived from the annotations and method signature, not hand-written. This
 * adapter does <strong>not</strong> bootstrap an MCP server or wire any transport; that remains
 * the concern of the composition root (arknet-app).</p>
 *
 * <p><strong>No business code, unlike every other model bounded context.</strong> {@code BC-1},
 * {@code REQ-1}, {@code TERM-1} and {@code UC-1} are short, typeable, ratable addresses that work
 * precisely because they only ever have to be unique <em>inside</em> one project's dataset - an
 * agent guessing a nearby number can only ever land on a resource of the very project it is
 * already working in. A project identity has no such boundary: it is the boundary. A short,
 * guessable {@code PRJ-1}-style code shared across every project on the machine would invite a
 * language model that mistypes or extrapolates one digit to silently address a <em>different</em>
 * project's data - exactly the cross-project bleed the anchor model exists to close. Projects are
 * therefore addressed only by the {@link Anchor}s a client actually presented and registered
 * (never by a short code a human could mistype into someone else's project), and rendered with
 * their full opaque {@link io.kogn.resourceengine.kernel.ProjectId} so a later surface without an
 * anchor of its own (a web UI without a client working directory of its own) still has a stable,
 * tool-addressable value to hold onto. {@link #adopt} and {@link #delete} are the two tools that
 * take such a value - a dataset id, respectively a full id or a label - because what they act on is
 * not the project the caller's anchor resolves to: an unclaimed dataset, respectively any project
 * but the caller's own. Neither accepts a short code.</p>
 *
 * <p><strong>No {@link ProjectResolver} here, on purpose.</strong> Every other bounded context's
 * MCP adapter turns the caller's anchor into a {@code ProjectId} through {@link ProjectResolver},
 * whose composition-root implementation answers by consulting <em>this</em> component's registry.
 * That is the reason this adapter cannot use it: the component answering the routing question
 * cannot itself sit behind an answer to it. It therefore imports {@link ProjectResolver} only for
 * its {@link ProjectResolver#ANCHOR_KEY} constant - the key under which the calling client's anchor
 * travels in the MCP transport context - and never calls {@link ProjectResolver#resolve(String)}.
 * The raw value read under that key is wrapped directly as an {@link Anchor} and looked up here.</p>
 *
 * <p><strong>No default, no fallback.</strong> A call whose transport context
 * carries no anchor, and which was not given an explicit anchor parameter either, is a caller error
 * - never a silent fallback to some server-side working directory. Such a call would have no way to
 * know which project it belongs to, and inventing an answer is precisely the failure mode this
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
 * registered projects so that name never has to be guessed either.</p>
 *
 * <p><strong>Both anchor paths open to every tool.</strong> This is not a
 * relaxation of the paragraph above - a missing anchor is still a hard error - but the anchor
 * model is explicit that the transport-context path and the explicit-parameter path "are both open to
 * every MCP client", not just to one tool. {@link #add} has always accepted an explicit first
 * anchor via its {@code anchor} parameter. {@link #attachAnchor} and {@link #rename} resolve a
 * second project identity beyond their own primary parameter - the caller's <em>own</em> project,
 * the one a new anchor is attached to or whose label changes - and for that reason accept the same
 * explicit path under a distinct name, {@code callerAnchor}, so it is never confused with the
 * primary anchor parameter those two tools already carry ({@code anchor} on
 * {@link #attachAnchor}). A client without transport-context control can therefore reach all three
 * writing tools by passing an explicit anchor every time, never just the first one.</p>
 *
 * <p><strong>What a writing answer says (kogn-io/arknet#597/#598).</strong> Every writing tool
 * closes its answer with {@code project: <name>} - naming the project the call actually
 * registered, adopted or changed, not necessarily the session's own anchor project, since a
 * caller of {@link #attachAnchor}/{@link #rename}/{@link #update} may not yet know what it is
 * called. Rendered from the very {@link Project} the in-port already returned - this hexagon has
 * no {@link ProjectResolver} of its own to build a {@link ResolvedProject} from (see above), and
 * none is needed: the returned {@link Project} already carries everything {@link ResolvedProject}
 * does (id, label, default language, maintained-language set). {@link #update} additionally
 * prefixes its answer with a diff line whenever the maintained-language set came out holding
 * something else than it held before, e.g. {@code maintainedLanguage: removed de, added fr} - the
 * one wholesale list field this hexagon has. All three tools that mint or reuse an identity
 * ({@link #add}, {@link #adopt}, {@link #attachAnchor}) and {@link #rename}/{@link #update} render
 * it through {@link WriteResponse#withProject}; {@link #list} is read-only and carries no project
 * line.</p>
 *
 * <p><strong>{@link #delete} is the one writing tool that does not act on the caller's own
 * project.</strong> It takes the project to delete as an explicit {@code project} parameter (id or
 * label, as {@link #list} renders them), and the caller's own anchor reaches the in-port only so
 * that deleting the caller's own project can be refused - never to choose the target. Both anchors
 * a call can carry count: the header and the optional {@code projectAnchor}; the project either
 * resolves to is refused. A call with neither is not refused: it has no project to protect. Its answer
 * closes with the deleted project's name, the project the call actually hit. A value that names no
 * registered project but an unregistered dataset removes that dataset; the answer then says no
 * registry entry existed and carries no project line.</p>
 */
public final class ProjectMcpTools {

    /**
     * The model name of the list field {@code project_update}'s {@code languages} replaces - the
     * local name of {@code arkprj:maintainedLanguage}, the same vocabulary {@code store_check}
     * names fields in. Used only for the diff line's own label; the field's actual state is read
     * straight off {@link Project#maintainedLanguages()} before and after the write.
     */
    private static final String MAINTAINED_LANGUAGE_FIELD = "maintainedLanguage";

    /**
     * Used by {@link #add} only: at this call site, no project has been registered yet, so the
     * remedy is to supply {@code project_add}'s own {@code anchor} parameter instead of relying on
     * the transport context.
     */
    private static final String NO_CONTEXT_ANCHOR_MESSAGE_ADD =
            "No anchor available: the calling client's transport supplied no origin directory, so "
                    + "the project this call belongs to cannot be determined. There is no default and no "
                    + "fallback to a server-side working directory. project_add also accepts an explicit "
                    + "'anchor' parameter for clients that cannot supply an origin directory via their "
                    + "transport context - pass that instead.";

    /**
     * Used by {@link #attachAnchor} and {@link #rename} only: both already presuppose a registered
     * project, so the remedy is never "register with project_add" - it is their own
     * {@code callerAnchor} parameter, which names an anchor already registered for the caller's
     * project.
     */
    private static final String NO_CONTEXT_ANCHOR_MESSAGE_CALLER =
            "No anchor available: the calling client's transport supplied no origin directory, and "
                    + "no explicit 'callerAnchor' parameter was given either, so the project this call "
                    + "belongs to cannot be determined. There is no default and no fallback to a "
                    + "server-side working directory. Pass the 'callerAnchor' parameter with an anchor "
                    + "already registered for this project instead, for clients that cannot supply an "
                    + "origin directory via their transport context.";

    /**
     * Used by {@link #adopt} only: like {@link #add} the caller owns no registered anchor yet, but
     * the remedy names {@code project_adopt}'s own {@code anchor} parameter rather than
     * {@code project_add}'s - sending it to the wrong tool would create a second, empty project
     * beside the data it is trying to reach.
     */
    private static final String NO_CONTEXT_ANCHOR_MESSAGE_ADOPT =
            "No anchor available: the calling client's transport supplied no anchor, so the project "
                    + "this dataset should be adopted under cannot be determined. There is no default "
                    + "and no fallback to a server-side working directory. project_adopt also accepts "
                    + "an explicit 'anchor' parameter for clients that cannot supply one via their "
                    + "transport context - pass that instead.";

    /**
     * Shared by {@code project_add} and {@code project_update}. States what the default language
     * is <em>for</em> - both halves of it, since issue #258 made it the write-time fallback too -
     * and, since kogn-io/arknet#412, what it is not: a statement about which languages the project
     * keeps. Only the tool schema reliably reaches an agent, so the distinction has to be here and
     * not only in the documentation.
     */
    private static final String DEFAULT_LANGUAGE_DESCRIPTION =
            "The project's default display/write language, as a BCP-47 tag (e.g. 'de'). It is a "
                    + "FALLBACK, not a commitment: a call that names no language of its own is written "
                    + "under it, and a read without an explicit displayLocale prefers it. It says "
                    + "nothing about which languages the project keeps its model in - that is the "
                    + "'languages' parameter.";

    /** Shared by {@code project_add} and {@code project_update}; the two differ only in their tri-state. */
    private static final String LANGUAGES_DESCRIPTION =
            "The set of languages this project undertakes to maintain its model in, as BCP-47 tags "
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
    private static final String STALE_TRANSLATION_NOTE = " If the project maintains several languages,"
            + " the answer names the fields that still carry a maintained language this call did not"
            + " write; repeat the call under each of those languages to keep the translations in step."
            + " A field that did not carry the written language yet is being translated, not corrected,"
            + " and is not reported.";

    private static final String DESCRIPTION_FIELD = "description";

    /**
     * The multilingual fields {@code project_update} can write, as {@code FieldLanguageLookup} keys - the
     * local names of the predicates behind them, or of the edge owning a child resource's text.
     * {@code arknet-architecture-tests} reads this list reflectively and holds it against the
     * {@code sh:uniqueLang} properties the shipped shapes declare for this resource, so a typo or
     * a renamed predicate fails a build instead of silently muting the signal for that field.
     */
    private static final List<String> MULTILINGUAL_FIELDS = List.of(DESCRIPTION_FIELD);

    private final RegisterProject registerProject;
    private final AdoptProject adoptProject;
    private final AttachAnchor attachAnchor;
    private final RenameProject renameProject;
    private final UpdateProject updateProject;
    private final DeleteProject deleteProject;
    private final ListProjects listProjects;
    private final ListAdoptableDatasets listAdoptableDatasets;
    private final ResolveProject resolveProject;
    private final StaleTranslationHint staleTranslations;

    /**
     * Creates the adapter with its nine driving in-ports.
     *
     * @param registerProject       in-port backing {@code project_add}
     * @param adoptProject          in-port backing {@code project_adopt}
     * @param attachAnchor          in-port backing {@code project_attach_anchor}
     * @param renameProject         in-port backing {@code project_rename}
     * @param updateProject         in-port backing {@code project_update}
     * @param deleteProject         in-port backing {@code project_delete}
     * @param listProjects          in-port backing {@code project_list}
     * @param listAdoptableDatasets in-port backing {@code project_list}'s second section
     * @param resolveProject        in-port used to resolve the caller's own project from its context
     *                              anchor, so {@code project_attach_anchor}, {@code project_rename}
     *                              and {@code project_update} never need a project identity as a
     *                              caller-facing parameter
     * @param staleTranslations     renders {@code project_update}'s stale-translation signal
     *                              (kogn-io/arknet#474)
     */
    public ProjectMcpTools(
            final RegisterProject registerProject,
            final AdoptProject adoptProject,
            final AttachAnchor attachAnchor,
            final RenameProject renameProject,
            final UpdateProject updateProject,
            final DeleteProject deleteProject,
            final ListProjects listProjects,
            final ListAdoptableDatasets listAdoptableDatasets,
            final ResolveProject resolveProject,
            final StaleTranslationHint staleTranslations) {
        this.registerProject = Objects.requireNonNull(registerProject, "registerProject");
        this.adoptProject = Objects.requireNonNull(adoptProject, "adoptProject");
        this.attachAnchor = Objects.requireNonNull(attachAnchor, "attachAnchor");
        this.renameProject = Objects.requireNonNull(renameProject, "renameProject");
        this.updateProject = Objects.requireNonNull(updateProject, "updateProject");
        this.deleteProject = Objects.requireNonNull(deleteProject, "deleteProject");
        this.listProjects = Objects.requireNonNull(listProjects, "listProjects");
        this.listAdoptableDatasets = Objects.requireNonNull(listAdoptableDatasets, "listAdoptableDatasets");
        this.resolveProject = Objects.requireNonNull(resolveProject, "resolveProject");
        this.staleTranslations = Objects.requireNonNull(staleTranslations, "staleTranslations");
    }

    /**
     * Extracts the calling client's origin directory from the per-call transport context.
     * Null-tolerant on every hop: a call without a context, without a transport context, or
     * without the key resolves to {@code null}. Unlike every other bounded context's adapter,
     * this value is never handed to a {@link ProjectResolver} - see the class Javadoc.
     */
    private static String contextAnchor(final McpSyncRequestContext context) {
        if (context == null) {
            return null;
        }
        final McpTransportContext transport = context.transportContext();
        final Object dir = transport == null ? null : transport.get(ProjectResolver.ANCHOR_KEY);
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
     * Resolves the project the current call comes from: the explicit {@code callerAnchor}
     * parameter if the caller supplied one, otherwise the transport context's origin-directory
     * anchor (both paths are open to every MCP client, not only to
     * {@link #add}). Shared by {@link #attachAnchor} and {@link #rename}, the two tools that need
     * to know which project the call itself belongs to before they can act on it.
     *
     * <p><strong>There is deliberately no {@code callerAnchorType} parameter</strong>, unlike
     * {@link #add}'s {@code anchor}/{@code anchorType} pair. The difference is what happens to the
     * anchor: {@link #add} <em>persists</em> the anchor it is given, so the type it carries is
     * stored and has to come from the caller. A caller anchor is only ever <em>looked up</em> and
     * never written, and lookup resolves on the anchor's value alone - the storage identity is a
     * digest over the value ({@code ProjectGraphs}) and {@link Anchor} compares on the value for
     * exactly that reason. A type parameter here would therefore change no outcome whatsoever
     * while implying to a language model reading the tool schema that the caller has to get the
     * type right for the lookup to hit, which is the very misconception the value-only anchor
     * identity removes. The {@link AnchorType#PATH} below is an arbitrary, unused placeholder that
     * the {@link Anchor} constructor requires.</p>
     *
     * @throws IllegalArgumentException if neither an explicit {@code callerAnchor} nor a context
     *                                   anchor was available
     */
    private Project resolveCaller(final McpSyncRequestContext context, final String callerAnchor) {
        final Anchor callerHandle = isBlank(callerAnchor)
                ? requireContextAnchor(context, NO_CONTEXT_ANCHOR_MESSAGE_CALLER)
                : new Anchor(callerAnchor, AnchorType.PATH);
        return resolveProject.resolve(callerHandle);
    }

    // --- Tools: Spring-AI-style, delegate to the in-ports ----------------------

    @McpTool(name = "project_add", description = "Register a new project. The calling client's "
            + "origin directory becomes the project's first anchor; every later call from that "
            + "directory resolves to this project.")
    public String add(
            final McpSyncRequestContext context,
            @McpToolParam(description = "The project's human-readable, cross-project-unique name.")
            final String label,
            @McpToolParam(description = "Optional explicit first anchor, used INSTEAD of the calling "
                    + "client's origin directory. Only needed for a client that cannot supply an origin "
                    + "directory via its transport context - most callers should omit this and "
                    + "let their calling directory become the anchor.", required = false)
            final String anchor,
            @McpToolParam(description = "Type of the explicit 'anchor' parameter above: 'path', 'url' "
                    + "or 'uuid'. Defaults to 'path'. Ignored when 'anchor' is omitted.", required = false)
            final String anchorType,
            @McpToolParam(description = "Optional free-text description of the project (issue #110). May be "
                    + "written in several languages over time via project_update - each call replaces only "
                    + "the variant carrying the same 'language' tag.", required = false)
            final String description,
            @McpToolParam(description = "Optional: BCP-47 language tag (e.g. 'de') the 'description' is "
                    + "written in, or omitted for a plain, untagged literal. Ignored if 'description' is "
                    + "omitted.", required = false)
            final String language,
            @McpToolParam(description = DEFAULT_LANGUAGE_DESCRIPTION, required = false)
            final String defaultLanguage,
            @McpToolParam(description = LANGUAGES_DESCRIPTION + " Omit it to declare no set at all, "
                    + "which is how every project behaved before this parameter existed.", required = false)
            final List<String> languages) {
        final Anchor resolvedAnchor = isBlank(anchor)
                ? requireContextAnchor(context, NO_CONTEXT_ANCHOR_MESSAGE_ADD)
                : new Anchor(anchor, parseAnchorType(anchorType));
        final Project created = registerProject.register(label, resolvedAnchor, blankToNull(description),
                blankToNull(language), blankToNull(defaultLanguage), languages);
        return WriteResponse.withProject(format(created), toResolvedProject(created));
    }

    @McpTool(name = "project_attach_anchor", description = "Attach a further anchor to the project "
            + "the call comes from. Use this when the same project is worked on from a second "
            + "directory (a git worktree, another checkout, another IDE workspace).")
    public String attachAnchor(
            final McpSyncRequestContext context,
            @McpToolParam(description = "The NEW anchor to attach to the caller's own project - not "
                    + "the calling directory itself, and not the 'callerAnchor' parameter below. This is "
                    + "the anchor being added to whichever project the call belongs to.")
            final String anchor,
            @McpToolParam(description = "Type of the 'anchor' parameter above: 'path', 'url' or "
                    + "'uuid'. Defaults to 'path'.", required = false)
            final String anchorType,
            @McpToolParam(description = "Optional anchor ALREADY REGISTERED for the caller's own "
                    + "project, used INSTEAD of the calling client's transport context to find which "
                    + "project the new anchor above is attached to. Only needed for a client that cannot "
                    + "supply an origin directory via its transport context; most callers should "
                    + "omit this and let their calling directory identify the project. Not the anchor "
                    + "being attached - that is the 'anchor' parameter above. No type is needed: a "
                    + "caller anchor is only looked up, and lookup matches on its value alone.",
                    required = false)
            final String callerAnchor) {
        final Project caller = resolveCaller(context, callerAnchor);
        final Project updated = attachAnchor.attach(caller.id(), new Anchor(anchor, parseAnchorType(anchorType)));
        return WriteResponse.withProject(format(updated), toResolvedProject(updated));
    }

    @McpTool(name = "project_rename", description = "Rename the project the call comes from. The "
            + "project's identity and its anchors are unaffected - only its human-readable label "
            + "changes.")
    public String rename(
            final McpSyncRequestContext context,
            @McpToolParam(description = "The project's new human-readable, cross-project-unique name.")
            final String label,
            @McpToolParam(description = "Optional anchor ALREADY REGISTERED for the caller's own "
                    + "project, used INSTEAD of the calling client's transport context to find which "
                    + "project to rename. Only needed for a client that cannot supply an origin directory "
                    + "via its transport context; most callers should omit this and let their "
                    + "calling directory identify the project. No type is needed: a caller anchor is only "
                    + "looked up, and lookup matches on its value alone.", required = false)
            final String callerAnchor) {
        final Project caller = resolveCaller(context, callerAnchor);
        final Project updated = renameProject.rename(caller.id(), label);
        return WriteResponse.withProject(format(updated), toResolvedProject(updated));
    }

    @McpTool(name = "project_update", description = "Correct the project the call comes from: its "
            + "optional description, its default display language and/or the set of languages it "
            + "maintains. Every argument is optional - an omitted one leaves that field unchanged; "
            + "'languages' is the one argument whose EMPTY list is a change rather than an omission, "
            + "removing the declared set. Unlike project_rename, this never touches the project's label "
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
                    + "project, used INSTEAD of the calling client's transport context to find which "
                    + "project to correct. Only needed for a client that cannot supply an origin directory "
                    + "via its transport context; most callers should omit this and let their "
                    + "calling directory identify the project. No type is needed: a caller anchor is only "
                    + "looked up, and lookup matches on its value alone.", required = false)
            final String callerAnchor) {
        final Project caller = resolveCaller(context, callerAnchor);
        final String staleHint = staleTranslationHint(caller, blankToNull(description), blankToNull(language),
                languages);
        final Project updated = updateProject.update(caller.id(), blankToNull(description), blankToNull(language),
                blankToNull(defaultLanguage), languages);
        final String diff = WriteResponse.listFieldDiff(MAINTAINED_LANGUAGE_FIELD, caller.maintainedLanguages(),
                updated.maintainedLanguages());
        final String body = (diff.isEmpty() ? "" : diff + "\n") + format(updated) + staleHint;
        return WriteResponse.withProject(body, toResolvedProject(updated));
    }

    @McpTool(name = "project_adopt", description = "Claim an EXISTING dataset as the project this "
            + "call comes from - for data written before projects were registered, or for a dataset "
            + "restored from a backup. The calling client's anchor becomes the project's first "
            + "anchor; the dataset keeps its identity and all its data. Use project_list to see "
            + "which datasets are available for adoption. For a new, empty project use project_add.")
    public String adopt(
            final McpSyncRequestContext context,
            @McpToolParam(description = "Identity of the existing dataset to adopt, exactly as "
                    + "project_list reports it under 'unregistered datasets' (e.g. 'arknet'). It "
                    + "becomes this project's identity unchanged - nothing is renamed or migrated.")
            final String datasetId,
            @McpToolParam(description = "The project's human-readable, cross-project-unique name.")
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
        final Project adopted = adoptProject.adopt(new ProjectId(datasetId), label, resolvedAnchor);
        return WriteResponse.withProject(format(adopted), toResolvedProject(adopted));
    }

    @McpTool(name = "project_delete", description = "Delete a registered project completely: its "
            + "registry entry, all its anchors and its dataset with every resource in it and their "
            + "version history. Name the project explicitly by "
            + "its id or label as project_list shows them; the project the call itself comes from cannot "
            + "be deleted. The id of an unregistered dataset from project_list's second section is "
            + "accepted too and removes just that dataset, e.g. one left behind by a failed deletion. "
            + "A project or dataset that still holds model resources or version history is only "
            + "deleted with confirm=true - without it, the call is refused and names how many "
            + "resources of which type and how many history entries would be lost. This cannot be undone.")
    public String delete(
            final McpSyncRequestContext context,
            @McpToolParam(description = "The project to delete: its id or its label, exactly as "
                    + "project_list shows them, or the id of an unregistered dataset. Never the "
                    + "calling project itself.")
            final String project,
            @McpToolParam(description = "Set to true to delete a project or dataset that still holds "
                    + "model resources or version history, after a call without it has named what "
                    + "would be lost. Omitted or false: such a project is not deleted. One without "
                    + "either needs no confirmation.", required = false)
            final Boolean confirm,
            // Deliberately not ToolParameterDescriptions' shared projectAnchor text: here the anchor
            // never selects the target, it only shields the session's own project from deletion.
            @McpToolParam(description = "Optional: project anchor of the calling session. Not the "
                    + "project to delete - it only protects the project this session works in from "
                    + "being deleted. Omit unless your client cannot send the request header.",
                    required = false)
            final String projectAnchor) {
        // Both anchors a call can carry name a project the session may be working in - the header
        // and the projectAnchor override - so both go to the own-project guard; guarding only one
        // would let the other one delete the project the session works in.
        final List<Anchor> callerAnchors = Stream.of(contextAnchor(context), projectAnchor)
                .filter(value -> !isBlank(value))
                .map(value -> new Anchor(value, AnchorType.PATH))
                .distinct()
                .toList();
        final DeleteProject.Deletion deletion =
                deleteProject.delete(project, callerAnchors, Boolean.TRUE.equals(confirm));
        final String removed = describeRemoved(deletion);
        final Project deleted = deletion.project();
        if (deleted == null) {
            // No registry entry existed, so there is no project to name: the answer carries no
            // project line, and says so.
            return "Deleted the unregistered dataset %s (no registry entry existed). %s"
                    .formatted(deletion.datasetId().value(), removed);
        }
        final String body = "Deleted project %s (id: %s) with its anchors and its dataset. %s"
                .formatted(deleted.label(), deleted.id().value(), removed);
        return WriteResponse.withProject(body, toResolvedProject(deleted));
    }

    /**
     * What went with the dataset, as it was found when counted - concurrent writers of other
     * contexts are not held back, so this never claims the dataset was empty at the moment of
     * removal.
     */
    private static String describeRemoved(final DeleteProject.Deletion deletion) {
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

    @McpTool(name = "project_list", description = "List all registered projects, and any datasets "
            + "in the store that no project claims yet (adoptable with project_adopt, or removable by "
            + "passing the id to project_delete).",
            annotations = @McpTool.McpAnnotations(readOnlyHint = true))
    public String list() {
        final List<Project> all = listProjects.list();
        final List<ProjectId> adoptable = listAdoptableDatasets.adoptable();
        final String projects = all.isEmpty()
                ? "(no projects)"
                : all.stream().map(ProjectMcpTools::format).collect(Collectors.joining("\n"));
        if (adoptable.isEmpty()) {
            return projects;
        }
        // Rendered here rather than as a tool of its own: a caller asking what exists should not
        // have to know that "registered" and "present in the store" can differ before it can find
        // out that they do. The section disappears once everything is adopted.
        return projects + "\n\n# Unregistered datasets (adoptable with project_adopt, removable with "
                + "project_delete)\n"
                + adoptable.stream().map(ProjectId::value).collect(Collectors.joining("\n"));
    }

    /**
     * Renders a project as its label, every anchor it is reachable by (value first, type as a
     * trailing annotation, e.g. {@code /home/f/DEV/arknet (path)}), its opaque identity, and its
     * description, default language and maintained language set if any of them is set - the
     * identity is not a caller-facing tool parameter anywhere in this adapter, but a later surface
     * without an anchor of its own needs a stable value to address a project by.
     *
     * <p><strong>The type trails the value on purpose (issue #386).</strong> Every tool's
     * {@code projectAnchor} parameter (and {@code callerAnchor} above) matches on
     * {@link Anchor#value()} alone - the type is a display annotation, never part of the lookup
     * key ({@code Anchor#equals}). A {@code type:value} rendering put the
     * type where it looked like part of the copyable value, so pasting a listed anchor straight
     * into {@code projectAnchor} silently sent the type along and failed to resolve. Rendering
     * the value first and the type in trailing parentheses keeps the anchor typed for a human
     * reader while making the copyable substring exactly what {@code projectAnchor} expects - no
     * parsing is added anywhere to strip a prefix, which would have made the server start
     * interpreting anchor values, precisely what the anchor model rules out.</p>
     */
    private static String format(final Project project) {
        final String anchors = project.anchors().stream()
                .map(ProjectMcpTools::formatAnchor)
                .collect(Collectors.joining(", "));
        final StringBuilder rendered = new StringBuilder(
                "%s [%s] (id: %s)".formatted(project.label(), anchors, project.id().value()));
        if (project.description() != null) {
            rendered.append(" - ").append(project.description());
        }
        if (project.defaultLanguage() != null) {
            rendered.append(" [defaultLanguage: ").append(project.defaultLanguage()).append(']');
        }
        if (!project.maintainedLanguages().isEmpty()) {
            rendered.append(" [languages: ").append(String.join(", ", project.maintainedLanguages()))
                    .append(']');
        }
        return rendered.toString();
    }

    /**
     * Builds the {@link ResolvedProject} a writing tool's {@code project: <name>} trailer is
     * rendered from, straight off the {@link Project} the in-port just returned - no store read of
     * its own and no {@link ProjectResolver} involved (see the class Javadoc). {@code label} rides
     * along unconditionally: unlike a resolution built from an anchor lookup elsewhere in the
     * codebase, this one is always built from a {@link Project} that just proved it has one.
     */
    private static ResolvedProject toResolvedProject(final Project project) {
        return new ResolvedProject(project.id(), project.defaultLanguage(), project.maintainedLanguages(),
                project.label());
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
     * The stale-translation signal for a {@code project_update} (kogn-io/arknet#474): whether the
     * description this call corrected still carries a maintained language it did not write.
     *
     * <p>Two things are unlike every other bounded context's version of this. The record read is
     * the project's <em>registry</em> record, which lives in the reserved system dataset rather
     * than in the project's own (see {@link StaleTranslationHint#forProjectRegistration}). And an
     * omitted {@code language} means an untagged write here, not a fall back to the project's
     * default the way every model-writing tool resolves it - so such a call names no language and
     * gets no signal, which is exactly what an untagged literal deserves.</p>
     *
     * <p>Asked before the write and appended after it, because only the state before tells a
     * correction from a translation (see {@link StaleTranslationHint}). The language set compared
     * against is nevertheless the one this very call leaves in force, because that is the only
     * promise a reader can act on - read off {@link Project#maintainedLanguagesAfter}, the same
     * call {@code ProjectService#update} checks its own invariant against, so the two cannot drift
     * apart into two spellings of one rule.</p>
     */
    private String staleTranslationHint(final Project caller, final String description, final String language,
            final List<String> languages) {
        if (description == null) {
            return "";
        }
        final List<String> languagesInForce =
                Project.maintainedLanguagesAfter(caller.maintainedLanguages(), languages);
        return staleTranslations.forProjectRegistration(caller.label(), language, languagesInForce,
                MULTILINGUAL_FIELDS);
    }

}
