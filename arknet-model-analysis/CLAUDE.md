# arknet-model-analysis

Kontext-Parent des Bounded Context "Modellanalyse" (BC-6 im Store): `packaging=pom`, nur Aggregation, kein Code.
Er haelt zwei Komponenten: `arknet-model-evaluation` (die rein lesende, kontextuebergreifende Auswertung: Wirkungsanalyse, Verfolgungsmatrix, verwaiste Ressourcen, Rollen-Use-Case-Matrix, Begriffs-Kookkurrenz, Bestandspruefungen) und `arknet-store-report` (die Darstellung des Modells als HTML-Report, Spezifikation und Digest).
Die Auswertung nennt kein Modul des Reports (`arknet-architecture-tests`, Regel 21); ob der Report-Kern `LabelMentions` aus dem Kern der Auswertung nutzen darf, ist nicht entschieden.
Ein Bounded Context ist ein Maven-Parent, kein Hexagon -- die Komponente bleibt ihr eigenes Hexagon mit eigenem Core, eigenen Ports und eigenen Adaptern.
Kein Vokabularmodul (`<bc>-shared`): der Kontext hat keine besitzerlosen Identitaeten ausserhalb seiner Komponenten, darum kein eigenes `dependencyManagement` (ADR-57).

Detail: `arknet-model-evaluation/CLAUDE.md`, `arknet-store-report/CLAUDE.md`.
