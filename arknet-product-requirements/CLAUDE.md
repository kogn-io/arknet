# arknet-product-requirements

Kontext-Parent des Bounded Context "Produkt & Anforderungen" (BC-1 im Store): `packaging=pom`, nur Aggregation, kein Code.
Er haelt das Vokabularmodul `arknet-product-requirements-shared` und das Ontologiemodul `arknet-product-requirements-ontology` (Ontologie `arkreq:` und Shapes des Kontexts).
Requirement, Constraint und Use Case (samt Kindern) sind Ressourcentypen, die `submit` und die generischen Lese-Werkzeuge ueber die Regeldaten der Shapes bedienen; der Kontext hat keine eigene Komponente mit Core, Ports und Adaptern.
Ein Bounded Context ist ein Maven-Parent, kein Hexagon.
Sein `dependencyManagement` fuehrt nur das Vokabular- und das Ontologiemodul.

Das Vokabularmodul `arknet-product-requirements-shared` haengt an einem einzigen anderen Modul (`arknet-shared-kernel`); heute haengt allein `arknet-architecture-tests` (Test-Scope) an ihm, kein Modul des Produktivcodes.
Das Ontologiemodul haengt im Compile-Scope allein `arknet-app` an.
Kein `api`-Modul (ADR-58), keine Ausbaustufe `starter`, `bom` oder `adapter-events`: es gibt genau eine Anwendung (`arknet-app`) und einen Reactor.

Detail je Baustein: `arknet-product-requirements-shared/CLAUDE.md`, `arknet-product-requirements-ontology/CLAUDE.md`.
