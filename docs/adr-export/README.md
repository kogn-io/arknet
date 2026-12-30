# Generated store snapshot

Everything in this directory (`arknet.trig`, `report.html`) is **generated**,
not hand-written. It lets a repository visitor, a contributor before their
first store setup, and the build environment see arknet's own architecture
decisions (and the rest of its own store data) without a running arknet MCP
daemon ([issue #415](https://github.com/kogn-io/arknet/issues/415)).

- **Never a source of truth.** The store is the only place arknet's own
  decisions are written -- see [CONTRIBUTING.md](../../CONTRIBUTING.md). Never
  hand-edit these files, and never use them as a merge base -- a text merge on
  a `.trig` file can be syntactically valid and semantically wrong.
- **`arknet.trig`** -- a full backup dump of this dataset's store (every model
  resource with its version history, the retained business codes and the
  record of applied schema migrations), produced by the `arknet` MCP
  tool `dataset_export` (`datasetOnly=true`). Its `project-identity` graph is
  stripped before it lands here: that graph carries the local, machine-specific
  anchor value (e.g. a filesystem path) of whoever ran the export, which has
  no place in a public repository. Everything else is exported unchanged --
  including the `export-metadata` graph every dump ends with (issue #194):
  which arknet version wrote it, when that version was built, when the export
  ran, and the `owl:versionInfo` of each shipped ontology module. Those are
  server facts, not machine-specific ones, and they are what lets a reader of
  this file years from now know which vocabulary it was written against.
- **`report.html`** -- the same self-contained HTML report `store_overview`
  produces, fetched via the daemon's `GET /report` endpoint. Already free of
  the `project-identity` graph on its own: every model read names the content
  graph alone (see `StoreIris#infrastructureGraphs`).

## Regenerating

Requires the shared arknet MCP daemon running locally with this dataset's
data loaded (see the root `README.md`).

1. Call the `dataset_export` MCP tool with `datasetOnly=true`; note the
   `.trig` path it reports.
2. `scripts/export-store-docs.sh <that-path> [dataset-anchor]` -- copies the
   filtered dump and fetches the report into this directory. The anchor
   defaults to the checkout's root; pass the registered anchor when running
   from a worktree.
3. Review the diff (see below) and commit if it reflects real changes.

Empirically the store's own graphs are byte-identical across repeated exports
of an unchanged store (RDF4J's TriG writer orders deterministically), so a
diff there reflects an actual store change, not serialization noise -- useful
for review, though nothing relies on that: the dump is a product of the store,
never a merge basis (see `CONTRIBUTING.md`). The trailing `export-metadata`
graph is the one exception and always differs: it states when this export ran,
which is the point of it.
