# arknet-product-requirements-shared

Vokabularmodul des Bounded Context "Produkt & Anforderungen" (ADR-57): die Sprache des Kontexts als Code.
Heute haengt allein `arknet-architecture-tests` (Test-Scope) an dem Modul; kein Modul des Produktivcodes nutzt die Typen.
Package `de.hauschel.arknet.pr.shared`.
Drei Typen, alle `record`, alle ohne Verhalten ueber den Wert hinaus: `RequirementCode` (`FR-1`, `NFR-7`), `ConstraintCode` (`TCON-1`, `BCON-3`, `RCON-1`) und `TermRef` (der Verweis auf einen Glossarbegriff, getragen als opake `ResourceId`).

Aufnahmeregel: jeder Typ hier beantwortet die Frage "welches Aggregat besitzt dich?" mit "keines", und mehr als ein Baustein des Kontexts braucht ihn.
`TermRef` ist die Sprache jedes Bausteins, der aufs Glossar verweist; er gehoert bewusst NICHT in den Shared Kernel aller Kontexte, denn der Verweis auf einen Glossarbegriff ist Sprache des verweisenden Kontexts -- jeder Kontext, der aufs Glossar zeigt, haelt seinen eigenen.

Nicht hier: Identitaeten und Aggregate, die einen Besitzer haben, und Verweise, die ein Aggregat als Teil seines Zustands haelt.

Das Modul haengt an genau einem anderen: `arknet-shared-kernel`, dessen `ResourceId` der `TermRef` umschliesst.
`DependencyRulesTest` (Regel 7) haelt das fest und ist ueber das Paketmuster `de.hauschel.arknet.*.shared..` formuliert, das auch das Vokabularmodul von Domain Modelling erfasst.
