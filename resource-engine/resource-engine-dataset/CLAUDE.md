# resource-engine-dataset

Bounded Context "Dataset-Registry" (BC-5 im Store) und seine einzige Komponente: dieses POM (`packaging=pom`, kein Code) ist Parent von beidem.
Die Komponente ist das Hexagon resource-engine-dataset-core, resource-engine-dataset-adapter-kogniordf (Out), resource-engine-dataset-adapter-mcp (In); die Published Language des Kontexts liefert resource-engine-dataset-ontology.
Kein Vokabularmodul (`<bc>-shared`): der Kontext hat keine besitzerlosen Identitaeten ausserhalb der einen Komponente (ADR-57).
Hier stehen die Entscheidungen und Invarianten; Mechanik und Einzelbegruendungen stehen im Javadoc der genannten Klassen.

## Gegenstand: Identitaet, nicht Modell

Die Komponente beantwortet, welcher Anker (`Anchor`, ein opaker, typisierter Client-Haltepunkt: `path`/`url`/`uuid`) zu welchem Dataset gehoert.
Sie ist die Aufloesungsquelle des ganzen Servers: `RegisteredAnchorDatasetResolver` in resource-engine-dataset-starter adaptiert `ResolveDataset` und routet damit jeden datasetbezogenen Tool-Aufruf; einen abgeleiteten Pfad daneben (Slug, git, Default, Arbeitsverzeichnis) gibt es nicht.
Darum kann sie nicht selbst hinter einer Aufloesung liegen:

- `DatasetRegistry` ist als einziges Repository nicht dataset-scoped und adressiert immer `DatasetKey.RESERVED_REGISTRY_DATASET`; der `DatasetKey`-Konstruktor lehnt genau diesen Wert ab, eine Kollision ist unmoeglich, nicht bloss unwahrscheinlich.
- `DatasetMcpTools` nutzt von `DatasetResolver` nur `ANCHOR_KEY`, liest den Anker roh aus dem Transport-Kontext und schlaegt ihn ueber `ResolveDataset` selbst nach.
- Es gibt keinen Kurzcode (kein `PRJ-N`): ein geratener Code traefe hier ein fremdes Dataset, nicht bloss eine andere Ressource desselben Datasets. Adressiert wird ueber den registrierten Anker, ausgenommen `dataset_adopt` (Dataset-Id) und `dataset_delete` (Id oder Label).

`DatasetKey` wohnt im Shared Kernel, weil Ressourcenzugriff und Modellanalyse darauf routen; er wird als UUID gemintet, nicht ueber `ResourceIdFactory`, weil er die Dataset-Id selbst ist und vor dem Dataset existieren muss.
Alte, aus Slugs entstandene Ids bleiben gueltige opake Werte.

## Zweimal geschrieben, mit Absicht

Ein Dataset steht als Registry-Eintrag im Registry-Dataset (`RegistryIris#registryGraph`, `KognioRdfDatasetRegistry`) und als Selbstbeschreibung im Dataset selbst (`RegistryIris#identityGraph`, `KognioRdfDatasetSelfDescription`), damit die Registry ein wiederherstellbarer Index bleibt.
Reihenfolge in `DatasetService` ist bindend: erst Registry (dort kollidieren Anker und Label), dann Selbstbeschreibung; ohne Zwei-Phasen-Commit heilt sich Drift, weil `describe` nach jedem erfolgreichen Registry-Write idempotent neu schreibt.
`DatasetService#withDatasetLock` haelt Registry-Write und `describe` je `DatasetKey` atomar zusammen, damit ein verspaeteter `describe` keine frischere Selbstbeschreibung ueberschreibt; verschiedene Datasets laufen parallel.
Die Selbstbeschreibung traegt nur Identitaet (Anker, Label), nie `description`/`defaultLanguage`/`maintainedLanguage`: die Registry ist deren einzige Quelle.
Der generische Lesepfad liest allein den Content-Graph und sieht sie darum nicht, sonst eroeffnete jeder Store-Report mit dem Routing-Datensatz.
Die Startup-Migration kennt die Registry nicht; was sie braucht, liefern `RegistryIris#infrastructureGraphs` (der Graph der Selbstbeschreibung ist kein Modell, ein Dataset mit nichts anderem gilt als leer) sowie `KognioRdfDatasetRepositoryFactory` mit `defaultLanguages` (aus dem Registry-Graphen, am Subjekt der Selbstbeschreibung) und `names` (aus der Selbstbeschreibung).
`RegistryIris` bildet die IRIs von Datasets, Ankern, Exporten und den beiden Graphen aus zwei Basen, die die Anwendung vorgibt (`arknet.iri.registry-base`, `arknet.iri.graph-base`); fest sind nur die lokalen Namen.
Die Registry findet ein Dataset ueber diese IRIs: mit einer geaenderten Basis sind bestehende Datasets unauffindbar, bis der alte Wert wieder gesetzt ist.
Die Vokabular-IRIs stehen in `ArkprjVocabulary` im Out-Adapter, beidseitig gegen `arknet-project.ttl` abgeglichen (`ArkprjVocabularyMatchesOntologyTest`); `DESCRIPTION` ist das wiederverwendete `dcterms:description`.

## Anker-Identitaet

Die Anker-IRI ist deterministisch (`RegistryIris#anchorIri`: Basis + SHA-256 ueber den Ankerwert), damit derselbe Wert immer denselben Knoten trifft und die Eindeutigkeit ueber alle Datasets hinweg eine konfliktgeschuetzte `contains`-Pruefung auf einem bekannten Subjekt ist.
In die IRI geht der Wert allein ein, und `Anchor#equals`/`hashCode` schneiden an derselben Grenze: derselbe Wert unter zwei Typen ist EIN Anker, der Typ beschreibt nur die Wertform.
`Anchor` strippt umgebenden Whitespace genau einmal, in der Domaene.
Das Label ist `dcterms:identifier`; Label- und Anker-Eindeutigkeit bewacht der Adapter (`KognioRdfDatasetRegistry`), Details zu Schreibreihenfolge und Konfliktzuordnung im Javadoc.

## Getrennter Schreibpfad fuer description/defaultLanguage

`DatasetRegistry#compareAndUpdate` (hinter `attach`/`rename`) bleibt ein reines Replace-by-Identity von `label`+`anchors`.
`description`, `defaultLanguage` und `maintainedLanguage` sind davon strukturell ausgeschlossen: der Delete in `KognioRdfDatasetRegistry#deleteDatasetAndItsAnchors` filtert ihre Praedikate aus, und `RegistrationGraphs#buildGraph` serialisiert sie nie.
Sonst kollabierte jedes `dataset_rename`/`dataset_attach_anchor` eine mehrsprachige Beschreibung still auf eine Sprache.
Stattdessen der eigene In-Port `UpdateDataset` (`dataset_update`): jedes Feld optional, `null` = unveraendert, ein Aufruf ohne Aenderung ist ein echtes No-op.
Der Out-Port `DatasetRegistry#updateAttributes` ist ein gezielter Patch: `description` sprachscoped, `defaultLanguage` unbedingt, `maintainedLanguage` wholesale; er teilt den CAS-Token (`RevisionToken`, pro Ressource) mit `compareAndUpdate`.
Die Retry-Schleife fuer `UpdateDataset` liegt im Service wie die fuer `attach`/`rename` (`updateWithOptimisticRetry`), ist aber eine eigene: ein gezielter Patch ist keine `Dataset`-in/`Dataset`-out-Mutation.
`dataset_add` schreibt `description`/`defaultLanguage`/`maintainedLanguages` initial additiv mit (frische Identitaet, nichts zu bewahren); `dataset_adopt` nimmt sie bewusst nicht.

## Sprachsatz: Rueckfall und Zusage

`defaultLanguage` (einwertig) sagt, wo ein Aufruf ohne `language` landet; `maintainedLanguages` (mehrwertig) sagt, welche Sprachen das Dataset zu fuehren zusagt -- der Sollzustand fuer `store_check`.
Invariante: ist der Satz nicht leer, ist `defaultLanguage` darin enthalten (`Dataset#requireDefaultLanguageMaintained`).
Geprueft wird sie nur in `DatasetService` (`register`/`update`) gegen den hinterlassenen Zustand (`Dataset.maintainedLanguagesAfter`), nie im Record-Konstruktor: der laeuft auch beim Lesen, und ein verletzender Eintrag muss lesbar und damit korrigierbar bleiben.
`dataset_update`s `languages` ist Tri-State: weglassen = unveraendert, Liste = ersetzt, leere Liste = entfernt.
`Dataset.description` ist ein aufgeloester Anzeigewert (Auswahl ueber `DisplayLocale`, gemischt mit dem `defaultLanguage` des gelesenen Datasets); die Sprachvarianten leben nur im Store.

## Anker-Parameter der Tools

Jedes schreibende Tool nimmt den Anker auch als Parameter: `dataset_add`/`dataset_adopt` als `anchor` (+ `anchorType`) fuer den anzulegenden Anker, `dataset_attach_anchor`/`dataset_rename`/`dataset_update` als `callerAnchor` fuer das aufrufende Dataset -- eigener Name gegen Verwechslung, ohne Typ-Parameter, weil nachgeschlagen allein am Wert wird.
Fehlt jeder Anker, ist das ein Fehler, nie eine Annahme ueber ein Server-Arbeitsverzeichnis; die Meldung verweist je Aufrufstelle auf den passenden Parameter.
Ausnahme `dataset_delete`: ein Aufruf ohne Anker hat kein eigenes Dataset zu schuetzen und wird nicht abgelehnt (siehe Loeschen).
`dataset_list` und `dataset_export` ohne `datasetOnly=true` arbeiten auf der ganzen Registry und werten keinen Anker aus (siehe `arknet-app/CLAUDE.md`, Abschnitt Anker).

## Adoption (`dataset_adopt`)

Uebernimmt ein Dataset, das vor der registrierten Aufloesung unter einer Slug-Id entstand; nur der Mensch weiss, welches Verzeichnis dazu gehoert, darum ein Tool statt einer Startmigration.
`AdoptDataset` ist bewusst nicht `RegisterDataset` mit einem Parameter mehr: adoptieren laesst den Aufrufer die Identitaet waehlen, registrieren nie.
`DatasetService#adopt` prueft unter `withDatasetLock` in fester Reihenfolge: Dataset existiert, ist unbeansprucht, Anker frei; ob es Inhalt hat, wird bewusst nicht geprueft.
Welche Datasets existieren, beantwortet der schmale Out-Port `DatasetInventory` (nur Identitaeten); `dataset_list` zeigt die adoptierbaren in einem eigenen Abschnitt.

## Loeschen (`dataset_delete`)

Entfernt Registry-Eintrag samt Ankern und das Modell-Dataset (ADR-25).
Adressiert ueber `dataset` (Id oder Label), nie ueber den Anker; Header und `datasetAnchor` dienen nur dazu, das eigene Dataset abzulehnen (`OwnDatasetDeletionException`).
Darum traegt `dataset_delete`s `datasetAnchor` eine eigene Beschreibung statt der geteilten aus `ToolParameterDescriptions`: er waehlt nie das Ziel.
Ein mehrdeutiger Wert wird abgelehnt; die Id eines nicht registrierten, adoptierbaren Datasets loescht dieses direkt, ein registriertes Dataset gewinnt immer.
Haelt das Dataset Modellressourcen oder Historien-Eintraege, braucht es `confirm=true` (gezaehlt ueber `DatasetContents`, denselben Content-Graph wie `StoreReader`).
Mehrdeutigkeits- und Eigen-Dataset-Wache laufen vor der Sperre; unter `withDatasetLock` folgen Bestaetigungs-Wache, Registry-Eintrag, Dataset -- ein Abbruch hinterlaesst hoechstens ein unregistriertes Dataset, nie ein registriertes Dataset ohne Modell.
`KognioRdfDatasetContents` fragt vor Zaehlen und Loeschen erst `DatasetLifecycle#list`, denn `acquire` legt ein fehlendes Dataset an.
**Bewusst offene Grenze:** Schreiber anderer Kontexte (`submit`) nehmen die Dataset-Sperre nicht; die Antwort nennt darum nur, was beim Zaehlen gefunden wurde. Eine kontextuebergreifende Sperre gehoert nicht in diesen Baustein.

## Backup (`dataset_export`)

`ExportDataset` serialisiert ueber `DatasetContents#export` das komplette Dataset als TriG und haengt die Envelope aus `ExportMetadata` (resource-engine-persistence) an; Versionen kommen als fertige Werte aus dem Composition Root.
Der zweite MCP-Adapter `DatasetExportMcpTools` waehlt Datasets, Zielordner (`arknet.export.dir`) und Dateinamen; anders als `DatasetMcpTools` loest er den Anker ueber den `DatasetResolver` auf, weil er ein Dataset adressiert, statt die Routing-Frage zu beantworten.
`FindDataset` traegt kein eigenes Tool: er liefert `DatasetExportMcpTools` das Label und erfuellt im Composition Root den Port `DatasetLabels` des Store-Berichts.
