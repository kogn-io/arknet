# resource-engine-permission

Der Nutzer, in dessen Namen eine Anwendung den generischen Kern aufruft (`User`), in keiner Komponente und keinem Bounded Context (ADR-81).
Eigenes Modul, damit auch ein Modul ihn nennen kann, das sonst nichts vom Ressourcenzugriff braucht.
Haengt an keiner Bibliothek; `DependencyRulesTest` Regel 29 laesst nur den Shared Kernel und das JDK zu.

`User` traegt die Kennung, unter der die Anwendung den Nutzer kennt, unveraendert und ungeprueft.
`User.NOT_NAMED` ist der ausdrueckliche Wert fuer einen Aufruf ohne Nutzer; eine leere Kennung ist ein Fehler, damit eine verlorene nicht als bewusst weggelassene durchgeht.
Er ist nicht der Akteur, den `submit` als Urheber einer Aenderung festhaelt (`Submitter`): den meldet der Client selbst, daraus folgt kein Recht (ADR-79).
