# arknet-domain-modelling

Maven-Parent (packaging pom) des Bounded Context **Domain Modelling**; aggregiert, traegt keinen Code und keine Ports.
Der Kontext haelt das Vokabularmodul `arknet-domain-modelling-shared` und das Ontologiemodul `arknet-domain-modelling-ontology` (Ontologie `arkddd:` und die Shapes von Glossarbegriff, Bounded Context und Context Relationship).
Glossar (`skos:Concept`, `TERM-`) und Kontextlandkarte (`BC-`, `arkddd:ContextRelationship`) sind Ressourcentypen, die `submit` und die generischen Lese-Werkzeuge ueber die Regeldaten der Shapes bedienen; der Kontext hat keine eigene Komponente mit Core, Ports und Adaptern.
Der Kontext ist die Grenze der Bedeutung, nicht die Bauform (ADR-48).
`dependencyManagement` hier verwaltet allein die Versionen des Vokabular- und des Ontologiemoduls.

## Abhaengigkeiten

Das Vokabularmodul `arknet-domain-modelling-shared` haengt an keinem anderen Modul; heute haengt allein `arknet-architecture-tests` (Test-Scope) an ihm, kein Modul des Produktivcodes.
Das Ontologiemodul haengt im Compile-Scope allein `arknet-app` an; Details in dessen `CLAUDE.md`.
