# arknet

## Projekt

- **arknet** (Architecture + Knowledge Net) — DDD-Architekturmodelle, die Maschinen verstehen
- Status: Konsolidierung aus doc42 + dddprocess + ddd-forge
- Repository: Code und Pull Requests leben auf GitHub (`github.com/kogn-io/arknet`, Apache-2.0).
  Bugs/Feature-Requests laufen ueber den GitHub-Issue-Tracker (Label-Schema
  `prio:*`, Typ-Labels (`bug`/`enhancement`/`chore`/`refactor`/`documentation`/`vision`/...),
  `deferred`), offene Fragen ueber GitHub Discussions. Milestones sind Release-Schnitte, keine
  Themenkoerbe, und heissen `X.Y.Z Thema` (Version vorne, Thema hinten, z.B.
  `0.7.0 Stabil+Sprache`). Jedes offene Issue traegt einen; ohne Themenbindung gehoert es in
  einen spaeteren, nicht in gar keinen. Milestone-frei bleiben allein ein Epic, das mehrere
  Milestones spannt oder vor ihnen laeuft, und `vision`-Issues, die Scope statt Release
  tragen. Siehe README "Repository"-Abschnitt.

## Architektur

- Pipes & Filters: Turtle → Parse → Validate (SHACL) → Triple Store (RDF4J) → SPARQL → Template → AsciiDoc → HTML/PDF
- Delivery: **MCP-first** + CLI als Convenience-Layer
- Store: lokaler Single-User-Client, Store hinter domaennahem Out-Port austauschbar.
Arknets eigene Architekturentscheidungen sind Records im arknet-Store (Ressourcentyp `arkarch:ADR` aus arknet-architecture-decisions-ontology, geschrieben ueber `describe`/`submit`, gelesen ueber `resource_list`/`resource_get`, geprueft ueber `adr_check`); `docs/adr-export/` ist ihr erzeugtes Abbild und nie Ausgangspunkt einer Aenderung. Die Regeln dazu stehen in `CONTRIBUTING.md`.
- CLI: **nicht implementiert**. Produktvision haelt an einem CLI als CI/CD-Convenience-Layer fest -- ein store-first-Neuschnitt, wenn der CI-Bedarf konkret wird.
- Keine Datei-Pipeline: `arknet-core`, `arknet-projection` und die datei-basierten `arknet_*`-MCP-Tools existieren nicht mehr. Store-first (`describe`/`submit` und die Lese-Tools) ist der einzige Modell-Lebenszyklus. Generierende Ausgabepfade: die beiden self-contained Seiten von `store_overview` -- `store-report.html` fuer Entwickler und `store-specification.html` als Fachleser-Report im Stil eines Pflichtenhefts -- sowie, seit issue #415, `docs/adr-export/` -- ein reproduzierbarer, ins Repository committeter Store-Export (`.trig`-Volldump + Report), manuell erzeugt via `scripts/export-store-docs.sh`; siehe `docs/adr-export/README.md`.
- MCP-Betriebsmodell: EIN geteilter, langlebiger Daemon fuer alle Datasets der Maschine (Streamable HTTP, `127.0.0.1:47331`), kein Claude-Code-Subprozess pro Session -- Grund: mehrere Sessions/Worktrees desselben Datasets teilen einen Store und kollidierten als eigene Subprozesse am NativeStore-Verzeichnis-Lock.
Welches Dataset ein Aufruf trifft, entscheidet der Anker, den der Client pro Aufruf mitschickt (`.mcp.json`-Header `X-Arknet-Dataset-Anchor: ${PWD}`, alternativ der optionale `datasetAnchor`-Parameter jedes Tools) und den der Server ausschliesslich nachschlaegt -- darum genuegt ein Port fuer alle Datasets.
Details/Start: `arknet-app/CLAUDE.md`, `README.md`.
- Repo-Schnitt: `kogn-io/arknet` (dieses Repo, der Service) und `kogn-io/arknet-plugin` (das Claude Code Plugin) sind getrennte Repositories mit unabhaengigen Release-Zyklen/Versionsachsen.

## Tech-Stack

- Java 25+ (`release 25`; io.kogn.rdf ist Java-25-gebaut), Maven Multi-Module
- Bauen/Testen: shell-`mvn` (default JDK 25). jdt-mcp (Eclipse JDT als MCP-Server) versteht Java 25 und
  taugt fuer Navigation (`jdt_find_type`/`jdt_find_references`/`jdt_find_implementations`/`jdt_find_callers`),
  Diagnose (`jdt_get_compilation_errors`, nach externen Aenderungen erst `jdt_refresh_project`) und
  `jdt_organize_imports`; `jdt_find_references` auf einen Kernel-Typ liefert tausende Treffer ohne Limit,
  also Methoden-/Feld-Ebene abfragen. `jdt_run_tests` scheitert mit dem JUnit 6 des Projekts (Eclipse-Runner
  findet `Testable` nicht) -- Tests laufen ueber `mvn`. Spotless prueft allein den SPDX-Lizenzheader
  jeder `.java` und formatiert nichts -- keine `importOrder`, kein Formatter --, `jdt_organize_imports`
  kollidiert also mit keiner Build-Regel.
- Lokaler Vollbuild: `mvn -T 1C clean install` -- Reaktor parallel je Kern, gemessen ca. 20-25%
  schneller als seriell, aber begrenzt durch eine tiefe Modulkette: `arknet-app` haengt von fast
  allen anderen Modulen ab und dominiert mit >2 Min allein den kritischen Pfad, egal wie parallel
  der Rest laeuft. `*RealStoreConcurrencyTest` u.a. nutzen durchweg `@TempDir`, kein
  Verzeichnis-Lock zwischen Modul-Forks -- sie konkurrieren allein um CPU. Gilt nur lokal, nicht
  fuer CI (`test.yml` bleibt bei seriellem `mvn -B verify` -- verschraenkte Logs waeren dort
  teurer als die gesparte Zeit).
- Test-Zeitgrenze: eine einzige projektweite (`junit.jupiter.execution.timeout.default` in den
  Surefire-`configurationParameters` der Root-POM), kein `@Timeout` je Testklasse. Sie faengt
  einen Hang ab (die Racer parken auf `CyclicBarrier`/`CountDownLatch`, ein Regress wuerde den
  Build stehen lassen statt ihn rot zu machen) und ist bewusst weit ueber jeder normalen
  Testlaufzeit: handgesetzte Budgets wirken unter Parallellast als Performance-Gate, das
  `-T 1C` zufaellig reisst.
- `clean` ist kein Reflex: nur nach Rebase/modulübergreifendem Umbau noetig (stale .class-Referenzen
  auf umbenannte/entfernte Typen), nicht nach gewoehnlicher Textaenderung -- `mvn install` reicht.
  Ausnahme, solange jdt-mcp verbunden ist: sein Workspace-Import gibt `src/test/java` keinen eigenen
  Output-Ordner, Eclipse schreibt die Test-Klassen aller Module nach `target/classes`, und ein `mvn install`
  ohne `clean` packt sie ins Jar -- mit verbundenem jdt-mcp also immer `clean`.
- RDF4J 6.x (Triple Store + SHACL Sail)
- AsciidoctorJ + asciidoctor-diagram (AsciiDoc → HTML/PDF)
- PlantUML (Diagramme)
- Mustache (Templates fuer AsciiDoc-Generierung)
- Spring AI 2.1 (Tech-Linie fuer den MCP-Layer -- `@McpTool`)
- kognio-rdf (`io.kogn.rdf`, embeddable RDF-Substrat hinter Out-Ports; OSS github.com/kogn-io/rdf-core)
- Turtle (.ttl) als Primaerformat

## Maven-Module

Je Modul liegt die Detail-Doku (Klassen, Ports, Invarianten, ADR-Bezuege) in einer eigenen
`CLAUDE.md` im Modulverzeichnis -- sie laedt, sobald dort gearbeitet wird, und ist die massgebliche
Beschreibung des Moduls. Hier nur die Landkarte; wie die Module zu Komponenten und Bounded Contexts
gehoeren (Bausteinsicht), steht in `docs/building-block-view.md`.

- `resource-engine`: Parent des generischen Kerns, eigene GroupId und Package-Wurzel `io.kogn.resourceengine`; keines seiner Module haengt an einem `arknet-*`-Modul
  - `resource-engine-access`: generischer Ressourcenzugriff ausserhalb jedes BC (ADR-69) -- `describe`/`submit` als einziger Schreibweg, `resource_get`/`resource_list`/`resource_history`/`text_search` als Lesepfad; fuer Java-Anwendungen im `api`-Modul dazu der Zugang zu Ressourcen, wie sie gespeichert sind, als RDF (ADR-82); die lesbare Aufbereitung liegt darueber in den Modulen `-rendering-api` und `-rendering`, ohne den Core (ADR-83)
  - `resource-engine-dataset` (BC-5): Dataset-Registry (`dataset_*`), Anker, Registry-Dataset (`arkprj:`), mit Ontologiemodul `resource-engine-dataset-ontology`
  - `resource-engine-starter`: Auto-Configuration ausserhalb jedes BC (ADR-73), verdrahtet allein den generischen Ressourcenzugriff und oeffnet den Speicher ueber das Backend, das die Anwendung einbindet (ADR-75); nicht deploybar
  - `resource-engine-rendering-starter`: setzt darauf auf und ergaenzt die lesbare Aufbereitung; nicht deploybar
  - `resource-engine-dataset-starter`: setzt darauf auf und ergaenzt Dataset-Registry und MCP-Tools, ohne Modellanalyse; nicht deploybar
  - `resource-engine-kernel`: Shared Kernel (ADR-56), zugelassene Liste als ArchUnit-Regel
  - `resource-engine-permission`: der Nutzer, in dessen Namen eine Anwendung aufruft (ADR-81)
  - `resource-engine-ontology`: das Vokabular `arkres:`
  - technische Bibliotheken `resource-engine-persistence`, `resource-engine-mcp-support`, `resource-engine-persistence-test` und das Speicher-Backend `resource-engine-backend-rdf4j`, der einzige Produktivcode mit RDF4J (ADR-74)
- Bounded Contexts von arknet, je ein Kontext-Parent ohne Code; BC-1 bis BC-4 mit Ontologiemodul `<bc>-ontology`:
  - `arknet-product-requirements` (BC-1): Requirement, Constraint, UseCase (`arkreq:`)
  - `arknet-domain-modelling` (BC-2): Glossarbegriff, BoundedContext, ContextRelationship (`arkddd:`)
  - `arknet-architecture-decisions` (BC-3): ADR (`arkarch:`)
  - `arknet-actor` (BC-4): Actor, Role (`arkact:`)
  - `arknet-model-analysis` (BC-6, rein lesend): Vokabularmodul `arknet-model-analysis-shared` (die IRI-Konstanten der Modellkontexte), `arknet-model-evaluation` (Auswertungen, `store_check`, `adr_check`) und `arknet-store-report` (`store_overview`, `/report`, `/specification`)
- `arknet-app`: MCP-Daemon und Composition Root -- setzt die Starter mit der Modellanalyse zusammen und bindet das Speicher-Backend ein
- `arknet-ontology`: arknets Ontologien ausserhalb jedes BC und die Regeln fuer alle Ontologiemodule
- `arknet-model-rules-tests`: Tests der Regeln in den ausgelieferten Ontologien und Shapes gegen den generischen Ressourcenzugriff; kein Produktivcode
- `arknet-architecture-tests`: ArchUnit-Regeln und Abgleiche gegen die ausgelieferten Ontologien und Shapes

## Ontologie-Namespaces

Basis `https://w3id.org/arknet/`. Was ein Namespace enthaelt (Klassen, Properties, geparkter Rest),
steht in seinen `.ttl`-Dateien im zustaendigen Ontologiemodul -- hier nur, wo sie liegen.

- `arknet:` (`core#`), `arkprov:` (`provenance#`, geparkt), `arkpriv:` (`privacy#`, geparkt) -- `arknet-ontology`
- `arkres:` (`resource#`) -- `resource-engine-ontology`
- `arkreq:` (`requirements#`) -- `arknet-product-requirements-ontology`
- `arkddd:` (`ddd#`) -- `arknet-domain-modelling-ontology`
- `arkarch:` (`architecture#`) -- `arknet-architecture-decisions-ontology`
- `arkact:` (`actor#`) und das nur geparkte `arkproc:` (`process#`) -- `arknet-actor-ontology`
- `arkprj:` (`project#`; bewusst nicht `arkproj`, wegen der Verwechslung mit `arkproc:`) -- `resource-engine-dataset-ontology`
- Veroeffentlichung: die zuletzt veroeffentlichte Release-Fassung aller `.ttl` unter `*/src/main/resources/` aller Module (auch `parked/`) liegt flach unter `https://kogn-io.github.io/arknet/ontology/<datei>.ttl` (GitHub Pages, Workflow `publish-ontology.yml`); Dateinamen muessen repoweit eindeutig sein, sonst bricht der Workflow ab
- Namensgebungskonvention und wann eine Namespace-IRI geaendert werden darf: `arknet-ontology/CLAUDE.md`

## Ubiquitous Language

Die Begriffsdefinitionen des Projekts (Metamodell, Architekturmodell, Dataset, Anker, ...) leben
als Glossar im arknet-Store selbst, nicht hier -- Zweitpflege in Markdown wuerde vom Store
abdriften. Abfragbar ueber `resource_list skos:Concept`/`resource_get TERM-n`.

## Konventionen

- Java-Package: `de.hauschel.arknet.*`, im generischen Kern `io.kogn.resourceengine.*`
- GroupId: `de.hauschel.arknet`, im generischen Kern `io.kogn.resourceengine`
- Modulverzeichnis == artifactId (ausnahmslos), und **jedes** Modul traegt das
  `arknet-`-Prefix -- auch BC-Submodule (`arknet-store-report`,
  `arknet-store-report-core`, `arknet-store-report-adapter-mcp`). Einzige Ausnahme sind
  der Parent `resource-engine` und seine Module mit dem Prefix `resource-engine-`.
  Keine Abkuerzungen im Modulnamen: der BC-Name wird ausgeschrieben
  (`arknet-model-evaluation-core`, nicht `eval-core`). Java-Packages duerfen
  weiterhin kuerzen (`de.hauschel.arknet.report.*`) -- die Regel gilt fuer Modul-
  und Artefaktnamen, nicht fuer Packages.
- Turtle als Primaerformat (nicht JSON-LD)
- SHACL-Validierung bei jedem Load (RDF4J SHACL Sail)

## Claude Code Plugin

Skills (`/arknet:adr`, `/arknet:req-interview`) leben in einem separaten Repository,
[`kogn-io/arknet-plugin`](https://github.com/kogn-io/arknet-plugin) -- Plugin und
Service releasen unabhaengig voneinander. Die Root-`.mcp.json` dieses
Repos bleibt fuers eigene Dogfooding gegen den hier gebauten MCP-Server bestehen.

## Sprache

- Nicht-Code-Artefakte, die dieses Repo ausliefert (Maven-`<description>`), sind **Englisch**.
- Ontologie-Beschriftungen (`rdfs:label`, `rdfs:comment`, `sh:message`) sind zweisprachig, `@en` zuerst, dann `@de`: `arknet-ontology/CLAUDE.md`.
- Welche Store-Felder mehrsprachig sind, legen die Shapes fest (`sh:uniqueLang true`); `submit` verlangt dort einen Sprachtag (`resource-engine/resource-engine-access/CLAUDE.md`). Glossar-`prefLabel`: `arknet-domain-modelling/arknet-domain-modelling-ontology/CLAUDE.md`; Markdown-Subset in Prosa: `arknet-model-analysis/arknet-store-report/CLAUDE.md`.
- Arknets **eigenes** Modell in diesem Store wird in Deutsch und Englisch gleichrangig gefuehrt: eine inhaltliche Aenderung an einem mehrsprachigen Feld ist erst vollstaendig, wenn beide Sprachen sie tragen. Projektregel fuer diesen Bestand, keine Werkzeugregel.

## Regel fuer diese Datei

`CLAUDE.md` wird mit ausgeliefert. Hier steht nur, was ein Fremder auch aus dem
Code ableiten koennte: Struktur, Konventionen, Invarianten, Bauanleitung.
**Nicht hierher gehoeren:** Repo-Sichtbarkeit und Zugangswege, interne
Infrastruktur (Hostnames, Tracker, Marketplaces), Editions-/Preis-/
Monetarisierungsfragen, Herkunft aus nicht-oeffentlichen Vorprojekten sowie
alles mit Status- oder Zeitbezug ("derzeit", "noch nicht gepusht"). Das gilt
fuer die Modul-`CLAUDE.md` genauso.
