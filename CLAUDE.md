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
Arknets eigene Architekturentscheidungen sind Records im arknet-Store (Ressourcentyp des Moduls arknet-adr, geschrieben ueber `describe`/`submit`, gelesen ueber `resource_list`/`resource_get`, geprueft ueber `adr_check`); `docs/adr-export/` ist ihr erzeugtes Abbild und nie Ausgangspunkt einer Aenderung. Die Regeln dazu stehen in `CONTRIBUTING.md`.
- CLI: **nicht implementiert**. Produktvision haelt an einem CLI als CI/CD-Convenience-Layer fest -- ein store-first-Neuschnitt, wenn der CI-Bedarf konkret wird.
- Keine Datei-Pipeline: `arknet-core`, `arknet-projection` und die datei-basierten `arknet_*`-MCP-Tools existieren nicht mehr. Store-first (`describe`/`submit` und die Lese-Tools) ist der einzige Modell-Lebenszyklus. Generierende Ausgabepfade: die beiden self-contained Seiten von `store_overview` -- `store-report.html` fuer Entwickler und `store-specification.html` als Fachleser-Report im Stil eines Pflichtenhefts -- sowie, seit issue #415, `docs/adr-export/` -- ein reproduzierbarer, ins Repository committeter Store-Export (`.trig`-Volldump + Report), manuell erzeugt via `scripts/export-store-docs.sh`; siehe `docs/adr-export/README.md`.
- MCP-Betriebsmodell: EIN geteilter, langlebiger Daemon fuer alle Projekte der Maschine (Streamable HTTP, `127.0.0.1:47331`), kein Claude-Code-Subprozess pro Session -- Grund: mehrere Sessions/Worktrees desselben Projekts teilen einen Store und kollidierten als eigene Subprozesse am NativeStore-Verzeichnis-Lock.
Welches Projekt ein Aufruf trifft, entscheidet der Anker, den der Client pro Aufruf mitschickt (`.mcp.json`-Header `X-Arknet-Project-Anchor: ${PWD}`, alternativ der optionale `projectAnchor`-Parameter jedes Tools) und den der Server ausschliesslich nachschlaegt -- darum genuegt ein Port fuer alle Projekte.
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
- Spring AI 2.0 (Tech-Linie fuer den MCP-Layer -- `@McpTool`)
- kognio-rdf (`io.kogn.rdf`, embeddable RDF-Substrat hinter Out-Ports; OSS github.com/kogn-io/rdf-core)
- Turtle (.ttl) als Primaerformat

## Maven-Module

Je Modul liegt die Detail-Doku (Klassen, Ports, Invarianten, ADR-Bezuege) in
einer eigenen `CLAUDE.md` im Modulverzeichnis -- sie laedt, sobald dort gearbeitet
wird, und ist die massgebliche Beschreibung des Moduls. Hier nur die Landkarte.
Wie die Module zu Komponenten und Bounded Contexts gehoeren (Bausteinsicht), steht in
`docs/building-block-view.md`.

- **arknet-product-requirements**: Kontext-Parent (packaging pom, kein Code) des Bounded Context Produkt & Anforderungen (BC-1); darunter das Vokabularmodul arknet-product-requirements-shared, das Ontologiemodul arknet-product-requirements-ontology und die zwei Komponenten arknet-requirements und arknet-use-cases. `arknet-product-requirements/CLAUDE.md`
- **arknet-product-requirements-shared**: Vokabularmodul von Produkt & Anforderungen -- `RequirementCode`, `ConstraintCode`, `TermRef`, Package `de.hauschel.arknet.pr.shared`. `arknet-product-requirements/arknet-product-requirements-shared/CLAUDE.md`
- **arknet-product-requirements-ontology**: Ontologiemodul von Produkt & Anforderungen -- `arknet-requirements.ttl` (`arkreq:`) und `requirements-shapes.ttl`, nur .ttl-Ressourcen plus `META-INF/arknet/ontology.index`. `arknet-product-requirements/arknet-product-requirements-ontology/CLAUDE.md`
- **arknet-requirements**: Komponente von Produkt & Anforderungen -- Requirement-Lifecycle (`req_*`) plus Constraint als zweiter Ressourcentyp (`constraint_*`), `usesTerm`-Kante ins Glossar. `arknet-product-requirements/arknet-requirements/CLAUDE.md`
- **arknet-use-cases**: Komponente von Produkt & Anforderungen -- Cockburn-Use-Cases (`uc_*`), Rollen per `ROLE-N`-Code aus dem Actor-Register, Kanten zu Glossar und Constraints. `arknet-product-requirements/arknet-use-cases/CLAUDE.md`
- **arknet-domain-modelling**: Kontext-Parent (packaging pom, kein Code) des Bounded Context Domain Modelling (BC-2); darunter das Vokabularmodul arknet-domain-modelling-shared, das Ontologiemodul arknet-domain-modelling-ontology und die zwei Komponenten arknet-ubiquitous-language und arknet-bounded-context. `arknet-domain-modelling/CLAUDE.md`
- **arknet-domain-modelling-shared**: Vokabularmodul von Domain Modelling -- `TermCode`, Package `de.hauschel.arknet.dm.shared`. `arknet-domain-modelling/arknet-domain-modelling-shared/CLAUDE.md`
- **arknet-domain-modelling-ontology**: Ontologiemodul von Domain Modelling -- `arknet-ddd.ttl` (`arkddd:`), `ul-shapes.ttl` und `arknet-shapes.ttl`, nur .ttl-Ressourcen plus `META-INF/arknet/ontology.index`. `arknet-domain-modelling/arknet-domain-modelling-ontology/CLAUDE.md`
- **arknet-ubiquitous-language**: Komponente von Domain Modelling -- SKOS-Glossar (`term_*`). `arknet-domain-modelling/arknet-ubiquitous-language/CLAUDE.md`
- **arknet-bounded-context**: Komponente von Domain Modelling -- BoundedContext-Lifecycle (`bc_*`), ContextRelationship als eigene Ressource. `arknet-domain-modelling/arknet-bounded-context/CLAUDE.md`
- **arknet-architecture-decisions**: Kontext-Parent (packaging pom, kein Code) des Bounded Context Architektur & Entscheidungen (BC-3); kein Vokabularmodul (ADR-57), darunter das Ontologiemodul arknet-architecture-decisions-ontology und die eine Komponente arknet-adr. `arknet-architecture-decisions/CLAUDE.md`
- **arknet-architecture-decisions-ontology**: Ontologiemodul von Architektur & Entscheidungen -- `arknet-architecture.ttl` (`arkarch:`) und `architecture-shapes.ttl`, nur .ttl-Ressourcen plus `META-INF/arknet/ontology.index`. `arknet-architecture-decisions/arknet-architecture-decisions-ontology/CLAUDE.md`
- **arknet-adr**: einzige Komponente des Bounded Context Architektur & Entscheidungen (BC-3) -- Architecture-Decision-Record-Lifecycle (`adr_*`), Kanten zu Requirements, Bounded Contexts und Glossar, `supersededBy`/`relatedTo` selbstbezueglich; arknets eigene ADRs sind Records dieses Hexagons. `arknet-architecture-decisions/arknet-adr/CLAUDE.md`
- **arknet-actor**: Kontext-Parent (packaging pom, kein Code) des Bounded Context Akteur (BC-4); kein Vokabularmodul (ADR-57), darunter das Ontologiemodul arknet-actor-ontology und die eine Komponente arknet-actor-register. `arknet-actor/CLAUDE.md`
- **arknet-actor-ontology**: Ontologiemodul von Akteur -- `arknet-actor.ttl` (`arkact:`) und `actor-shapes.ttl`, nur .ttl-Ressourcen plus `META-INF/arknet/ontology.index`. `arknet-actor/arknet-actor-ontology/CLAUDE.md`
- **arknet-actor-register**: einzige Komponente des Bounded Context Akteur (BC-4) -- Actor-Lifecycle (`actor_*`, `ACTOR-N`) und Role als zweiter Ressourcentyp (`role_*`, `ROLE-N`, `filledBy`). `arknet-actor/arknet-actor-register/CLAUDE.md`
- **arknet-project-registry**: Kontext-Parent (packaging pom, kein Code) des Bounded Context Projekt-Registry (BC-5); kein Vokabularmodul (ADR-57), darunter das Ontologiemodul arknet-project-registry-ontology und die eine Komponente arknet-project. `arknet-project-registry/CLAUDE.md`
- **arknet-project-registry-ontology**: Ontologiemodul von Projekt-Registry -- `arknet-project.ttl` (`arkprj:`) und `project-shapes.ttl`, nur .ttl-Ressourcen plus `META-INF/arknet/ontology.index`. `arknet-project-registry/arknet-project-registry-ontology/CLAUDE.md`
- **arknet-project**: einzige Komponente des Bounded Context Projekt-Registry (BC-5) -- die Projekt-Registry (`project_*`), bildet den Anker eines Aufrufs auf das Projekt ab und wirkt auf das Dataset eines Projekts als Ganzes (`project_delete`, `project_adopt`, das Backup `project_export`); einziger nicht projekt-scoped BC (System-Dataset); fuehrt Standardsprache und Sprachsatz des Projekts. `arknet-project-registry/arknet-project/CLAUDE.md`
- **arknet-model-analysis**: Kontext-Parent (packaging pom, kein Code) des Bounded Context Modellanalyse (BC-6); kein Vokabularmodul (ADR-57), darunter die zwei Komponenten arknet-model-evaluation und arknet-store-report. `arknet-model-analysis/CLAUDE.md`
- **arknet-model-evaluation**: rein lesende Komponente des Bounded Context Modellanalyse (BC-6) (`-core`, `-adapter-kogniordf`, `-adapter-mcp`, Package `de.hauschel.arknet.analysis`) -- die fuenf kontextuebergreifenden Auswertungen (`impact_analysis`, `trace_matrix`, `orphan_check`, `role_usecase_matrix`, `term_cooccurrence`), `store_check` und `adr_check`; besitzt keine Ressource und liest jeden anderen Kontext ueber dessen Published Language. `arknet-model-analysis/arknet-model-evaluation/CLAUDE.md`
- **arknet-store-report**: zweite, rein lesende Komponente des Bounded Context Modellanalyse (BC-6) (`-core`, `-adapter-resource-access`, `-adapter-kogniordf`, `-adapter-mcp`, `-adapter-web`, Package `de.hauschel.arknet.report`) -- der Store-Bericht: `store_overview` (Digest plus HTML-Report und Spezifikation als Dateien) und `GET /report`, `GET /specification`; die Karten liest er ueber die In-Ports des generischen Ressourcenzugriffs, Digest und Rohbereich aus dem Store-Schnappschuss; kein Modul nennt ein Modul eines Modellkontexts. `arknet-model-analysis/arknet-store-report/CLAUDE.md`
- **arknet-resource-access**: Komponente ausserhalb jedes Bounded Context (ADR-69), Maven-Parent direkt unter dem Root (`-core`, `-adapter-kogniordf`, `-adapter-mcp`, Package `de.hauschel.arknet.resource`) -- generischer Zugriff auf die Ressourcen aller Kontexte, liest jeden Ressourcentyp zur Laufzeit aus Ontologie und Shapes und nennt im Code keinen Namespace eines Kontexts; eigenes Vokabular `arkres:` (`ArkresVocabulary`); Kern ist die `submit`-Engine, die ein Turtle-Dokument aus Aktivitaeten ganz oder gar nicht in einer Transaktion anwendet, daneben `describe`, das einen Ressourcentyp samt lauffaehigem Beispiel aus Shapes und Ontologie beschreibt. `arknet-resource-access/CLAUDE.md`
- **arknet-app**: MCP-Server (geteilter lokaler Daemon, `127.0.0.1:47331`) + Composition Root, verdrahtet Kerne und Adapter aller Komponenten-Hexagons der Bounded Contexts (die Modellkomponenten ohne eigene MCP-Werkzeuge), darunter den Store-Bericht (`store_overview`, `/report`, `/specification`), die Komponente arknet-resource-access (`describe`/`submit` als einziger Schreibweg des Modells, `resource_get`/`resource_history`/`resource_list`/`text_search` als Lesepfad) und die Anker-Aufloesung. `arknet-app/CLAUDE.md`
- **arknet-shared-kernel**: DDD Shared Kernel -- ProjectId, ResourceId, CodeCounter/CodeAssignment, LanguageTag, DisplayLocale/LocalizedLiteral; Aufnahme je Begriff entschieden (ADR-56), die zugelassene Liste steht als ArchUnit-Regel. `arknet-shared-kernel/CLAUDE.md`
- **arknet-ontology**: nur .ttl-Ressourcen der Ontologien ausserhalb jedes Bounded Context -- `arknet-core.ttl`, `arknet-resource.ttl`, `arknet-provenance.ttl` -- plus `META-INF/arknet/ontology.index`; die Regeln fuer alle Ontologiemodule. `arknet-ontology/CLAUDE.md`
- **arknet-support**: Aggregator (packaging pom, kein Code), kein Bounded Context; buendelt die drei technischen Support-Bibliotheken zwischen den Kontexten. `arknet-support/CLAUDE.md`
- **arknet-persistence-support**: technischer Support der kognio-rdf-Adapter -- SHACL-Write-Gate, VersionedWriteFunnel (Draft-Slice im einen Content-Graph je Projekt-Dataset, von jedem Write im selben Vorgang veroeffentlicht, Tombstone und Historie ueber kognio-rdf `rdf-versioning`, ADR-61..64), ChildFragments (stabile Fragment-Namen der Kind-Ressourcen), SparqlTerms, die `Ark*Vocabulary`-Konstanten, `ExportMetadata` (die Envelope jedes `project_export`-Dumps) sowie der typunabhaengige Store-Lesepfad (`StoreReader`, das Lesemodell `Triple`/`RdfNode`/`StoreResource`/`StoreSnapshot`, `Prefixes`, `HandleResolver`, `ResourceRenderer`, `VersionEntry`), den die Composition Root und der Out-Adapter der Modellanalyse teilen. `arknet-support/arknet-persistence-support/CLAUDE.md`
- **arknet-mcp-support**: technischer Support der treibenden MCP-Adapter und des Composition Root -- ProjectResolver/ResolvedProject, StaleTranslationHint/FieldLanguageLookup, WriteResponse, ToolParameterDescriptions, FileNameSanitizer; kein `*-core` und kein Vokabularmodul haengt daran. `arknet-support/arknet-mcp-support/CLAUDE.md`
- **arknet-persistence-test-support**: Test-Support derselben Out-Adapter -- die `DatasetLifecycle`/`DatasetTx`-Dekoratoren, mit denen die `*RealStoreConcurrencyTest` eine gewaehlte Verschraenkung zweier Schreiber festnageln (`Guarded*` plus die Pausier-Dekoratoren, die mehr als ein BC braucht); main-Scope-Artefakt, im test-Scope gezogen. `arknet-support/arknet-persistence-test-support/CLAUDE.md`
- **arknet-architecture-tests**: Invarianten, die der Modulschnitt nicht erzwingen kann -- ArchUnit-Regeln und die Abgleiche Vokabular-Konstanten/Loeschschutz-Listen/Stale-Translation-Schluessel/Ontologie-Versionen gegen die ausgelieferten Ontologien und Shapes. `arknet-architecture-tests/CLAUDE.md`

## Ontologie-Namespaces

- **Basis:** `https://w3id.org/arknet/`
- `https://w3id.org/arknet/core#` (Prefix: `arknet:`) — generisches Utility-Vokabular (name, description, `position` als Reihenfolge jeder Kind-Ressource, ...), wiederverwendbar in jedem Modul
- `https://w3id.org/arknet/ddd#` (Prefix: `arkddd:`) — BoundedContext mit der Subdomain-Einstufung als flachem Feld (`subdomainType`, `SubdomainType`), ContextRelationship, RelationshipType (Live, `arknet-ddd.ttl`, von arknet-bounded-context genutzt); Domain und Subdomain als Klassen samt `partOf`/`hasContext`/`hasSubdomain`, ContextMap sowie das taktische DDD (Aggregate, Entity, ValueObject, Command, DomainEvent, ...) bleiben geparkt (`parked/arknet-ddd_parked.ttl`, kein BC), teilen sich aber den Namespace
- `https://w3id.org/arknet/actor#` (Prefix: `arkact:`) — Actor (Unterklasse von `prov:Agent`)/HumanActor/SystemActor/LegalActor/GroupActor (Live, `arknet-actor.ttl`, von arknet-actor-register als eigenstaendige Ressource geschrieben, seit Issue #336 nicht mehr von arknet-ubiquitous-language), dazu seit ADR-37 Role/`filledBy` als zweiter, eigenstaendiger Ressourcentyp desselben Moduls (Actor bleibt der Traeger, Role die optionale, mehrwertig besetzbare Funktion) -- Role wird von arknet-use-cases zur Aufloesung von `primaryRole`/`supportingRole` per `ROLE-N`-Code gelesen. Bis 0.12.0 lag dieses Vokabular unter `https://w3id.org/arknet/process#` (`arkproc:`); die Schema-Migration benennt gespeicherte Daten beim Start um (Schritt `0900-vocabulary-renames`)
- `https://w3id.org/arknet/process#` (Prefix: `arkproc:`) — nur noch geparkt: Process, Step, StateTransition, BusinessRule, Outcome (`parked/arknet-process.ttl`, kein BC)
- `https://w3id.org/arknet/requirements#` (Prefix: `arkreq:`) — Requirement (FR/NFR), UseCase, Goal, Constraint, Priority (MoSCoW), Status (OSLC-RM-aligned); Property-Namen ohne Klassenpraefix (`goal`, `precondition`, `postcondition`, `statement`, `realises`; `stepText`/`criterionText` bleiben), die Reihenfolge von Step und AcceptanceCriterion ist `arknet:position`; Milestone, Release (doap:Version) und die Step-Felder `stepLabel`/`stepOutcome` als Vokabular-Vorrat ohne Schreibpfad
- `https://w3id.org/arknet/architecture#` (Prefix: `arkarch:`) — ADR samt Textfeldern (`context`, `decision`, `status`), Consequence/ConsideredOption als eigene positionierte Ressourcen (`statement`/`consequenceType`, `rationale`/`outcome`), Relationen (`supersededBy` -- geschrieben auf dem abgeloesten Record, an eine Bi-Implikation mit dem `Superseded`-Status gekoppelt; `supersedes` als Alt-Schreibform vor Issue #357, nur noch lesend gepflegt; `relatedTo` als `owl:SymmetricProperty` -- geschrieben wird auch hier nur eine Richtung, gelesen wird eine zusammengefuehrte Liste; `addressesRequirement`, `affectsContext`, `usesTerm` -- kogn-io/arknet#393, eigene Property statt Erweiterung der geteilten `arkreq:usesTerm`-Domain) und den fuenf ADRStatus-Individuen (Live, `arknet-architecture.ttl`, von arknet-adr genutzt); die uebrige ISO-42010-Architekturbeschreibung (Architecture, ArchitectureDescription, Stakeholder, Concern, Viewpoint, View) bleibt geparkt (`parked/arknet-architecture_parked.ttl`, kein BC), teilt sich aber den Namespace, ebenso die flachen Texte `adrConsequences`/`adrAlternatives` vor Issue #357
- `https://w3id.org/arknet/privacy#` (Prefix: `arkpriv:`) — DataCategory, LegalBasis, ProcessingPurpose
- `https://w3id.org/arknet/provenance#` (Prefix: `arkprov:`) — Revision und head aus dem frueheren Revisions-Trail; seit der Versionierung ueber die Bibliothek (ADR-61) schreibt kein Pfad mehr dieses Vokabular, die Ontologie-Datei bleibt veroeffentlicht stehen
- `https://w3id.org/arknet/project#` (Prefix: `arkprj:`) — Project (registrierte Store-Identitaet), Anchor + AnchorType (`PathAnchor`/`UrlAnchor`/`UuidAnchor`), defaultLanguage (einwertiger Rueckfall) und maintainedLanguage (mehrwertige Zusage); Praefix bewusst `arkprj` statt `arkproj`, um die Verwechslung mit `arkproc:` in SPARQL-Queries auszuschliessen
- `https://w3id.org/arknet/resource#` (Prefix: `arkres:`) -- Vokabular des generischen Ressourcenzugriffs (`arknet-resource.ttl`, von arknet-resource-access genutzt): die Aktivitaeten eines eingereichten Dokuments (`Activity`, `Create`, `Update`, `AddTo`, `RemoveFrom`, `UpdateIn`, `Delete`) mit ihren Properties (`object`, `set`, `clear`, `field`, `value`, `position`) und die Regeldaten an den Shapes (`ResourceType`, `codePrefix`, `childKind`, `orderedBy`, dazu die Statusregeln `initialStatus`, `Transition`/`transition` mit `fromStatus`, `toStatus`, `condition` und `deletableIn`, sowie die Vorher/Nachher-Regeln `FieldGroup`/`fieldGroup` mit `groupField` und `editableIn`, `immutable` und `Default`/`default` mit `defaultField`, `defaultValue` und `today`, dazu der Lesehinweis `labelField`); kein Namespace eines Bounded Context, keine Ressource des Architekturmodells ist mit einer seiner Klassen typisiert
- Veroeffentlichung: die zuletzt veroeffentlichte Release-Fassung aller `.ttl` unter `*/src/main/resources/` aller Module (auch `parked/`) liegt flach unter `https://kogn-io.github.io/arknet/ontology/<datei>.ttl` (GitHub Pages, Workflow `publish-ontology.yml`); Dateinamen muessen repoweit eindeutig sein, sonst bricht der Workflow ab
- Namensgebungskonvention (ein Namespace-Name behauptet nicht mehr, als der Namespace traegt) und wann eine Namespace-IRI geaendert werden darf: `arknet-ontology/CLAUDE.md`

## Ubiquitous Language

Die Begriffsdefinitionen des Projekts (Metamodell, Architekturmodell, Projekt, Anker, ...) leben
als Glossar im arknet-Store selbst, nicht hier -- Zweitpflege in Markdown wuerde vom Store
abdriften. Abfragbar ueber `resource_list skos:Concept`/`resource_get TERM-n`.

## Konventionen

- Java-Package: `de.hauschel.arknet.*`
- GroupId: `de.hauschel.arknet`
- Modulverzeichnis == artifactId (ausnahmslos), und **jedes** Modul traegt das
  `arknet-`-Prefix -- auch BC-Submodule (`arknet-adr`, `arknet-requirements`,
  `arknet-requirements-core`, `arknet-ubiquitous-language-adapter-kogniordf`).
  Keine Abkuerzungen im Modulnamen: der BC-Name wird ausgeschrieben
  (`arknet-ubiquitous-language-core`, nicht `ul-core`). Java-Packages duerfen
  weiterhin kuerzen (`de.hauschel.arknet.ul.*`) -- die Regel gilt fuer Modul-
  und Artefaktnamen, nicht fuer Packages.
- Turtle als Primaerformat (nicht JSON-LD)
- SHACL-Validierung bei jedem Load (RDF4J SHACL Sail)

## Claude Code Plugin

Skills (`/arknet:adr`, `/arknet:req-interview`) leben in einem separaten Repository,
[`kogn-io/arknet-plugin`](https://github.com/kogn-io/arknet-plugin) -- Plugin und
Service releasen unabhaengig voneinander. Die Root-`.mcp.json` dieses
Repos bleibt fuers eigene Dogfooding gegen den hier gebauten MCP-Server bestehen.

Sprachkonvention fuer nicht-code Artefakte, die dieses Repo ausliefert
(Maven-`<description>`): **Englisch** -- die Zielgruppe ist englischsprachig.
**Ausnahme Ontologie-Beschriftungen:** `rdfs:label`, `rdfs:comment` und SHACL-
`sh:message` in den `arknet-*.ttl`/`*-shapes.ttl` sind **zweisprachig**, Englisch
zuerst (`rdfs:label "Actor Role"@en , "Akteursrolle"@de`) -- der Bestand ist so
gewachsen, und Konsistenz innerhalb einer Datei wiegt hier schwerer als die
Englisch-Regel. Neue Beschriftungen also immer `@en` **und** `@de` anlegen;
vorhandene einsprachige nicht nachtraeglich vereinheitlichen. Was **in den Store**
geschrieben wird, ist fuer die zentralen benannten/beschreibenden Felder nativ
**mehrsprachig**: Glossarbegriffe (`prefLabel`/`definition`), die optionale
Projektbeschreibung (`project_add`/`project_update`), Requirement-`title`/
`description`/`rationale`/AcceptanceCriterion-`text`,
UseCase-`title`/`goal`/`scope`/`trigger`/`precondition`/`postcondition`/
Step-`text`/Extension-`text`, Constraint-`title`/`statement`, Role-`name`/
`description`, BoundedContext-`name`/`domainVision`, Actor-`name`/`description`
sowie die ADR-Felder `name`/`context`/`decision` samt Consequence- und
ConsideredOption-Texten tragen jeweils mehrere sprachgetaggte RDF-Literale je
Ressource. Ein `submit`-Dokument schreibt jedes Literal eines solchen Felds mit
Sprachtag (ohne Tag lehnt die Engine es ab), und ein gesetztes getaggtes Literal
ersetzt nur seine Sprache; beim Lesen loest die `DisplayLocale`-Fallback-Kette
auf. Ausgenommen von der Uebersetzung
ist das `prefLabel` eines Glossarbegriffs: es traegt unter jedem Sprachtag
dasselbe Wort, uebersetzt wird allein die Definition -- zwei Woerter fuer
denselben Begriff heben auf, wozu ein Glossar da ist. Die Shape
`ulshapes:Term-prefLabel-oneWord` erzwingt das; eine Umbenennung schreibt
das neue Wort unter jedem vorhandenen Sprachtag. Arknets **eigenes**
Modell in diesem Store -- Glossar, Requirements, Constraints, Use Cases und
die eigenen ADRs -- wird in **beiden** Sprachen gefuehrt, Deutsch und Englisch
gleichrangig: eine inhaltliche Aenderung an einem mehrsprachigen Feld ist erst
vollstaendig, wenn beide Sprachen sie tragen. Das ist eine Projektregel fuer
diesen Bestand, keine Werkzeugregel -- andere Projekte im selben Store duerfen
einsprachig bleiben. Die Werkzeugseite dieses Umstands ist ein Signal, kein
Zwang und sitzt allein an `project_update`: es haengt an seine Antwort, welche der
vom Projekt gefuehrten Sprachen (`arkprj:maintainedLanguage`) die geschriebene
Projektbeschreibung noch traegt, ohne dass dieser Aufruf sie geschrieben haette
-- also moeglicherweise veraltet ist (`StaleTranslationHint` + `FieldLanguageLookup`
in arknet-mcp-support, im Composition Root ueber den generischen Store-Lesepfad
bedient); `submit` meldet keinen solchen Hinweis. Der Mechanismus blockt
nie und behauptet keinen Stand je Sprachvariante -- die Versionierung fuehrt
Drafts und Versionen je Ressource, nicht je Literal. Das Gegenstueck dazu ist
`store_check LANGUAGE`: dort fehlt eine Sprache ganz, beim Hinweis ist sie da, aber
alt. Quer dazu akzeptiert **jedes**
Prosa-Feld ein enges Markdown-Subset (`**fett**`, `*kursiv*`, `` `code` ``,
`- `-Listen, Absaetze an Leerzeilen); Links, Ueberschriften, Tabellen und HTML
bleiben bewusst Text, weil ein handgeschriebener Link den modellvalidierten
Bezug (`usesTerm` & Co.) und damit die Luecken-Erkennung umginge. Das
Store-Literal bleibt roh -- geparst wird beim Lesen (`ProseMarkdown` in
`arknet-store-report-core`), nicht beim Schreiben.

## Regel fuer diese Datei

`CLAUDE.md` wird mit ausgeliefert. Hier steht nur, was ein Fremder auch aus dem
Code ableiten koennte: Struktur, Konventionen, Invarianten, Bauanleitung.
**Nicht hierher gehoeren:** Repo-Sichtbarkeit und Zugangswege, interne
Infrastruktur (Hostnames, Tracker, Marketplaces), Editions-/Preis-/
Monetarisierungsfragen, Herkunft aus nicht-oeffentlichen Vorprojekten sowie
alles mit Status- oder Zeitbezug ("derzeit", "noch nicht gepusht"). Das gilt
fuer die Modul-`CLAUDE.md` genauso.
