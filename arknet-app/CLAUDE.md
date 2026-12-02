# arknet-app

MCP-Server (Streamable HTTP, Spring AI 2.0 `spring-ai-starter-mcp-server-webmvc`) + Composition Root -- Spring Boot, verdrahtet die Komponente fuer generischen Ressourcenzugriff (`describe`/`submit` als einziger Schreibweg des Modells, `resource_get`/`resource_history`/`resource_list`/`text_search` als Lesepfad), das project-Hexagon, das model-analysis-Hexagon (samt `adr_check`) als `@McpTool`-Beans, dazu Kerne und Store-Adapter von requirements, ubiquitous-language, use-cases, bounded-context, adr und actor ohne eigene Werkzeuge: der Store-Bericht liest ueber sie, die Vergleichstests messen `submit` an ihnen.
ADR-70 laesst der Composition Root nur die Verdrahtung der Komponenten, keine Anwendungslogik.
Abweichend davon liegen in diesem Modul die Store-Uebersicht `store_overview` und der HTML-Report.
`text_search`, `resource_get`, `resource_history` und `resource_list` gehoeren in die Komponente fuer generischen Zugriff ausserhalb jedes Bounded Context (ADR-69, kogn-io/arknet#743) und liegen dort (`TextSearchMcpTools`, `ResourceReadMcpTools`, `ResourceListMcpTools`).
`project_export` gehoert der Projekt-Registry und liegt dort (`ProjectExportMcpTools` in `arknet-project-adapter-mcp`, der Dump hinter dem Out-Port `ProjectDatasets`); hier bleibt davon nur die Verdrahtung samt der fertigen Werte fuer die Export-Envelope.
`store_overview` und der HTML-Report gehoeren in die Modellanalyse (ADR-54): kogn-io/arknet#747 stellt das Lesen der Seiten auf den generischen Lesepfad um, kogn-io/arknet#642 verlegt den Report.
Das project-Hexagon faellt dabei aus dem Muster der uebrigen sechs: es verwaltet Identitaet statt Modell, seine Registry wohnt im reservierten System-Dataset (`ProjectId.RESERVED_SYSTEM_DATASET`) statt in einem Projekt-Dataset, und seine Projekt-Tools (`ProjectMcpTools`) bekommen darum weder eine `ProjectId` noch den `ProjectResolver` -- sie lesen den Anker des Aufrufs roh und schlagen ihn selbst nach.
Ausgenommen ist `ProjectExportMcpTools`: `project_export` beantwortet die Routing-Frage nicht, sondern adressiert mit `projectOnly=true` ein Projekt wie jedes Modell-Tool und loest den Anker darum ueber den `ProjectResolver` auf, mit denselben Remedy-Meldungen.
Das ist keine Auslassung, sondern zwingend: dieser BC beantwortet die Routing-Frage fuer alle anderen und kann darum nicht selbst hinter einer Antwort darauf liegen.
Die BC-Hexagons teilen den `ProjectResolver`-Bean UND einen gemeinsamen `DatasetLifecycle`-Bean -- ein Dataset pro Projekt, aber die ProjectId wird pro Tool-Aufruf aufgeloest (nicht als Singleton injiziert), damit ein Prozess alle Projekte bedienen kann.
Dieser `DatasetLifecycle`-Bean ist mit `mcp/dataset/LockConflictReportingDatasetLifecycle` dekoriert: ein injiziertes `Predicate<RuntimeException>` (Default `KognioRdfRequirementRepositoryFactory.DEFAULT_LOCK_CONFLICT`, prueft auf kognio-rdfs `DatasetStoreLockedException`) entscheidet, ob ein fehlgeschlagenes `acquire` tatsaechlich ein Sperrkonflikt eines zweiten Prozesses auf demselben Storage-Verzeichnis ist; nur dann uebersetzt der Dekorator die Store-Exception in eine erklaerende `DatasetLockConflictException`.
Jeder andere `acquire`-Fehler -- Rechteproblem, voller Speicher, defekter Store -- laeuft unveraendert durch, damit er nicht faelschlich als Lock-Konflikt gemeldet wird.
`arknet-app` bleibt dadurch frei von direkten RDF4J-Imports.
Ergaenzend haelt `mcp/dataset/DaemonStorageLock` eine eigene, exklusive Dateisperre ueber dem gesamten Storage-Root, aufgenommen noch vor dem `datasetLifecycle`-Bean (per `@DependsOn` in der Bean-Reihenfolge davor erzwungen): ein zweiter Daemon-Prozess ueber demselben Storage-Root scheitert damit schon beim Start und beruehrt nie ein Projekt-Dataset, statt mit dem ersten Daemon um ein eben erst angelegtes Dataset zu wettlaufen -- die Sperre pro Dataset allein schliesst dieses Zeitfenster nicht, weil beide Prozesse dieselbe Neu-Anlage-Pruefung noch vor ihrer jeweiligen Dataset-Sperre auswerten.
**Startablauf: die Schema-Migration.**
Im `datasetLifecycle`-Bean, nach `daemonStorageLock` und vor jedem Tool-Aufruf, laeuft `SchemaMigration` aus arknet-persistence-support ueber den ungeschuetzten Lifecycle: die Migrationsschritte aller Module auf dem Classpath (`SchemaMigrationSteps#fromClasspath`, je Modul ein `META-INF/arknet/migration.index`), die ein Dataset noch nicht vermerkt hat; Details in `arknet-support/arknet-persistence-support/CLAUDE.md`.
Die Verdrahtung reicht eine `StorageFolderBackup` unter dem Storage-Root aus `LockConflictReportingDatasetLifecycle#storageDir` hinein (Daemon-Version in der Notiz aus dem `ServerVersion`-Bean), einen `VersionedWriteFunnel` und das Gate ueber alle aktuellen Shapes aus `KognioRdfResourceRepositoryFactory#gate`; jedes Dataset wird vor seinem ersten faelligen Schritt genau einmal gesichert, schlaegt die Sicherung fehl, bleibt es unmigriert.
Ganz aussen liegt `SchemaStateRefusingDatasetLifecycle`: ein Dataset, dessen vermerkte Schritte nicht die dieses Daemons sind, wird beim ersten `acquire` abgewiesen, in beide Richtungen -- darunter ein Dataset, das noch im frueheren Layout liegt, weil seine Migration scheiterte.

**Schritt 0: das Speicherlayout bis v0.12.0.**
`mcp/dataset/LegacyLayoutMigration` ist Schritt `0000-legacy-layout` der Schema-Migration, eingetragen im `migration.index` dieses Moduls; sie bleibt als befristete Ausnahme zu ADR-70 hier, die Composition Root verdrahtet nur.
Sie formt ein Dataset, das noch die Graphen des frueheren Layouts traegt (je Komponente ein Graph plus Provenance-Graph), in die Arbeitskopie des Content-Graphs um und leert die Alt-Graphen ueber die Transaktion der Migration; Sicherung, Transaktion, Gate-Pruefung, Veroeffentlichung und Vermerk sind die der Schema-Migration, eine Ressource bekommt genau eine Historienversion mit dem Kommentar aller Schritte des Laufs.
Ressource ist ein Subjekt mit einer der Klassen in `RESOURCE_TYPES`, ihre Kinder sind die Objekte der Kind-Kanten in `CHILD_KINDS` und werden ueber `ChildFragments` zu `<Eltern-IRI>#<Art>-<id>` (Arten: `AC`, `Step`, `Extension`, `Consequence`, `Option`), samt jeder Kante, die auf das alte Kind zeigt.
Der Subdomain-Knoten eines Kontexts ist kein Kind in `CHILD_KINDS`, er bekommt den festen Namen `<Kontext-IRI>#Subdomain`; der Schritt `0510-subdomain-flat` (arknet-bounded-context) hebt ihn danach ins flache Feld `arkddd:subdomainType`, soweit er ihn eindeutig lesen kann.
Geprueft wird einmal, am Endstand des ganzen Datasets, gegen das Gate ueber alle aktuellen Shapes, nicht je BC-Gate waehrend des Umformens; eine Ressource, die es ablehnt, wird trotzdem uebernommen und steht mit der Verletzung im Bericht der Schema-Migration -- das betrifft Altformen, die fruehere Versionen am eigenen Gate vorbei hielten (Requirement ohne Akzeptanzkriterium, Use Case ohne `primaryRole` aus der Zeit vor v0.8.0).
Die Kerne lesen eine solche Ressource mit Platzhalter (Platzhalter-Kriterium, `RoleRef.LEGACY_PLACEHOLDER`) und lehnen jeden Write ab, der den Platzhalter behielte; repariert wird per `submit`-Dokument, das das Kriterium an Position 1 bzw. die `primaryRole` setzt.
Ein Akzeptanzkriterium als Literal (v0.3.8 bis v0.6.0) wird umgeformt statt uebernommen: es wird eine regulaere Kriterium-Ressource mit unveraendertem Text und Sprach-Tag, in der lexikalischen Reihenfolge des frueheren Lesepfads, und steht mit Text in `convertedCriteria`.
Die PROV-O-Revisionen werden verworfen; nur der `dcterms:identifier` einer per `prov:invalidatedAtTime` geloeschten Revision geht per `VersionedWriteFunnel#retainCode` nach `RETAINED_CODES_GRAPH`, damit kein Zaehler den Code neu vergibt.
Kanten mit Nicht-IRI-Objekt - ein Blank Node, oder ein Literal an einer Property, deren Shape eine Ressource verlangt (`sh:nodeKind sh:IRI` oder `sh:class`, gleich welcher Severity, eingefroren in `OBJECT_PROPERTIES`), Kanten an Properties, die das heutige Modell nicht mehr kennt (`RETIRED_PROPERTIES`: `arkreq:primaryActor`/`arkreq:supportingActor` vor v0.8.0, gelistet mit IRI und Code des Actors, keine Abbildung Actor auf Rolle) -, Tripel auf Blank-Node-Subjekten und Subjekte, die weder Ressource noch Kind sind (etwa die frueher gespeicherte `skos:ConceptScheme`-Deklaration des Glossars), werden verworfen und im `LegacyLayoutMigrationReport` einzeln gelistet, Kanten als `DroppedEdge` mit Subjekt, Code, Property, Grund (`DropReason`) und verworfenem Wert.
Dessen Zeilen gehen als Notizen in den Bericht der Schema-Migration, im Daemon-Log unter `schema migration`; ein eigenes MCP-Tool gibt es nicht.
Ein technischer Fehler (etwa ein unlesbares Literal oder eine Ressource, die schon im Content-Graph liegt) rollt die Transaktion des ganzen Datasets samt aller Schritte zurueck, der Guard weist es weiter ab und verweist auf das Log; der naechste Start versucht es erneut.
Ein Dataset ohne Alt-Graph laesst der Schritt unveraendert.
Regel: ein Migrationsschritt liest das eingefrorene Vokabular des Layouts, das er liest, nie die lebenden `Ark*Vocabulary`-Konstanten oder Konstanten eines BC-Adapters; die Tabelle dafuer ist `LegacyLayoutVocabulary` (Stand v0.12.0: Graphen, Klassen, Kind-Kanten samt Fragment-Namen, Positionen, `RETIRED_PROPERTIES`, `OBJECT_PROPERTIES`), und eine spaetere Umbenennung ist ein spaeterer Schritt, nie eine Aenderung dieser Tabelle.
Abgesichert durch `LegacyLayoutMigrationTest` gegen einen echten Store unter `@TempDir`: das Fixture wird ueber die Services geschrieben und von `LegacyLayoutFixture` ins fruehere Layout zurueckgeschrieben, deckt damit die Formen ab, die die frueheren Schreibpfade zuletzt bauten; die Altformen, die nur aelter oder store-first entstanden, stehen dort als eingefrorene Tripel (`legacyOnlyForms`); ein Test laesst Schritt 0 und einen spaeteren Fixture-Schritt in einem Lauf durch, mit einer Sicherung und einem Bericht.
Dazu `LegacyLayoutMigrationReleaseDumpTest` gegen `legacy-layout-v0.12.0.trig` (Test-Ressource), einen eingefrorenen `project_export` eines synthetischen Projekts aus dem Image v0.12.0: der Content-Graph muss nach der Migration jedes Tripel der Alt-Graphen tragen, bis auf die umbenannten Kind-IRIs, und die Services lesen jede Ressource zurueck; die Datei wird nie mit einer spaeteren Version neu erzeugt.
Derselbe Test prueft den migrierten v0.12.0-Stand gegen die heutigen Regeln, die Liste der erwarteten Verletzungen steht im Test (heute leer); eine Aenderung, die sie veraendert, sagt im selben PR, was mit dem Bestand geschieht.
`LockConflictReportingDatasetLifecycle` ist zugleich `AutoCloseable` (`destroyMethod = "close"` auf dem `datasetLifecycle`-Bean): beim Herunterfahren schliesst es jedes von `list()` gemeldete Dataset ueber den neutralen Port, statt das geordnete Schliessen dem Crash-Recovery des Stores zu ueberlassen.
Das ist best-effort, kein garantiertes Schliessen: haelt ein paralleler `acquire`-Aufruf zum Shutdown-Zeitpunkt noch eine offene Lease auf einem Dataset, bleibt es offen -- statt darauf zu warten oder den Shutdown zu blockieren, loggt der Dekorator dafuer nur eine Warnung, und genau dieses Dataset faellt auf Crash-Recovery zurueck.
Den Store-Bericht (`store_overview`, `GET /report`, `GET /specification`) verdrahtet der Composition Root als Komponente der Modellanalyse: `StoreReportService` mit `ResourceAccessModelSections` (die Abschnitte ueber `ListResources` des generischen Ressourcenzugriffs), `KognioRdfStoreSnapshots` (der Schnappschuss ueber `StoreReader`) und `ProjectLabels` als Lambda ueber `FindProject`, dazu `StoreReportTools` (`arknet.report.dir`/`arknet.report.host-dir`) und `StoreReportController` mit dem Validator aus `LoopbackHostSecurity`.
Was der Bericht liest, zeigt und wohin er schreibt: `arknet-model-analysis/arknet-store-report/CLAUDE.md`.
Die Kartenquellen ueber die Lese-In-Ports der Modellkerne (`*Cards`, `CoreModelSections`) liegen allein in den Tests, als Referenz, gegen die `SpecificationMapperComparisonTest` die Karten des generischen Lesepfads prueft.
Vom adr-Hexagon stellt der Composition Root keine Tool-Bean bereit; `adr_check` verdrahtet er als Komponente der Modellanalyse (`KognioRdfDecisionRecords` ueber denselben `StoreReader`-Bean wie `KognioRdfModelSnapshots`, `DecisionRecordCheckService`, `AdrCheckMcpTools` mit der `DisplayLocale`-Bean), beschrieben in `arknet-model-analysis/arknet-model-evaluation/CLAUDE.md`.

Der Pruefpfad `store_check` und die fuenf Auswertungen (`trace_matrix`, `orphan_check`, `impact_analysis`, `role_usecase_matrix`, `term_cooccurrence`) liegen nicht hier, sondern in der Komponente des Bounded Context Modellanalyse (`arknet-model-evaluation`, BC-6, ADR-54); die Composition Root verdrahtet ihre Beans und stellt ihre Werkzeuge bereit, mehr nicht.
Wie sie lesen und was sie melden: `arknet-model-analysis/arknet-model-evaluation/CLAUDE.md`.

`describe`, `submit`, `resource_get`, `resource_history`, `resource_list` und `text_search` liegen in der Komponente `arknet-resource-access` (ADR-69, ausserhalb jedes Bounded Context); die Composition Root verdrahtet sie ueber denselben `DatasetLifecycle`, dieselbe `DisplayLocale`, dieselbe `ResourceIdFactory` und denselben `ProjectResolver` wie die typgenauen Hexagons.
Alle Beans der Komponente entstehen ohne Bedingung; eine Property, die `describe`/`submit` abschaltet, gibt es nicht.
`ResourceAccessWiringTest` haelt die ganze Werkzeugflaeche fest (jedes Werkzeug genau einmal, kein typgenaues), reicht das Beispiel aus `describe` ueber `submit` ein und liest es ueber `resource_get` und den Kern zurueck; `ActorHeaderEndToEndTest` startet als einziger Test des Moduls die ganze Anwendung auf einem Port und fuehrt den Header `X-Arknet-Actor` ueber Streamable HTTP bis zum Historieneintrag, samt `clientInfo` aus dem Handshake; `ResourceReadOnTypedStoreDataTest` liest typgenau geschriebene, am Werkzeug vorbei geschriebene und Altbestands-Daten ueber `resource_get`/`resource_history`/`resource_list`/`text_search`; `GenericReadParityTest` haelt die Abnahme von kogn-io/arknet#743 fest: fuer acht Typen (Requirement, Constraint, Begriff, Bounded Context, ADR, Use Case, Actor, Role) steht die feste Tatsachenmenge, die das typgenaue `*_get`/`*_list` zeigte (Felder, Status/Prioritaet/Typ, Kinder samt Reihenfolge, Kanten ueber den Code), in `resource_get` bzw. `resource_list full=true`, das kompakte `resource_list` zeigt davon Code, Titel und Status; was ausserhalb dieser Menge liegt, deckt der Test nicht ab.
Wie die Komponente liest und schreibt, und welche Vergleichstests (kogn-io/arknet#744) `submit` gegen die typgenauen Kerne halten: `arknet-resource-access/CLAUDE.md`.

Der generische Store-Lesepfad selbst (`StoreReader`, das typunabhaengige Lesemodell `Triple`/`RdfNode`/`StoreResource`/`StoreSnapshot`, `Prefixes`, `HandleResolver`, `ResourceRenderer`, `VersionEntry`) liegt seit dem Model-Analysis-Schnitt in `arknet-persistence-support`: ihn lesen die verbliebenen typunabhaengigen Werkzeuge dieses Moduls und der Out-Adapter der Modellanalyse gleichermassen.
`StoreReader` liest in jedem Lesepfad allein den Content-Graph des Projekt-Datasets (ADR-63) und nennt ihn in jeder Abfrage ausdruecklich: die Graphen der Bibliotheks-Versionierung (veroeffentlichte Sicht, Historie, Content-Store, Konfiguration), `RETAINED_CODES_GRAPH` und die Selbstbeschreibung des Projekts (`ArkprjVocabulary.IDENTITY_GRAPH`) bleiben unsichtbar, eine veroeffentlichte Kopie einer Ressource erscheint also nie doppelt.
Die Registry selbst braucht keinen Ausschluss: sie liegt in einem reservierten Dataset, das kein gewoehnlicher Aufruf adressiert.
`store_overview`/`resource_get` zeigen damit den Draft-Stand des Modells, nie seine Versionen.
`resource_history` ist das eigene Tool fuer die Versionen: `StoreReader#history` liest die Bibliotheks-Historie einer Ressource (Publish-Eintraege und Tombstones, aeltest zuerst, als `VersionEntry` mit Zeitpunkt, Art, content-adressierter Versions-IRI und Kommentar), `StoreReader#publishState` den Publish-Zustand (`NEVER_PUBLISHED`, `PUBLISHED_UNCHANGED`, `PUBLISHED_WITH_UNPUBLISHED_CHANGES`, `DELETED`), und `ReadingRenderer` in arknet-resource-access rendert beides.
Eine geloeschte Ressource (juengster Eintrag ein Tombstone) sieht `resource_get` wie `resource_history` ueber `StoreReader#findDeleted`: Loeschzeitpunkt, Kommentar und die Wurzel-Aussagen der letzten veroeffentlichten Version (`DeletedResource`, gelesen ueber den `ReadService` von arknet-resource-access), statt "not found".
Der Business-Code einer geloeschten Ressource bleibt vergeben und loest ueber `ReadService#resolve` (`StoreReader#findDeletedByCode`) auf die IRI des Tombstones auf; eine nie veroeffentlichte Ressource hat keinen Inhalt hinter dem Tombstone, der Record sagt das.
Ein Code, den die Startup-Migration fuer eine vor der Versionierung geloeschte Ressource zurueckbehalten hat, hat keinen Tombstone: er loest auf die IRI auf, an der er im Graph der zurueckbehaltenen Codes steht, und beide Tools antworten mit einem Record, der nur die Loeschung und den vergebenen Code nennt, ohne Zeitpunkt und Inhalt.
Jeder Write ueber die Tools veroeffentlicht sofort (`VersionedWriteFunnel`), ein Publish-Tool gibt es nicht; `NEVER_PUBLISHED` und `PUBLISHED_WITH_UNPUBLISHED_CHANGES` zeigt darum nur eine store-first geschriebene Ressource.
Eine nie ueber die Tools geschriebene Ressource hat eine leere Historie, und das ist kein Fehler.
`Prefixes.defaults()` traegt keine Bindung fuer das Vokabular der Versionierung, weil kein Lesepfad es zeigt.
`TraceabilityMcpTools#readGraph` (heute in `arknet-model-evaluation`) loest seit issue #274 nicht mehr die prozessweite, injizierte `DisplayLocale`-Bean unveraendert auf, sondern mischt je Aufruf die `defaultLanguage` des ueber den Anker aufgeloesten Projekts ein (`DisplayLocale#withRequestedOverride` ueber die Anker-Aufloesung seines eigenen Adapters) -- ohne das waehlte `LabelMentions`s Suchmuster fuer einen mehrsprachigen Term dieselbe Sprache wie der Daemon-Default statt die des Projekts, wodurch eine woertliche Erwaehnung in der jeweils anderen Sprache unentdeckt blieb (derselbe Mechanismus, den `term_get` schon seit `effectiveDisplayLocale` beherrscht).
Dieselbe Luecke eine Ebene tiefer ist mit issue #281 geschlossen: `ListRequirements#list`/`ListUseCases#list` nehmen seither einen `displayLocale`-Parameter entgegen und wenden dieselbe Fallback-Kette an wie `req_get`/`uc_get` (issue #229) -- `RequirementCards`/`UseCaseCards` im HTML-Report ziehen den gemergten Wert ueber `ModelViews#of` nach, siehe issue #276 oben.

Betriebsmodell: EIN geteilter, langlebiger Daemon fuer alle Projekte der Maschine auf
`127.0.0.1:47331` (Loopback-only, daher ohne Authentifizierung) statt eines stdio-Subprozesses pro
Claude-Code-Session -- Grund: mehrere Sessions/Worktrees desselben Projekts teilen einen Store und
kollidierten als eigene Subprozesse am NativeStore-Verzeichnis-Lock. Die Loopback-Grenze ist
durchgesetzt, nicht nur behauptet: `AnchorHttpTransportConfiguration` setzt auf dem
`WebMvcStreamableServerTransportProvider`-Bean einen `DefaultServerTransportSecurityValidator`
mit einer Host-Allowlist aus `127.0.0.1:*`/`localhost:*` -- Spring AI MCPs Default waere
sonst `ServerTransportSecurityValidator.NOOP`, der den Origin-/Host-Check aufruft, aber nichts
prueft, und liesse einen per DNS-Rebinding same-origin gemachten Request durch.
Der Port bleibt in der Allowlist bewusst als Wildcard offen statt auf den `application.properties`-
Default `47331` gepinnt: `server.port` ist ueber `arknet.mcp.port` selbst konfigurierbar, und eine
auf den Default gepinnte Allowlist haette jeden Aufruf gegen einen ueberschriebenen Port mit einem
421 abgelehnt, das weder Ursache noch Abhilfe nennt (issue #295) -- die DNS-Rebinding-Abwehr haengt
am Hostnamen, nicht am Port, der Wildcard ist also sicherheitsaequivalent.

Welches Projekt ein Aufruf trifft, entscheidet der **Anker**: eine opake Zeichenkette, die der
Client mitschickt und die der Server ausschliesslich nachschlaegt. Sie kommt pro Aufruf
aus dem `.mcp.json`-Header `X-Arknet-Project-Anchor: ${PWD}` --
`AnchorHttpTransportConfiguration` ueberschreibt den Spring-AI-Transport-Provider mit einem
`contextExtractor`, der den Header unter `ProjectResolver.ANCHOR_KEY` in den
`McpTransportContext` legt; die `*McpTools` lesen ihn dort pro Call und loesen ihn ueber den
`ProjectResolver`-Bean (`RegisteredAnchorProjectResolver` -> `ResolveProject` des
`arknet-project`-BC) auf. Alternativ nimmt **jedes projekt-adressierende** Tool einen optionalen
`projectAnchor`-Parameter, damit ein Client ohne Header-Kontrolle nicht ausgesperrt ist; der Header
bleibt Primaerweg, weil ein per Parameter uebergebener Anker vom Sprachmodell
stammt und ein geratener, aber zufaellig existierender still das falsche Projekt traefe.
`project_export` ist der Sonderfall dazu: es adressiert nur mit `projectOnly=true` ein einzelnes Projekt und nimmt den Parameter deshalb zwar an, lehnt ihn ausserhalb dieses Scopes aber ab, statt ihn stillschweigend fallenzulassen.
Derselbe `contextExtractor` (`extractContext`) legt den Header `X-Arknet-Actor` (`ResourceAccessMcpTools.ACTOR_HEADER`) unter `ResourceAccessMcpTools.ACTOR_KEY` ab; `submit` liest daraus den Akteur, dessen Business-Code Creator der Historieneintraege wird (Details `arknet-resource-access/CLAUDE.md`, Abschnitt submit). Ein fehlender oder leerer Header legt nichts ab, wie beim Anker; anders als dieser ist der Akteur optional.
Fuer jedes Modell-adressierende Tool gilt: fehlender oder unbekannter Anker ist ein Fehler mit
nach Aufrufstelle getrennter Meldung -- **kein** Default, **kein** Rueckfall auf das
Daemon-Arbeitsverzeichnis. Die benannte Ausnahme sind die beiden Tools des
`arknet-project`-BC, die auf der Registry selbst arbeiten statt ein Projekt zu adressieren:
`project_list` (listet ausnahmslos alle registrierten Projekte) und `project_export` in seinem
Default-Scope ohne `projectOnly=true` (exportiert ausnahmslos alle registrierten Projekte).
Beide nehmen deshalb ueberhaupt keinen Anker entgegen -- ein Backup oder eine Projektuebersicht
ist naturgemaess projektuebergreifend, und die Registry kann sich nicht hinter einer Anker-
Aufloesung verstecken, die sie selbst beantwortet (issue #149). Der Header ist
Projekt-Routing, keine Authentifizierung. Weil das Projekt pro Aufruf aus dem Anker kommt,
genuegt ein Port fuer alle Projekte. Ein HTTP-Eintrag in `.mcp.json` ist bei Claude Code rein passiv
(nur Verbindungsaufbau, kein Prozess-Spawn/-Management) -- Start und Betrieb des Daemons sind Sache
des Menschen, siehe `README.md`.

Der geteilte Daemon aktualisiert sich nach einem Merge oder Release nicht selbst.
Er laeuft auf dem Image weiter, das beim letzten Start geladen war.
Neu bauen und ersetzen mit `scripts/rebuild-daemon.sh` (von ueberall aufrufbar, auch aus einem Worktree); es ruft im Root seiner Checkout-Kopie `docker compose -p <projekt> up --build -d --force-recreate` auf.
`<projekt>` ist der Compose-Projektname des Containers, der den Dienst `arknet-app` auf Port 47331 betreibt (ohne laufenden Daemon `arknet`, ein gesetztes `COMPOSE_PROJECT_NAME` geht vor).
Ohne `-p` naehme Compose den Verzeichnisnamen der Checkout-Kopie und startete aus einem Worktree ein zweites Projekt, das am belegten Port scheitert, waehrend der alte Daemon weiterlaeuft.
Ohne `--force-recreate` lief nach einem Neubau beobachtet der alte Container auf dem alten Image weiter (#545); das Flag erzwingt den Austausch.
Die Compose-Konfiguration des neuen Containers stammt aus der Checkout-Kopie des Skripts, samt einer dort liegenden untracked `docker-compose.override.yml`.
Eine `docker-compose.override.yml` in einem anderen Checkout (etwa dem Haupt-Checkout, der den laufenden Daemon gestartet hat: Image-Pin, `PUID`/`PGID`) wendet ein Neubau aus einem Worktree still nicht an.
Gelten sollen diese Einstellungen, dann den Neubau aus dem Checkout fahren, dessen Konfiguration gelten soll.
`ARKNET_DRY_RUN=1` gibt Version, Projekt und Befehl nur aus.
Das Skript setzt `ARKNET_VERSION` auf die volle HEAD-Sha plus `-local` (bei unsauberem Arbeitsbaum zusaetzlich `-dirty`);
`docker-compose.yml` reicht die Variable als Build-Arg durch.
Welchen Stand der Daemon tatsaechlich faehrt, zeigt `serverInfo.version` aus der MCP-`initialize`-
Antwort (siehe `README.md`, Abschnitt "Which build is running?"; ein lokaler Compose-Build mit nicht gesetzter
`ARKNET_VERSION` meldet `dev`), ersatzweise die Tool-Zahl in
`docker logs <container> | grep "Registered tools"`.
Ein bereits geladenes Tool-Schema in einer laufenden Client-Session kann veraltet sein; ein echter
Tool-Aufruf zeigt das neue Serververhalten sofort, `ToolSearch` erst nach erneutem Abruf.

`RegisteredAnchorProjectResolver` ist bewusst **ohne Cache**: die Aufloesung ist ein lokaler
Store-Read auf ein Subjekt, das die Registry direkt indiziert -- billig genug, dass ein Cache wenig
brauechte und Korrektheit genau an der Kante koestete, die am meisten zaehlt. Ein eben angelegtes
oder adoptiertes Projekt muss beim naechsten Aufruf aufloesen, sonst schiene der Ausweg, den die
Fehlermeldung gerade genannt hat, nicht zu funktionieren. (Ein Staleness-Fenster lohnt sich nur
gegen Kosten in der Groessenordnung eines Prozess-Starts, nicht gegen einen indizierten Read.)


Welchen Stand der Daemon faehrt, sagt er selbst -- an drei Stellen aus **einer** Quelle (issue #194).
Die Quelle ist die Property `arknet.version` (`application.properties`): `ARKNET_VERSION` gewinnt (vom Docker-Build aus Release-Tag bzw. Commit-Sha eingebacken, issue #159), sonst `build.version` aus dem `build-info`-Goal des `spring-boot-maven-plugin` (das Maven-`${revision}` des laufenden Jars, ueber `spring.config.import=optional:classpath:META-INF/build-info.properties` als Property lesbar), sonst der Platzhalter `unknown` fuer einen Lauf ohne beides (IDE-Start gegen einen nie gepackten Quellbaum).
Die drei Stellen sind der MCP-`initialize`-Handshake (`spring.ai.mcp.server.version`, was jeder Client ohnehin sieht), der Metadaten-Graph jedes `project_export`-Dumps und das Suffix ` [arknet <version>]` an jeder fehlgeschlagenen Tool-Antwort.
Dass es eine Quelle ist und nicht drei, ist der Punkt: ein Daemon, der sich in der Fehlermeldung anders nennt als im Handshake, verschaerft genau die Verwechslung, die er aufloesen soll.
`mcp/version/ServerVersion` traegt Version plus Build-Zeit und degradiert auf `unknown` ohne Build-Zeit, wenn keine `build-info.properties` auf dem Classpath liegt -- ein erkennbarer Platzhalter statt einer plausiblen Falschangabe.
Das Suffix haengt `mcp/version/ToolErrorVersionStamp` an, ein `BeanPostProcessor` ueber der einen `List<SyncToolSpecification>`, die Spring AIs Annotation-Scanner aus allen `@McpTool`-Methoden baut: eine Stelle deckt alle sieben Hexagons ab, ohne Proxy (die `*McpTools`-Klassen sind `final`), ohne Aspekt-Framework und ohne dass ein neuer BC etwas dafuer tun muesste.
Die Liste wird ueber ihren Inhalt erkannt, nicht ueber den Bean-Namen -- ein umbenannter Spring-AI-Bean soll das Suffix nicht lautlos abschalten.
Angehaengt wird, nicht ersetzt: die Remedy-Meldungen aus #137 (`DatasetLockConflictException`, die Unknown-Anchor-Meldung von `RegisteredAnchorProjectResolver`) muessen den Stempel unbeschadet ueberleben, sonst kostet die Versionsangabe genau den Satz, der sagt, was zu tun ist.
`mcp/version/OntologyVersions` liest die `owl:versionInfo` der acht ausgelieferten Ontologie-Module vom Classpath -- mit einem bewusst engen Zeilen-Scan, keinem Turtle-Parser: arknet-app darf RDF4J nicht nennen (ArchUnit-Regel 5) und die technologieneutralen kognio-rdf-Ports tragen einen Serialisierer, aber keinen Parser.
Genau diese Fragilitaet nagelt `OntologyVersionsMatchOntologyTest` in `arknet-architecture-tests` fest: dort wird gegen einen echten RDF4J-Parse derselben Dateien verglichen, sodass ein umformatierter Ontologie-Header rot wird statt die Envelope still zu leeren.
`ExportMetadata` (in `arknet-persistence-support`) rendert daraus den Graphen `https://w3id.org/arknet/model/export-metadata`, den `KognioRdfProjectDatasets` der Projekt-Registry als TriG-Text an jeden Dump anhaengt; die Bean `exportMetadata` reicht Server-Version, Build-Zeit und Ontologie-Versionen als fertige Werte hinein, sodass die Registry weder `ServerVersion` noch eine fremde Ontologie nennt -- niemals in den Store geschrieben, nie durch das SHACL-Gate gelaufen, in einem eigenen benannten Graphen, damit ein Leser genau ihn wegwerfen kann und exakt das Dataset uebrig behaelt.
Inhalt: eine `prov:Activity` je Export (opake IRI unter `https://w3id.org/arknet/export/`) mit `prov:endedAtTime`, `prov:wasAssociatedWith` auf den einen `prov:SoftwareAgent` `https://w3id.org/arknet/agent/arknet` (der `owl:versionInfo` und `dcterms:created` traegt) und `prov:used` auf jedes Ontologie-Modul mit dessen `owl:versionInfo`.
Eigene arknet-Terme braucht das nicht -- PROV-O, `owl:` und `dcterms:` decken es ab; die IRIs stehen als `ExportMetadataVocabulary` neben den uebrigen Vokabular-Klassen in `arknet-persistence-support`.
Fehlt die Build-Zeit, bleibt `dcterms:created` weg statt geraten zu werden.

**Der Sprachbestand je Feld (kogn-io/arknet#474).**
`StoreReader#languageTagsByField(DatasetId, String identifier)` liefert je Modell-Feldnamen (Local Name des Praedikats) die Sprachtags, die dieses Feld tatsaechlich traegt -- die Store-Seite des Hinweises, den `project_update` bei einem einsprachigen Schreiben an seine Antwort haengt -- nachgeschlagen vor dem Write, weil nur der Zustand davor eine Korrektur von einer Uebersetzung unterscheidet (Mechanismus: `StaleTranslationHint` in `arknet-mcp-support`).
`StoreFieldLanguageLookup` implementiert damit den Port `FieldLanguageLookup` aus `arknet-mcp-support`; die Verdrahtung sitzt in `ArknetMcpConfiguration` und geht als **ein** Bean an den einen In-Adapter, der ihn nutzt (`ProjectMcpTools`) -- dieselbe Richtung wie `RegisteredAnchorProjectResolver`: ein Port neben den Adaptern, eine Implementierung hier, ohne neue Modulkante.
Nur diese Klasse darf wissen, dass ein Projekt-Registry-Record in einem anderen Dataset liegt als eine Modell-Ressource -- daher nimmt die Lesemethode als einzige hier eine `DatasetId` statt einer `ProjectId` entgegen: das reservierte System-Dataset ist eine Id, die `ProjectId` per Konstruktion nicht halten darf.
Die Query ist **eine** mit zwei Hops: das Subjekt selbst und, ueber jede ausgehende Kante, dessen Objekt-Ressourcen -- so erreicht sie die besessenen Kind-Ressourcen (Akzeptanzkriterium, Schritt, Konsequenz), deren Text genauso mehrsprachig ist, gebuendelt unter dem Local Name der besitzenden Kante.
Sie unterscheidet dabei nicht zwischen besessenem Kind und benachbarter erstklassiger Ressource (ein verlinkter Term, ein adressiertes Requirement) -- das braeuchte Typwissen, das dieser Lesepfad nicht hat und nicht will; die zusaetzlichen Schluessel sind wirkungslos, weil ein Aufrufer nur nach den Feldern fragt, die er selbst geschrieben hat.
Sie liest wie jeder Lesepfad allein einen Graphen: in einem Projekt-Dataset den Content-Graph, im System-Dataset den Registry-Graph -- eine veroeffentlichte Kopie kann aeltere Sprachvarianten tragen als der Draft, den ein Write gerade geaendert hat.

`spring.ai.mcp.server.instructions` in `application.properties` traegt seit kogn-io/arknet#522 zusaetzlich die ausfuehrliche Erklaerung der zwei querschnittlichen Parameter `projectAnchor`/`displayLocale`, einmal fuer den ganzen Server statt wiederholt je Tool-Schema, dazu den Schreibweg (`describe`/`submit`, Aktivitaeten, Sprachtags, Akteur-Header).
Jedes einzelne `@McpToolParam` dieser zwei traegt dagegen die kurze Konstante aus `de.hauschel.arknet.mcpsupport.ToolParameterDescriptions` (arknet-mcp-support) -- der Grund, warum sie kurz sein darf, ist, dass die lange Fassung hier steht.
Drei Ausnahmen behalten eine eigene, laengere Beschreibung, wo der Parameter am jeweiligen Tool eine eigene Bedeutung traegt, die die geteilte Kurzfassung nicht abdeckt.
`adr_check`s `displayLocale` erklaert dort eine eigene Sprachpartialitaets-Regel.
`project_add`s und `project_update`s `language` beschreiben stattdessen einen einfachen, ungetaggten Write ohne Projekt-Default-Rueckfall: ein Projekt hat keinen Default fuer sich selbst -- es *ist* die Quelle des Defaults der anderen BCs --, und so schreiben beide Tools bewusst ungetaggt, wo kein `language` mitkommt (Port-Kontrakt von `UpdateProject`).
Ein fuenfter Fall ist keine Ausnahme, sondern eine Verkettung: `project_export`s `projectAnchor` setzt die geteilte Konstante voran und haengt die tool-eigene Regel an, dass `projectOnly=true` den Anker zur Pflichtangabe macht.
