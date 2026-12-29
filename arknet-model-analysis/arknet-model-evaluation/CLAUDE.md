# arknet-model-evaluation

Auswertungs-Komponente des Bounded Context "Modellanalyse" (BC-6 im Store, Maven-Parent `arknet-model-analysis`): `arknet-model-evaluation-core`, `arknet-model-evaluation-adapter-kogniordf`, `arknet-model-evaluation-adapter-mcp`.
Die IRIs der gelesenen Published Language kommen aus dem Vokabularmodul des Kontexts (`arknet-model-analysis-shared`); kein `api`-Modul (ADR-58), keine Ausbaustufe `starter`/`bom`/`adapter-events` -- kein Ausloeser dafuer vorhanden.
Hier stehen Entscheidungen und Leitregeln; Kantenlisten, Matching-Regeln und Render-Details stehen im Javadoc der genannten Klassen.

Der Kontext besitzt keine Ressource des Architekturmodells und schreibt nie (ADR-54).
Er wertet das Modell kontextuebergreifend aus: `impact_analysis`, `trace_matrix`, `role_usecase_matrix`, `term_cooccurrence`, `store_check` (samt deprecatetem Alias `orphan_check`) und `adr_check`.
Seine Sprache sind Orphan, Impact, Trace, Coverage, Kookkurrenz und Sprachluecke -- Begriffe, die keinem anderen Kontext gehoeren.

## Wie gelesen wird

Ueber die Published Language jedes anderen Kontexts, nie ueber eines seiner Module (ADR-49, ADR-54).
Der Out-Adapter erfuellt die Out-Ports aus dem geteilten, typunabhaengigen Store-Lesepfad (`StoreReader`, `HandleResolver` in resource-engine-persistence), ohne RDF4J und ohne `RepositoryFactory`; Praedikat- und Typ-IRIs kommen aus den `Ark*Vocabulary`-Konstanten von `arknet-model-analysis-shared` (ueber den Kern), gegen die `arknet-architecture-tests` die Ontologien abgleichen -- nie aus lokalen String-Kopien, die einen Rename gruen kompilieren liessen.
Der Preis ist eine Kopplung an die Ontologien, die kein Compiler sieht; darum steht je Kontext eine `PUBLISHED_LANGUAGE`-Kante in der Kontextkarte.

`DependencyRulesTest` in `arknet-architecture-tests` haelt die Grenzen:

- Regel 13: keine Klasse unter `de.hauschel.arknet.analysis` nennt einen Typ eines anderen Kontexts (liest Bytecode, keine POMs).
- Regel 14: dieser Kontext schreibt nie, nennt also keine Schreibhaelfte von resource-engine-persistence (`ShaclWriteGate`, `VersionedWriteFunnel`, `Slices`, `SparqlTerms` und deren Ausnahmen).
- Regel 3: der Kern nennt nichts aus `io.kogn.rdf`. Der Kern haengt an resource-engine-persistence, weil das typunabhaengige Lesemodell (`Triple`, `RdfNode`, `StoreResource`, `StoreSnapshot`) die Gestalt der Published Language ist.
- Regel 8: die MCP-Adapter sehen aus `..application..` nur `..port.in..`; der Schnappschuss kommt ueber einen Out-Port herein.

Die Services halten keinen Zustand: eine Auswertung, die zwischenspeichert, antwortete ueber ein Modell, das seither geschrieben wurde.
Die Anker-Aufloesung je Aufruf liegt wie in jedem treibenden Adapter privat in der Werkzeugklasse; `TraceabilityMcpTools` und `store_check ORPHAN` mischen dabei die `defaultLanguage` des Projekts in die `DisplayLocale`.

## Traversierung (`impact_analysis`, `trace_matrix`)

`TraceabilityGraph` baut aus derselben `StoreReader#readSnapshot`-Momentaufnahme einen In-Memory-Graphen, kein zweiter SPARQL-Pfad.
Er folgt benannten Kanten (`DEPENDENT_EDGE_PREDICATES`) statt jedem objekt-typisierten Praedikat: eine generische Traversierung berichtete Rauschen, das von den interessanten Kanten nicht zu unterscheiden waere.

- Jede Kante, die ein Delete per `submit` sperrt, muss `impact_analysis` folgen -- sonst meldet es "nichts haengt daran" fuer genau die Ressource, deren Loeschung verweigert wird. `ImpactAnalysisFollowsEveryDeleteGuardEdgeTest` haelt das als Enthaltensein fest, nicht als Gleichheit.
- `arkarch:relatedTo` bleibt draussen: symmetrisch, machte einen "siehe auch"-Cluster zu einem Klumpen. Gerichtete Kanten (`includesUseCase`/`extendsUseCase`) fallen nicht darunter.
- `arkarch:supersededBy` wird vorwaerts gefolgt, als einzige Kante: sie steht auf dem abgeloesten Record, und "Vorgaenger aendert sich -> Nachfolger betroffen" braucht diese Richtung.
- Ein `arkreq:Step` wird durchquert, aber nie gemeldet (aggregat-internes Value Object) und zaehlt bei `directOnly` nicht als eigene Tiefe; eine `arkddd:ContextRelationship` wird gemeldet, aber nicht zum anderen Kontext durchquert.
- Handles loest `HandleResolver` hinter `ResourceHandleLookup` auf; anders als `resource_get` nimmt `impact_analysis` auch Blank-Node-Referenzen an (Aufloesung durch Filtern des Schnappschusses, nie per SPARQL: Javadoc von `HandleResolver`).

## Erwaehnungsabgleich (`store_check ORPHAN`, `term_cooccurrence`)

Die Matching-Regeln leben genau einmal: in `LabelMentions` (Wortgrenzen, Bindestrich, Substantiv-Grossschreibung je Sprachtag, Auswahl ueber die Startposition, `ofCodes` fuer Business-Codes) und `SentenceBoundaries` (Satzgrenzen, Abkuerzungen).
Der HTML-Report und `term_cooccurrence` nutzen dieselbe Engine; eine zweite Formulierung derselben Regel koennte still abdriften.
Der Abgleich ist woertlich auf Wortgrenzen, kein Stamm-Abgleich: ein Treffer ist ein Lesehinweis fuer den Menschen, kein Fund, der zwingend eine Kante verlangt.
Gemeldet wird eine Erwaehnung, die keine passende Kante deckt (`usesTerm`, `ubiquitousLanguageTerm`/`delimitsTerm`, `broader`/`related`, eigene Rolle eines Use Case).
Schwache Erwaehnungen (nur im Akzeptanzkriterium, oder jeder normative Treffer im selben Satz wie ein Verweis auf eine *andere* Ressource, die die Kante traegt; genaue Regel an `TraceabilityGraph#classifiedMentions`) werden herabgestuft, nicht unterdrueckt: sie stehen sichtbar, zaehlen aber nicht.
`term_cooccurrence` und `role_usecase_matrix` liefern Rohdaten ohne Cluster-Bildung oder Grenzziehung; die bleibt dem Skill `bc-audit` im Plugin.

## `store_check`

EIN Tool mit `checks`-Selektor (`StoreCheckKind`: `LANGUAGE`, `ROLE_TERM_DUPLICATE`, `STEP_ACCEPTANCE`, `ORPHAN`) statt eines Tools je Regel: jeder weitere Tool-Name kostet jeden Agenten bei jedem Aufruf Kontext. Ein unbekannter Name ist ein Fehler, keine still uebersprungene Regel.
Jede Pruefung nennt ihre blinde Stelle in Tool-Description **und** Ausgabe (`StoreCheckKind#scope`/`notSeen`, `StoreCheckRenderer#*_BLIND_SPOT`), dieselbe Disziplin wie `adr_check`.
Eine Ressource ohne eigenen Business-Code wird mit IRI gezeigt oder uebersprungen, nie mit einem geratenen Code.
Nur `ORPHAN` liest den `TraceabilityGraph` und bekommt eine `DisplayLocale`; die uebrigen bleiben auf dem rohen Schnappschuss, weil eine Sprachpruefung auf einer aufgeloesten Anzeigesprache nur noch diese saehe.

- `LANGUAGE` (`LanguageGapCheck`): eine strukturelle Regel ohne je-Kontext-Feldliste -- traegt ein Feld mindestens ein getaggtes Literal, fehlt jede gepflegte Sprache ohne Literal. Ohne Sprachsatz sagt die Ausgabe "not checked" und nennt `project_update languages`, weil ohne Zusage kein Sollzustand existiert.
- `ROLE_TERM_DUPLICATE` (`RoleTermDuplicateCheck`): Rolle und Glossarbegriff mit demselben Namen; meldet nur, verbindet beim Schreiben nichts (die Aussage, die ADR-39 hielt, ohne die von ADR-37 vermiedene Kante).
- `STEP_ACCEPTANCE` (`StepAcceptanceCheck`): Step --`realises`--> Requirement --`acceptanceCriterion`--> Kriterium; fehlende Kante und unbelegte Anforderung getrennt. Geprueft werden allein `mainStep`-Kanten, weil Extension-Schritte keine `realises`-Kante tragen; kaeme sie, muesste der Umfang hier ausdruecklich erweitert werden.
- `ORPHAN` (`OrphanCheck`): Requirements, die kein Use Case per `satisfies` bindet oder per `realises` realisiert (eine ADR- oder `dependsOn`-Kante genuegt nicht), nie referenzierte Terme und Constraints, plus die Erwaehnungslisten. Als Referenz eines Terms zaehlt nur die eingehende Kante.

`store_check` schreibt nichts. Der Alias `orphan_check` liefert dieselbe Antwort wie `store_check ORPHAN` plus Hinweiszeile und darf erst entfernt werden, wenn kein Skill im Plugin ihn mehr aufruft.

## `adr_check`

Prueft den Korpus, nicht den einzelnen Write: eine korpusweite Regel als SHACL-Gate lehnte einen Record fuer das ab, was ein *Nachbar*-Record tut. Darum lesend, nie blockierend.
**Zwei Klassen, nie vermischt:** Fakten sind ohne Ermessen entscheidbar, Musterverdacht braucht einen Leser (`DecisionRecordCheck`).
**Was die Pruefung nicht kann, steht in ihrer eigenen Ausgabe** (`DecisionRecordCheck#NOT_CHECKED`, am Report statt am Adapter).
`displayLocale` waehlt die gelesene Sprachvariante; darum traegt der Parameter eine eigene Beschreibung statt der geteilten aus `ToolParameterDescriptions`.
`KognioRdfDecisionRecords` laesst einen Record, der eine Invariante des Entscheidungskontexts bricht, aus statt ihn halb zu lesen (`DecisionCorpus#skipped`, mit Code und Grund in Ausgabe und Log).
`DecisionRecord#linkedDecisions` fuehrt die je einseitig geschriebenen Kanten `relatedTo`/`supersededBy` ueber den ganzen Korpus in beide Richtungen zusammen.
`AdrCheckRealStoreTest` in arknet-app haelt die Ausgabe ueber einen echten Store Byte fuer Byte fest.

## Was nicht hier liegt

Der Store-Bericht (`store_overview`, `/report`, `/specification`) ist die zweite Komponente dieses Kontexts: `arknet-model-analysis/arknet-store-report/CLAUDE.md`.
`resource_get`, `resource_history`, `resource_list` und `text_search` liegen im generischen Ressourcenzugriff (ADR-69), `project_export` in der Projekt-Registry.
