# arknet-ontology

Nur .ttl-Ressourcen, kein Java: arknets Ontologien und Shapes, die keinem Bounded Context gehoeren.
Live sind `arknet-core.ttl` (generisches Utility-Vokabular `arknet:`, auf dem die Kontext-Ontologien aufbauen) und `arknet-provenance.ttl` (`arkprov:`, von keinem Schreibpfad genutzt).
`parked/` haelt `arknet-privacy.ttl` und `privacy-shapes.ttl` (`arkpriv:`).

Die Ontologie und die Shapes von Produkt & Anforderungen, Domain Modelling, Architektur & Entscheidungen, Akteur und Dataset-Registry liefert je ein Ontologiemodul unter dem Kontext-Parent: `arknet-product-requirements-ontology`, `arknet-domain-modelling-ontology`, `arknet-architecture-decisions-ontology`, `arknet-actor-ontology`, `resource-engine-dataset-ontology`.
Das Vokabular `arkres:` der Komponente `resource-engine-access` (`arknet-resource.ttl`) liefert `resource-engine-ontology`.
Jedes Ontologiemodul, dieses eingeschlossen, nennt seine live Dateien in `META-INF/resource-engine/ontology.index`, eine je Zeile mit absolutem Classpath-Namen; `parked/` steht nie im Index.
Die Marke `outside-generic-access` hinter einem Namen haelt eine Datei aus dem generischen Ressourcenzugriff heraus: `arknet-provenance.ttl` (kein Gate schliesst darueber) und die beiden Dateien der Dataset-Registry (sie beschreiben das Registry-Dataset, das er nie schreibt).
`resource-engine-access` findet die Dateien der Kontexte allein ueber diese Indizes, `arknet-architecture-tests` leitet daraus jeden Ontologie-Abgleich ab, `OntologyIndexListsEveryShippedFileTest` haelt jeden Index gegen den Inhalt seines Moduls fest.
Die Classpath-Namen sind ueber alle Ontologiemodule eindeutig und Vertrag: `resource-engine-access` findet die Dateien zur Laufzeit ueber den Index, Tests laden sie per Namen.
Die Regeln dieser Datei gelten fuer alle Ontologiemodule.

`src/main/resources/` eines Ontologiemoduls traegt nur aktive Module -- die, deren Klassen tatsaechlich von einem BC
oder einer Komponente referenziert werden (Axiome/Shapes geladen ueber `AXIOMS_RESOURCE`/`SHAPES_RESOURCE` in den
`KognioRdf*RepositoryFactory`-Klassen, oder wie bei `arknet-project.ttl` und `arknet-resource.ttl` als Vokabular-Quelle
gegen `ArkprjVocabulary` bzw. `ArkresVocabulary` per Architecture-Test abgeglichen). `parked/` haelt Module ohne
lebenden Konsumenten (kein BC, keine Komponente, keine Java-Referenz) -- Ontologie existiert, wird aber (noch) nicht
gebraucht; veroeffentlicht wird sie trotzdem, weil `publish-ontology.yml` jede `.ttl` unter `src/main/resources/`
mitnimmt, `parked/` eingeschlossen. Verschieben zurueck
nach `src/main/resources/` erst, wenn ein BC oder eine Komponente das Modul tatsaechlich konsumiert.

Die Shape-Dateien der Modellressourcen in den vier Kontext-Ontologiemodulen tragen neben den Shapes Regeldaten des generischen Ressourcenzugriffs im Namespace `arkres:` (`arknet-resource.ttl`): welche Klassen Ressourcentypen sind und mit welchem Praefix ihr fachlicher Code beginnt (an der Klasse), welche Felder ihre Kinder besitzen und nach welcher Property diese geordnet sind (an der Property-Shape).
An der Property-Shape eines Statusfelds stehen ausserdem Anfangsstatus, Uebergaenge mit Bedingungen und Standardwerten, loeschbare Status und Feldgruppen, an jeder Property-Shape `arkres:immutable`; ein Statusfeld zeichnen `architecture-shapes.ttl` und `requirements-shapes.ttl` aus.
An einem Ressourcentyp kann `arkres:uniqueKey` Felder nennen, in denen keine zwei seiner Ressourcen dieselben Werte tragen, und mit `arkres:unorderedPair` zwei davon in beliebiger Reihenfolge vergleichen lassen, solange ein drittes nur bestimmte Werte traegt; einen tragen nur `arkddd:ContextRelationship` in `arknet-shapes.ttl`, ungeordnet fuer Partnership, Shared Kernel und Separate Ways.
SHACL wertet diese Tripel nicht aus; `resource-engine-access` liest allein sie und nennt keinen Ressourcentyp im Code.
Welche Regel als Shape, als Regeldatum, als Garantie der Engine oder als festgehaltene Ausnahme gilt, fuehrt `docs/rules-inventory.md`; `RulesInventoryNamesShippedShapesTest` haelt jede dort genannte Shape gegen die ausgelieferten Dateien fest.
`project-shapes.ttl` (`resource-engine-dataset-ontology`) traegt keine, weil die Dataset-Registry im Registry-Dataset liegt, das der generische Zugriff nicht schreibt.

Ein Namespace-Name behauptet nicht mehr, als der Namespace traegt.
Ein Namespace-Name ist publizierte Sprache, er steht in jedem Tripel: ein Name, der einen ganzen Gegenstandsbereich ankuendigt, aber live nur einen einzelnen Begriff traegt, fuehrt jeden in die Irre, der aus der IRI auf den Inhalt schliesst.
Traegt ein Namespace live weniger, als sein Name verspricht, wird der Name auf das eingeengt, was live ist -- wann, regelt der Absatz zur Aenderung einer Namespace-IRI unten.
Ob ein Name mehr behauptet, als der Namespace traegt, ist eine Beurteilung und wird im Review entschieden, keine mechanische Pruefung.
Das ist eine andere Regel als die Namespace-Zuordnung (Architekturentscheidung im arknet-eigenen Store, ADR-67 -- sinngemaess: jeder schreibende Bounded Context hat genau einen eigenen Namespace; der genaue Zuschnitt gilt so, wie er im Store steht) -- jene ist mechanisch pruefbar und eine Entscheidung ueber die Gestalt des Systems, diese hier eine Beurteilungsfrage ueber Benennung.

Wann eine Namespace-IRI geaendert wird.
Eine Namespace-IRI steht in jedem Tripel jedes Datasets; jede Aenderung ist eine Datenmigration.
Eine Namespace-IRI wird deshalb nur geaendert, wenn der Namespace die Spannweiten-Regel oben verletzt, nie aus Symmetrie- oder Namensgruenden -- es sei denn, eine Migration schreibt aus anderem Grund ohnehin jedes Tripel jedes Datasets neu (etwa ein geaendertes Graph-Layout); in diesem Schnitt kostet eine Umbenennung keine eigene Migration.
Auch eine Einengung nach der Benennungsregel oben wartet auf eine solche Migration.

Jede Aenderung an Ontologie oder Shapes sagt vor dem Merge, was mit dem Bestand geschieht.
Gemeint ist jede Aenderung, nach der eine gespeicherte Ressource, die bisher geschrieben werden konnte, beim naechsten Schreiben abgelehnt wird oder nicht mehr gelesen wird, gleich welcher Bauart: eine umbenannte IRI, eine geaenderte Struktur, eine verschaerfte Shape.
Drei Antworten: heilen (ein Migrationsschritt, siehe `resource-engine/resource-engine-persistence/CLAUDE.md`), melden (die Ablehnung beim Schreiben nennt den Ausweg) oder begruenden, dass kein Bestand diese Form haben kann.
Eine IRI-Aenderung bringt ihren Migrationsschritt im selben PR mit wie die Umbenennung der Konstanten; sonst liest ein Daemon von `main` zwischen beiden PRs den Bestand nicht.
Die Daten eines Schritts gehoeren zum Kontext seines Vokabulars; eine Abbildungstabelle ist kein Turtle und liegt darum nicht unter den veroeffentlichten `.ttl`.

Die Ontologie darf der Implementierung vorlaufen, die Shapes duerfen es nicht.
Ein deklarierter Begriff ohne Schreibpfad ist Vokabular-Vorrat; ohne Konsument im Store liegt er unter `parked/` statt in der live Datei, im selben Namespace und unveraendert (so `arkreq:Milestone`, `arkreq:Release`, die Step-Felder `stepLabel`/`stepOutcome` und die Kante `arkreq:realizedBy` in `arknet-requirements_parked.ttl`). Konsument im Store ist ein Lese- oder Schreibpfad oder eine Shape mit Schreibpfad; eine Deklaration oder ein Ausnahme-Eintrag im Vokabular-Test allein ist keiner. Eine Shape ohne Schreibpfad behauptet eine Pruefung, die nie laeuft, und wird geloescht.
Wer den Schreibpfad spaeter baut, schreibt die Shape mit ihm zusammen -- dann gegen echte Anforderungen statt gegen eine blosse Vermutung.
Damit ein Vorrat spaeter nicht als Altlast gestrichen wird, kann der Begriff seinen Grund als `skos:note` festhalten (so bei `arkreq:Milestone` und `arkreq:Release`).

## Beschriftungen

Ausgelieferter Text ist Englisch; `rdfs:label`, `rdfs:comment` und SHACL-
`sh:message` in den `arknet-*.ttl`/`*-shapes.ttl` sind **zweisprachig**, Englisch
zuerst (`rdfs:label "Actor Role"@en , "Akteursrolle"@de`) -- der Bestand ist so
gewachsen, und Konsistenz innerhalb einer Datei wiegt hier schwerer als die
Englisch-Regel. Neue Beschriftungen also immer `@en` **und** `@de` anlegen;
vorhandene einsprachige nicht nachtraeglich vereinheitlichen.
