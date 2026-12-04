# arknet-domain-modelling-ontology

Ontologiemodul des Bounded Context "Domain Modelling" (BC-2 im Store): die Published Language des Kontexts als Turtle, nur `.ttl`-Ressourcen, kein Java.
Live sind `arknet-ddd.ttl` (Ontologie), `ul-shapes.ttl` (Shapes des Glossarbegriffs als `skos:Concept` und eine zweite Node-Shape auf `arkddd:BoundedContext`) und `arknet-shapes.ttl` (Shapes von Bounded Context und Context Relationship).
`parked/` haelt `arknet-ddd_parked.ttl` (ContextMap, taktisches DDD) und `arknet-ddd-shapes.ttl`: ohne lebenden Konsumenten, nicht im Index, aber wie jede `.ttl` unter `src/main/resources/` veroeffentlicht.
`META-INF/arknet/ontology.index` nennt die live Dateien mit absolutem Classpath-Namen, eine je Zeile; `OntologyIndexListsEveryShippedFileTest` haelt ihn gegen den Modulinhalt fest.
Die Classpath-Namen sind Vertrag und haengen nicht daran, welches Modul eine Datei liefert.
Im Compile-Scope haengt allein `arknet-app` (Composition Root) daran, dessen Resource-Access-Adapter die Dateien zur Laufzeit ueber den Index findet.
`arknet-resource-access-adapter-kogniordf` und `arknet-architecture-tests` ziehen das Modul nur im Test-Scope (ADR-69, Folge 8).
Kein Vokabularmodul im Sinn von ADR-57: das Modul traegt keinen Java-Typ.
Seine Shapes nennen als `sh:targetClass` nur Klassen aus `arkddd:` und `skos:Concept`, und keine Zielklasse formt ein zweites Modul (`ContextShapesTargetOwnNamespaceTest`).
`skos:Concept` ist die Klasse eines fremden Standards, als die der Glossarbegriff gespeichert wird; formen darf sie nur dieses Modul.
Regeln, die SHACL Core nicht ausdrueckt (Begriff nicht sein eigener `skos:broader`/`skos:related`, `skos:related` zwischen zwei Begriffen nur in einer Richtung, kein `skos:broader`-Zyklus, ein `skos:prefLabel`-Wortlaut unter allen Tags), stehen als `sh:sparql`-Constraints an `ulshapes:TermShape`.
`ul-shapes.ttl` und `arknet-shapes.ttl` tragen neben den Shapes die Regeldaten fuer `submit` (`arkres:`): `skos:Concept` (`TERM-`) und `arkddd:BoundedContext` (`BC-`) sind Ressourcentypen mit Code, `arkddd:ContextRelationship` einer ohne; kein Statusfeld.
Die Subdomain-Einstufung ist ein flaches Feld des Bounded Context (`arkddd:subdomainType`, `shapes:BoundedContext-subdomainType`: hoechstens einer der drei `arkddd:SubdomainType`-Werte) und damit auch per `submit` schreibbar; `arkddd:Domain`/`arkddd:Subdomain` samt `partOf`/`hasContext`/`hasSubdomain` liegen geparkt in `parked/arknet-ddd_parked.ttl`.
Welche Regel wo steht, fuehrt `docs/rules-inventory.md`.
Benennung, Aenderung einer Namespace-IRI und Shapes ohne Schreibpfad regelt `arknet-ontology/CLAUDE.md` fuer alle Ontologiemodule.

## Namespaces

- `https://w3id.org/arknet/ddd#` (Prefix: `arkddd:`) -- BoundedContext mit der Subdomain-Einstufung als flachem Feld (`subdomainType`, `SubdomainType`), ContextRelationship, RelationshipType (Live, `arknet-ddd.ttl`, von den generischen Ressourcenpfaden gelesen und geschrieben); Domain und Subdomain als Klassen samt `partOf`/`hasContext`/`hasSubdomain`, ContextMap sowie das taktische DDD (Aggregate, Entity, ValueObject, Command, DomainEvent, ...) bleiben geparkt (`parked/arknet-ddd_parked.ttl`, kein BC), teilen sich aber den Namespace
