# arknet-domain-modelling-shared

Vokabularmodul des Bounded Context Domain Modelling (ADR-57): die typisierten Business-Codes des Kontexts.
Package `de.hauschel.arknet.dm.shared`, Inhalt heute genau ein Typ -- `TermCode`, das `TERM-N`-Label eines Glossarbegriffs (`dcterms:identifier`).
Heute haengt allein `arknet-architecture-tests` (Test-Scope) an dem Modul; kein Modul des Produktivcodes nutzt `TermCode`.

## Aufnahmeregel

Hinein kommt nur, was kein Aggregat besitzt und was mehr als eine Komponente dieses Kontexts braucht: Werte und ihre Regeln, kein Verhalten.
`TermId` gehoert deshalb nicht hierher (die opake Identitaet eines Glossarbegriffs, mit einem Besitzer), `ProjectId`/`ResourceId` ebenfalls nicht (Shared Kernel aller Kontexte, ADR-56).
Einen Verweistyp auf einen Glossarbegriff traegt dieses Modul nicht: innerhalb dieses Kontexts ist der Begriff selbst zuhause und wird ueber `TermCode` benannt.
Das Modul haengt an keinem anderen Modul -- das ist der Grund, warum mehrere Module es teilen duerfen, und `DependencyRulesTest` (Regel 7) haelt es fest.
