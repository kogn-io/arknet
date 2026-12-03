# arknet-actor

Kontext-Parent des Bounded Context "Akteur" (BC-4 im Store): `packaging=pom`, nur Aggregation, kein Code.
Er haelt allein das Ontologiemodul `arknet-actor-ontology` (Ontologie `arkact:` und Shapes des Kontexts); Actor und Role (zweiter Ressourcentyp) sind Ressourcentypen, die `submit` und die generischen Lese-Werkzeuge ueber die Regeldaten dieser Shapes bedienen.
Ein Bounded Context ist ein Maven-Parent, kein Hexagon -- der Kontext hat keine eigene Komponente mit Core, Ports und Adaptern.
Kein Vokabularmodul (`<bc>-shared`): der Kontext hat keine besitzerlosen Identitaeten (ADR-57).
Sein `dependencyManagement` fuehrt allein das Ontologiemodul.

Detail: `arknet-actor-ontology/CLAUDE.md`.
