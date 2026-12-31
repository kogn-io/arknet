# arknet-app

MCP-Server (Streamable HTTP, Spring AI 2.1 `spring-ai-starter-mcp-server-webmvc`) und Composition Root (Spring Boot).
ADR-70 laesst dem Composition Root nur die Verdrahtung der Komponenten, keine Anwendungslogik; Klassendetails stehen im Javadoc.
Die Verdrahtung liegt in fuenf Teilen: `resource-engine-starter` (Auto-Configuration `ResourceStoreAutoConfiguration`) bringt den generischen Ressourcenzugriff mit, `resource-engine-rendering-starter` (`ResourceStoreRenderingAutoConfiguration`) darauf die lesbare Aufbereitung (ADR-83), `resource-engine-dataset-starter` (`ResourceStoreDatasetAutoConfiguration`) darauf Dataset-Registry und MCP-Tools (ADR-73), `ModelAnalysisConfiguration` verdrahtet die Modellanalyse, `ArknetMcpConfiguration` die Daemon-Belange (Speicher-Sperre, Startup-Migration, Version, Domaenen-Praefixe aus `DomainPrefixes`, Label-Praedikat aus `DomainLabelPredicates`); den HTTP-Transport setzt `AnchorHttpTransportConfiguration`.
`ArknetMcpConfiguration` ersetzt die Defaults der Starter fuer `DatasetLifecycle`, `Prefixes`, `LabelPredicates` und `ExportMetadata`; die Starter treten per `@ConditionalOnMissingBean` zurueck.
`arknet.rdf.storage` und `arknet.export.dir` setzt `application.properties`, weil die Starter fuer beide keinen Default haben; `StoreLocationPropertiesTest` haelt die Werte fest.
Ebenso setzt sie die vier `arknet.iri.*`-Angaben (ADR-76); sie benennen gespeicherte Daten und duerfen sich nicht aendern: `ArknetIrisStayTheSameTest` haelt jede daraus gebildete IRI woertlich fest.
Von den vier Modellkontexten zieht das Modul nur die Ontologie-Module, deren Ressourcentypen der generische Zugriff zur Laufzeit liest, dazu `arknet-ontology` mit dem Vokabular `arknet:`, auf dem sie aufbauen.

## Was hier verdrahtet wird

| Komponente | Werkzeuge | Massgebliche Beschreibung |
|---|---|---|
| Generischer Ressourcenzugriff (ADR-69), ueber die Starter | `describe`, `submit`, `resource_get`, `resource_history`, `resource_list`, `text_search` | `resource-engine/resource-engine-access/CLAUDE.md` |
| Modellanalyse: Auswertungen (BC-6, ADR-54) | `store_check`, `trace_matrix`, `orphan_check`, `impact_analysis`, `role_usecase_matrix`, `term_cooccurrence`, `adr_check` | `arknet-model-analysis/arknet-model-evaluation/CLAUDE.md` |
| Modellanalyse: Store-Bericht | `store_overview`, `GET /report`, `GET /specification` | `arknet-model-analysis/arknet-store-report/CLAUDE.md` |
| Dataset-Registry (BC-5), ueber die Starter | `dataset_*` | `resource-engine/resource-engine-dataset/CLAUDE.md` |
| Store-Lesepfad (`StoreReader`), Migration, Export-Metadaten | -- | `resource-engine/resource-engine-persistence/CLAUDE.md` |

Die Modell-Komponenten teilen `DatasetLifecycle`, `DisplayLocale`, `ResourceIdFactory` und `DatasetResolver` als je einen Bean (zur Ausnahme dataset-Hexagon siehe unten).
Der `DatasetKey` wird pro Tool-Aufruf aufgeloest, nicht als Singleton injiziert, damit ein Prozess alle Datasets bedient.
Bedingt sind nur die ersetzbaren Defaults der Starter; eine Property, die `describe`/`submit` abschaltet, gibt es nicht.
`ResourceAccessWiringTest` haelt die Werkzeugflaeche fest (jedes Werkzeug genau einmal); die Kontext-Tests bauen die Verdrahtung ueber `ComposedDaemon` so zusammen wie die Anwendung; `ActorHeaderEndToEndTest` und `RenderedOutputStaysTheSameTest` starten die ganze Anwendung auf einem Port.
`RenderedOutputStaysTheSameTest` vergleicht die vollstaendigen Antworten der Lesewerkzeuge und beide Report-Seiten mit den Dateien unter `src/test/resources/rendered-output/expected`; `-Darknet.rendered-output.write=true` schreibt sie neu, `-Darknet.rendered-output.runs=<n>` wiederholt jeden Datensatz in frischen Stores.
`StoreReaderTest` und `HandleResolverTest` leben hier statt in resource-engine-persistence, weil sie ihre Fixtures ueber `submit` bauen.

Das dataset-Hexagon faellt aus dem Muster: es verwaltet Identitaet statt Modell, seine Registry liegt im reservierten Registry-Dataset (`DatasetKey.RESERVED_REGISTRY_DATASET`), und `DatasetMcpTools` bekommen weder `DatasetKey` noch `DatasetResolver`, sondern lesen den Anker roh und schlagen ihn selbst nach.
Das ist zwingend: dieser BC beantwortet die Routing-Frage fuer alle anderen und kann nicht selbst hinter einer Antwort darauf liegen.
Ausgenommen ist `DatasetExportMcpTools`: `dataset_export` adressiert mit `datasetOnly=true` ein Dataset wie jedes Modell-Tool und loest den Anker ueber den `DatasetResolver` auf.

Das Speicher-Backend bindet `arknet-app` selbst ein (ADR-75): `resource-engine-backend-rdf4j` im Scope `runtime`.
Ihr Code nennt weder RDF4J (ArchUnit-Regel 1) noch eine Klasse des Backends (Regel 27); `ArknetMcpConfiguration` bekommt dessen Ports als Beans und reicht sie an `StoreStartup` weiter.

## Startablauf: die Schema-Migration

Reihenfolge beim Start, zusammengesteckt in `mcp/dataset/StoreStartup`:

1. `DaemonStorageLock`: exklusive Dateisperre ueber dem ganzen Storage-Root, per `@DependsOn` vor dem `datasetLifecycle`-Bean -- ein zweiter Daemon scheitert schon beim Start, bevor Migration oder Sicherung einen Ordner beruehren.
2. `SchemaMigration` aus resource-engine-persistence ueber den ungeschuetzten Lifecycle: die Schritte aller Module auf dem Classpath (je Modul ein `META-INF/resource-engine/migration.index`), jedes Dataset vor seinem ersten faelligen Schritt genau einmal gesichert; scheitert die Sicherung, bleibt es unmigriert.
3. Ganz aussen `SchemaStateRefusingDatasetLifecycle`: ein Dataset, dessen vermerkte Schritte nicht die dieses Daemons sind, wird beim ersten `acquire` abgewiesen, in beide Richtungen.

Standardsprache, Dataset-Name und den Graphen der Selbstbeschreibung bekommen Migration, Sicherung und Waechter aus `KognioRdfDatasetRepositoryFactory`; `StoreStartup` reicht sie nur durch.

Sperre und Lifecycle lesen den Storage-Root aus derselben Konstante `ArknetMcpConfiguration.STORAGE_DIR`.
Migration und Waechter selbst: `resource-engine/resource-engine-persistence/CLAUDE.md`; Speicheroeffnung und Sicherung: `resource-engine/resource-engine-backend-rdf4j/CLAUDE.md`.

Alle Schritte bis v0.15.0 sind stillgelegt: das `migration.index` dieses Moduls fuehrt ihre Ids als `<id> retired`; der Code der Schritte bis `0900` liegt nur unter dem Tag v0.13.0, der von `0910` unter v0.15.0.
Ein Dataset mit Daten, dem einer davon fehlt, weist der Waechter ab (`NEEDS_EARLIER_VERSION`); es wird erst mit v0.15.0 hochgezogen (vor v0.13.0 zuerst mit v0.13.0).
Die Ids bleiben stehen und ihre Nummern werden nie neu vergeben; ein spaeterer Schritt steht im Index als `<id> java <klasse>`, sein Code liegt ausserhalb des Composition Root.
`SchemaMigrationStepIdsTest` nagelt beide Listen fest.

## Betriebsmodell

EIN geteilter, langlebiger Daemon fuer alle Datasets der Maschine auf `127.0.0.1:47331` (Loopback-only, daher ohne Authentifizierung) statt eines stdio-Subprozesses pro Claude-Code-Session.
Grund: mehrere Sessions/Worktrees desselben Datasets teilen einen Store und kollidierten als eigene Subprozesse am NativeStore-Verzeichnis-Lock.
Die Loopback-Grenze ist durchgesetzt: `LoopbackHostSecurity` liefert den Validator mit Host-Allowlist (`127.0.0.1:*`/`localhost:*`) gegen DNS-Rebinding, den `AnchorHttpTransportConfiguration` auf den MCP-Transport setzt und `StoreReportController` selbst anwendet; Spring AIs Default `ServerTransportSecurityValidator.NOOP` prueft nichts.
Ein HTTP-Eintrag in `.mcp.json` ist bei Claude Code rein passiv; Start, Betrieb und Neubau des Daemons (`scripts/rebuild-daemon.sh`) stehen im `README.md`.
Der Daemon aktualisiert sich nach Merge oder Release nicht selbst; welchen Stand er faehrt, zeigt `serverInfo.version` (README, "Which build is running?"), ersatzweise die Tool-Zahl in `docker logs <container> | grep "Registered tools"`.
Ein in einer laufenden Client-Session schon geladenes Tool-Schema kann nach dem Neubau veraltet sein: ein echter Tool-Aufruf zeigt das neue Verhalten sofort, `ToolSearch` erst nach erneutem Abruf.

## Anker

Welches Dataset ein Aufruf trifft, entscheidet der **Anker**: eine opake Zeichenkette, die der Client mitschickt und die der Server ausschliesslich nachschlaegt.
Sie kommt pro Aufruf aus dem `.mcp.json`-Header `X-Arknet-Dataset-Anchor: ${PWD}`; `AnchorHttpTransportConfiguration` legt ihn ueber einen `contextExtractor` unter `DatasetResolver.ANCHOR_KEY` in den `McpTransportContext`, die `*McpTools` loesen ihn je Aufruf ueber `RegisteredAnchorDatasetResolver` (in `resource-engine-dataset-starter`, -> `ResolveDataset` des dataset-BC) auf.
Alternativ nimmt jedes dataset-adressierende Tool einen optionalen `datasetAnchor`-Parameter, damit ein Client ohne Header-Kontrolle nicht ausgesperrt ist.
Der Header bleibt Primaerweg: ein per Parameter uebergebener Anker stammt vom Sprachmodell, und ein geratener, zufaellig existierender traefe still das falsche Dataset.
Fehlender oder unbekannter Anker ist bei jedem modell-adressierenden Tool ein Fehler mit nach Aufrufstelle getrennter Meldung -- **kein** Default, **kein** Rueckfall auf das Daemon-Arbeitsverzeichnis.
Ausnahmen sind die beiden Tools, die auf der Registry selbst arbeiten: `dataset_list` (alle Datasets, kein `datasetAnchor`-Parameter) und `dataset_export` ohne `datasetOnly=true` (alle Datasets; ein `datasetAnchor` ausserhalb dieses Scopes wird abgelehnt, nicht still fallengelassen, der Header uebergangen).
Der Header ist Dataset-Routing, keine Authentifizierung; weil das Dataset pro Aufruf aus dem Anker kommt, genuegt ein Port fuer alle Datasets.
Derselbe `contextExtractor` legt den optionalen Header `X-Arknet-Actor` unter `ResourceAccessMcpTools.ACTOR_KEY` ab; `submit` macht daraus den Creator der Historieneintraege (`resource-engine/resource-engine-access/CLAUDE.md`, Abschnitt submit).
Einen Nutzer (`CallingUser.USER_KEY`) legt er nicht ab: der Daemon kennt keinen, die Lesewerkzeuge und der Bericht lesen mit `User.NOT_NAMED`.

## Version des Daemons

Der Daemon nennt seinen Stand an drei Stellen aus **einer** Quelle, dem `ServerVersion`-Bean ueber die Property `arknet.version`: im MCP-`initialize`-Handshake (`serverInfo`), im Metadaten-Graph jedes `dataset_export`-Dumps und als Suffix ` [arknet <version>]` an jeder fehlgeschlagenen Tool-Antwort (`ToolErrorVersionStamp`).
Eine Quelle ist der Punkt: ein Daemon, der sich in der Fehlermeldung anders nennt als im Handshake, verschaerft die Verwechslung, die er aufloesen soll.
Darum steht in `application.properties` kein `spring.ai.mcp.server.version`.
Der Stempel haengt an, statt zu ersetzen: Remedy-Meldungen (`DatasetLockConflictException`, unbekannter Anker) muessen ihn unbeschadet ueberleben.
Server-Version, Build-Zeit und Ontologie-Versionen (`OntologyVersions`) gehen als fertige Werte an `ExportMetadata` in resource-engine-persistence.

## Tool-Beschreibungen

`spring.ai.mcp.server.instructions` in `application.properties` traegt einmal fuer den ganzen Server die ausfuehrliche Erklaerung von `datasetAnchor`/`displayLocale` und den Schreibweg (`describe`/`submit`, Aktivitaeten, Sprachtags, Akteur-Header).
Jedes `@McpToolParam` dieser Parameter nimmt darum die kurze Konstante aus `ToolParameterDescriptions` (resource-engine-mcp-support).
Eine eigene, laengere Beschreibung bekommt ein Parameter nur, wo er am Tool eine eigene Bedeutung traegt (`adr_check`s `displayLocale`, `language` an `dataset_add`/`dataset_update`, `dataset_delete`s `datasetAnchor`); `dataset_export`s `datasetAnchor` haengt seine Regel an die Konstante an.
