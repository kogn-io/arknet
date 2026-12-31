# arknet -- Building-block view (transitional)

This document describes arknet's own structure in the vocabulary of its module
schema: Bounded Context > Component > Maven module. It is transitional: arknet's
metamodel does not hold this view itself. Once it does, this file goes away.

Decisions do **not** live here; they are records in the arknet store (`resource_get ADR-n`,
rendered in `docs/adr-export/`), and so is their status. This file states the shape
as built and the target shape, and points at the record each part rests on -- where a
part rests on no record but on the module schema alone, it says so. It repeats
nothing the store already holds (glossary, records, context map).

## 1. Terms (glossary in the store)

- **Bounded Context** (TERM-19): a boundary within which a domain model and its terms
  hold uniformly. In the build a Maven parent and nothing else: no hexagon, no core --
  module schema, no record behind it.
- **Ubiquitous Language** (TERM-25): the one language of a Bounded Context.
- **Component** (TERM-26): has a responsibility of its own and offers related
  functionality to the outside behind an interface; whatever only serves other
  Components and offers nothing to the outside itself is not a Component. A Component
  belongs to at most one Bounded Context -- the one whose Ubiquitous Language it speaks --
  and to none if it works the same way for every Resource without speaking the language
  of any Bounded Context (ADR-69). A Component is a hexagon, built as the modules
  `core | adapter-<tech>`. An
  `api` module is an extension stage, built only once a module outside the Component
  calls an in-port at compile time (ADR-58). `resource-engine-access` alone has one: Java
  applications built on the engine call its in-ports (ADR-82).
- **Application**: the only deployable unit, outside every Bounded Context, holding the
  composition root, which wires the Components and carries no application logic (ADR-70).
- **Vocabulary** `<bc>-shared`: typed identities and ownerless value objects of one
  Bounded Context, no behaviour; built once two Components of the context share it.
- **Shared Kernel**: the model terms every context carries -- dataset identity,
  resource identity, business-code assignment, language (ADR-56).

## 2. Context view

The Bounded Contexts, their context map and their glossary links live in the store:
`resource_list arkddd:BoundedContext full=true` shows BC-1 to BC-6 with name, domain vision, subdomain and linked terms;
`resource_get BC-n` shows a context's relationships. This section keeps only what the
store does not hold: the resource types each context owns, the record it rests on, and
where the recorded relationships differ from the code.

| Code | Bounded Context              | holds                                                         | Record |
|------|------------------------------|---------------------------------------------------------------|--------|
| BC-1 | Product & Requirements       | Requirement, Constraint, AcceptanceCriterion, UseCase, Steps  | ADR-10                    |
| BC-2 | Domain Modelling             | Term (SKOS), BoundedContext, ContextRelationship              | ADR-10                    |
| BC-3 | Architecture & Decisions     | ADR, Consequence, ConsideredOption                            | ADR-10                    |
| BC-4 | Actor                        | Actor, Role                                                   | ADR-36, ADR-37 |
| BC-5 | Dataset Registry             | Dataset, Anchor, language commitment -- supporting context outside the eight lifecycle contexts, upstream of every other | ADR-53 (succeeds ADR-13) |
| BC-6 | Model Analysis               | no resource of its own; reads every other context: impact analysis, trace matrix, orphans, role/use-case matrix, term co-occurrence, `store_check`, `adr_check`; presents the model as the HTML report, the specification and the digest (`arknet-store-report`: `store_overview`, `GET /report`, `GET /specification`) | ADR-54 |

Three core contexts (BC-1..3) are the realised part of the eight-context lifecycle
target cut (ADR-46); three supporting contexts (BC-4..6) sit outside it, each resting
on a record of its own -- ADR-10 states that its list of model contexts is not a closed
catalogue and that a later context gets its own decision.

Context map as recorded in the store, against the code. All thirteen relationships are
recorded as Published Language:

- Four among the core contexts and Actor: Domain Modelling and Actor upstream of
  Product & Requirements (term codes, role codes); Product & Requirements and Domain
  Modelling upstream of Architecture & Decisions. They are as built: generic resource
  access resolves a neighbour's business code (`dcterms:identifier`) in the dataset's one content
  graph (ADR-63), with the neighbour's ontology and shapes as schema.
- Four into Model Analysis, from Product & Requirements, Domain Modelling, Architecture &
  Decisions and Actor. They are as built since #560: `KognioRdfModelSnapshots` reads one
  snapshot of the dataset's content graph per call, which holds the published language of
  these four, and the component names no module of any of them (`DependencyRulesTest`
  rule 13).
- Five from the Dataset Registry, one to every other context. Here the code differs from
  the record: no context reads the registry's graph. The dataset identity and the language
  commitments travel as a value, `ResolvedDataset` in `resource-engine-mcp-support`, which the
  topmost resource store starter (`resource-engine-dataset-starter`) fills by calling the registry's `ResolveDataset` in-port. The
  driving adapters of generic resource access and Model Analysis take that value
  (`store_check` reads the maintained languages from it); the other four contexts have no
  Component of their own that could.

Not recorded: the Shared Kernel of every context (ADR-56). The store records a
relationship only between two contexts, so it has no place for a kernel all of them share.

## 3. Building blocks

Four Components: `resource-engine-dataset`, `arknet-model-evaluation` and `arknet-store-report`
each with a `core` and the adapters listed below, `resource-engine-access` with `api`, `core`,
`rendering-api`, `rendering`, `adapter-kogniordf` and `adapter-mcp`; the other three have no `api` module (see Component, section 1). A
driving `adapter-mcp` belongs to the three Components that offer tools - Dataset Registry,
Model Analysis (including `adr_check`, which reads the decision records over their
published language) and generic resource access. The resource types of Product &
Requirements, Domain Modelling, Architecture & Decisions and Actor have no Component of
their own: their resources are written through `submit` and read through the generic read
tools, and each of these contexts holds its ontology module. Every Bounded Context is a Maven
parent above its modules -- module schema, no record behind it. Model Analysis carries a
`<bc>-shared` vocabulary module, `arknet-model-analysis-shared`: the IRI constants of the
published language of the model contexts, which both of its Components read.

`arknet-product-requirements`, `arknet-domain-modelling`, `arknet-architecture-decisions` and
`arknet-actor` are the Maven parents of their ontology module alone; `resource-engine-dataset`
is the Maven parent of its ontology module and of the modules of its one Component, context and
Component sharing the parent; `arknet-model-analysis` is
the Maven parent of its vocabulary module and of its two Components, `arknet-model-evaluation`
and `arknet-store-report`.

`arknet-store-report`'s core holds the presentation model, the section order and the three renderers; its `-adapter-resource-access` serves the out-port `ModelSections` through the in-port `ListResources` of the rendering of generic resource access (a provisional edge, ADR-84) and maps each rendered resource type onto cards, its `-adapter-kogniordf` serves `StoreSnapshots` out of the shared store read path, and its driving `-adapter-mcp` (`store_overview`) and `-adapter-web` (`/report`, `/specification`) call the in-port `RenderStoreReport`.

`arknet-model-evaluation`'s core holds the traced graph, the store checks and the check
of the decision corpus, its `-adapter-kogniordf` serves the three out-ports
(`ModelSnapshots`, `ResourceHandleLookup`, `DecisionRecords`) out of the shared store read
path, and its `-adapter-mcp` carries the five evaluation tools, `store_check` and
`adr_check`. The generic read model those
tools read (`StoreReader`, `StoreSnapshot`, `StoreResource`, `Triple`, `RdfNode`,
`Prefixes`, `HandleResolver`, `VersionEntry`) lives in
`resource-engine-persistence`: it is the mechanism
by which any published language is read, and both the component and the
application's type-independent read path speak it.

`resource-engine-access` is the Component for generic resource access and belongs to no
Bounded Context (ADR-69); its parent hangs directly off `resource-engine`. It reads every resource
type at runtime from the ontology and the shapes and names no namespace of a context in its
code; its own vocabulary is `arkres:` (`ArkresVocabulary` in its core, `arknet-resource.ttl`).
Its core works on triples, so ADR-8 and ADR-45 do not bind it (ADR-69, consequence 4).
Its `api` module holds the in-ports for callers outside it: `describe`, `submit` and the two reads of a
resource as it is stored, as a graph in the basic RDF types and as a document in a format of the storage
backend (ADR-82), and `ReadResourceTypes`, what a rendering has to know about the resource types.
The readable rendering is a layer above these reads and not part of the core (ADR-83): `rendering-api`
holds the four in-ports of the read tools and their objects, `rendering` the mapping, built on the
in-ports of `api` alone. An application can leave it out or put another rendering beside it.
Its tools `describe` (the type description) and `submit` are the one write path of the
model; `resource_get`, `resource_history`, `resource_list` and `text_search` its read path.

`resource-engine` is the Maven parent of the generic core: `resource-engine-access`, the Dataset
Registry, the three starters, the Shared Kernel, `resource-engine-permission`, the ontology module `resource-engine-ontology`, the
three technical libraries (`resource-engine-persistence`, `resource-engine-mcp-support`,
`resource-engine-persistence-test`) and the storage backend `resource-engine-backend-rdf4j`. Group id
and package root are `io.kogn.resourceengine`. None of these modules depends on an `arknet-*` module,
at any scope; arknet is an application built on them.

| Bounded Context               | Component                          | Modules                                   |
|---------------------------------|--------------------------------------|----------------------------------------------|
| Product & Requirements          | (ontology module, no Component)       | arknet-product-requirements-ontology        |
| Domain Modelling                | (ontology module, no Component)       | arknet-domain-modelling-ontology            |
| Architecture & Decisions        | (ontology module, no Component)       | arknet-architecture-decisions-ontology      |
| Actor                            | (ontology module, no Component)       | arknet-actor-ontology                       |
| Dataset Registry                | resource-engine-dataset (Maven parent: `resource-engine-dataset`) | -core, -adapter-kogniordf, -adapter-mcp (the dataset tools and the backup `dataset_export`) |
| Dataset Registry                | (ontology module)                     | resource-engine-dataset-ontology            |
| Model Analysis                   | (vocabulary module)                   | arknet-model-analysis-shared                |
| Model Analysis                   | arknet-model-evaluation (Maven parent: `arknet-model-analysis`) | -core, -adapter-kogniordf, -adapter-mcp |
| Model Analysis                   | arknet-store-report (Maven parent: `arknet-model-analysis`) | -core, -adapter-resource-access, -adapter-kogniordf, -adapter-mcp, -adapter-web |
| (none, ADR-69)                   | resource-engine-access (Maven parent: itself, directly under `resource-engine`) | -api, -core, -rendering-api, -rendering, -adapter-kogniordf, -adapter-mcp |

Outside every Bounded Context:

| Role in the schema                 | Module                          | Note |
|------------------------------------|---------------------------------|------|
| Starter (composition unit)         | resource-engine-starter   | ADR-73: auto-configuration that wires generic resource access over one shared `DatasetLifecycle` and reads as RDF, without the rendering, Dataset Registry, MCP or Model Analysis; opening the store, minting identifiers and the display language are defaults an application replaces, the storage location has none; brings no storage backend and refuses to start unless the application includes exactly one (ADR-75); not deployable, no application logic |
| Starter (composition unit)         | resource-engine-rendering-starter | ADR-83: auto-configuration on top of the first starter that adds the rendering of generic resource access, without Dataset Registry or MCP; not deployable, no application logic |
| Starter (composition unit)         | resource-engine-dataset-starter | ADR-73: auto-configuration on top of the first two starters that adds the Dataset Registry and the MCP tools of both Components, without any module of Model Analysis; opens no store of its own, the export directory has no default; not deployable, no application logic. `dataset_export` belongs to the Dataset Registry |
| Application (composition root)     | arknet-app                      | Spring Boot daemon; composes the resource store starters with Model Analysis and the store report, includes the storage backend at runtime scope (ADR-75), and adds the daemon concerns: storage lock, startup migration, version, domain prefixes, HTTP transport (ADR-70) |
| Shared Kernel                      | resource-engine-kernel            | ADR-56: DatasetKey, ResourceId + factory, CodeCounter, LanguageTag, DisplayLocale, LocalizedLiteral. `DependencyRulesTest` rule 12 lists the admitted terms, so a new type in the package turns a test red |
| User of a call                     | resource-engine-permission       | Part of no Component (ADR-81): the user on whose behalf an application calls, named by a read of the stored statements and by every call of the rendering; neither checked nor stored. Depends on no library; `DependencyRulesTest` rule 29 admits the shared kernel and the JDK only |
| Technical library                  | resource-engine-persistence      | SHACL gate, the versioned write path VersionedWriteFunnel (draft, publish and tombstone over kognio-rdf rdf-versioning, one content graph per dataset), ExportMetadata (the envelope of every `dataset_export` dump) and the type-independent read path over a dataset (StoreReader, the triple read model, Prefixes, HandleResolver), and the ports of a storage backend kognio-rdf has none for (StorageBackend, TurtlePrefixes) -- no model term, hence neither Shared Kernel nor vocabulary |
| Storage backend                    | resource-engine-backend-rdf4j | Part of no Component (ADR-74). Implements StorageBackend, TurtlePrefixes, ShaclValidation, GraphImport and GraphExport with RDF4J, backup before a migration included, as an auto-configuration of its own; the only production code that names RDF4J (`DependencyRulesTest` rule 1), named by no production class outside it (rule 27) |
| Technical library                  | resource-engine-mcp-support              | Support of the driving MCP adapters and the composition root: DatasetResolver/ResolvedDataset, StaleTranslationHint/FieldLanguageLookup, WriteResponse, ToolParameterDescriptions, FileNameSanitizer. No core depends on it (rule 11) |
| Technical library (test scope)     | resource-engine-persistence-test | Guarded* decorators, and the example vocabulary (a library) that generic resource access is tested with |
| Vocabulary of generic resource access | resource-engine-ontology     | `arknet-resource.ttl` (`arkres:`): the activities of `submit` and the rule data shape files carry (ADR-69) |
| Published Language (schema)        | arknet-ontology                 | .ttl ontologies and shapes outside the bounded contexts: core vocabulary. Each of Product & Requirements, Domain Modelling, Architecture & Decisions, Actor and Dataset Registry ships its own as `<context>-ontology` under its Maven parent; every ontology module lists its files in `META-INF/resource-engine/ontology.index` and marks there what stays outside generic resource access |
| Checker                            | arknet-model-rules-tests        | Tests of the rules in the shipped ontologies and shapes through generic resource access against a real store; no production code |
| Checker                            | arknet-architecture-tests       | ArchUnit rules and ontology cross-checks |

## 4. Dependencies

As built (from the POMs):

- No module under `resource-engine` depends on an `arknet-*` module, at any scope, tests included
  (`DependencyRulesTest` rule 28 for the classes, `CoreDependsOnNoArknetModuleTest` for the POMs and sources).
- Every `-core` depends only on `resource-engine-kernel`; the one of `resource-engine-access` also on
  its `api` module, on `resource-engine-permission` and on the technology-neutral types and ports of
  kognio-rdf (ADR-69). That `api` module depends on the kernel, `resource-engine-permission` and the
  basic RDF types (`rdf-terms`) alone. No core depends on a neighbouring core. One
  exception, #560: `arknet-model-evaluation-core` additionally names
  `resource-engine-persistence`, because its subject is the published language itself --
  the type-independent read model is what a snapshot of that language is made of; the
  `Ark*Vocabulary` constants it reads that language under come from its context's
  vocabulary module `arknet-model-analysis-shared`. It uses nothing of kognio-rdf (`DependencyRulesTest`
  rule 3) and nothing of the module's write half (rule 14). `arknet-store-report-core`
  names it for the same reason (the raw view and the digest render a store snapshot),
  under the same two rules and rule 20 (no Spring, no tool support, no generic resource
  access); of `arknet-model-evaluation-core` it names `LabelMentions` alone (rule 23).
- Every `-adapter-kogniordf` depends on its own core, `resource-engine-persistence` and, where it writes or validates,
  its ontology modules; on no neighbouring module. None names RDF4J or opens a store: the ports of the
  storage backend and the opened store are handed in.
- `resource-engine-backend-rdf4j` depends on `resource-engine-persistence` and on RDF4J through
  kognio-rdf, never the reverse. In production it is a dependency of `arknet-app` alone, at runtime
  scope; the store adapters, the starters and the checkers name it at test scope.
- Every `-adapter-mcp` and `arknet-app` depend on `resource-engine-mcp-support`; it is not
  reachable transitively, because no core depends on it.
- No `-adapter-mcp` depends on a neighbouring core.
- The store adapter of `resource-engine-access` depends on its own core and on the `api` module, its core on the
  `api` module, its MCP adapter on the `api` module and on `rendering-api`.
  `rendering-api` depends on the kernel and `resource-engine-permission` alone (rule 31), `rendering` on it,
  on the kernel and `resource-engine-permission`, on the `api` module and on the basic RDF types, on the core at test scope only and on the store adapter at
  no scope. Neither the core nor the store adapter ships with a rendering module; the store adapter uses the
  rendering in its tests (rule 30, `RenderingIsALayerOfItsOwnTest` for the POMs, transitively). None
  of the six depends on a module of a
  Bounded Context; it reads their resource types at runtime from ontology and shapes, found
  through the `META-INF/resource-engine/ontology.index` of every ontology module on the classpath (ADR-69,
  consequence 8). The tests that need those files live in `arknet-model-rules-tests`, which pulls the
  five context ontology modules at test scope. Only the composition root and the resource store
  starters may depend on it
  (`DependencyRulesTest` rule 17), with one named exception: the store report's
  `-adapter-resource-access`, which reads through the ports of the rendering only (rule 22); no module of the
  report has the core on its classpath. The edge is provisional (ADR-84).
- `resource-engine-starter` depends on the `api` module, the core and the store adapter of
  `resource-engine-access`, on `resource-engine-kernel` and on `resource-engine-persistence` (the ports of
  the storage backend); neither the rendering (rule 30) nor the Dataset Registry nor MCP
  support nor Spring AI reaches it (rule 26).
- `resource-engine-rendering-starter` depends on `resource-engine-starter`, on the `api`, `rendering-api` and
  `rendering` modules of `resource-engine-access` and on `resource-engine-kernel`.
- `resource-engine-dataset-starter` depends on the two starters below it, on the `api` module, the core,
  `rendering-api` and the MCP adapter of `resource-engine-access`, on the modules of `resource-engine-dataset`, on
  `resource-engine-kernel`, `resource-engine-persistence` and `resource-engine-mcp-support`.
- No starter depends on a module of Model Analysis (rule 25); `arknet-app` depends on the
  topmost starter instead of the modules the three wire.

Target (ADR-49): one mechanism for every edge, inside and across context boundaries.
The core defines its own out-port for whatever it needs from a neighbour; the
`adapter-kogniordf` serves it through the neighbour's Published Language in both
directions (code to identity when writing, identity to code when reading), and
in-port results carry foreign codes themselves. No module of a Component then depends on
a module of another; for the driving adapters this already holds.

## 5. Check against the schema's mandatory parts

| Mandatory per schema                          | arknet's state                                       |
|-----------------------------------------------|-----------------------------------------------------|
| Bounded Context as Maven parent               | built for all six contexts                           |
| `api` per Component                           | extension stage (ADR-58): built for `resource-engine-access`, which Java applications call (ADR-82); no foreign in-port caller for any other |
| `core` per Component, framework-free          | present                                              |
| one adapter per technology per Component      | present (kogniordf, mcp; the store report adds resource-access and web) |
| `<bc>-shared` once ownerless identities exist | built for Model Analysis (`arknet-model-analysis-shared`, the IRI constants both Components read); no other context has a shared vocabulary |
| Application outside every Bounded Context     | present (arknet-app); it holds no evaluation and no tool of its own, only wiring; the resource store is wired by `resource-engine-starter`, `resource-engine-rendering-starter` and `resource-engine-dataset-starter` |
| dependency rules as a checker                 | partial: ArchUnit carries that a driving adapter sees only in-ports and domain types, that no core reaches into `resource-engine-mcp-support`, that the Shared Kernel holds exactly the terms ADR-56 admits, and that Model Analysis names no module of the contexts it reads; generic resource access names no module of a context, only the composition root and the resource store starters name it (rule 17), its core stays free of Spring, RDF4J is named in the storage backend alone (rule 1) and the backend by no production class outside it (rule 27), the starters name no module of Model Analysis (rule 25) and the first two neither the Dataset Registry nor MCP (rule 26), nobody below the rendering names it (rule 30), the generic core names no class of arknet (rule 28), with a scan of the class files of every package of the generic core for any namespace of a model context |
| extension stages (starter, bom, adapter-events) | three starters (ADR-73): `resource-engine-starter` for generic resource access alone, `resource-engine-rendering-starter` on top of it for the rendering (ADR-83), `resource-engine-dataset-starter` on top of both for the Dataset Registry and the MCP tools; their trigger is a composition of the resource store without Model Analysis. No other trigger met -- bom, adapter-events and per-Component starters correctly absent |

## 6. Cross-cutting concepts (pointers only)

- Write funnel, versioning, concurrency token, content graph, child fragments: ADR-3, ADR-61, ADR-63, ADR-64
- Persistence only through domain-near out-ports, records without graph access: ADR-8, ADR-45
- Dataset identity: anchor, one model per dataset, registry dataset: ADR-20, ADR-25, ADR-27
- Operation: one shared daemon, Spring AI: ADR-16, ADR-14
- Composition root wires the Components, no application logic: ADR-70 (succeeds ADR-55)
- Resource store wired in two modules, resource access first, Dataset Registry and MCP tools on top: ADR-73
- Storage backend in a module of its own, included by the application: ADR-74, ADR-75
- Generic resource access in one Component outside every Bounded Context: ADR-69
- Every writing Bounded Context has exactly one namespace of its own: ADR-67
- Foreign concepts through an anti-corruption layer: ADR-19
- Single user, no tenancy in the cores: ADR-6

## 7. What moves this file

- The building-block view moves into the store; this file goes away. Before that,
  ADR-46 needs a successor, because it places the components of the built software
  outside the target cut instead of naming them as not yet built.
