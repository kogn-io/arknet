# arknet -- Architecture Knowledge Net

arknet is an **MCP server**: it stores a software project's architecture
model -- requirements, use cases, glossary terms, bounded contexts, ADRs -- as
structured data instead of prose, and exposes it as tools that an AI coding
agent (or any [MCP](https://modelcontextprotocol.io/) client) can query,
validate and write to.

## Contents

- [Why](#why)
- [Getting started](#getting-started)
- [Repository](#repository)
- [MCP Server](#mcp-server)
  - [Prerequisite: start the MCP server daemon](#prerequisite-start-the-mcp-server-daemon)
  - [Which build is running?](#which-build-is-running)
  - [Register your dataset](#register-your-dataset)
  - [Name who writes (optional)](#name-who-writes-optional)
  - [MCP tools](#mcp-tools)
  - [Storage model (store-first)](#storage-model-store-first)
- [Modules](#modules)
- [Ontology](#ontology)
- [Architecture](#architecture)
- [Origin](#origin)
- [License](#license)

## Why

arknet is built on a specific bet: that architecture knowledge is
increasingly read and written by AI coding agents, not only by humans
skimming a wiki. That raises the bar past "readable" -- an agent needs a
model it can act on without guessing, which prose was never designed to
guarantee.

Architecture documentation written as prose -- wikis, Word docs, code
comments -- drifts from the code and from itself: a use case can go on
referencing a requirement that was deleted months ago, a glossary term can
mean two different things in two documents, and nothing notices until a human
happens to re-read both side by side. An AI agent working from that prose
inherits the same drift -- it can only guess whether "the order" in one
paragraph is the `Order` concept defined three pages earlier.

arknet keeps the same content, but as structured
[DDD](https://en.wikipedia.org/wiki/Domain-driven_design)-shaped data in an
RDF store instead of unstructured text:

| Without arknet | With arknet |
|---|---|
| Requirements live in a wiki page; nobody notices when a use case keeps referencing one that was deleted. | Deleting a requirement a use case still realizes is refused at the write gate ([SHACL](https://www.w3.org/TR/shacl/) validation); `store_check` with `checks=[ORPHAN]` surfaces dangling references that already slipped through. |
| "What breaks if we change the `Order` concept?" means grepping the wiki and hoping you found every mention. | `impact_analysis(handle: "TERM-4")` returns the transitive closure of every requirement, use case and ADR that references it. |
| An AI agent reads prose and guesses whether two documents mean the same thing by "the customer". | The agent calls `resource_get TERM-4` over MCP and gets back the same model every other client sees -- one glossary, one term, one meaning. |

No proprietary [DSL](https://en.wikipedia.org/wiki/Domain-specific_language)
to learn either: the model is plain W3C standards --
[RDF](https://www.w3.org/RDF/)/[OWL](https://www.w3.org/OWL/) for the data,
SHACL to validate it on write,
[SPARQL](https://www.w3.org/TR/sparql11-query/) to query it -- so anything
that speaks RDF can read an arknet store, not just arknet itself.

This is what a use case (`UC1`) looks like once it is in the store --
rendered by `store_overview`'s self-contained HTML report, not hand-written:

<picture>
  <source media="(prefers-color-scheme: dark)" srcset="docs/img/use-case-card-dark.png">
  <img src="docs/img/use-case-card.png" alt="Rendered use case card: numbered flow, realizes-links to FRs, raw triples on demand">
</picture>

## Getting started

This repository builds and ships only the MCP server -- it has no UI or CLI of
its own. To actually use it:

1. Install the [`kogn-io/arknet-plugin`](https://github.com/kogn-io/arknet-plugin)
   Claude Code plugin -- it ships the skills (`/arknet:req-interview`,
   `/arknet:adr`, `/arknet:bc-audit`, ...) that are the real entry point for
   working with a model day to day, on top of the raw MCP tools this repo
   provides.
2. [Start the MCP server daemon](#prerequisite-start-the-mcp-server-daemon)
   once and [register your dataset](#register-your-dataset).
3. Follow the plugin's own
   ["Getting started" walkthrough](https://github.com/kogn-io/arknet-plugin#getting-started)
   for the actual workflow -- running `/arknet:req-interview`, then reading
   the result back with `store_overview`.

## Repository

Code and pull requests live on GitHub
([`github.com/kogn-io/arknet`](https://github.com/kogn-io/arknet)). Bugs and
feature requests go to the
[issue tracker](https://github.com/kogn-io/arknet/issues); open-ended
questions go to
[GitHub Discussions](https://github.com/kogn-io/arknet/discussions).

## MCP Server

The arknet MCP server exposes the model as tools over the Model Context
Protocol. See [Getting started](#getting-started) above for how to actually
put it to use.

### Prerequisite: start the MCP server daemon

The arknet MCP server is a single, long-lived process that serves **all** datasets
on the machine over Streamable HTTP at `127.0.0.1:47331` -- it is
**not** a subprocess that Claude Code starts. An HTTP entry in `.mcp.json` is
purely passive in Claude Code: it only connects to the URL, it does not start or
manage anything. So you start the daemon yourself once before first use. There
are three ways, all of them Docker: arknet exists only as a server, run locally
or on the network.

#### Option A: pre-built image from GHCR (recommended)

Every push to `main` publishes the daemon image, so nothing has to be built
locally:

```bash
docker run --rm -d --name arknet-app \
  -p 127.0.0.1:47331:47331 \
  -v ~/.arknet/rdf:/data/rdf \
  -v ~/.arknet/report:/data/report \
  -e ARKNET_REPORT_HOST_DIR=$HOME/.arknet/report \
  -v ~/.arknet/export:/data/export \
  -e ARKNET_EXPORT_HOST_DIR=$HOME/.arknet/export \
  ghcr.io/kogn-io/arknet:latest
```

Read the note under Option B on why the port publish must stay bound to
`127.0.0.1` and what `ARKNET_REPORT_HOST_DIR`/`ARKNET_EXPORT_HOST_DIR` are for
-- both apply here just the same.

`:latest` moves with every push to `main`. For a daemon that stays put, pin a
release instead, using the version's tag in place of `X.Y.Z`:

```bash
ghcr.io/kogn-io/arknet:vX.Y.Z
```

A `vX.Y.Z` tag is published once and never re-points, so the same tag always
gives you the same daemon -- worth pinning wherever an unannounced change would
be a nuisance, and worth naming in a bug report. The published versions, and
thus the tags you can pin, are listed under
[Releases](https://github.com/kogn-io/arknet/releases).

#### Option B: Docker, built from source

Build the image from the repo root -- the build context MUST be the repo root,
because `arknet-app` is a multi-module reactor and needs its neighbouring
modules:

```bash
docker build -f arknet-app/Dockerfile -t arknet-app .
docker run --rm -d --name arknet-app \
  -p 127.0.0.1:47331:47331 \
  -v ~/.arknet/rdf:/data/rdf \
  -v ~/.arknet/report:/data/report \
  -e ARKNET_REPORT_HOST_DIR=$HOME/.arknet/report \
  -v ~/.arknet/export:/data/export \
  -e ARKNET_EXPORT_HOST_DIR=$HOME/.arknet/export \
  arknet-app
```

The `-p 127.0.0.1:47331:47331` is **deliberate, do not simplify it**: inside the
container the server binds to `0.0.0.0` (via the `SERVER_ADDRESS` env in the
image), because Docker's port-publish NAT delivers inbound connections to the
container's `eth0`, not to loopback -- a plain `127.0.0.1` bind would be
unreachable from outside. That moves the trust boundary to the **host side**: the
publish MUST explicitly bind to host loopback (`127.0.0.1:47331:47331`). A bare
`-p 47331:47331` would expose the **unauthenticated** daemon to the whole LAN.
The first volume holds the store itself (`~/.arknet/rdf`,
`arknet.rdf.storage`), so the model survives container restarts. The second
volume (`arknet.report.dir`) is where `store_overview` writes its self-contained
HTML report -- without it, the report has nowhere to go and its write fails.
`ARKNET_REPORT_HOST_DIR` must name the same path as that volume's host side
(`arknet.report.host-dir`): the container cannot discover its own bind mount's
host-side path on its own, so without this the digest's `# HTML report: ...`
line would name the container-internal `/data/report`, which the calling
agent -- running outside the container -- cannot reach (issue #160). The third
volume (`arknet.export.dir`) is where `dataset_export` writes its backups --
without it, the fallback export dir defaults to the container's root
filesystem and every `dataset_export` call fails with an
`AccessDeniedException`. `ARKNET_EXPORT_HOST_DIR` (`arknet.export.host-dir`)
mirrors `ARKNET_REPORT_HOST_DIR` for the same reason.

The container adopts that volume's existing owner automatically at startup (a
fresh, container-only volume falls back to the image's own non-root user) --
no host-side `chown`/`chmod` needed, even when reusing a directory an earlier
run already wrote to. Set `PUID`/`PGID` (`-e PUID=... -e PGID=...`)
only if you want to force a specific uid:gid regardless of what currently owns
the volume.

#### Option C: Docker Compose

Wires up the port publish (host loopback) and volume mount for you:

```bash
scripts/rebuild-daemon.sh
```

The script is the convenient way to build from your checkout and replace the running daemon.
For the common case (run from the main checkout, daemon running as Compose project `arknet`)
it boils down to this command, run from the repository root:

```bash
ARKNET_VERSION="$(git rev-parse HEAD)-local" docker compose -p arknet up --build -d --force-recreate
```

Typed by hand, this simplified form does not do everything the script does:
it hard-codes `-p arknet` instead of detecting the running daemon's project (see below),
does not append `-dirty` to the version and does not change into the repository root.
Run from a worktree or a differently named checkout whose daemon runs under another project name,
it ends in the failure the script avoids; use the script there.

`--force-recreate` is needed because the rebuild alone was observed to leave the old container
running on the old image (kogn-io/arknet#545); the flag forces the replacement.
`ARKNET_VERSION` becomes the build's `serverInfo.version` (the script appends `-dirty` when the
working tree has uncommitted changes); without it a local build reports `dev`.
Recreating the container briefly interrupts every session using the daemon.

`docker-compose.yml` pins the Compose project name to `arknet` (top-level `name:`), so a plain
`docker compose up` targets the project `arknet` from any checkout, including worktrees.
A daemon running under another project name (started with `-p` or before that pin) is not
replaced by a plain `up`: it starts a second project, which fails on the published port while the
old daemon keeps running.
The script avoids this: it passes the project name of the container currently running the
`arknet-app` service on port 47331 (`arknet` when none runs; `COMPOSE_PROJECT_NAME` wins when
set), so it replaces that daemon from any checkout.
The rebuilt container takes its Compose configuration from the checkout the script lives in,
including an untracked `docker-compose.override.yml` there.
An override file in another checkout, for example the main checkout that started the running daemon
(image pin, `PUID`/`PGID`, extra environment), is silently not applied by a rebuild from a worktree.
If those settings must apply, run the rebuild from the checkout whose configuration should win.
`ARKNET_DRY_RUN=1 scripts/rebuild-daemon.sh` prints the version, the project and the command
without running anything.

The compose service was renamed from `arknet-mcp` to `arknet-app` (kogn-io/arknet#656). If you
still have a container running under the old service name, stop and remove it first --
otherwise the new one starts alongside it and fails to start -- on the published port, and
behind it on the storage-root lock described below (`docker compose down --remove-orphans`, or
`docker compose up -d --remove-orphans`).

As long as the process runs, any number of Claude Code sessions (including
parallel worktrees of the same project) can share the same store without
blocking each other on the NativeStore directory lock. If the daemon is not
running, Claude Code reports the MCP connection as failed.

**Never run a second daemon instance -- of any kind -- against the same
`~/.arknet/rdf` (or bind-mounted equivalent) directory.** A second `docker run`,
a second `docker compose up`, or a hand-rolled `stdio` MCP entry that launches
the server as a local process all try to open the same storage root a second
time. Each daemon takes an exclusive lock over the whole storage root at
startup, before it migrates or opens any dataset, so a second instance fails
immediately on its own start -- not just once a call happens to reach a
dataset the first daemon already opened. This applies to every client that
talks to arknet, including any custom subagent configuration you write
yourself: point it at the one running daemon's HTTP endpoint
(`http://127.0.0.1:47331/mcp`), never at an inline/stdio server definition of
its own.

### Which build is running?

One daemon serves every dataset and nobody restarts it on a schedule, so a
stale daemon looks exactly like a current one until it answers with a tool
schema, a field or a status it should no longer have. The running build
therefore says its own version in three places, from one source:

- the MCP `initialize` handshake -- `serverInfo.version`, which every client
  sees on connect;
- every `dataset_export` dump, in its own `export-metadata` graph (server
  version, build time, export time, and each shipped ontology module's
  `owl:versionInfo`);
- every **failed** tool call, as a ` [arknet <version>]` suffix on the error
  message.

The version is the release tag or commit sha baked into the image
(`ARKNET_VERSION`), falling back to the Maven version of the jar being run.
A local Compose build reports `dev` unless `ARKNET_VERSION` is set; `scripts/rebuild-daemon.sh`
sets it to the full commit sha plus `-local` (and `-dirty` for an unclean working tree).
A daemon that answers `unknown` was started with an empty `ARKNET_VERSION` or from a source tree that was never
packaged.

### Register your dataset

Which dataset a call hits is decided by an **anchor**: an opaque string your
client presents and the server looks up. `.mcp.json` sends the directory the
Claude Code session was started from, in the header
`X-Arknet-Dataset-Anchor: ${PWD}`. So **start Claude Code from the project
directory** -- `${PWD}` carries environment-variable semantics, not a dynamic
working directory.

The server never interprets that value: it does not shorten it, parse it, or
guess. An anchor nobody registered is an error, not a route to a default
dataset. Register once per dataset, from its directory:

```
dataset_add(label: "my-project")
```

Working on the same project from a second directory -- a git worktree, another
checkout -- start Claude Code there and attach it:

```
dataset_attach_anchor(anchor: "/path/to/the/worktree")
```

If you used arknet before datasets were registered, your data sits in a dataset
named after the old derived id. `dataset_list` shows those under "unregistered
datasets"; claim one from the directory it belongs to, and it keeps its data:

```
dataset_adopt(datasetId: "my-project", label: "my-project")
```

A client that cannot set headers can pass the anchor to any tool instead, via
its optional `datasetAnchor` parameter. The header stays the primary path: an
anchor supplied as a tool argument comes from the language model, and a guessed
one that happens to exist would silently hit the wrong dataset.

The header is not authentication, only dataset routing at a loopback /
single-user boundary. Because the dataset comes per call from the
anchor, all datasets share this one port without collision.

### Name who writes (optional)

A write through `submit` can name the actor it comes from: the business code of an actor
in the dataset's own actor register, such as `ACTOR-3`, in the header
`X-Arknet-Actor` next to the anchor header, or in the optional `actor`
parameter of `submit`, which overrides the header for one call. The server
looks the code up in the dataset the call targets and records that actor as
the creator of every history entry the write adds; `resource_history` shows it
per entry, or `actor not given`. The client software as it names itself in the
MCP handshake (`clientInfo`: name and version) is recorded on the same entries,
with or without an actor.

- A code that names no actor of the dataset rejects the write with the reason;
  `resource_list` on the actor type lists the codes that exist.
- No header, an empty header and no parameter all mean no actor: the write is
  applied, its entries carry no creator.
- A code counts only in the dataset that assigned it. Set the header per
  dataset, never in a configuration that applies to several datasets, such as
  a shared plugin `.mcp.json`.
- Both values are self-reported and verified by nobody, like the anchor. They
  tell which actor and which software a client says a write came from, not who
  sent it; `clientInfo` names the software, not whether a person or an agent
  drives it.

### MCP tools

The model -- requirements, constraints, use cases, glossary terms, bounded contexts with their
context relationships, architecture decision records, actors and roles -- is written through one
pair of tools and read through a handful of generic ones. No resource type has tools of its own.

#### Writing: `describe` and `submit`

| Tool | Description |
|------|-------------|
| `describe` | Without a type: the resource types of the store and the activity classes a document can use. With a type (prefixed name such as `arkreq:FunctionalRequirement`, or full IRI): its fields with cardinality and value range, the edges it carries and receives, its rules (status transitions, fields fixed after a decision, defaults), and a runnable example document. |
| `submit` | Apply one Turtle document of activities completely or not at all, in one transaction. The answer lists every created, unchanged, updated and deleted resource with its IRI and business code. If the dataset maintains several languages, it then names the fields whose text the document changed in one language without writing another maintained language the field also carries; a new translation and a child added to or removed from a list are not reported. It ends with a line `dataset: <name>`, also when nothing changed, so a write into the wrong dataset is noticed at once. A rejection names what failed and changes nothing. |

A document is a set of activities, each a node typed with an activity class whose
`arkres:object` is the resource it acts on:

- `arkres:Create` -- a new resource, written with its type and fields as a blank node, and the
  server mints its IRI; or under a whole IRI of your choice, starting with the base `describe`
  names. Choose an IRI only if you already have a stable key of your own for the resource, so that
  the create can be repeated safely; otherwise write a blank node and let the store assign the IRI.
  Do not invent a descriptive IRI, such as one ending in /login. The business code is always
  assigned. Creating a chosen IRI again with the same content
  succeeds as `UNCHANGED` and writes nothing, so a document that only creates resources under
  chosen IRIs can be repeated after an interruption; any difference from the current content,
  status included, rejects the document.
- `arkres:Update` -- `arkres:set` replaces field values (a language-tagged literal replaces only
  its own language), `arkres:clear` empties a field; a status changes only along a declared
  transition.
- `arkres:AddTo` / `arkres:RemoveFrom` -- add a value to or remove one from a field with several
  values, such as an edge to a glossary term or a consequence of a decision.
- `arkres:UpdateIn` -- change one child of an ordered list in place (a step, an acceptance
  criterion, a consequence), named by its position.
- `arkres:Delete` -- remove a resource; rejected while another resource still points at it.

An existing resource is named by its business code as a relative IRI, such as `<FR-12>` or
`<TERM-4>`; the prefixes `describe` lists need no declaration. Text in a multilingual field
carries a language tag, so a second language is a second literal under its own tag. Which
fields, edges and rules a type has is what `describe` answers -- this README does not repeat it.
A write can name the actor it comes from (see [Name who writes](#name-who-writes-optional)).

```turtle
[] a arkres:Create ; arkres:object _:t .
_:t a skos:Concept ; skos:prefLabel "Order"@en ; skos:definition "A customer's request to buy."@en .

[] a arkres:AddTo ; arkres:object <FR-3> ; arkres:field arkreq:usesTerm ; arkres:value _:t .
```

#### Reading

`resource_get` (one or more resources by business code or IRI), `resource_list` (the resources
of a type, compact or in full), `resource_history` (the versions and who wrote them) and
`text_search` (substring search over every literal) read every resource type the same way; they
are described with the store report below.

#### Decision records

| Tool | Description |
|------|-------------|
| `adr_check` | Check the whole decision corpus and report what is mechanically decidable about it (kogn-io/arknet#387), in two separated classes and without changing anything. Facts: a `decisionDate` on a decision that has not been taken, no consequence or no considered option recorded, an option space with nothing CHOSEN on a decision that was taken (from ACCEPTED on -- PROPOSED means precisely that nothing has been chosen yet), a decision that addresses no requirement and affects no bounded context, and an `ADR-n` named in the prose that the dataset does not hold or that no `supersedes`/`supersededBy`/`relatedTo` edge backs. Suspicions, each a hint a reader rules on: tracker references (`#123`), address and port literals, status prose ("today", "currently", "not yet") in the decision or a consequence, and two decisions with near-identical titles. What it cannot decide travels in its own output and stays with the reviewer: whether a record carries more than one decision, whether two records contradict one another, whether a consequence says anything, and whether the other language variant carries the same pattern -- this run read one |

Dataset (`resource-engine-dataset`, Component of the Bounded Context "Dataset Registry") -- the dataset registry: which anchor a call arrives with belongs to which dataset. An anchor is an opaque, typed string (`path`, `url`, `uuid`) the client sends and the server only ever looks up -- never parses, never derives an identity from. One dataset holds several anchors (a git worktree, a second checkout); one anchor belongs to exactly one dataset. Unlike every other bounded context, these tools are not scoped to one dataset -- their registry is what answers the routing question:

| Tool | Description |
|------|-------------|
| `dataset_add` | Register a dataset; the calling client's origin directory becomes its first anchor (or pass `anchor`/`anchorType` explicitly for clients that cannot supply one). Optional `description` (multilingual, tagged via `language`), `defaultLanguage` (a single BCP-47 tag: the fallback a call naming no language is written and read under) and `languages` (the set of BCP-47 tags the dataset undertakes to maintain its model in) can be set at creation. The two language fields say different things -- a fallback and a commitment -- and cannot contradict each other: if the set is non-empty, the default language has to be one of its members |
| `dataset_adopt` | Register an existing, unregistered dataset under the anchor the call comes from -- for data written before datasets were registered, or a dataset restored from a backup; the dataset keeps its identity and all its data |
| `dataset_attach_anchor` | Attach a further anchor to the dataset the call comes from -- for the same project worked on from a second directory (`callerAnchor` names the calling dataset explicitly when the transport carries no origin directory) |
| `dataset_rename` | Rename the dataset the call comes from; identity and anchors are unaffected (same optional `callerAnchor`) |
| `dataset_update` | Change a dataset's description, default display language and/or maintained language set (each optional, unchanged if omitted); `language` scopes a description write to that one language's literal, other language variants untouched -- the same rule a tagged literal follows in `submit`. `languages` is the one argument whose EMPTY list is a change rather than an omission: a list replaces the set wholesale, an empty list removes it, omitting it leaves it alone. Refused if the resulting default language would not be a member of a resulting non-empty set, whichever of the two the call moves. A dataset that maintains several languages gets a closing signal: the fields this call wrote that still carry another maintained language, put there by an earlier write and possibly out of date. A field that did not carry the written language yet is being translated, not corrected, and is never reported. It never blocks -- the remedy is to repeat the call under that language. |
| `dataset_delete` | Delete a registered dataset completely -- its registry entry, all its anchors and the whole model with its version history. The dataset is named explicitly by id or label (as `dataset_list` shows them), never taken from the calling anchor, and the dataset the call itself comes from cannot be deleted. The id of an unregistered dataset from `dataset_list` is accepted too and removes just that dataset, e.g. one left behind by a failed deletion. A dataset that still holds model resources or version history (published versions and deletion records) is only deleted with `confirm=true`; without it the call is refused and names how many resources of which type and how many history entries would be lost |
| `dataset_list` | List all registered datasets with their anchors, identities, description, default language and maintained language set, plus any unregistered datasets (adoptable with `dataset_adopt`, removable by passing the id to `dataset_delete`) |

Store report -- generic, cross-BC read path (readOnly; works for any BC without type mapping):

| Tool | Description |
|------|-------------|
| `store_overview` | Compact text digest of the dataset (prefix legend, type counts, entity rows with `resource_get` drill-down, integrity hint). Its drill-down handle is the business code if exactly one resource carries it, else the full IRI, never a prefixed name; a named child (an IRI with a `#`, such as a considered option of a decision) is no handle of its own, its line points to the resource holding it; `text_search` names a resource by the same code (the IRI if the code is ambiguous) and, for a resource without a code, falls back to a prefixed name before the IRI. `resource_get` reads every one of these forms + writes a self-contained HTML report and returns its path. A resource with neither a label nor a business id (e.g. a use case's flow steps) is summed into one trailing count per type in the text digest instead of listed one row at a time -- drill into its owning resource via `resource_get` to see it (kogn-io/arknet#605). The report reads as the model rather than as triples -- use cases with their numbered flow, requirements with their acceptance criteria, glossary, bounded contexts -- and keeps a raw section for everything no bounded context claims, so nothing in the store can hide from it. References show the term itself rather than its running number, and requirement and bounded-context prose is marked up against the glossary: a mention the model links to becomes a link, a mention of a glossary term with no such link is flagged as a gap -- the link is only ever created by an explicit edge in a `submit` document, so text and model drift apart by default. A card's title, its description-like fields and its positioned items (flow steps, extensions, acceptance criteria) carry a client-side language switch when the store holds more than one language for them, toggled from the report's own toolbar -- no server round-trip needed. Every card also carries a "Referenced by" detail listing every incoming edge that points at it, with predicate and link to the referencing card, so a term's card shows who uses it without a separate `impact_analysis` call. It also writes a second self-contained file, `store-specification.html`, next to the report and returns its path too: the same model as a requirements document for business readers (participants, processes, requirements, constraints, glossary, and a closing coverage chapter that lists the requirements without a process and the processes without a requirement, left out when there are none) -- only the chapters are numbered, every resource heading below them starts with its business code (`FR-3`, `UC2`), rationale, acceptance criteria and use-case deviations are folded -- without decisions, bounded contexts or internal IRIs, in the dataset's default language |
| `resource_get` | One or more resources of any type in one call (up to 50 handles, separated by commas or spaces; an IRI may contain commas: angle brackets around it always delimit it exactly, a space after it is enough unless it ends in a comma or contains `,https://`), rendered from their shapes: business code, type and label, status, created and last changed, the fields in `describe` order, owned children in their order with their own fields, every edge as the target's code and label, statements outside the shapes, and the incoming edges grouped by property; an incoming edge whose property carries an inverse label (`arkres:inverseLabel`) is a field of its own, named `^` and the property, right after that property's own field -- a decision shows the decisions it supersedes this way, under `^arkarch:supersededBy` -- and other inverse and symmetric edges the ontology declares are merged into one field. A multilingual field shows one value in the display language (`displayLocale`), marked `[fallback: tag]` when it is not in that language; `allLanguages=true` shows every language. A handle is a business code (`FR-1`), a full IRI, or a prefixed name over the prefixes of the shipped ontologies (`describe` lists them too); one that names nothing answers `NOT FOUND` with the reason without failing the others, and a blank node is never a handle. A deleted resource, addressed by IRI or by its retained business code, answers with when it was deleted and the fields of its last published version; a code the startup migration retained for a resource deleted before versioning answers that it was deleted, the code stays taken, deletion time and content not recorded. Part of the generic resource-access component, offered by every daemon |
| `store_check` | Checks the stored model against what the dataset declares about itself and reports what is decidable -- read-only, changing nothing and refusing nothing. Pick rules with `checks`, or omit it to run all of them; four exist today. `LANGUAGE` lists every field that carries at least one language-tagged value but not one for each language the dataset maintains (`dataset_update languages`), as a table of resource, type, field and missing tags -- a positioned child resource with no code of its own is named by its owner's code plus its position (`FR-1 acceptanceCriterion#2`). A dataset that declares no maintained language set gets an explicit "not checked" instead of a clean result: with no declared set there is no target state to be incomplete against. What it does not see travels in its own output: a field carrying no language-tagged value at all is indistinguishable from one that is simply not multilingual, and it judges presence per language only, never whether one language's text is still a current translation of another's. `ROLE_TERM_DUPLICATE` lists every role (`arkact:Role`) and glossary term (`skos:Concept`) that carry the same name, compared case-insensitively and trimmed across every language variant of the role's name against the term's `skos:prefLabel` -- a report only, roles and terms stay independent of each other; synonyms, near-matches and two roles or two terms sharing a name are not seen. `STEP_ACCEPTANCE` lists every main-flow use-case step (`arkreq:mainStep`) that no acceptance criterion stands behind, along the two-hop backwards path step -> `arkreq:realises` -> requirement -> `arkreq:acceptanceCriterion` -- the criterion hangs off the requirement, not off the step. Its two cases stay in two tables: a step realising no requirement at all is a missing edge, a step whose realised requirements carry no criterion is an incomplete requirement, and one criterion on one realised requirement is enough for the step to count as covered. Extension steps are out of scope rather than reported -- they carry no `realises` edge at tool level (kogn-io/arknet#317) -- and that limit, like the rest of what the check cannot see, travels in its own output. Every `store_check` section ends with the same two lines: what the rule checks and what it does not see. `ORPHAN` (kogn-io/arknet#473, folded in from the former standalone `orphan_check` tool) lists orphaned artefacts: requirements no use case satisfies (`oslc_rm:satisfies`) or realises (`arkreq:realises`), glossary terms never referenced (neither used by a requirement, a use case or an architecture decision (`arkarch:usesTerm`, kogn-io/arknet#393), nor a bounded context's ubiquitous language or delimited term, nor another term's broader term or related peer), text mentions of a term missing its `usesTerm`/`ubiquitousLanguageTerm`/`broader`/`related` edge (for a bounded context, a `delimitsTerm` edge to the term covers its mention too) (scanning a requirement's/use case's/bounded context's/architecture decision's own text, kogn-io/arknet#406, and a term's own definition), and constraints no requirement or use case is bound by via `constrainedBy` -- each list shown only when non-empty. The two mention lists (counted mentions and the hints below) read one line per term -- code, label, number of sources, most mentioned first -- with the sources grouped by the field(s) they name the term in (e.g. `description+criterionText: FR-3, FR-5; stepText: UC2`); the missing edge follows from the source's type and is named once in a legend. `withMentions=false` drops both mention lists and keeps every count; without it they are shown, also for `checks=[ORPHAN]`. Two kinds of mention are downgraded to a separate hint list that is shown but not counted as a finding (kogn-io/arknet#697): a term named only in an acceptance criterion, and a term whose every normative hit sits in the same sentence as a reference to another resource (its business code, e.g. `FR-12`) that already carries the edge to that term (sentence = text between `.` `!` `?` `;` `:` or a line break; the dot of a common abbreviation (`lt.`, `vgl.`, `z. B.`, `e.g.`, ...) does not end it, so `lt. FR-12` covers; every other `.` counts; a term's own definition is exempt from this rule). The text-mention match is literal and whole-word, not stem-based, so it also flags everyday words used in their ordinary sense (e.g. "role", "term", "dataset") -- a hit there is a reading hint for a human, not a finding that demands an edge (kogn-io/arknet#582). Two rules narrow the matches (kogn-io/arknet#696): a hyphen is part of a term's word (`Kontoauszug-Import` does not name `Kontoauszug`), and in text tagged with a noun-capitalising language (German) a capitalised single-word term matches only at a capitalised occurrence. Business codes are the exception: a hyphen after a code separates, so `FR-3-Regel` still references `FR-3` |
| `resource_list` | The resources of the dataset, one compact line each (code, type, label, status) in the order of their business codes, for one type (`type`: a resource class as prefixed name or label, subclasses included) or, without `type`, for all of them. `status` filters, and needs a type whose resources have a status field. A compact listing shows at most 200 lines, `full=true` renders each resource as `resource_get` does, at most 50 per call; what is not shown is counted with the offset that continues the listing, never cut silently. A label not in the display language (`displayLocale`) is marked `[fallback: tag]`; a resource without a label shows its type and code. Types are listed by `describe`. Part of the generic resource-access component, offered by every daemon |
| `resource_history` | The versions the model view leaves out: the publish state of a resource, when it was created and last changed, and every entry the versioning recorded for it, oldest first -- a publish naming a content-addressed version, or the tombstone of a delete. Same handles as `resource_get`, one per call; for a deleted resource the history also carries the deletion record (when it was deleted and the fields of its last version; for a deletion from before versioning only that it was deleted, with no entries). Every write publishes a version at once; there is no separate publish step. A resource written past the tools has an empty history (not an error). Each entry names the actor its write named as creator, or `actor not given`, and its comment, where a write through `submit` records the client software (see "Name who writes"). Part of the generic resource-access component, offered by every daemon |
| `text_search` | Free-text search over every literal of the dataset -- substring match, case-insensitive, across every field and every language tag. Finds text `impact_analysis` cannot see: that tool only follows a fixed set of edges, so a mention with no backing edge is invisible to it. Each hit names the resource it was found under as a handle `resource_get` reads (its business code; the full IRI if more than one resource carries that code; a prefixed name or the IRI if it has none), the matched field, the language tag and a short snippet; a hit on a step or acceptance criterion -- neither carries a business id of its own -- is reported under its owning use case or requirement instead, with the edge it was reached through. A node no resource owns, such as an orphaned blank node, shows as stored (`_:...`), which is no handle `resource_get` accepts. The optional `type` keeps only matches in resources of that class (prefixed name or label; `describe` lists them). Hits are grouped by resource; at most 200 matches are shown, and a trailing `NOT SHOWN: n more of m matching statements` line says how many were left out -- narrow the query or pass a `type`. An empty query is rejected. Part of the generic resource-access component, offered by every daemon |

`store_overview`'s HTML report is also reachable directly in a browser at
`http://127.0.0.1:47331/report?datasetAnchor=<your-registered-anchor>` -- a
second, additive way to view the same rendering `store_overview` already
writes to disk, for opening it without going through an agent first. It shares
the daemon's loopback-only trust boundary: a request with a `Host`
header naming anything other than `127.0.0.1`/`localhost` is rejected, the
same DNS-rebinding defense the MCP endpoint itself enforces.
The business-reader specification is served the same way at
`http://127.0.0.1:47331/specification?datasetAnchor=<your-registered-anchor>`.

Traceability -- readOnly graph traversal over the same store snapshot (no second SPARQL path):

| Tool | Description |
|------|-------------|
| `trace_matrix` | Per requirement (FR/NFR, headed by business code and title): the glossary terms used (`arkreq:usesTerm`) and the realizing use case(s) (via the step flow). Reports edges only, not whether a listed term or use case covers the requirement's content; the output says so. An optional `withTerms` flag (default `true`) set to `false` leaves out the term lists -- about half of the answer on a large dataset -- and keeps the realizing use cases |
| `orphan_check` | Deprecated (kogn-io/arknet#473): alias for `store_check` with `checks=[ORPHAN]` (see below), returning the very same rendered section plus a trailing deprecation notice. Kept for now because kogn-io/arknet-plugin still calls it from its skills; removal is a later step |
| `impact_analysis` | Transitive "who references this" closure for a resource handle -- what is affected if X changes, following the requirement/use-case/glossary/bounded-context edges plus a role's `filledBy` and an ADR's `addressesRequirement`/`affectsContext`/`usesTerm` backwards and its `supersededBy` forwards (see sample below). An optional `directOnly` flag (default `false`) reports only the direct (one-hop) dependents instead of the full transitive closure (kogn-io/arknet#608) |
| `role_usecase_matrix` | Raw bipartite view of role/use-case involvement (`arkreq:primaryRole`/`supportingRole`), in both directions -- no clustering, no bounded-context judgement |
| `term_cooccurrence` | Which glossary terms are named together in the same requirement or use-case text -- literal text co-occurrence only (same matching rules as `store_check` `ORPHAN`: whole-word, hyphen part of the word, capitalised single-word terms case-aware in German text), not a model-edge comparison; raw data for spotting a shared term vs. a homonym with two meanings |

```
> impact_analysis(handle: "TERM-4")

# Impact analysis -- target: TERM-4 [Concept] "Order"

## Transitively affected (4)
- FR-1 [FunctionalRequirement] "Place an order from a confirmed cart"
- FR-2 [FunctionalRequirement] "Authorise the payment before the order is placed"
- FR-3 [FunctionalRequirement] "Confirm the placed order to the customer"
- UC1  [UseCase] "Place an order"
```

Backup -- every registered dataset in one call, or only the one this call addresses:

| Tool | Description |
|------|-------------|
| `dataset_export` | Export a complete RDF store (every named graph, including the versioning graphs and dataset self-description -- unlike `store_overview`, this hides nothing) as a `.trig` file into a timestamped subdirectory of a configurable export directory. Each dump ends with an `export-metadata` graph of its own naming the server version, its build time, the export time and the `owl:versionInfo` of every shipped ontology module -- output only, never written into the store, so dropping that one graph leaves exactly the dataset. Exports every registered dataset by default; pass `datasetOnly=true` to export only the dataset the call addresses through its anchor. There is no matching import/restore tool yet -- a dataset restored by hand is claimed back into the registry with `dataset_adopt` |

### Storage model (store-first)

The model lives primarily in the local RDF store (kognio-rdf), **persistent
across sessions** -- not in-memory and not in a Turtle file. A registered dataset
holds exactly one model, so the dataset boundary is the data
boundary: two datasets share no requirement, no use case, not one glossary term.
Default location `~/.arknet/rdf`, configurable via `arknet.rdf.storage`.
The `arknet.iri.*` settings in `application.properties` name the stored data and are not
meant to be overridden: under another value the daemon no longer finds existing datasets
and resources.

**Managing the model:** through the generic `submit` tool -- a Turtle document of
activities, applied whole or not at all; `describe` explains each resource type with a
runnable example -- not by text-editing a `.ttl`. SHACL validation applies uniformly at
the store's write gate: an invalid write is rejected and nothing is persisted.

**Upgrading a client:** a dataset was called a project up to v0.15.2. Every `.mcp.json` that
sends `X-Arknet-Project-Anchor` has to send `X-Arknet-Dataset-Anchor` instead, the tools
`project_*` are `dataset_*`, and the parameter `projectAnchor` is `datasetAnchor`, on the tools
as well as in the URLs of `/report` and `/specification`. The parameter `project` of
`project_delete` is `dataset` of `dataset_delete`, and `projectOnly` of `project_export` is
`datasetOnly` of `dataset_export`. The old names are not accepted any more; the stored data
stays as it is.

**Upgrading a store:** this version opens a dataset only if it ran all
schema migration steps up to v0.15.0; it carries no step of its own that runs at start.
A dataset from an earlier version, or a restored `dataset_export` dump of one, is left
untouched and refused while the other datasets of the store keep working: tool calls
on it answer that it lacks retired migration steps, and the daemon log names them
under `schema migration`. To upgrade a store last run on v0.13.0 or v0.14.0, start the
v0.15.0 image once on the same storage directory, which migrates every dataset, then
start this version. A store last run on an earlier version goes through the v0.13.0
image first, then v0.15.0; in that v0.13.0 run, a dataset a later version already
migrated shows up as an error in the log, because it records a step v0.13.0 does not
know, and the other datasets migrate.

In the v0.15.0 run, step `0910-adr-legacy-supersedes-removed` turns each legacy
`arkarch:supersedes` edge into the `arkarch:supersededBy` edge on the superseded
decision, adding it where that decision does not record it yet, removes the legacy
edge, and lists in the daemon log each `arkarch:supersededBy` edge it adds and each
legacy edge that points at no stored decision, which it removes without a counterpart.
A decision that ends up with two successors this way, or with a successor but without
the status `Superseded`, is listed with its violation in the migration log, and no write
to it passes until one `submit` document repairs it. The repair depends on the
decision's status:
- `Accepted`: an `Update` whose `arkres:set` names the right, accepted successor as its
  `arkarch:supersededBy`, which replaces every edge, together with the status
  `arkarch:Superseded`. If that successor is not accepted yet, the same document
  accepts it first, or an `Update` with `arkres:clear arkarch:supersededBy` removes the
  edges and leaves the decision `Accepted`.
- `Superseded`: an `Update` whose `arkres:set` names the right successor as its
  `arkarch:supersededBy`; without a status change, the successor's status is not checked.
- `Proposed`, `Rejected` or `Deprecated`: these cannot move to `Superseded`, so an
  `Update` with `arkres:clear arkarch:supersededBy` removes the edges instead.

Once a store ran on 0.13.0 or later, do not start 0.12.0 or an earlier image on it
again: it does not know the renamed vocabulary IRIs and would read the data wrongly.
Once v0.14.0 or later migrated a dataset, v0.13.0 refuses it as well, for the unknown
step `0910-adr-legacy-supersedes-removed`. The way back to an older image is the backup
a daemon takes before it migrates a dataset, described below.

Before it changes a dataset, the daemon backs it up: a byte-exact copy of the
dataset's directory in `.arknet-backups/` inside the storage directory
(`~/.arknet/rdf/.arknet-backups/` with the documented mount, `/data/rdf/.arknet-backups/`
inside the container), one directory per dataset and backup time, with a
`backup.txt` next to the copy naming the dataset id, the daemon version and the
due steps. The log names the path and size of each backup. A dataset whose
backup fails (disk full, no write permission) is not migrated and is refused
until a later start backs it up and migrates it; the log says why. Only a
dataset with a migration due is backed up. To restore one, stop the daemon,
replace the dataset's directory in the storage directory with the copy, and
start the previous image or wait for a corrected one - a daemon that still
carries the migration migrates the restored copy again. arknet never deletes a
backup; delete old ones by hand.

The formerly tolerated file-based `arknet_*` tools
(`arknet_load`/`arknet_validate`/`arknet_query`/`arknet_generate` from a `.ttl`)
have been removed -- store-first is the only model lifecycle, no parallel file
truth anymore.

## Modules

| Module | Description |
|--------|-------------|
| `arknet-product-requirements` | Context parent of the Bounded Context "Product & Requirements" (`packaging=pom`, aggregation only): holds the ontology module `arknet-product-requirements-ontology`; requirements, constraints and use cases are resources written through `submit` |
| `arknet-product-requirements-ontology` | Ontology module of the Bounded Context "Product & Requirements" (.ttl resources only, no Java): `arknet-requirements.ttl` and `requirements-shapes.ttl`, listed in `META-INF/resource-engine/ontology.index` |
| `arknet-domain-modelling` | Context parent of the Bounded Context "Domain Modelling" (`packaging=pom`, aggregation only): holds the ontology module `arknet-domain-modelling-ontology`; glossary terms, bounded contexts and context relationships are resources written through `submit` |
| `arknet-domain-modelling-ontology` | Ontology module of the Bounded Context "Domain Modelling" (.ttl resources only, no Java): `arknet-ddd.ttl`, `ul-shapes.ttl` and `arknet-shapes.ttl`, listed in `META-INF/resource-engine/ontology.index` |
| `arknet-architecture-decisions` | Context parent of the Bounded Context "Architecture & Decisions" (`packaging=pom`, aggregation only): holds the ontology module `arknet-architecture-decisions-ontology`; no vocabulary module (ADR-57); architecture decision records are resources written through `submit` |
| `arknet-architecture-decisions-ontology` | Ontology module of the Bounded Context "Architecture & Decisions" (.ttl resources only, no Java): `arknet-architecture.ttl` and `architecture-shapes.ttl`, listed in `META-INF/resource-engine/ontology.index` |
| `arknet-actor` | Context parent of the Bounded Context "Actor" (`packaging=pom`, aggregation only): holds the ontology module `arknet-actor-ontology`; no vocabulary module (ADR-57); actors and roles are resources written through `submit` |
| `arknet-actor-ontology` | Ontology module of the Bounded Context "Actor" (.ttl resources only, no Java): `arknet-actor.ttl` and `actor-shapes.ttl`, listed in `META-INF/resource-engine/ontology.index` |
| `resource-engine-dataset-ontology` | Ontology module of the Bounded Context "Dataset Registry" (.ttl resources only, no Java): `arknet-project.ttl` and `project-shapes.ttl`, listed in `META-INF/resource-engine/ontology.index` |
| `resource-engine-dataset` | The Bounded Context "Dataset Registry" and its one component (core + kognio-rdf out-adapter + MCP/Spring AI in-adapter, beside the ontology module `resource-engine-dataset-ontology`; no vocabulary module, ADR-57): the dataset registry, mapping a client's opaque anchor to the dataset that holds its data, and the operations on a dataset as a whole (`dataset_delete`, `dataset_adopt`, the backup `dataset_export`); unlike the other contexts it is not itself dataset-scoped |
| `arknet-model-analysis` | Context parent of the Bounded Context "Model Analysis" (`packaging=pom`, aggregation only): holds the vocabulary module `arknet-model-analysis-shared` (the IRI constants of the published language of the model contexts, read by both components) and the two components `arknet-model-evaluation` and `arknet-store-report` below |
| `arknet-model-evaluation` | Component of the Bounded Context "Model Analysis" (core + kognio-rdf out-adapter + MCP/Spring AI in-adapter): a read-only evaluation of the model across every other context -- traceability matrix, impact analysis, role/use-case matrix, term co-occurrence, and the `store_check` checks (language gaps, role/term name duplicates, step-acceptance coverage, orphans) and `adr_check` over the decision records. Owns no resource of its own and never writes |
| `arknet-store-report` | Second component of the Bounded Context "Model Analysis" (core + resource-access and kognio-rdf out-adapters + MCP and web in-adapters): `store_overview` (text digest plus the HTML report and the specification as files) and `GET /report`, `GET /specification`; reads its cards through the rendering of generic resource access and the digest from a store snapshot. Owns no resource and never writes |
| `resource-engine-access` | Component outside every Bounded Context (ADR-69; api + core + rendering-api + rendering + kognio-rdf out-adapter + MCP in-adapter, Maven parent directly under `resource-engine`): generic access to the resources of every context. It reads each resource type at runtime from the ontology and the shapes and names no namespace of a context in its code; its own vocabulary is `arkres:`. The readable rendering (`rendering-api`, `rendering`) is a layer above the reads of the stored statements that an application can leave out or replace by its own (ADR-83) |
| `resource-engine-starter` | Spring Boot auto-configuration outside every Bounded Context (ADR-73): wires generic resource access for an application that writes resources from Java and reads them as RDF, without the readable rendering, dataset registry, MCP or model analysis. `arknet.rdf.storage`, `arknet.iri.resource-base` (the base of the IRIs of new resources, ADR-76) and `arknet.iri.graph-base` (the base of the internal graph names) are mandatory; the store opening, the identifier factory and the display language are replaceable beans. It brings no storage backend: the application includes exactly one itself at runtime scope, for example `resource-engine-backend-rdf4j`, and does not start without one or with two (ADR-75) |
| `resource-engine-rendering-starter` | Auto-configuration on top of it (ADR-83): adds the readable rendering, resources with field labels, resolved references and history, listings and text search from Java (`ReadResources`, `ListResources`, `ResourceHistory`, `FindText`), without dataset registry or MCP |
| `resource-engine-dataset-starter` | Auto-configuration on top of both (ADR-73): adds the dataset registry and the MCP tools, without model analysis. `arknet.export.dir`, `arknet.iri.registry-base` (the base of the IRIs of datasets, anchors and exports) and `arknet.iri.server-agent` (the IRI an export names the exporting software by) are mandatory; the storage backend is the application's to include here as well |
| `arknet-app` | MCP server (Streamable HTTP, local daemon) + composition root: wires the generic resource-access component (`describe` and `submit` as the one write path, `resource_get`/`resource_history`/`resource_list`/`text_search` as the read path), the dataset and model-analysis hexagons (the latter including `adr_check`) via a shared DatasetLifecycle on the RDF4J storage backend it includes, and the store report of model analysis (`store_overview`, `/report`, `/specification`). The traceability read path (`trace_matrix`, the deprecated `orphan_check` alias, `impact_analysis`, `role_usecase_matrix`, `term_cooccurrence`) and the generic check path (`store_check`) are `arknet-model-evaluation`'s tools, wired here like every other component's |
| `resource-engine-kernel` | DDD shared kernel: domain building blocks shared by several BCs (`DatasetKey`, opaque `ResourceId`/`ResourceIdFactory`, `DisplayLocale`/`LocalizedLiteral`) |
| `resource-engine-permission` | The user on whose behalf an application calls the resource engine (`User`), part of no component (ADR-81); neither checked nor stored |
| `resource-engine-ontology` | The vocabulary of generic resource access, `arkres:` (.ttl resource only, no Java): `arknet-resource.ttl`, listed in `META-INF/resource-engine/ontology.index` |
| `arknet-ontology` | arknet's OWL ontologies and SHACL shapes outside every bounded context (.ttl resources only, no Java): the core vocabulary, listed in `META-INF/resource-engine/ontology.index` |
| `resource-engine` | Maven parent of the generic core (`packaging=pom`, no code): every `resource-engine-*` module lies below it, with the group id and package root `io.kogn.resourceengine`. None of them depends on an `arknet-*` module, at any scope; arknet is an application built on it |
| `resource-engine-persistence` | Technical support for the kognio-rdf adapters, write and read alike: the shared SHACL write gate (validate-before-commit), the shared write funnel, `ExportMetadata` (the envelope appended to every `dataset_export` dump), and the type-independent read path (`StoreReader` and its read model) that `arknet-app`'s generic tools and `arknet-model-evaluation`'s evaluations both read; also the ports of a storage backend the RDF library has none for (`StorageBackend`, `TurtlePrefixes`) |
| `resource-engine-backend-rdf4j` | Storage backend on RDF4J, part of no component (ADR-74): opens the store, backs a dataset up before a migration, validates shapes, reads Turtle and writes graphs behind technology-neutral ports. The only production code that names RDF4J |
| `resource-engine-mcp-support` | Technical support for the driving MCP adapters and the composition root: dataset-anchor resolution (`DatasetResolver`/`ResolvedDataset`), the stale-translation hint of `submit` and `dataset_update` with the field-language lookup behind the latter, the dataset line that closes a writing answer (`WriteResponse`), the shared MCP parameter descriptions, and `FileNameSanitizer` for the file names `dataset_export` and `store_overview` write -- consumed by every `*-adapter-mcp` module and `arknet-app` |
| `resource-engine-persistence-test` | Test-side counterpart to `resource-engine-persistence`: shared `DatasetLifecycle`/`DatasetHandle`/`DatasetTx` decorators that pin a deterministic write interleaving for real-store concurrency tests, and an example vocabulary (a library) that generic resource access is tested with; consumed at test scope only |
| `arknet-model-rules-tests` | Tests of the rules in the shipped ontologies and shapes, run through generic resource access against a real store (only `src/test`, no production code) |
| `arknet-architecture-tests` | ArchUnit rules for the dependency invariants the module cut cannot enforce (only `src/test`, no production code) |

## Ontology

Modular layout under the namespace `https://w3id.org/arknet/`:

Active modules (consumed by a bounded context or a component). Each Maven module named below lists its live files in `META-INF/resource-engine/ontology.index`; generic resource access finds the files of the bounded contexts through these indices. The `w3id.org/arknet/` redirect maps a namespace `<name>` to the published `arknet-<name>.ttl` of the same name (`core`, `ddd`, `actor`, `requirements`, `provenance`, `project`, `architecture`, `resource`, `privacy`, `process`):

| Module | Maven module | Prefix | Concepts |
|--------|--------------|--------|----------|
| `arknet-core.ttl` | `arknet-ontology` | `arknet:` | Generic utility vocabulary (name, description, `position` -- the order of every child resource, ...), reusable across every module |
| `arknet-ddd.ttl` | `arknet-domain-modelling-ontology` | `arkddd:` | BoundedContext with its subdomain classification as a flat field (`subdomainType`, `SubdomainType`), ContextRelationship, RelationshipType -- the strategic-DDD concepts the generic `submit` path actually writes. Namespace shared with the parked `arknet-ddd_parked.ttl` below (Domain, Subdomain, ContextMap, tactical DDD) |
| `arknet-actor.ttl` | `arknet-actor-ontology` | `arkact:` | Actor (a `prov:Agent` subclass), HumanActor, SystemActor, LegalActor, GroupActor -- split out of `parked/arknet-process.ttl`; the only slice of that module a BC touches -- plus Role and its occupancy edge `filledBy` (Role -> Actor, multi-valued, optional; ADR-37). Both the Actor taxonomy and Role are written through `submit`; a use case resolves its `primaryRole`/`supportingRole` by `ROLE-N` code. Namespace `https://w3id.org/arknet/actor#` |
| `arknet-requirements.ttl` | `arknet-product-requirements-ontology` | `arkreq:` | Requirement (FR/NFR), UseCase, Constraint, Priority (MoSCoW), Status; property names without a class prefix (`goal`, `precondition`, `postcondition`, `statement`, `realises`), steps and acceptance criteria ordered by `arknet:position` |
| `arknet-project.ttl` | `resource-engine-dataset-ontology` | `arkprj:` | Dataset, Anchor, AnchorType -- the registered store identity -- plus its two language fields: `defaultLanguage` (single-valued fallback) and `maintainedLanguage` (multi-valued commitment) |
| `arknet-architecture.ttl` | `arknet-architecture-decisions-ontology` | `arkarch:` | ADR, its text properties (`context`, `decision`, `status`), consequences (`statement`) and considered options (`rationale`, `outcome`), the supersededBy/relatedTo/addressesRequirement/affectsContext/usesTerm relations and the five ADRStatus individuals -- the ISO-42010 slice the generic `submit` path actually writes. Namespace shared with the parked `arknet-architecture_parked.ttl` below |
| `arknet-resource.ttl` | `resource-engine-ontology` | `arkres:` | Activity and its kinds Create, Update, AddTo, RemoveFrom, UpdateIn, Delete with their properties, and the rule data the shape files carry for generic access (ResourceType, codePrefix, childKind, orderedBy, and the status rules initialStatus, Transition/transition with fromStatus, toStatus and condition, deletableIn, and the before/after rules FieldGroup/fieldGroup with groupField and editableIn, immutable, and Default/default with defaultField, defaultValue and today, the uniqueness rule UniqueKey/uniqueKey with keyField and UnorderedPair/unorderedPair with pairField, whenField and whenValue, and the reading hints labelField and inverseLabel) -- the vocabulary of `resource-engine-access`, not the namespace of a Bounded Context; no resource of the model is typed with one of its classes |

Parked modules (under `src/main/resources/parked/` of the Maven module named, no BC consumes them yet; published like every other `.ttl`, but not listed in an `ontology.index`):

| Module | Maven module | Prefix | Concepts |
|--------|--------------|--------|----------|
| `arknet-ddd_parked.ttl` | `arknet-domain-modelling-ontology` | `arkddd:` | Domain and Subdomain as classes with their edges (`partOf`, `hasContext`, `hasSubdomain`), ContextMap, plus the full tactical-DDD layer (Aggregate, Entity, ValueObject, DomainEvent, Command, Query, DomainService, Repository, Factory, Policy, Saga, Invariant); no BC, no Java reference. Shares its namespace with the active `arknet-ddd.ttl` above (BoundedContext, SubdomainType) |
| `arknet-process.ttl` | `arknet-actor-ontology` | `arkproc:` | Process, Step, State, StateTransition, BusinessRule, Outcome -- `Actor` moved to `arknet-actor.ttl` above; the rest is unconsumed and `arkproc:Step` predates/duplicates the live `arkreq:Step` (different properties entirely) -- reconcile before reviving |
| `arknet-architecture_parked.ttl` | `arknet-architecture-decisions-ontology` | `arkarch:` | Architecture, ArchitectureDescription, Stakeholder, Concern, Viewpoint, View -- the rest of the ISO-42010 architecture description; no BC, no Java reference. Also the flat decision texts `adrConsequences`/`adrAlternatives` that consequences and considered options replaced, removed from stored records by the schema migration, and `supersedes`, the newer decision's side of a succession, which the schema migration turns into `supersededBy`. Shares its namespace with the active `arknet-architecture.ttl` above (ADR) |
| `arknet-requirements_parked.ttl` | `arknet-product-requirements-ontology` | `arkreq:` | Milestone and Release (a `doap:Version` specialisation) with their properties and the milestone states, `plannedFor`/`deliveredIn`, and the step fields `stepLabel`/`stepOutcome`; no write path, no Java reference. Shares its namespace with the active `arknet-requirements.ttl` |
| `arknet-privacy.ttl` | `arknet-ontology` | `arkpriv:` | DataCategory, LegalBasis, ProcessingPurpose, DataSubjectRight, TechnicalMeasure, PrivacyImpactAssessment |
| `arknet-provenance.ttl` | `arknet-ontology` | `arkprov:` | Revision, head -- the PROV-O-based revision trail of earlier versions; no writer, the versioning of resources is done by the library |

Not created yet (no file at all, just an intended future namespace):

| Module | Prefix | Concepts |
|--------|--------|----------|
| `arknet-tech.ttl` | `arktech:` | Service, Container, API, Database (planned) |

The ontology and shape files of the most recently published release are served flat under `https://kogn-io.github.io/arknet/ontology/<file>.ttl` (GitHub Pages); every `.ttl` under a module's `src/main/resources/` is copied there, parked modules included.

## Architecture

Pipes & Filters (**not implemented** -- no generating output path, store-first
is the only model lifecycle):

```
Turtle (.ttl) -> Parse -> Validate (SHACL) -> Triple Store (RDF4J) -> SPARQL -> Mustache -> AsciiDoc -> HTML/PDF
```

What is actually lived today is store-first (MCP write tools -> RDF4J store ->
generic read path `store_overview` and the read tools `resource_get`/`resource_history`/`resource_list`/`text_search`, see above).

## Origin

Consolidated from three projects:

- **doc42** -- walking skeleton (Java/RDF4J pipeline)
- **dddprocess** -- DDD process ontology (state machines, gap analysis)
- **ddd-forge** -- Claude plugin (privacy ontology, AI skills)

## License

Licensed under the [Apache License, Version 2.0](LICENSE).
