# arknet-architecture-decisions

Kontext-Parent des Bounded Context "Architektur & Entscheidungen" (BC-3 im Store): `packaging=pom`, nur Aggregation, kein Code.
Er haelt allein das Ontologiemodul `arknet-architecture-decisions-ontology` (Ontologie `arkarch:` und Shapes des Kontexts); der Architecture Decision Record ist ein Ressourcentyp, den `submit` und die generischen Lese-Werkzeuge ueber die Regeldaten dieser Shapes bedienen.
Ein Bounded Context ist ein Maven-Parent, kein Hexagon -- der Kontext hat keine eigene Komponente mit Core, Ports und Adaptern.
Kein Vokabularmodul (`<bc>-shared`): der Kontext hat keine besitzerlosen Identitaeten (ADR-57).
Sein `dependencyManagement` fuehrt allein das Ontologiemodul.

Detail: `arknet-architecture-decisions-ontology/CLAUDE.md`.
