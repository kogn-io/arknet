# arknet-actor-ontology

Ontologiemodul des Bounded Context "Akteur" (BC-4 im Store): die Published Language des Kontexts als Turtle, nur `.ttl`-Ressourcen, kein Java.
Live sind `arknet-actor.ttl` (Ontologie: Actor-Taxonomie und Role) und `actor-shapes.ttl` (Shapes von Actor und Role).
`parked/` haelt `arknet-process.ttl`, `process-shapes.ttl` und `sparql/process-queries.sparql` (Prozess-Vokabular im selben Namespace, ohne Konsument): ohne lebenden Konsumenten, nicht im Index, aber wie jede `.ttl` unter `src/main/resources/` veroeffentlicht.
`META-INF/arknet/ontology.index` nennt die live Dateien mit absolutem Classpath-Namen, eine je Zeile; `OntologyIndexListsEveryShippedFileTest` haelt ihn gegen den Modulinhalt fest.
Die Classpath-Namen sind Vertrag und haengen nicht daran, welches Modul eine Datei liefert.
Im Compile-Scope haengt allein `arknet-app` (Composition Root) daran, dessen Resource-Access-Adapter die Dateien zur Laufzeit ueber den Index findet.
`arknet-resource-access-adapter-kogniordf` und `arknet-architecture-tests` ziehen das Modul nur im Test-Scope (ADR-69, Folge 8).
Kein Vokabularmodul im Sinn von ADR-57: das Modul traegt keinen Java-Typ.
Seine Shapes nennen als `sh:targetClass` nur Klassen aus `arkact:`, und keine Zielklasse formt ein zweites Modul (`ContextShapesTargetOwnNamespaceTest`).
`actor-shapes.ttl` traegt neben den Shapes die Regeldaten fuer `submit` (`arkres:`): die vier konkreten Actor-Typen (Code `ACTOR-`) und `arkact:Role` (`ROLE-`) sind Ressourcentypen, `arkact:Actor` allein nicht; kein Statusfeld, der Actor-Typ bleibt als `rdf:type` unveraenderlich (Engine-Garantie).
Welche Regel wo steht, fuehrt `docs/rules-inventory.md`.
Benennung, Aenderung einer Namespace-IRI und Shapes ohne Schreibpfad regelt `arknet-ontology/CLAUDE.md` fuer alle Ontologiemodule.

## Namespaces

- `https://w3id.org/arknet/actor#` (Prefix: `arkact:`) -- Actor (Unterklasse von `prov:Agent`)/HumanActor/SystemActor/LegalActor/GroupActor (Live, `arknet-actor.ttl`, als eigenstaendige Ressource ueber `submit` geschrieben), dazu seit ADR-37 Role/`filledBy` als zweiter, eigenstaendiger Ressourcentyp desselben Moduls (Actor bleibt der Traeger, Role die optionale, mehrwertig besetzbare Funktion) -- ein UseCase loest `primaryRole`/`supportingRole` per `ROLE-N`-Code auf
- `https://w3id.org/arknet/process#` (Prefix: `arkproc:`) -- nur noch geparkt: Process, Step, StateTransition, BusinessRule, Outcome (`parked/arknet-process.ttl`, kein BC)
