# resource-engine-project

Bounded Context "Projekt-Registry" (BC-5 im Store) und seine einzige Komponente: dieses POM (`packaging=pom`, kein Code) ist Parent von beidem.
Die Komponente ist das Hexagon resource-engine-project-core, resource-engine-project-adapter-kogniordf (Out), resource-engine-project-adapter-mcp (In); die Published Language des Kontexts liefert resource-engine-project-ontology.
Kein Vokabularmodul (`<bc>-shared`): der Kontext hat keine besitzerlosen Identitaeten ausserhalb der einen Komponente (ADR-57).
Hier stehen die Entscheidungen und Invarianten; Mechanik und Einzelbegruendungen stehen im Javadoc der genannten Klassen.

## Gegenstand: Identitaet, nicht Modell

Die Komponente beantwortet, welcher Anker (`Anchor`, ein opaker, typisierter Client-Haltepunkt: `path`/`url`/`uuid`) zu welchem Projekt gehoert.
Sie ist die Aufloesungsquelle des ganzen Servers: `RegisteredAnchorProjectResolver` in resource-engine-project-starter adaptiert `ResolveProject` und routet damit jeden projektbezogenen Tool-Aufruf; einen abgeleiteten Pfad daneben (Slug, git, Default, Arbeitsverzeichnis) gibt es nicht.
Darum kann sie nicht selbst hinter einer Aufloesung liegen:

- `ProjectRegistry` ist als einziges Repository nicht projekt-scoped und adressiert immer `ProjectId.RESERVED_SYSTEM_DATASET`; der `ProjectId`-Konstruktor lehnt genau diesen Wert ab, eine Kollision ist unmoeglich, nicht bloss unwahrscheinlich.
- `ProjectMcpTools` nutzt von `ProjectResolver` nur `ANCHOR_KEY`, liest den Anker roh aus dem Transport-Kontext und schlaegt ihn ueber `ResolveProject` selbst nach.
- Es gibt keinen Kurzcode (kein `PRJ-N`): ein geratener Code traefe hier ein fremdes Projekt, nicht bloss eine andere Ressource desselben Projekts. Adressiert wird ueber den registrierten Anker, ausgenommen `project_adopt` (Dataset-Id) und `project_delete` (Id oder Label).

`ProjectId` wohnt im Shared Kernel, weil Ressourcenzugriff und Modellanalyse darauf routen; sie wird als UUID gemintet, nicht ueber `ResourceIdFactory`, weil sie die Dataset-Id selbst ist und vor dem Dataset existieren muss.
Alte, aus Slugs entstandene Ids bleiben gueltige opake Werte.

## Zweimal geschrieben, mit Absicht

Ein Projekt steht als Registry-Eintrag im System-Dataset (`RegistryIris#registryGraph`, `KognioRdfProjectRegistry`) und als Selbstbeschreibung im eigenen Dataset (`RegistryIris#identityGraph`, `KognioRdfProjectSelfDescription`), damit die Registry ein wiederherstellbarer Index bleibt.
Reihenfolge in `ProjectService` ist bindend: erst Registry (dort kollidieren Anker und Label), dann Selbstbeschreibung; ohne Zwei-Phasen-Commit heilt sich Drift, weil `describe` nach jedem erfolgreichen Registry-Write idempotent neu schreibt.
`ProjectService#withProjectLock` haelt Registry-Write und `describe` je `ProjectId` atomar zusammen, damit ein verspaeteter `describe` keine frischere Selbstbeschreibung ueberschreibt; verschiedene Projekte laufen parallel.
Die Selbstbeschreibung traegt nur Identitaet (Anker, Label), nie `description`/`defaultLanguage`/`maintainedLanguage`: die Registry ist deren einzige Quelle.
Der generische Lesepfad liest allein den Content-Graph und sieht sie darum nicht, sonst eroeffnete jeder Store-Report mit dem Routing-Datensatz.
Die Startup-Migration kennt die Registry nicht; was sie braucht, liefern `RegistryIris#infrastructureGraphs` (der Graph der Selbstbeschreibung ist kein Modell, ein Dataset mit nichts anderem gilt als leer) sowie `KognioRdfProjectRepositoryFactory` mit `defaultLanguages` (aus dem Registry-Graphen, am Subjekt der Selbstbeschreibung) und `names` (aus der Selbstbeschreibung).
`RegistryIris` bildet die IRIs von Projekten, Ankern, Exporten und den beiden Graphen aus zwei Basen, die die Anwendung vorgibt (`arknet.iri.registry-base`, `arknet.iri.graph-base`); fest sind nur die lokalen Namen.
Die Registry findet ein Projekt ueber diese IRIs: mit einer geaenderten Basis sind bestehende Projekte unauffindbar, bis der alte Wert wieder gesetzt ist.
Die Vokabular-IRIs stehen in `ArkprjVocabulary` im Out-Adapter, beidseitig gegen `arknet-project.ttl` abgeglichen (`ProjectVocabularyMatchesOntologyTest`); `DESCRIPTION` ist das wiederverwendete `dcterms:description`.

## Anker-Identitaet

Die Anker-IRI ist deterministisch (`RegistryIris#anchorIri`: Basis + SHA-256 ueber den Ankerwert), damit derselbe Wert immer denselben Knoten trifft und die projektuebergreifende Eindeutigkeit eine konfliktgeschuetzte `contains`-Pruefung auf einem bekannten Subjekt ist.
In die IRI geht der Wert allein ein, und `Anchor#equals`/`hashCode` schneiden an derselben Grenze: derselbe Wert unter zwei Typen ist EIN Anker, der Typ beschreibt nur die Wertform.
`Anchor` strippt umgebenden Whitespace genau einmal, in der Domaene.
Das Label ist `dcterms:identifier`; Label- und Anker-Eindeutigkeit bewacht der Adapter (`KognioRdfProjectRegistry`), Details zu Schreibreihenfolge und Konfliktzuordnung im Javadoc.

## Getrennter Schreibpfad fuer description/defaultLanguage

`ProjectRegistry#compareAndUpdate` (hinter `attach`/`rename`) bleibt ein reines Replace-by-Identity von `label`+`anchors`.
`description`, `defaultLanguage` und `maintainedLanguage` sind davon strukturell ausgeschlossen: der Delete in `KognioRdfProjectRegistry#deleteProjectAndItsAnchors` filtert ihre Praedikate aus, und `ProjectGraphs#buildGraph` serialisiert sie nie.
Sonst kollabierte jedes `project_rename`/`project_attach_anchor` eine mehrsprachige Beschreibung still auf eine Sprache.
Stattdessen der eigene In-Port `UpdateProject` (`project_update`): jedes Feld optional, `null` = unveraendert, ein Aufruf ohne Aenderung ist ein echtes No-op.
Der Out-Port `ProjectRegistry#updateAttributes` ist ein gezielter Patch: `description` sprachscoped, `defaultLanguage` unbedingt, `maintainedLanguage` wholesale; er teilt den CAS-Token (`RevisionToken`, pro Ressource) mit `compareAndUpdate`.
Die Retry-Schleife fuer `UpdateProject` liegt im Service wie die fuer `attach`/`rename` (`updateWithOptimisticRetry`), ist aber eine eigene: ein gezielter Patch ist keine `Project`-in/`Project`-out-Mutation.
`project_add` schreibt `description`/`defaultLanguage`/`maintainedLanguages` initial additiv mit (frische Identitaet, nichts zu bewahren); `project_adopt` nimmt sie bewusst nicht.

## Sprachsatz: Rueckfall und Zusage

`defaultLanguage` (einwertig) sagt, wo ein Aufruf ohne `language` landet; `maintainedLanguages` (mehrwertig) sagt, welche Sprachen das Projekt zu fuehren zusagt -- der Sollzustand fuer `store_check`.
Invariante: ist der Satz nicht leer, ist `defaultLanguage` darin enthalten (`Project#requireDefaultLanguageMaintained`).
Geprueft wird sie nur in `ProjectService` (`register`/`update`) gegen den hinterlassenen Zustand (`Project.maintainedLanguagesAfter`), nie im Record-Konstruktor: der laeuft auch beim Lesen, und ein verletzender Eintrag muss lesbar und damit korrigierbar bleiben.
`project_update`s `languages` ist Tri-State: weglassen = unveraendert, Liste = ersetzt, leere Liste = entfernt.
`Project.description` ist ein aufgeloester Anzeigewert (Auswahl ueber `DisplayLocale`, gemischt mit dem `defaultLanguage` des gelesenen Projekts); die Sprachvarianten leben nur im Store.

## Anker-Parameter der Tools

Jedes schreibende Tool nimmt den Anker auch als Parameter: `project_add`/`project_adopt` als `anchor` (+ `anchorType`) fuer den anzulegenden Anker, `project_attach_anchor`/`project_rename`/`project_update` als `callerAnchor` fuer das aufrufende Projekt -- eigener Name gegen Verwechslung, ohne Typ-Parameter, weil nachgeschlagen allein am Wert wird.
Fehlt jeder Anker, ist das ein Fehler, nie eine Annahme ueber ein Server-Arbeitsverzeichnis; die Meldung verweist je Aufrufstelle auf den passenden Parameter.
Ausnahme `project_delete`: ein Aufruf ohne Anker hat kein eigenes Projekt zu schuetzen und wird nicht abgelehnt (siehe Loeschen).
`project_list` und `project_export` ohne `projectOnly=true` arbeiten auf der ganzen Registry und werten keinen Anker aus (siehe `arknet-app/CLAUDE.md`, Abschnitt Anker).

## Adoption (`project_adopt`)

Uebernimmt ein Dataset, das vor der registrierten Aufloesung unter einer Slug-Id entstand; nur der Mensch weiss, welches Verzeichnis dazu gehoert, darum ein Tool statt einer Startmigration.
`AdoptProject` ist bewusst nicht `RegisterProject` mit einem Parameter mehr: adoptieren laesst den Aufrufer die Identitaet waehlen, registrieren nie.
`ProjectService#adopt` prueft unter `withProjectLock` in fester Reihenfolge: Dataset existiert, ist unbeansprucht, Anker frei; ob es Inhalt hat, wird bewusst nicht geprueft.
Welche Datasets existieren, beantwortet der schmale Out-Port `DatasetInventory` (nur Identitaeten); `project_list` zeigt die adoptierbaren in einem eigenen Abschnitt.

## Loeschen (`project_delete`)

Entfernt Registry-Eintrag samt Ankern und das Modell-Dataset (ADR-25).
Adressiert ueber `project` (Id oder Label), nie ueber den Anker; Header und `projectAnchor` dienen nur dazu, das eigene Projekt abzulehnen (`OwnProjectDeletionException`).
Darum traegt `project_delete`s `projectAnchor` eine eigene Beschreibung statt der geteilten aus `ToolParameterDescriptions`: er waehlt nie das Ziel.
Ein mehrdeutiger Wert wird abgelehnt; die Id eines nicht registrierten, adoptierbaren Datasets loescht dieses direkt, ein registriertes Projekt gewinnt immer.
Haelt das Dataset Modellressourcen oder Historien-Eintraege, braucht es `confirm=true` (gezaehlt ueber `ProjectDatasets`, denselben Content-Graph wie `StoreReader`).
Mehrdeutigkeits- und Eigenprojekt-Wache laufen vor der Sperre; unter `withProjectLock` folgen Bestaetigungs-Wache, Registry-Eintrag, Dataset -- ein Abbruch hinterlaesst hoechstens ein unregistriertes Dataset, nie ein registriertes Projekt ohne Modell.
`KognioRdfProjectDatasets` fragt vor Zaehlen und Loeschen erst `DatasetLifecycle#list`, denn `acquire` legt ein fehlendes Dataset an.
**Bewusst offene Grenze:** Schreiber anderer Kontexte (`submit`) nehmen die Projekt-Sperre nicht; die Antwort nennt darum nur, was beim Zaehlen gefunden wurde. Eine kontextuebergreifende Sperre gehoert nicht in diesen Baustein.

## Backup (`project_export`)

`ExportProject` serialisiert ueber `ProjectDatasets#export` das komplette Dataset als TriG und haengt die Envelope aus `ExportMetadata` (resource-engine-persistence) an; Versionen kommen als fertige Werte aus dem Composition Root.
Der zweite MCP-Adapter `ProjectExportMcpTools` waehlt Projekte, Zielordner (`arknet.export.dir`) und Dateinamen; anders als `ProjectMcpTools` loest er den Anker ueber den `ProjectResolver` auf, weil er ein Projekt adressiert, statt die Routing-Frage zu beantworten.
`FindProject` traegt kein eigenes Tool: er liefert `ProjectExportMcpTools` das Label und erfuellt im Composition Root den Port `ProjectLabels` des Store-Berichts.
