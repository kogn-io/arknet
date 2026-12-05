# arknet-product-requirements

Kontext-Parent des Bounded Context "Produkt & Anforderungen" (BC-1 im Store): `packaging=pom`, nur Aggregation, kein Code.
Er haelt das Ontologiemodul `arknet-product-requirements-ontology` (Ontologie `arkreq:` und Shapes des Kontexts).
Requirement, Constraint und Use Case (samt Kindern) sind Ressourcentypen, die `submit` und die generischen Lese-Werkzeuge ueber die Regeldaten der Shapes bedienen; der Kontext hat keine eigene Komponente mit Core, Ports und Adaptern.
Ein Bounded Context ist ein Maven-Parent, kein Hexagon.
Sein `dependencyManagement` fuehrt nur das Ontologiemodul.

Das Ontologiemodul haengt im Compile-Scope allein `arknet-app` an.
Kein `api`-Modul (ADR-58), keine Ausbaustufe `starter`, `bom` oder `adapter-events`: es gibt genau eine Anwendung (`arknet-app`) und einen Reactor.

Detail: `arknet-product-requirements-ontology/CLAUDE.md`.
