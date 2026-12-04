# arknet-architecture-decisions-ontology

Ontologiemodul des Bounded Context "Architektur & Entscheidungen" (BC-3 im Store): die Published Language des Kontexts als Turtle, nur `.ttl`-Ressourcen, kein Java.
Live sind `arknet-architecture.ttl` (Ontologie) und `architecture-shapes.ttl` (Shapes des Architecture Decision Record, seiner Konsequenzen und erwogenen Optionen).
`parked/` haelt `arknet-architecture_parked.ttl` (uebrige ISO-42010-Architekturbeschreibung und die flachen ADR-Texte `adrConsequences`/`adrAlternatives` aus der Zeit vor den Consequence-/ConsideredOption-Ressourcen) und `architecture-shapes_parked.ttl`: ohne lebenden Konsumenten, nicht im Index, aber wie jede `.ttl` unter `src/main/resources/` veroeffentlicht.
`META-INF/arknet/ontology.index` nennt die live Dateien mit absolutem Classpath-Namen, eine je Zeile; `OntologyIndexListsEveryShippedFileTest` haelt ihn gegen den Modulinhalt fest.
Die Classpath-Namen sind Vertrag und haengen nicht daran, welches Modul eine Datei liefert.
Im Compile-Scope haengt allein `arknet-app` (Composition Root) daran, dessen Resource-Access-Adapter die Dateien zur Laufzeit ueber den Index findet.
`arknet-resource-access-adapter-kogniordf` und `arknet-architecture-tests` ziehen das Modul nur im Test-Scope (ADR-69, Folge 8).
Kein Vokabularmodul im Sinn von ADR-57: das Modul traegt keinen Java-Typ.
`architecture-shapes.ttl` traegt neben den Shapes die Regeldaten fuer `submit` (`arkres:`): Ressourcentyp und Kind-Arten, dazu den Lebenszyklus des Records am Statusfeld -- Anfangsstatus, Uebergaenge mit ihren Bedingungen, loeschbare Status, die ab der Entscheidung eingefrorene Feldgruppe und das Entscheidungsdatum als Standardwert am Uebergang.
Die Bedingungen sind Shapes ohne Ziel: sie gelten nur beim Uebergang, das Gate prueft sie nie als Endzustand.
Welche Regel wo steht, auch die festgehaltenen Abweichungen (`supersededBy` eines Superseded-Records, datierte Proposed-Altbestaende), fuehrt `docs/rules-inventory.md`.
Seine Shapes nennen als `sh:targetClass` nur Klassen aus `arkarch:`, und keine Zielklasse formt ein zweites Modul (`ContextShapesTargetOwnNamespaceTest`).
Benennung, Aenderung einer Namespace-IRI und Shapes ohne Schreibpfad regelt `arknet-ontology/CLAUDE.md` fuer alle Ontologiemodule.

## Namespaces

- `https://w3id.org/arknet/architecture#` (Prefix: `arkarch:`) -- ADR samt Textfeldern (`context`, `decision`, `status`), Consequence/ConsideredOption als eigene positionierte Ressourcen (`statement`/`consequenceType`, `rationale`/`outcome`), Relationen (`supersededBy` -- geschrieben auf dem abgeloesten Record, an eine Bi-Implikation mit dem `Superseded`-Status gekoppelt; `supersedes` als Alt-Schreibform vor Issue #357, nur noch lesend gepflegt; `relatedTo` als `owl:SymmetricProperty` -- geschrieben wird auch hier nur eine Richtung, gelesen wird eine zusammengefuehrte Liste; `addressesRequirement`, `affectsContext`, `usesTerm` -- kogn-io/arknet#393, eigene Property statt Erweiterung der geteilten `arkreq:usesTerm`-Domain) und den fuenf ADRStatus-Individuen (Live, `arknet-architecture.ttl`, ueber `submit` geschrieben); die uebrige ISO-42010-Architekturbeschreibung (Architecture, ArchitectureDescription, Stakeholder, Concern, Viewpoint, View) bleibt geparkt (`parked/arknet-architecture_parked.ttl`, kein BC), teilt sich aber den Namespace, ebenso die flachen Texte `adrConsequences`/`adrAlternatives` vor Issue #357
