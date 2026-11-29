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
  - [Register your project](#register-your-project)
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
| An AI agent reads prose and guesses whether two documents mean the same thing by "the customer". | The agent calls `term_get`/`req_get`/`uc_get` over MCP and gets back the same model every other client sees -- one glossary, one term, one meaning. |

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
   once and [register your project](#register-your-project).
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

The arknet MCP server is a single, long-lived process that serves **all** arknet
projects on the machine over Streamable HTTP at `127.0.0.1:47331` -- it is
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
volume (`arknet.export.dir`) is where `project_export` writes its backups --
without it, the fallback export dir defaults to the container's root
filesystem and every `project_export` call fails with an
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

Compose names the project after the checkout's directory unless told otherwise.
Run from a git worktree or a checkout under another directory name, a plain `docker compose up`
therefore starts a second project, which fails on the published port while the old daemon keeps
running.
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
startup, before it opens any project's dataset, so a second instance now fails
immediately on its own start -- not just once a call happens to reach a
project the first daemon already opened. This applies to every client that
talks to arknet, including any custom subagent configuration you write
yourself: point it at the one running daemon's HTTP endpoint
(`http://127.0.0.1:47331/mcp`), never at an inline/stdio server definition of
its own.

### Which build is running?

One daemon serves every project and nobody restarts it on a schedule, so a
stale daemon looks exactly like a current one until it answers with a tool
schema, a field or a status it should no longer have. The running build
therefore says its own version in three places, from one source:

- the MCP `initialize` handshake -- `serverInfo.version`, which every client
  sees on connect;
- every `project_export` dump, in its own `export-metadata` graph (server
  version, build time, export time, and each shipped ontology module's
  `owl:versionInfo`);
- every **failed** tool call, as a ` [arknet <version>]` suffix on the error
  message.

The version is the release tag or commit sha baked into the image
(`ARKNET_VERSION`), falling back to the Maven version of the jar being run.
A local Compose build reports `dev` unless `ARKNET_VERSION` is set; `scripts/rebuild-daemon.sh`
sets it to the full commit sha plus `-local` (and `-dirty` for an unclean working tree).
A daemon that answers `unknown` was started from a source tree that was never
packaged.

### Register your project

Which project a call hits is decided by an **anchor**: an opaque string your
client presents and the server looks up. `.mcp.json` sends the directory the
Claude Code session was started from, in the header
`X-Arknet-Project-Anchor: ${PWD}`. So **start Claude Code from the project
directory** -- `${PWD}` carries environment-variable semantics, not a dynamic
working directory.

The server never interprets that value: it does not shorten it, parse it, or
guess. An anchor nobody registered is an error, not a route to a default
project. Register once per project, from its directory:

```
project_add(label: "my-project")
```

Working on the same project from a second directory -- a git worktree, another
checkout -- start Claude Code there and attach it:

```
project_attach_anchor(anchor: "/path/to/the/worktree")
```

If you used arknet before projects were registered, your data sits in a dataset
named after the old derived id. `project_list` shows those under "unregistered
datasets"; claim one from the directory it belongs to, and it keeps its data:

```
project_adopt(datasetId: "my-project", label: "my-project")
```

A client that cannot set headers can pass the anchor to any tool instead, via
its optional `projectAnchor` parameter. The header stays the primary path: an
anchor supplied as a tool argument comes from the language model, and a guessed
one that happens to exist would silently hit the wrong project.

The header is not authentication, only project routing at a loopback /
single-user boundary. Because the project comes per call from the
anchor, all projects share this one port without collision.

### Name who writes (optional)

A write through `submit` (offered only with `arknet.resource-access.enabled=true`,
off by default) can name the actor it comes from: the business code of an actor
in the project's own actor register, such as `ACTOR-3`, in the header
`X-Arknet-Actor` next to the anchor header, or in the optional `actor`
parameter of `submit`, which overrides the header for one call. The server
looks the code up in the project the call targets and records that actor as
the creator of every history entry the write adds; `resource_history` shows it
per entry, or `actor not given`. The client software as it names itself in the
MCP handshake (`clientInfo`: name and version) is recorded on the same entries,
with or without an actor.

- A code that names no actor of the project rejects the write with the reason;
  `resource_list` on the actor type lists the codes that exist.
- No header, an empty header and no parameter all mean no actor: the write is
  applied, its entries carry no creator.
- A code counts only in the project that assigned it. Set the header per
  project, never in a configuration that applies to several projects, such as
  a shared plugin `.mcp.json`.
- Both values are self-reported and verified by nobody, like the anchor. They
  tell which actor and which software a client says a write came from, not who
  sent it; `clientInfo` names the software, not whether a person or an agent
  drives it.

### MCP tools

Every writing tool (`*_add`, `*_update`, `*_set_status`, `*_delete`, `*_link_*`, `*_unlink_*`) closes its answer with `project: <name>`, naming the project the call actually hit -- a `projectAnchor` left out falls back to the anchor your transport sent, and used to do so invisibly (kogn-io/arknet#597). A `*_link_*`/`*_unlink_*` call answers with a short one-line confirmation per edge (e.g. `linked FR-3 -> TERM-7 (usesTerm)`) rather than echoing the whole resource back (kogn-io/arknet#600); a `*_update` call that touches a wholesale list field prefixes its answer with a diff line per changed field, computed from the field's state before and after the write, e.g. `usesTerm: removed TERM-22, added TERM-9` (kogn-io/arknet#598).

Requirements (`arknet-requirements`, Component of the Bounded Context "Product & Requirements") -- requirement lifecycle:

| Tool | Description |
|------|-------------|
| `req_add` | Create a requirement (functional / non-functional), with one or more testable acceptance criteria, each its own positioned resource (`arkreq:AcceptanceCriterion`), and an optional `rationale` recording *why* the requirement exists (`arkreq:rationale`). Title, description, rationale and every criterion's text are natively multilingual -- an optional `language` argument tags the literals being written (BCP-47, e.g. `"en"`); omitted, it falls back to the project's configured default language, and rejects the call if the project has none either. An optional `usesTermCodes` list links the glossary terms it uses from the start (each must already exist); `req_link_term` remains the way to add one afterwards without restating the rest |
| `req_list` | List all managed requirements |
| `req_get` | Fetch a single requirement by identity (e.g. FR-1, NFR-7). An optional `displayLocale` argument picks which language variant of a multilingual title/description/rationale/acceptance-criterion text to return, falling back to the calling project's `defaultLanguage`, then to an untagged value |
| `req_set_status` | Change lifecycle status (PROPOSED / ACCEPTED) |
| `req_link_term` | Link a requirement to one or more glossary terms of the ubiquitous language it uses, in one call (`arkreq:usesTerm`; each term must already exist). Linking an already-linked term is a no-op for that one code; every other code in the list still links. Answers with one short confirmation line per edge. Not atomic across the list: a term that fails to resolve leaves every term named before it already linked. To remove a link, use `req_unlink_term`; `req_update`'s `usesTermCodes` remains the way to replace the whole set at once |
| `req_unlink_term` | Remove a requirement's link to one or more glossary terms, in one call, without restating the rest (`req_update`'s `usesTermCodes` replaces the whole set). Never a silent no-op: a term that is not currently linked is rejected. Not atomic across the list: a term that fails leaves every term named before it already unlinked |
| `req_link_constraint` | Link a requirement to one or more constraints it is bound by, in one call (`oslc_rm:constrainedBy`; each constraint must already exist -- create it first with `constraint_add`). Linking an already-linked constraint is a no-op for that one code; every other code in the list still links. Not atomic across the list: a constraint that fails to resolve leaves every constraint named before it already linked |
| `req_unlink_constraint` | Remove a requirement's link to one or more constraints, in one call. Never a silent no-op: a constraint that is not currently linked is rejected. Not atomic across the list: a constraint that fails leaves every constraint named before it already unlinked |
| `req_update` | Correct a requirement's title, description, rationale and/or MoSCoW priority (each optional, unchanged if omitted -- and this is also how a requirement created without a rationale records one afterwards); append new acceptance criteria, correct an existing one's text by position, and/or remove one or more by position (the survivors renumber consecutively from 1) -- reordering is still not supported, and a position cannot be both corrected and removed in the same call. `usesTermCodes` replaces the requirement's `arkreq:usesTerm` links wholesale: omitted leaves them untouched, an empty list clears them all, a non-empty list is the full set going forward (kogn-io/arknet#540) -- `req_link_term` remains the convenient way to add a single link without restating the rest. `language` scopes a non-omitted title/description/rationale/touched-criterion write to that one language's literal (falling back to the project's default language if omitted, rejecting the call if neither is set), leaving other language variants untouched -- except a stale untagged one, swept away once the resolved tag equals the project's default. A project that maintains several languages gets a closing signal: the fields this call wrote that still carry another maintained language, put there by an earlier write and possibly out of date. A field that did not carry the written language yet is being translated, not corrected, and is never reported. It never blocks -- the remedy is to repeat the call under that language. |
| `req_delete` | Delete a requirement and every triple it carries, including its acceptance criteria -- the whole resource, not a field correction. The typical case is a duplicate, or a promise the project withdrew rather than reworded. The status is deliberately not consulted: an `ACCEPTED` requirement deletes just like a `PROPOSED` one, because a requirement is a promise that changes, not a decision that was taken -- and the duplicate that prompts this is usually an accepted one. Rejected if a decision still addresses it (`addressesRequirement`), a use case satisfies it (`oslc_rm:satisfies`) or one of its steps realises it (`stepRealises`), or another requirement depends on it (`dependsOn`). The code (FR-N / NFR-N) stays taken so it never names two different requirements |
| `req_schema` | The `arkreq:` vocabulary (RequirementType, RequirementStatus, Priority) as data -- definition + allowed values, so a client need not guess |

The same hexagon also carries `arkreq:Constraint` -- a non-negotiable, externally-imposed boundary on the solution space (ISO 29148), not a bounded context of its own. A constraint's type and code are fixed at creation (there is no status to change either), but its text is correctable and natively multilingual:

| Tool | Description |
|------|-------------|
| `constraint_add` | Register a new constraint: `TECHNICAL`, `BUSINESS` or `REGULATORY` (each subtype numbered independently: `TCON-N`/`BCON-N`/`RCON-N`). Title and statement are natively multilingual -- an optional `language` argument tags the literals being written (BCP-47, e.g. `"en"`); omitted, it falls back to the project's configured default language, and rejects the call if the project has none either |
| `constraint_update` | Correct a constraint's title and/or statement, or state either of them in a further language, keeping its identity, code and type unchanged (each text argument optional, unchanged if omitted). `language` scopes the write to that one language's literal (falling back to the project's default language if omitted, rejecting the call if neither is set), leaving other language variants untouched -- except a stale untagged one, swept away once the resolved tag equals the project's default. A project that maintains several languages gets a closing signal: the fields this call wrote that still carry another maintained language, put there by an earlier write and possibly out of date. A field that did not carry the written language yet is being translated, not corrected, and is never reported. It never blocks -- the remedy is to repeat the call under that language. |
| `constraint_list` | List all managed constraints |
| `constraint_get` | Fetch a single constraint by identity (e.g. TCON-1, BCON-1, RCON-1). An optional `displayLocale` argument picks which language variant of a multilingual title/statement to return, falling back to the calling project's `defaultLanguage`, then to an untagged value |
| `constraint_delete` | Delete a constraint and every triple it carries -- the whole resource, not a field correction. The typical case is a record that turned out not to be a constraint at all: something the project decided itself, which belongs in `adr_add` (or `req_add`), not here. Rejected if a requirement or use case still references it via `constrainedBy`. The code (TCON-/BCON-/RCON-N) stays taken so it never names two different constraints |

Ubiquitous Language (`arknet-ubiquitous-language`, Component of the Bounded Context "Domain Modelling") -- glossary terms (SKOS Concepts):

| Tool | Description |
|------|-------------|
| `term_add` | Create a new glossary term (mints a SKOS Concept). An optional `broader` argument names an already-existing term this one specializes (`skos:broader`), an optional `related` list names already-existing terms it is associatively (non-hierarchically) connected to (`skos:related`); an unresolvable code is rejected in either case. Preferred label and definition are natively multilingual -- an optional `language` argument tags the literal being written (BCP-47, e.g. `"en"`); omitted, it falls back to the project's configured default language, and rejects the call if the project has none either. Unlike the definition, the label is the same word under every language tag the term is later given -- only the definition is translated |
| `term_update` | Correct a term's preferred label, definition, broader term and/or related peers, keeping its identity (and all links into it) unchanged (each argument optional, unchanged if omitted). `broader` and `related` are the exceptions to "omitted = unchanged": passing an empty string (`broader`) or an empty list (`related`) explicitly clears what is set, since omitting already means "leave alone" -- rejected if a code does not resolve, if a `broader` would make the term its own (direct or transitive) broader term, or if `related` names the term itself or a term that already points back at it (the pair is stored in one direction only). `related` is symmetric and written in one direction only: it shows on both terms, and a `term_update` rewrites only the edges the term asserts itself. `language` scopes the write to that one language's literal (falling back to the project's default language if omitted, rejecting the call if neither is set), leaving other language variants untouched -- except a stale untagged one, swept away once the resolved tag equals the project's default. `label` given together with `language` must equal the label the term already carries (rejected otherwise, naming it) and only adds that one tag; `label` given without `language` renames the term under every language tag it carries at once. A project that maintains several languages gets a closing signal: the fields this call wrote that still carry another maintained language, put there by an earlier write and possibly out of date. A field that did not carry the written language yet is being translated, not corrected, and is never reported. It never blocks -- the remedy is to repeat the call under that language. |
| `term_list` | List all glossary terms |
| `term_get` | Fetch a single term by identity (e.g. TERM-1). An optional `displayLocale` argument picks which language variant of a multilingual label/definition to return, falling back to the calling project's `defaultLanguage`, then to an untagged value |
| `term_delete` | Delete a term and every triple it carries (label, definition, in every language) -- the whole resource, not a field correction. Rejected if anything else still references it: a requirement's/use case's `arkreq:usesTerm`, an architecture decision's `arkarch:usesTerm`, a bounded context's `ubiquitousLanguageTerm` or `delimitsTerm`, or another term's `broader` or `related` |
| `term_link_related` | Add one or more `skos:related` edges from this term to already-existing peer terms, in one call, without restating the rest. The relation is symmetric and only one direction is ever asserted as a triple: a peer that already asserts `related` towards this term from its own side is reported as already linked rather than getting a second, redundant edge. Not atomic across the list: a code that fails to resolve leaves every peer named before it already linked. Rejected if a code names this term itself. To replace the whole set, use `term_update`'s `related` |
| `term_unlink_related` | Remove one or more `skos:related` edges between this term and already-existing peer terms, without restating the rest (`term_update`'s `related` replaces the whole set). Removes the edge regardless of which side stores it. Never a silent no-op: a peer that is not currently related is rejected. Not atomic across the list: a peer that fails leaves every peer named before it already unlinked |

Use Cases (`arknet-use-cases`, Component of the Bounded Context "Product & Requirements") -- flow-oriented Cockburn use cases (bind FRs via an interaction flow):

| Tool | Description |
|------|-------------|
| `uc_add` | Create a complete use case in one call (goal, role, trigger, numbered step flow with FR references). Title, goal, scope, trigger, precondition, postcondition and every step's/extension's text are natively multilingual -- an optional `language` argument tags the literals being written (BCP-47, e.g. `"en"`); omitted, it falls back to the project's configured default language, and rejects the call if the project has none either. An optional `usesTermCodes` list links the glossary terms it uses from the start (each must already exist); `uc_link_term` remains the way to add one afterwards without restating the rest |
| `uc_list` | List all use cases (id, title, goal). An optional `withSteps` flag (default `false`) also shows each use case's numbered main-flow steps and extensions |
| `uc_get` | Fetch a single use case with resolved steps and FR/role edges plus its `usesTerms`/`constrainedBy` references (e.g. UC1). An optional `displayLocale` argument picks which language variant of a multilingual title/goal/scope/trigger/precondition/postcondition/step/extension text to return, falling back to the calling project's `defaultLanguage`, then to an untagged value |
| `uc_update` | Correct a use case's title, goal, scope, trigger, precondition, postcondition, role references and/or extensions (each optional, unchanged if omitted), and/or individual existing steps' text and/or FR-realises references by position (a listed step's realises set is replaced wholesale, empty to clear it). `newMainSteps` appends steps after the existing ones; `removeMainStepPositions` takes one or more out by position and renumbers the survivors consecutively from 1 -- reordering is still not supported, and a position cannot be both corrected and removed in the same call. A given `primaryRole` replaces the current one and cannot be cleared (a use case always has exactly one); a given `supportingRoles` array replaces the current list wholesale, empty to clear it. `usesTermCodes` replaces the use case's `arkreq:usesTerm` links wholesale, the same tri-state as `supportingRoles` (kogn-io/arknet#540) -- `uc_link_term` remains the convenient way to add a single link without restating the rest. `language` scopes a non-omitted title/goal/scope/trigger/precondition/postcondition/step-text/extension-text write to that one field's/position's literal (falling back to the project's default language if omitted, rejecting the call if neither is set), leaving other language variants untouched -- except a stale untagged one, swept away once the resolved tag equals the project's default. A project that maintains several languages gets a closing signal: the fields this call wrote that still carry another maintained language, put there by an earlier write and possibly out of date. A field that did not carry the written language yet is being translated, not corrected, and is never reported. It never blocks -- the remedy is to repeat the call under that language. |
| `uc_link_term` | Link a use case to one or more glossary terms of the ubiquitous language it uses, in one call (`arkreq:usesTerm`; each term must already exist). One call, one edge per term -- the answer is one short confirmation line per term, not the whole use case. Linking an already-linked term is a no-op. Not atomic across the list: a term that fails to resolve leaves every term named before it already linked. To remove a link, use `uc_unlink_term`; to replace the whole set, use `uc_update`'s `usesTermCodes` |
| `uc_unlink_term` | Remove one use case's link to one or more glossary terms, without restating the rest (`uc_update`'s `usesTermCodes` replaces the whole set). One call, one edge per term. Never a silent no-op: a term that is not currently linked is rejected. Not atomic across the list: a term that fails leaves every term named before it already unlinked |
| `uc_link_constraint` | Link a use case to one or more constraints it is bound by, in one call (`oslc_rm:constrainedBy`; each constraint must already exist -- create it first with `constraint_add`). Linking an already-linked constraint is a no-op. Not atomic across the list: a constraint that fails to resolve leaves every constraint named before it already linked |
| `uc_unlink_constraint` | Remove one use case's link to one or more constraints. `uc_update` has no wholesale field for `constrainedBy` -- this is the only way to remove a link. One call, one edge per constraint. Never a silent no-op: a constraint that is not currently linked is rejected. Not atomic across the list: a constraint that fails leaves every constraint named before it already unlinked |
| `uc_delete` | Delete a use case and every triple it carries, including its flow steps -- the whole resource, not a field correction. A use case carries no status, so a deleted one leaves no trace of ever having been specified: this is for one that should never have been written, not for retiring one the system still has. Rejected if another use case still points at it via `includesUseCase` or `extendsUseCase`. Everything the use case itself points at (`satisfies`, `usesTerm`, `constrainedBy`, `primaryRole`, `supportingRole`, a step's `stepRealises`) goes with it; the requirement, term, constraint or role at the far end is left alone. The code (UC1, UC2, ...) stays taken so it never names two different use cases |

Bounded Context resources (`arknet-bounded-context`, Component of the Bounded Context "Domain Modelling") -- BoundedContext lifecycle (assigns glossary terms to a domain cut). `bc_update` prefixes its answer with a diff line for every list field that came out holding something else than it held before, e.g. `ubiquitousLanguageTerm: removed TERM-22, added TERM-9` (kogn-io/arknet#598):

| Tool | Description |
|------|-------------|
| `bc_add` | Create a new bounded context. Name and domain vision are natively multilingual -- an optional `language` argument tags the literals being written (BCP-47, e.g. `"en"`); omitted, it falls back to the project's configured default language, and rejects the call if the project has none either |
| `bc_list` | List all bounded contexts. Every context relationship a context carries (`bc_link_context`) is shown inline, e.g. `[upstream of: BC-1 (PUBLISHED_LANGUAGE)] [downstream of: BC-5 (CONFORMIST)]`. A context shown under a fallen-back display language carries an inline `[fallback: ...]` tag |
| `bc_get` | Fetch a single bounded context with its linked glossary terms, the terms it delimits itself against (shown apart as `[delimits: ...]`), and every context relationship it carries, rendered the same inline way as `bc_list`. An optional `displayLocale` argument picks which language variant of a multilingual name/domain vision to return, falling back to the calling project's `defaultLanguage`, then to an untagged value |
| `bc_update` | Correct a bounded context's name and/or domain vision, or state either of them in a further language (each optional, unchanged if omitted). `terms` replaces the context's `arkddd:ubiquitousLanguageTerm` links wholesale: omitted leaves them untouched, an empty list clears them all, a non-empty list is the full set going forward (kogn-io/arknet#567) -- `bc_link_term` remains the convenient way to add a single link without restating the rest. Subdomain, `ownedBy` and context relationships stay as created; the code (BC-N) never changes. `language` scopes the write to that one language's literal, leaving other variants untouched -- except a stale untagged one, swept away once the resolved tag equals the project's default. A project that maintains several languages gets the same closing stale-translation signal `constraint_update` describes |
| `bc_link_term` | Link a bounded context to a glossary term (`arkddd:ubiquitousLanguageTerm`; the term must exist). The optional `relation` (`USES`, the default, or `DELIMITS`) records instead a term the context names only to draw its boundary against it (`arkddd:delimitsTerm`) -- a model statement that the term is deliberately not part of its language. A term carries at most one of the two; the other is rejected until it is unlinked. Linking the same term twice under the same relation is a no-op. Answers with a one-line confirmation of the edge, not with the whole context |
| `bc_unlink_term` | Remove one bounded context's link to one glossary term, without restating the rest (`bc_update`'s `terms` replaces the whole set); with `relation` `DELIMITS`, remove a delimitation instead. Never a silent no-op -- a term that does not currently carry the named relation is rejected |
| `bc_link_context` | Record a directed DDD context-mapping relationship between two existing bounded contexts (`arkddd:ContextRelationship`; both must exist), classified by one of eight `arkddd:RelationshipType` values. Idempotent over the exact (upstream, downstream, relationshipType) triple -- a repeated call returns the relationship already recorded rather than creating a second one; two different types between the same pair remain two distinct relationships |
| `bc_unlink_context` | Remove a previously recorded context relationship, addressed by the same (upstream, downstream, relationshipType) triple `bc_link_context` took to create it. Never a silent no-op -- a triple that is not currently recorded is rejected rather than quietly doing nothing |
| `bc_delete` | Delete a bounded context and every triple it carries -- the whole resource, not a field correction. The typical case is a boundary that turned out not to be one: a context drawn before the language break was understood, or two that collapsed into one. Rejected while anything still points at it -- a context relationship via `upstream`/`downstream` (remove it with `bc_unlink_context`: a relationship is its own resource and is never deleted along with a context), a decision via `affectsContext`, a requirement via `scopedTo`. The terms it links (`ubiquitousLanguageTerm`, `delimitsTerm`) hold nothing -- those are its own edges and go with it, the glossary terms themselves stay. The code (BC-N) stays taken so it never names two different contexts |

Architecture Decision Records (`arknet-adr`, Component of the Bounded Context "Architecture & Decisions") -- one decision per record, HOW the system is built rather than WHAT it does; arknet's own decisions are records in that store. A generated, read-only snapshot of the whole store -- a full `.trig` dump and the same HTML report `store_overview` renders -- lives under [`docs/adr-export/`](docs/adr-export/) so a repository visitor without a running store can still see the current decisions; regenerate it with `scripts/export-store-docs.sh` after writing to arknet's own store data:

| Tool | Description |
|------|-------------|
| `adr_add` | Record a new decision in one call (title, context, decision, optional consequences and considered options -- each a structured list of positioned entries with its own classification, statement+type / name+rationale+outcome -- plus the requirement codes it addresses, the bounded-context codes it affects, the glossary-term codes it uses (`arkarch:usesTerm`, kogn-io/arknet#393) and the codes of the decisions it is related to; each referenced resource must already exist). Starts out PROPOSED. Title, context, decision and every consequence/considered-option text are natively multilingual -- an optional `language` argument tags the literals being written (BCP-47, e.g. `"en"`); omitted, it falls back to the project's configured default language, and rejects the call if the project has none either |
| `adr_list` | List all decisions, one compact line each |
| `adr_get` | Fetch a single decision with its full text, both directions of the supersession relation, and every decision it is related to (e.g. ADR-1) |
| `adr_update` | Correct an already-recorded decision (each field optional, unchanged if omitted). The text fields are only correctable while the decision is PROPOSED, unless the call writes a language that field (or, for a consequence/considered option, that position) never carried yet -- a translation, allowed in every status; classification fields (`consequenceType`/`optionOutcome`) are exempt from this exception and stay PROPOSED-only regardless of language. In every other status, record a wording correction as a decision of its own: linked with `adr_supersede` while the corrected decision is ACCEPTED (the only status that edge accepts), standalone from REJECTED/DEPRECATED/SUPERSEDED. The refusal names the path that fits the status it was raised in. A consequence or considered option recorded by mistake is taken out by its position (`removeConsequencePositions`/`removeConsideredOptionPositions`, the entries after it move up) -- only while PROPOSED, with no translation exemption. The requirement, bounded-context, glossary-term and related-decision reference lists are the exception and stay correctable in every status: a list replaces that relation wholesale, an empty list clears it. A project that maintains several languages gets a closing signal: the fields this call wrote that still carry another maintained language, put there by an earlier write and possibly out of date. A field that did not carry the written language yet is being translated, not corrected, and is never reported. It never blocks -- the remedy is to repeat the call under that language. |
| `adr_set_status` | Change a decision's lifecycle status: PROPOSED -> ACCEPTED, PROPOSED -> REJECTED, or ACCEPTED -> DEPRECATED. Moving to ACCEPTED or REJECTED also records the decision date -- this is the only place it is ever written, because that transition is the moment the decision is made; today is recorded unless an optional `decidedOn` names an earlier day, for a decision that was really taken before it was entered. DEPRECATED takes no date: it retires a decision that was already made and leaves the day it was accepted on untouched. REJECTED means the option was considered and turned down -- a record worth keeping, not a way to get rid of one recorded by mistake. SUPERSEDED is not settable here -- it needs a successor, which only `adr_supersede` can name |
| `adr_supersede` | Record that one decision replaces an older one. Both must already be ACCEPTED. Sets the older decision's status to SUPERSEDED and its `arkarch:supersededBy` edge to the newer decision, together in one write on the older decision's own record -- the two are a single fact, never two independently maintained signals. `arkarch:relatedTo`, the cross-reference between equals, has no tool of its own: it is set with `adr_add`/`adr_update`, stored forward-only, and read back as one merged list because the relation is symmetric |
| `adr_unsupersede` | Undo a mistaken `adr_supersede` call (kogn-io/arknet#354): restores a SUPERSEDED decision to ACCEPTED and clears its `supersededBy` edge, together in one write on that decision's own record -- the former successor is neither read nor changed. Refused unless the decision is currently SUPERSEDED; call `adr_supersede` again afterwards with the right pair |
| `adr_check` | Check the whole decision corpus and report what is mechanically decidable about it (kogn-io/arknet#387), in two separated classes and without changing anything. Facts: a `decisionDate` on a decision that has not been taken, no consequence or no considered option recorded, an option space with nothing CHOSEN on a decision that was taken (from ACCEPTED on -- PROPOSED means precisely that nothing has been chosen yet), a decision that addresses no requirement and affects no bounded context, and an `ADR-n` named in the prose that the project does not hold or that no `supersedes`/`supersededBy`/`relatedTo` edge backs. Suspicions, each a hint a reader rules on: tracker references (`#123`), address and port literals, status prose ("today", "currently", "not yet") in the decision or a consequence, and two decisions with near-identical titles. What it cannot decide travels in its own output and stays with the reviewer: whether a record carries more than one decision, whether two records contradict one another, whether a consequence says anything, and whether the other language variant carries the same pattern -- this run read one |
| `adr_delete` | Delete a decision and every triple it carries -- the whole resource, not a field correction. Deletable while PROPOSED, or while ACCEPTED with no successor and nothing pointing at it (kogn-io/arknet#528): both undo a record created by mistake, e.g. an accepted record that was never really an architecture decision. Once a decision has a real place in the model's history the record stays: an ACCEPTED decision that serves as another decision's successor, or that really was decided and has simply become obsolete, is superseded further or marked DEPRECATED instead, while a REJECTED, DEPRECATED or SUPERSEDED one simply stays -- the refusal names the path that fits the status (a SUPERSEDED decision that got there by mistake is corrected with `adr_unsupersede`, not deleted). REJECTED is no way out either -- "considered and turned down" is itself a decision. Refused while another decision names it as its own successor (removable with `adr_unsupersede` on that decision) or points at it via `relatedTo`; the refusal names those decisions. The freed code is not handed out again |

Actor (`arknet-actor-register`, Component of the Bounded Context "Actor") -- actors as resources of their own: someone or something that can act on the system under description, hold an interest in it, or both. An actor needs no glossary entry and no definition to exist, though a resource may be both an actor and a term. The glossary's own former optional actor facet (`term_add`'s `actorKind`/`actorRole`) has been removed without replacement. Since ADR-37/kogn-io/arknet#405 the same hexagon also carries `Role` as a second, independent resource type -- a named function someone or something acts in or holds an interest through, anti-rigid against the rigid Actor and therefore not its subclass, occupied via the optional, multi-valued `filledBy` parameter (actor codes) rather than a link tool of its own. Unlike Actor, a role's name and description are multilingual (`language`/`displayLocale`, like Constraint) -- a role name is a function description, not a proper noun. `uc_add`/`uc_update` resolve a use case's `primaryRole`/`supportingRoles` against the role register by `ROLE-N` code rather than by name, since a role name is language-tagged and therefore not a stable reference key:

| Tool | Description |
|------|-------------|
| `actor_add` | Register a new actor, classified `HUMAN` (a natural person), `SYSTEM` (an external system or service), `LEGAL` (a legal person -- organization, company, association) or `GROUP` (a group without a legal form of its own -- department, committee, team). All four share one running number (`ACTOR-N`); type and code are fixed at creation. Name and description are natively multilingual -- an optional `language` argument tags the literals being written, falling back to the project's default language and rejecting the call if neither is set |
| `actor_list` | List all managed actors. An actor shown under a fallen-back display language carries an inline `[fallback: ...]` tag |
| `actor_get` | Fetch a single actor by identity (e.g. ACTOR-1). An optional `displayLocale` argument picks which language variant of a multilingual name/description to return, falling back to the calling project's `defaultLanguage`, then to an untagged value |
| `actor_update` | Correct an actor's name and/or description, or state either in a further language (each optional, unchanged if omitted -- omitting the description does not remove it). Type and code stay as created. `language` scopes the write to that one language's literal, leaving other variants untouched -- except a stale untagged one, swept away once the resolved tag equals the project's default. A project that maintains several languages gets the same closing stale-translation signal `constraint_update` describes |
| `actor_delete` | Delete an actor and every triple it carries -- the whole resource, not a field correction. Rejected if a role's `filledBy` still occupies it. A resource that is also a glossary term (`term_add`) keeps its glossary entry |
| `role_add` | Register a new role: a named function in which someone or something acts or holds an interest, named independently of who fills it. Optional `filledBy` (actor codes) may leave the role unfilled |
| `role_list` | List all managed roles. A role shown under a fallen-back display language carries an inline `[fallback: ...]` tag |
| `role_get` | Fetch a single role by identity (e.g. ROLE-1) |
| `role_update` | Correct a role's name and/or description (each optional, unchanged if omitted), state either in a further language, and/or replace who fills it. `filledBy` uses its own tri-state: a list replaces the occupancy wholesale, an empty list clears it, omitted leaves it untouched. Code stays as created. A project that maintains several languages gets a closing signal: the fields this call wrote that still carry another maintained language, put there by an earlier write and possibly out of date. A field that did not carry the written language yet is being translated, not corrected, and is never reported. It never blocks -- the remedy is to repeat the call under that language. |
| `role_delete` | Delete a role and every triple it carries -- the whole resource, not a field correction. Rejected if a use case still references it as `primaryRole`/`supportingRole`. Code stays taken so it never names two different roles |

Project (`arknet-project`, Component of the Bounded Context "Project Registry") -- the project registry: which anchor a call arrives with belongs to which project. An anchor is an opaque, typed string (`path`, `url`, `uuid`) the client sends and the server only ever looks up -- never parses, never derives an identity from. One project holds several anchors (a git worktree, a second checkout); one anchor belongs to exactly one project. Unlike every other bounded context, these tools are not scoped to one project -- their registry is what answers the routing question:

| Tool | Description |
|------|-------------|
| `project_add` | Register a project; the calling client's origin directory becomes its first anchor (or pass `anchor`/`anchorType` explicitly for clients that cannot supply one). Optional `description` (multilingual, tagged via `language`), `defaultLanguage` (a single BCP-47 tag: the fallback a call naming no language is written and read under) and `languages` (the set of BCP-47 tags the project undertakes to maintain its model in) can be set at creation. The two language fields say different things -- a fallback and a commitment -- and cannot contradict each other: if the set is non-empty, the default language has to be one of its members |
| `project_adopt` | Claim an existing dataset as the project the call comes from -- for data written before projects were registered, or a dataset restored from a backup; the dataset keeps its identity and all its data |
| `project_attach_anchor` | Attach a further anchor to the project the call comes from -- for the same project worked on from a second directory (`callerAnchor` names the calling project explicitly when the transport carries no origin directory) |
| `project_rename` | Rename the project the call comes from; identity and anchors are unaffected (same optional `callerAnchor`) |
| `project_update` | Change a project's description, default display language and/or maintained language set (each optional, unchanged if omitted); `language` scopes a description write to that one language's literal, other language variants untouched -- same pattern as `term_update`. `languages` is the one argument whose EMPTY list is a change rather than an omission: a list replaces the set wholesale, an empty list removes it, omitting it leaves it alone. Refused if the resulting default language would not be a member of a resulting non-empty set, whichever of the two the call moves. A project that maintains several languages gets a closing signal: the fields this call wrote that still carry another maintained language, put there by an earlier write and possibly out of date. A field that did not carry the written language yet is being translated, not corrected, and is never reported. It never blocks -- the remedy is to repeat the call under that language. |
| `project_delete` | Delete a registered project completely -- its registry entry, all its anchors and its dataset with the whole model and its version history. The project is named explicitly by id or label (as `project_list` shows them), never taken from the calling anchor, and the project the call itself comes from cannot be deleted. The id of an unregistered dataset from `project_list` is accepted too and removes just that dataset, e.g. one left behind by a failed deletion. A project or dataset that still holds model resources or version history (published versions and deletion records) is only deleted with `confirm=true`; without it the call is refused and names how many resources of which type and how many history entries would be lost |
| `project_list` | List all registered projects with their anchors, identities, description, default language and maintained language set, plus any datasets no project claims yet (adoptable with `project_adopt`, removable by passing the id to `project_delete`) |

Store report -- generic, cross-BC read path (readOnly; works for any BC without type mapping):

| Tool | Description |
|------|-------------|
| `store_overview` | Compact text digest of the project store (prefix legend, type counts, entity rows with `resource_get` drill-down, integrity hint). Its drill-down handle is the business code if exactly one resource carries it, else the full IRI, never a prefixed name; `text_search` names a resource by the same code (the IRI if the code is ambiguous) and, for a resource without a code, falls back to a prefixed name before the IRI. `resource_get` reads every one of these forms + writes a self-contained HTML report and returns its path. A resource with neither a label nor a business id (e.g. a use case's flow steps) is summed into one trailing count per type in the text digest instead of listed one row at a time -- drill into its owning resource via `resource_get` to see it (kogn-io/arknet#605). The report reads as the model rather than as triples -- use cases with their numbered flow, requirements with their acceptance criteria, glossary, bounded contexts -- and keeps a raw section for everything no bounded context claims, so nothing in the store can hide from it. References show the term itself rather than its running number, and requirement and bounded-context prose is marked up against the glossary: a mention the model links to becomes a link, a mention of a glossary term with no such link is flagged as a gap -- the link is only ever created by an explicit `req_link_term`/`bc_link_term` call, so text and model drift apart by default. A card's title, its description-like fields and its positioned items (flow steps, extensions, acceptance criteria) carry a client-side language switch when the store holds more than one language for them, toggled from the report's own toolbar -- no server round-trip needed. Every card also carries a "Referenced by" detail listing every incoming edge that points at it, with predicate and link to the referencing card, so a term's card shows who uses it without a separate `impact_analysis` call. It also writes a second self-contained file, `store-specification.html`, next to the report and returns its path too: the same model as a requirements document for business readers (participants, processes, requirements, constraints, glossary) -- only the chapters are numbered, every resource heading below them starts with its business code (`FR-3`, `UC2`), rationale, acceptance criteria and use-case deviations are folded -- without decisions, bounded contexts or internal IRIs, in the project's default language |
| `resource_get` | One or more resources of any type in one call (up to 50 handles, separated by commas or spaces), rendered from their shapes: business code, type and label, status, created and last changed, the fields in `describe` order, owned children in their order with their own fields, every edge as the target's code and label, statements outside the shapes, and the incoming edges grouped by property; inverse and symmetric edges the ontology declares are merged into one field. A multilingual field shows one value in the display language (`displayLocale`), marked `[fallback: tag]` when it is not in that language; `allLanguages=true` shows every language. A handle is a business code (`FR-1`), a full IRI, or a prefixed name over the prefixes of the shipped ontologies (`describe` lists them too, but is offered only with `arknet.resource-access.enabled=true`, off by default); one that names nothing answers `NOT FOUND` with the reason without failing the others, and a blank node is never a handle. A deleted resource, addressed by IRI or by its retained business code, answers with when it was deleted and the fields of its last published version; a code the startup migration retained for a resource deleted before versioning answers that it was deleted, the code stays taken, deletion time and content not recorded. Part of the generic resource-access component, offered by every daemon |
| `store_check` | Checks the stored model against what the project declares about itself and reports what is decidable -- read-only, changing nothing and refusing nothing. Pick rules with `checks`, or omit it to run all of them; four exist today. `LANGUAGE` lists every field that carries at least one language-tagged value but not one for each language the project maintains (`project_update languages`), as a table of resource, type, field and missing tags -- a positioned child resource with no code of its own is named by its owner's code plus its position (`FR-1 acceptanceCriterion#2`). A project that declares no maintained language set gets an explicit "not checked" instead of a clean result: with no declared set there is no target state to be incomplete against. What it does not see travels in its own output: a field carrying no language-tagged value at all is indistinguishable from one that is simply not multilingual, and it judges presence per language only, never whether one language's text is still a current translation of another's. `ROLE_TERM_DUPLICATE` lists every role (`arkact:Role`) and glossary term (`skos:Concept`) that carry the same name, compared case-insensitively and trimmed across every language variant of the role's name against the term's `skos:prefLabel` -- a report only, `role_add`/`term_add` stay independent of each other; synonyms, near-matches and two roles or two terms sharing a name are not seen. `STEP_ACCEPTANCE` lists every main-flow use-case step (`arkreq:mainStep`) that no acceptance criterion stands behind, along the two-hop backwards path step -> `arkreq:realises` -> requirement -> `arkreq:acceptanceCriterion` -- the criterion hangs off the requirement, not off the step. Its two cases stay in two tables: a step realising no requirement at all is a missing edge, a step whose realised requirements carry no criterion is an incomplete requirement, and one criterion on one realised requirement is enough for the step to count as covered. Extension steps are out of scope rather than reported -- they carry no `realises` edge at tool level (kogn-io/arknet#317) -- and that limit, like the rest of what the check cannot see, travels in its own output. Every `store_check` section ends with the same two lines: what the rule checks and what it does not see. `ORPHAN` (kogn-io/arknet#473, folded in from the former standalone `orphan_check` tool) lists orphaned artefacts: requirements no use case satisfies (`oslc_rm:satisfies`) or realises (`arkreq:realises`), glossary terms never referenced (neither used by a requirement, a use case or an architecture decision (`arkarch:usesTerm`, kogn-io/arknet#393), nor a bounded context's ubiquitous language, nor another term's broader term or related peer), text mentions of a term missing its `usesTerm`/`ubiquitousLanguageTerm`/`broader`/`related` edge (scanning a requirement's/use case's/bounded context's/architecture decision's own text, kogn-io/arknet#406, and a term's own definition), and constraints no requirement or use case is bound by via `constrainedBy` -- each list shown only when non-empty. The two mention lists (counted mentions and the hints below) read one line per term -- code, label, number of sources, most mentioned first -- with the sources grouped by the field(s) they name the term in (e.g. `description+criterionText: FR-3, FR-5; stepText: UC2`); the missing edge follows from the source's type and is named once in a legend. `withMentions=false` drops both mention lists and keeps every count; without it they are shown, also for `checks=[ORPHAN]`. Two kinds of mention are downgraded to a separate hint list that is shown but not counted as a finding (kogn-io/arknet#697): a term named only in an acceptance criterion, and a term whose every normative hit sits in the same sentence as a reference to another resource (its business code, e.g. `FR-12`) that already carries the edge to that term (sentence = text between `.` `!` `?` `;` `:` or a line break; the dot of a common abbreviation (`lt.`, `vgl.`, `z. B.`, `e.g.`, ...) does not end it, so `lt. FR-12` covers; every other `.` counts; a term's own definition is exempt from this rule). The text-mention match is literal and whole-word, not stem-based, so it also flags everyday words used in their ordinary sense (e.g. "role", "term", "project") -- a hit there is a reading hint for a human, not a finding that demands an edge (kogn-io/arknet#582). Two rules narrow the matches (kogn-io/arknet#696): a hyphen is part of a term's word (`Kontoauszug-Import` does not name `Kontoauszug`), and in text tagged with a noun-capitalising language (German) a capitalised single-word term matches only at a capitalised occurrence. Business codes are the exception: a hyphen after a code separates, so `FR-3-Regel` still references `FR-3` |
| `resource_list` | The resources of the project, one compact line each (code, type, label, status) in the order of their business codes, for one type (`type`: a resource class as prefixed name or label, subclasses included) or, without `type`, for all of them. `status` filters, and needs a type whose resources have a status field. A compact listing shows at most 200 lines, `full=true` renders each resource as `resource_get` does, at most 50 per call; what is not shown is counted with the offset that continues the listing, never cut silently. A label not in the display language (`displayLocale`) is marked `[fallback: tag]`; a resource without a label shows its type and code. Types are listed by `describe`, which is offered only with `arknet.resource-access.enabled=true` (off by default). Part of the generic resource-access component, offered by every daemon |
| `resource_history` | The versions the model view leaves out: the publish state of a resource, when it was created and last changed, and every entry the versioning recorded for it, oldest first -- a publish naming a content-addressed version, or the tombstone of a delete. Same handles as `resource_get`, one per call; for a deleted resource the history also carries the deletion record (when it was deleted and the fields of its last version; for a deletion from before versioning only that it was deleted, with no entries). Every write publishes a version at once; there is no separate publish step. A resource written past the tools has an empty history (not an error). Each entry names the actor its write named as creator, or `actor not given`, and its comment, where a write through `submit` records the client software (see "Name who writes"). Part of the generic resource-access component, offered by every daemon |
| `text_search` | Free-text search over every literal of the project -- substring match, case-insensitive, across every field and every language tag. Finds text `impact_analysis` cannot see: that tool only follows a fixed set of edges, so a mention with no backing edge is invisible to it. Each hit names the resource it was found under as a handle `resource_get` reads (its business code; the full IRI if more than one resource carries that code; a prefixed name or the IRI if it has none), the matched field, the language tag and a short snippet; a hit on a step or acceptance criterion -- neither carries a business id of its own -- is reported under its owning use case or requirement instead, with the edge it was reached through. A node no resource owns, such as an orphaned blank node, shows as stored (`_:...`), which is no handle `resource_get` accepts. The optional `type` keeps only matches in resources of that class (prefixed name or label; `describe` lists them, but is offered only with `arknet.resource-access.enabled=true`, off by default). Hits are grouped by resource; at most 200 matches are shown, and a trailing `NOT SHOWN: n more of m matching statements` line says how many were left out -- narrow the query or pass a `type`. An empty query is rejected. Part of the generic resource-access component, offered by every daemon |

`store_overview`'s HTML report is also reachable directly in a browser at
`http://127.0.0.1:47331/report?projectAnchor=<your-registered-anchor>` -- a
second, additive way to view the same rendering `store_overview` already
writes to disk, for opening it without going through an agent first. It shares
the daemon's loopback-only trust boundary: a request with a `Host`
header naming anything other than `127.0.0.1`/`localhost` is rejected, the
same DNS-rebinding defense the MCP endpoint itself enforces.
The business-reader specification is served the same way at
`http://127.0.0.1:47331/specification?projectAnchor=<your-registered-anchor>`.

Traceability -- readOnly graph traversal over the same store snapshot (no second SPARQL path):

| Tool | Description |
|------|-------------|
| `trace_matrix` | Per requirement (FR/NFR, headed by business code and title): the glossary terms used (`arkreq:usesTerm`) and the realizing use case(s) (via the step flow). Reports edges only, not whether a listed term or use case covers the requirement's content; the output says so. An optional `withTerms` flag (default `true`) set to `false` leaves out the term lists -- about half of the answer on a large project -- and keeps the realizing use cases |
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

Backup -- every registered project in one call, or only the one this call addresses:

| Tool | Description |
|------|-------------|
| `project_export` | Export a complete RDF store (every named graph, including the versioning graphs and project self-description -- unlike `store_overview`, this hides nothing) as a `.trig` file into a timestamped subdirectory of a configurable export directory. Each dump ends with an `export-metadata` graph of its own naming the server version, its build time, the export time and the `owl:versionInfo` of every shipped ontology module -- output only, never written into the store, so dropping that one graph leaves exactly the dataset. Exports every registered project by default; pass `projectOnly=true` to export only the project the call addresses through its anchor. There is no matching import/restore tool yet -- a dataset restored by hand is claimed back into the registry with `project_adopt` |

### Storage model (store-first)

The model lives primarily in the local RDF store (kognio-rdf), **persistent
across sessions** -- not in-memory and not in a Turtle file. One dataset holds
the data of exactly one registered project, so the project boundary is the data
boundary: two projects share no requirement, no use case, not one glossary term.
Default location `~/.arknet/rdf`, configurable via `arknet.rdf.storage`.

**Managing the model:** through the store-based BC tools (`req_*`, `term_*`,
`uc_*`, `bc_*`, `adr_*`) -- not by text-editing a `.ttl`. SHACL validation applies uniformly at
the store's write gate: an invalid write is rejected and nothing is persisted.

**Upgrading from the per-component layout:** a store written before the
versioned write path kept one named graph per component and a provenance graph
of revisions. At startup, before any tool call reaches a project, the daemon
migrates each such project dataset to the one content graph, as the first step
of its schema migration and in one transaction per dataset together with every
later step: the end state is checked once against the current SHACL rules, every
resource is published once, child resources are renamed to fragments of their parent, the
revision trail is dropped (codes of deleted resources stay reserved), and an
acceptance criterion stored as a plain literal (v0.3.8 to v0.6.0) becomes a
regular criterion resource with its text and language tag unchanged, listed with
its text. An edge is dropped and listed with resource, property and the dropped
value when its object is a blank node, when it is a literal on a property whose
shape requires another resource (such as `arkreq:usesTerm "Kunde"@de`), or when
its property no longer exists: the `arkreq:primaryActor`/`arkreq:supportingActor`
of a use case written before v0.8.0, listed with the actor's IRI and code; the
migration does not turn an actor into a role. A record that earlier versions kept
past their own gate but the current gate rejects - a requirement without an
acceptance criterion, a use case without a primary role - is carried over
unchanged and listed. The tools read it with a placeholder for the missing part
and refuse any change that keeps the placeholder: patch the placeholder
criterion at position 1 with `req_update`, or name the primary role with
`uc_update` (`primaryRole`); `uc_delete` works either way. The daemon log
carries the report under `schema migration`: one summary line per project
(resources per type, dropped edges, retained codes, reshaped criteria), one line
per listed item and one per record carried past the gate. A project whose
migration fails for a technical reason is rolled back to its old layout, its
tools refuse it with a message pointing to that log, and the next start retries. The
registry's system dataset is not versioned and not migrated.

**Upgrading to 0.13.0 (vocabulary renames):** 0.13.0 renames IRIs of the
vocabulary (kogn-io/arknet#745, #442): the actor namespace
`https://w3id.org/arknet/process#` becomes `https://w3id.org/arknet/actor#`, the
class `arkarch:ArchitectureDecisionRecord` becomes `arkarch:ADR`, property names
drop their class prefix (`arkarch:adrContext` -> `arkarch:context`,
`arkreq:useCaseGoal` -> `arkreq:goal`, ...), and `arkreq:position` merges into
`arknet:position`. The first start of 0.13.0 backs up every project with a
migration due (see below) and then runs the due steps on each project dataset in
one transaction: first the repairs of earlier forms, then the renames, so no
triple with a retired IRI is left. The daemon log carries one report per
project. Clients that send their own Turtle (`submit`) or SPARQL with the old
IRIs must switch to the new ones. Once a store ran on 0.13.0, do not start
0.12.0 or an earlier image on the same storage directory again: it does not know
the new IRIs and would read the migrated data wrongly. The way back is the backup:
restore the copy as described below, then start the earlier image.

Before it changes a project, the daemon backs it up: a byte-exact copy of the
project's directory in `.arknet-backups/` inside the storage directory
(`~/.arknet/rdf/.arknet-backups/` with the documented mount, `/data/rdf/.arknet-backups/`
inside the container), one directory per project and backup time, with a
`backup.txt` next to the copy naming the project id, the daemon version and the
due steps. The log names the path and size of each backup. A project whose
backup fails (disk full, no write permission) is not migrated and is refused
until a later start backs it up and migrates it; the log says why. Only a
project with a migration due is backed up. To restore one, stop the daemon,
replace the project's directory in the storage directory with the copy, and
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
| `arknet-product-requirements` | Context parent of the Bounded Context "Product & Requirements" (`packaging=pom`, aggregation only): holds the vocabulary module `arknet-product-requirements-shared`, the ontology module `arknet-product-requirements-ontology` plus the `arknet-requirements` and `arknet-use-cases` components below |
| `arknet-product-requirements-shared` | Vocabulary module shared by `arknet-requirements` and `arknet-use-cases`: `RequirementCode`, `ConstraintCode`, and the context's one `TermRef` |
| `arknet-product-requirements-ontology` | Ontology module of the Bounded Context "Product & Requirements" (.ttl resources only, no Java): `arknet-requirements.ttl` and `requirements-shapes.ttl`, listed in `META-INF/arknet/ontology.index` |
| `arknet-requirements` | Component: requirement and constraint lifecycle (core + kognio-rdf out-adapter + MCP/Spring AI in-adapter) |
| `arknet-use-cases` | Component: flow-oriented Cockburn use cases (core + kognio-rdf out-adapter + MCP/Spring AI in-adapter) |
| `arknet-domain-modelling` | Context parent of the Bounded Context "Domain Modelling" (`packaging=pom`, aggregation only): holds the vocabulary module `arknet-domain-modelling-shared`, the ontology module `arknet-domain-modelling-ontology` plus the `arknet-ubiquitous-language` and `arknet-bounded-context` components below |
| `arknet-domain-modelling-shared` | Vocabulary module shared by `arknet-ubiquitous-language` and `arknet-bounded-context`: `TermCode` |
| `arknet-domain-modelling-ontology` | Ontology module of the Bounded Context "Domain Modelling" (.ttl resources only, no Java): `arknet-ddd.ttl`, `ul-shapes.ttl` and `arknet-shapes.ttl`, listed in `META-INF/arknet/ontology.index` |
| `arknet-ubiquitous-language` | Component: glossary terms as SKOS Concepts (core + kognio-rdf out-adapter + MCP/Spring AI in-adapter) |
| `arknet-bounded-context` | Component: BoundedContext lifecycle, assigns glossary terms to a domain cut (core + kognio-rdf out-adapter + MCP/Spring AI in-adapter) |
| `arknet-architecture-decisions` | Context parent of the Bounded Context "Architecture & Decisions" (`packaging=pom`, aggregation only): holds the ontology module `arknet-architecture-decisions-ontology` and the one component `arknet-adr` below; no vocabulary module (ADR-57) |
| `arknet-architecture-decisions-ontology` | Ontology module of the Bounded Context "Architecture & Decisions" (.ttl resources only, no Java): `arknet-architecture.ttl` and `architecture-shapes.ttl`, listed in `META-INF/arknet/ontology.index` |
| `arknet-adr` | Component of the Bounded Context "Architecture & Decisions" (core + kognio-rdf out-adapter + MCP/Spring AI in-adapter): architecture decision records -- context, decision, and consequences/considered options as their own positioned resources (each with a classification: consequence type POSITIVE/NEGATIVE/NEUTRAL, considered-option outcome CHOSEN/REJECTED), plus the edges to the requirement a decision addresses, the bounded context it affects, the glossary terms it uses (`arkarch:usesTerm`, kogn-io/arknet#393), and its successor (`arkarch:supersededBy`, written on the superseded decision together with its SUPERSEDED status). Store-backed: arknet's own decisions live in this component, and `docs/adr-export/` carries their reproducible, committed export |
| `arknet-actor` | Context parent of the Bounded Context "Actor" (`packaging=pom`, aggregation only): holds the ontology module `arknet-actor-ontology` and the one component `arknet-actor-register` below; no vocabulary module (ADR-57) |
| `arknet-actor-ontology` | Ontology module of the Bounded Context "Actor" (.ttl resources only, no Java): `arknet-actor.ttl` and `actor-shapes.ttl`, listed in `META-INF/arknet/ontology.index` |
| `arknet-actor-register` | Component of the Bounded Context "Actor" (core + kognio-rdf out-adapter + MCP/Spring AI in-adapter): actors as resources of their own -- human, system, legal and group actors that act on the system under description or hold an interest in it, plus `Role` as a second, independent resource type. `arknet-use-cases` resolves a use case's `primaryRole`/`supportingRoles` against this component's role register by `ROLE-N` code; the glossary's former optional actor facet has been removed without replacement |
| `arknet-project-registry` | Context parent of the Bounded Context "Project Registry" (`packaging=pom`, aggregation only): holds the ontology module `arknet-project-registry-ontology` and the one component `arknet-project` below; no vocabulary module (ADR-57) |
| `arknet-project-registry-ontology` | Ontology module of the Bounded Context "Project Registry" (.ttl resources only, no Java): `arknet-project.ttl` and `project-shapes.ttl`, listed in `META-INF/arknet/ontology.index` |
| `arknet-project` | Component of the Bounded Context "Project Registry" (core + kognio-rdf out-adapter + MCP/Spring AI in-adapter): the project registry, mapping a client's opaque anchor to the project whose dataset holds its data, and the operations on a project's dataset as a whole (`project_delete`, `project_adopt`, the backup `project_export`); unlike the other contexts it is not itself project-scoped |
| `arknet-model-analysis` | Context parent of the Bounded Context "Model Analysis" (`packaging=pom`, aggregation only): holds the one component `arknet-model-evaluation` below; no vocabulary module (ADR-57) |
| `arknet-model-evaluation` | Component of the Bounded Context "Model Analysis" (core + kognio-rdf out-adapter + MCP/Spring AI in-adapter): a read-only evaluation of the model across every other context -- traceability matrix, impact analysis, role/use-case matrix, term co-occurrence, and the `store_check` checks (language gaps, role/term name duplicates, step-acceptance coverage, orphans). Owns no resource of its own and never writes |
| `arknet-resource-access` | Component outside every Bounded Context (ADR-69; core + kognio-rdf out-adapter + MCP in-adapter, Maven parent directly under the root): generic access to the resources of every context. It reads each resource type at runtime from the ontology and the shapes and names no namespace of a context in its code; its own vocabulary is `arkres:` |
| `arknet-app` | MCP server (Streamable HTTP, local daemon) + composition root: wires the component hexagons (requirements / use-cases / ubiquitous-language / bounded-context / project / adr / actor / model-analysis) the read tools of the generic resource-access component (`resource_get`/`resource_history`/`resource_list`/`text_search`, always) and, only when `arknet.resource-access.enabled=true` (off by default), its tools `describe` (type description) and `submit` (write path) via a shared DatasetLifecycle + the store overview `store_overview`, whose HTML report is assembled per bounded context through their read in-ports and moves to model analysis (#747, #642). The traceability read path (`trace_matrix`, the deprecated `orphan_check` alias, `impact_analysis`, `role_usecase_matrix`, `term_cooccurrence`) and the generic check path (`store_check`) are `arknet-model-evaluation`'s tools, wired here like every other component's |
| `arknet-shared-kernel` | DDD shared kernel: domain building blocks shared by several BCs (`ProjectId`, opaque `ResourceId`/`ResourceIdFactory`, `DisplayLocale`/`LocalizedLiteral`) |
| `arknet-ontology` | OWL ontologies and SHACL shapes outside every bounded context (.ttl resources only, no Java): the core vocabulary, `arkres:`, provenance, listed in `META-INF/arknet/ontology.index` |
| `arknet-support` | Aggregator (`packaging=pom`, no code) grouping `arknet-mcp-support`, `arknet-persistence-support` and `arknet-persistence-test-support`, none of which carries a bounded-context model |
| `arknet-persistence-support` | Technical support for the kognio-rdf adapters, write and read alike: the shared SHACL write gate (validate-before-commit), the shared write funnel, the `Ark*Vocabulary` predicate/type-IRI constants, `ExportMetadata` (the envelope appended to every `project_export` dump), and the type-independent read path (`StoreReader` and its read model) that `arknet-app`'s generic tools and `arknet-model-evaluation`'s evaluations both read |
| `arknet-mcp-support` | Technical support for the driving MCP adapters and the composition root: project-anchor resolution (`ProjectResolver`/`ResolvedProject`), the stale-translation hint and field-language lookup behind every multilingual `*_update` tool, the shared `WriteResponse` renderer, the shared MCP parameter descriptions, and `FileNameSanitizer` for the file names `project_export` and `store_overview` write -- consumed by every `*-adapter-mcp` module and `arknet-app` |
| `arknet-persistence-test-support` | Test-side counterpart to `arknet-persistence-support`: shared `DatasetLifecycle`/`DatasetHandle`/`DatasetTx` decorators that pin a deterministic write interleaving for real-store concurrency tests, consumed at test scope by the requirement/use-case/bounded-context/term adapters |
| `arknet-architecture-tests` | ArchUnit rules for the dependency invariants the module cut cannot enforce (only `src/test`, no production code) |

## Ontology

Modular layout under the namespace `https://w3id.org/arknet/`:

Active modules (consumed by a bounded context or a component). Each Maven module named below lists its live files in `META-INF/arknet/ontology.index`; generic resource access finds the files of the bounded contexts through these indices. The `w3id.org/arknet/` redirect resolves `core`, `ddd`, `provenance`, `project`, `requirements` and `process` (to `arknet-actor.ttl`); it has no route for `architecture` or `resource`:

| Module | Maven module | Prefix | Concepts |
|--------|--------------|--------|----------|
| `arknet-core.ttl` | `arknet-ontology` | `arknet:` | Generic utility vocabulary (name, description, `position` -- the order of every child resource, ...), reusable across every module |
| `arknet-ddd.ttl` | `arknet-domain-modelling-ontology` | `arkddd:` | BoundedContext with its subdomain classification as a flat field (`subdomainType`, `SubdomainType`), ContextRelationship, RelationshipType -- the strategic-DDD concepts `arknet-bounded-context` actually writes. Namespace shared with the parked `arknet-ddd_parked.ttl` below (Domain, Subdomain, ContextMap, tactical DDD) |
| `arknet-actor.ttl` | `arknet-actor-ontology` | `arkact:` | Actor (a `prov:Agent` subclass), HumanActor, SystemActor, LegalActor, GroupActor -- split out of `parked/arknet-process.ttl`; the only slice of that module a BC touches -- plus Role and its occupancy edge `filledBy` (Role -> Actor, multi-valued, optional; ADR-37). `arknet-actor-register` persists both the Actor taxonomy and Role; `arknet-use-cases` only reads the latter (resolving a use case's `primaryRole`/`supportingRole` by `ROLE-N` code), never writes. Namespace `https://w3id.org/arknet/actor#`; up to 0.12.0 `https://w3id.org/arknet/process#` |
| `arknet-requirements.ttl` | `arknet-product-requirements-ontology` | `arkreq:` | Requirement (FR/NFR), UseCase, Constraint, Priority (MoSCoW), Status; property names without a class prefix (`goal`, `precondition`, `postcondition`, `statement`, `realises`), steps and acceptance criteria ordered by `arknet:position`, plus Milestone and Release as declared vocabulary without a write path |
| `arknet-provenance.ttl` | `arknet-ontology` | `arkprov:` | Revision, head -- the PROV-O-based revision trail of earlier versions; no write path uses it since versioning moved to the library |
| `arknet-project.ttl` | `arknet-project-registry-ontology` | `arkprj:` | Project, Anchor, AnchorType -- the registered store identity -- plus its two language fields: `defaultLanguage` (single-valued fallback) and `maintainedLanguage` (multi-valued commitment) |
| `arknet-architecture.ttl` | `arknet-architecture-decisions-ontology` | `arkarch:` | ADR, its text properties (`context`, `decision`, `status`), consequences (`statement`) and considered options (`rationale`, `outcome`), the supersededBy/supersedes/relatedTo/addressesRequirement/affectsContext/usesTerm relations and the five ADRStatus individuals -- the ISO-42010 slice `arknet-adr` actually writes. Namespace shared with the parked `arknet-architecture_parked.ttl` below |
| `arknet-resource.ttl` | `arknet-ontology` | `arkres:` | Activity and its kinds Create, Update, AddTo, RemoveFrom, UpdateIn, Delete with their properties, and the rule data the shape files carry for generic access (ResourceType, codePrefix, childKind, orderedBy, and the status rules initialStatus, Transition/transition with fromStatus, toStatus and condition, deletableIn, and the before/after rules FieldGroup/fieldGroup with groupField and editableIn, immutable, and Default/default with defaultField, defaultValue and today, and the reading hint labelField) -- the vocabulary of `arknet-resource-access`, not the namespace of a Bounded Context; no resource of the model is typed with one of its classes |

Parked modules (under `src/main/resources/parked/` of the Maven module named, no BC consumes them yet, not published):

| Module | Maven module | Prefix | Concepts |
|--------|--------------|--------|----------|
| `arknet-ddd_parked.ttl` | `arknet-domain-modelling-ontology` | `arkddd:` | Domain and Subdomain as classes with their edges (`partOf`, `hasContext`, `hasSubdomain`), ContextMap, plus the full tactical-DDD layer (Aggregate, Entity, ValueObject, DomainEvent, Command, Query, DomainService, Repository, Factory, Policy, Saga, Invariant); no BC, no Java reference. Shares its namespace with the active `arknet-ddd.ttl` above (BoundedContext, SubdomainType) |
| `arknet-process.ttl` | `arknet-actor-ontology` | `arkproc:` | Process, Step, State, StateTransition, BusinessRule, Outcome -- `Actor` moved to `arknet-actor.ttl` above; the rest is unconsumed and `arkproc:Step` predates/duplicates the live `arkreq:Step` (different properties entirely) -- reconcile before reviving |
| `arknet-architecture_parked.ttl` | `arknet-architecture-decisions-ontology` | `arkarch:` | Architecture, ArchitectureDescription, Stakeholder, Concern, Viewpoint, View -- the rest of the ISO-42010 architecture description; no BC, no Java reference. Also the flat decision texts `adrConsequences`/`adrAlternatives` that consequences and considered options replaced, removed from stored records by the schema migration. Shares its namespace with the active `arknet-architecture.ttl` above (ADR) |
| `arknet-privacy.ttl` | `arknet-ontology` | `arkpriv:` | DataCategory, LegalBasis, ProcessingPurpose, DataSubjectRight, TechnicalMeasure, PrivacyImpactAssessment |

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
