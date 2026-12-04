# arknet-product-requirements-ontology

Ontologiemodul des Bounded Context "Produkt & Anforderungen" (BC-1 im Store): die Published Language des Kontexts als Turtle, nur `.ttl`-Ressourcen, kein Java.
Live sind `arknet-requirements.ttl` (Ontologie) und `requirements-shapes.ttl` (Shapes von Requirement, Constraint, Use Case und ihren Kindern).
`parked/` haelt `arknet-requirements_parked.ttl` (Milestone, Release als `doap:Version`-Spezialisierung samt Properties, `plannedFor`/`deliveredIn`, die Step-Felder `stepLabel`/`stepOutcome` und die Kante `realizedBy` zur taktischen DDD-Schicht): ohne Schreibpfad und ohne Konsument, nicht im Index, aber wie jede `.ttl` veroeffentlicht.
`META-INF/arknet/ontology.index` nennt die live Dateien mit absolutem Classpath-Namen, eine je Zeile; `OntologyIndexListsEveryShippedFileTest` haelt ihn gegen den Modulinhalt fest.
Die Classpath-Namen sind Vertrag und haengen nicht daran, welches Modul eine Datei liefert.
Im Compile-Scope haengt allein `arknet-app` (Composition Root) daran, dessen Resource-Access-Adapter die Dateien zur Laufzeit ueber den Index findet.
`arknet-resource-access-adapter-kogniordf` und `arknet-architecture-tests` ziehen das Modul nur im Test-Scope (ADR-69, Folge 8).
Kein Vokabularmodul im Sinn von ADR-57: das Modul traegt keinen Java-Typ.
Seine Shapes nennen als `sh:targetClass` nur Klassen aus `arkreq:`, und keine Zielklasse formt ein zweites Modul (`ContextShapesTargetOwnNamespaceTest`).
Benennung, Aenderung einer Namespace-IRI und Shapes ohne Schreibpfad regelt `arknet-ontology/CLAUDE.md` fuer alle Ontologiemodule.
Endzustandsregeln der Shapes, die ein Dokument per `submit` ablehnen: Requirement-Status nur `Proposed`/`Accepted` (`arkreq:Implemented`, `Verified`, `Rejected`, `Deprecated` bleiben Vokabular der Ontologie; `sh:minCount 1`), dazu die Regeldaten der Engine an derselben Property-Shape: `arkres:initialStatus arkreq:Proposed`, die Uebergaenge `Proposed`<->`Accepted` ohne Bedingung, `arkres:deletableIn` `Proposed`/`Accepted`, ausserdem `arkres:immutable true` an `arkreq:qualityCategory` des NonFunctionalRequirement; Typ von Requirement und Constraint ist `rdf:type`, den ein Update nie aendert (Engine-Garantie, keine Shape-Regel), `arkreq:priority` aus MoSCoW, `arkreq:qualityCategory` nur an `NonFunctionalRequirement`, jeder Text mit mindestens einem Zeichen ausser Leerraum, Akzeptanzkriterien eines Requirements mit verschiedenem Text, Use Case mit Ziel und Hauptschritt, `supportingRole`/`includesUseCase`/`extendsUseCase` mit Klassenpruefung des Ziels.
`oslc_rm:satisfies` eines Use Case muss genau die Menge der Requirements sein, die seine Hauptschritte per `arkreq:realises` realisieren (`sh:sparql`); der Autor schreibt beides, die Engine leitet nichts ab.
Welche Regel wo steht, fuehrt `docs/rules-inventory.md`.

## Namespaces

- `https://w3id.org/arknet/requirements#` (Prefix: `arkreq:`) -- Requirement (FR/NFR), UseCase, Goal, Constraint, Priority (MoSCoW), Status (OSLC-RM-aligned); Property-Namen ohne Klassenpraefix (`goal`, `precondition`, `postcondition`, `statement`, `realises`; `stepText`/`criterionText` bleiben), die Reihenfolge von Step und AcceptanceCriterion ist `arknet:position`; Milestone, Release (doap:Version) und die Step-Felder `stepLabel`/`stepOutcome` sind geparkt (`parked/arknet-requirements_parked.ttl`, kein Schreibpfad)
