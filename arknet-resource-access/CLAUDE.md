# arknet-resource-access

Komponente fuer den generischen Zugriff auf die Ressourcen aller Bounded Contexts, selbst in keinem Bounded Context (ADR-69).
Maven-Parent `arknet-resource-access` (`packaging=pom`) direkt unter dem Root, ohne Kontext-Parent darueber; ihre drei Module `arknet-resource-access-core`, `arknet-resource-access-adapter-kogniordf`, `arknet-resource-access-adapter-mcp`.
Package `de.hauschel.arknet.resource`.
Kein `api`-Modul (ADR-58), kein Vokabularmodul, keine Ausbaustufe `starter`, `bom` oder `adapter-events` -- kein Ausloeser dafuer vorhanden.

Sie liest jeden Ressourcentyp zur Laufzeit aus Ontologie und Shapes und nennt in ihrem Code keine Klasse und keine Property aus dem Namespace eines Bounded Context, auch nicht aus dem geteilten Utility-Vokabular `arknet:` (`core#`).
Was sie selbst nennt, bedeutet in jedem Kontext dasselbe und steht im eigenen Namespace `arkres:` (`https://w3id.org/arknet/resource#`).
Die Composition Root verdrahtet sie wie jede andere Komponente und traegt selbst keine Anwendungslogik (ADR-70).

## Was fuer diese Komponente anders gilt

Ihr Kern arbeitet auf Tripeln (ADR-69, Folge 4).
Die Regeln fuer Kerne mit Domaenentypen -- Out-Ports ohne Tripel, Records ohne Zugriff auf den Graphen (ADR-8, ADR-45) -- gelten fuer sie nicht; ein Wechsel des Speichers traefe ihren Kern, nicht nur einen Adapter.
Der Kern darf die technologieneutralen kognio-rdf-Ports kennen, aber weder RDF4J noch Spring noch `arknet-mcp-support`.
Seine In-Ports tragen dennoch keine kognio-rdf-Typen, nur Strings, Records und Kernel-Typen: der treibende MCP-Adapter der Komponente sieht nur `..application.port.in..` und keine RDF-Technologie (`DependencyRulesTest` Regel 4).
Die Out-Ports (`ResourceRepository`, `ResourceBatch`) sprechen dagegen Tripel.
Kein Konstruktor eines Domaenentyps prueft die Invarianten einer ueber sie geschriebenen Ressource; was sich nicht als Shape oder als Regel in Daten ausdruecken laesst, hat hier keinen Platz.
Ihr Produktivcode haengt zur Build-Zeit an keinem Modul eines Bounded Context, auch an keinem Ontologiemodul eines Kontexts (ADR-69, Folge 8): deren Ontologien und Shapes findet sie zur Laufzeit ueber den Index `META-INF/arknet/ontology.index`, den jedes Ontologiemodul ausliefert.
Im Test-Scope zieht der Adapter-Test allein die fuenf Ontologiemodule, kein Modul eines Kerns oder Adapters eines Kontexts.
Von den Klassen anderer Module duerfen sie nur die Composition Root und, als benannte Ausnahme, der Out-Adapter `report.adapter.resourceaccess` des Store-Berichts nennen (Regel 17), dieser allein ueber die Lesetypen aus `resource.application.port.in` (Regel 22: `ListResources`, `ResourceListing`, `ResourceReading`, `RenderedResource`, `RenderedField`, `RenderedValue`; der Schreibweg `SubmitDocument` samt `Submitter`, `SubmitResult`, `SubmittedChange` liegt im selben Paket und ist ihm verboten); auf Maven-Ebene haengen an ihren Modulen nur die Composition Root, `arknet-store-report-adapter-resource-access` (am `-core`) und, im Test-Scope, `arknet-architecture-tests`.

## Module

- `arknet-resource-access-core`: frameworkfrei; haengt am Shared Kernel, an `arknet-persistence-support` (allein fuer `ChildFragments`, die stabilen Fragment-Namen der Kinder, ADR-64) und an den kognio-rdf-Ports `rdf-terms`/`rdf-dataset`.
  `domain.ArkresVocabulary` haelt die IRIs des `arkres:`-Vokabulars als String-Konstanten: die Aktivitaeten `Activity`, `Create`, `Update`, `AddTo`, `RemoveFrom`, `UpdateIn`, `Delete`, ihre Properties `object`, `set`, `clear`, `field`, `value`, `position` und die Regeldaten `ResourceType`, `codePrefix`, `childKind`, `orderedBy` sowie die Statusregeln `initialStatus`, `Transition` (`TRANSITION_CLASS`), `transition`, `fromStatus`, `toStatus`, `condition`, `deletableIn` und die Vorher/Nachher-Regeln `FieldGroup` (`FIELD_GROUP_CLASS`), `fieldGroup`, `groupField`, `editableIn`, `immutable`, `Default` (`DEFAULT_CLASS`), `default`, `defaultField`, `defaultValue`, `today` sowie die Leseangabe `labelField`.
  Sie liegt im Core statt neben den `Ark*Vocabulary`-Klassen von `arknet-persistence-support`, weil jene die Namespaces der Kontexte spiegeln und diese die Sprache der Komponente selbst ist.
  Die Ontologie-Seite ist `arknet-ontology/src/main/resources/arknet-resource.ttl`.
  `domain.ResourceSchema` liest die Regeldaten aus den Shapes: Ressourcentypen mit Code-Praefix (an der Klasse), besessene Felder mit Kind-Art und Ordnungs-Property (an der Property-Shape, das Feld ist ihr `sh:path`).
  Eine Property-Shape mit `arkres:initialStatus` macht ihren `sh:path` zum Statusfeld jeder Klasse, auf die ihre Node-Shape zielt, samt Unterklassen (`statusField`); an derselben Property-Shape stehen die Uebergaenge (`arkres:transition` mit genau einem `fromStatus` und `toStatus` und beliebig vielen `condition`) und die loeschbaren Status (`deletableIn`).
  Eine Bedingung ist eine benannte Shape, die die Shapes deklarieren und die kein eigenes Ziel traegt; Uebergangs- oder Loeschdaten ohne `initialStatus`, ein Uebergang ohne genau einen Von- und Nach-Status, eine Bedingung, die das nicht erfuellt, ein Status der Regeldaten, den das `sh:in` des Statusfelds nicht erlaubt, und zwei Statusfelder, die eine Klasse erreicht (an ihr selbst oder ueber ihre Oberklassen, auch ueber zwei Oberklassen einer Klasse ohne eigenes Feld), brechen den Aufbau des Schemas ab; ein Knoten, der mit zwei unverwandten Klassen getypt ist und so zwei Statusfelder erreicht, wird beim Schreiben abgelehnt.
  An derselben Property-Shape des Statusfelds stehen die Feldgruppen (`arkres:fieldGroup` mit mindestens einem `groupField` und einem `editableIn`), an einem Uebergang seine Standardwerte (`arkres:default` mit genau einem `defaultField` und einem `defaultValue`, `arkres:today` fuer den Tag der Anwendung), an jeder Property-Shape `arkres:immutable true` (`immutableFields`) und `arkres:labelField true` (`labelField`: hoechstens ein Pfad je Klasse samt Oberklassen, derselbe Pfad an mehreren Shapes zaehlt einmal, ein Typ ohne Textfeld hat keinen; eine Leseangabe, die kein Schreibpfad auswertet).
  Gruppe oder Standardwert ohne Statusfeld, ein Gruppen- oder Standardwertfeld, das die Shapes der Klasse des Statusfelds nicht geben, ein Feld in zwei Gruppen, das Statusfeld in einer Gruppe, ein `editableIn` ausserhalb des `sh:in`, ein `immutable` ungleich dem Boolean `true` oder an einem besessenen oder einem Statusfeld, ein `labelField` ungleich dem Boolean `true`, an einem besessenen Feld oder zwei verschiedene Pfade, die eine Klasse erreicht, ein Standardwert in ein besessenes, unveraenderliches oder das Statusfeld und ein Standardwert ausserhalb von `sh:datatype` oder `sh:in` seines Felds (`arkres:today` ist ein `xsd:date` und in keiner `sh:in`-Liste) brechen den Aufbau des Schemas ab.
  Ueber Shapes und Modell-Ontologien zusammen beantwortet es ausserdem, welche Felder eine Klasse hat (`fields`, dieselben, die `describe` listet), welche ihrer Felder mehrsprachig sind (`multilingualFields`), welche Properties auf sie zeigen (`edgesTo`) und ob sie eine Klasse von Ressourcen ist, ein Ressourcentyp oder eine Oberklasse eines solchen (`isResourceClass`).
  Ein besessenes Feld, das fuer seine Kinder nicht genau eine `sh:class` nennt (keine oder mehr als eine), bricht den Aufbau des Schemas ab: erst die Klasse macht ein Kind zum Fokusknoten seiner Node-Shape, und die Engine typisiert jedes neue Kind mit ihr (ein anders getyptes Kind lehnt sie ab).
  `domain.SubmittedDocument` liest die Aktivitaeten eines geparsten Dokuments und lehnt ab, was ohne Store entscheidbar ist: jedes Tripel, das zu keiner Aktivitaet gehoert, einen Blank Node als Gegenstand zweier Creates, einen Zyklus aus Blank Nodes ausserhalb der neuen Ressourcen.
  `domain.HandleReferences` erkennt die Handles eines geparsten Dokuments (IRIs unter `HandleReferences.BASE`) und ersetzt sie durch die IRIs, die der Out-Port `HandleLookup` liefert.
  `application.SubmitService` implementiert den In-Port `SubmitDocument`; `DocumentApplication` baut je beruehrter Ressource den Slice nach dem Dokument und nennt die Writes auf dem Batch.
  `application.DescribeService` implementiert den In-Port `DescribeResourceType` (Records `ResourceCatalog`, `ResourceTypeSummary`, `ResourceTypeDescription`, `FieldDescription`, `StatusRules`, `ChangeExample`).
  `application.ReadService` implementiert die In-Ports `ReadResources` (einer oder mehrere Handles -> je ein `ResourceReading`: `Found` mit `RenderedResource`, `Deleted` oder `Unresolved`), `ResourceHistory` (`HistoryReading`), `ListResources` (`ResourceListing` mit `ListedResource`, kompakt bis `COMPACT_LIMIT`, voll bis `FULL_LIMIT`, Rest mit Fortsetzungs-Offset) und `FindText` (`TextSearchResult` mit `TextHit`, hoechstens `FindText.LIMIT`, Rest gezaehlt) ueber den Out-Port `ResourceReader`, dessen `Snapshot` alle Lesungen eines Aufrufs in einer Lesetransaktion buendelt und auch die Auflistung eines Typs (`typedWith`) und die Volltextsuche (`literalsContaining`) traegt.
  Ein Handle ist Code, volle IRI oder Praefixname ueber `PrefixBindings`; die Felder folgen der Reihenfolge von `describe` (`DescribeService.FIELD_ORDER`), besessene Kinder stehen geordnet an ihrem Feld (eines, das gerade weiter oben gerendert wird, als Referenz), jeder andere Knoten des Slice (Fragment oder Blank Node, den eine Kante ohne besessenes Feld erreicht) ohne Position an der Kante, die auf ihn zeigt, ein Kantenziel als Code und Label (Label-Feld `arkres:labelField`; ohne eines, oder bei zwei erreichten, Typ-Label und Handle), ein mehrsprachiges Feld in der Anzeigesprache mit Rueckfall-Markierung, Kanten mit `owl:SymmetricProperty`/`owl:inverseOf` der Ontologie zusammengefuehrt, die uebrigen eingehenden Kanten nach Property gruppiert vom Eigentuemer des Subjekts (bei einem Blank Node die Ressource, unter deren IRI er haengt), Aussagen ausserhalb der Shapes als weitere Aussagen.
  `application.TextFinder` und `Snippet` tragen die Suche: sie melden einen Treffer unter dem Handle der besitzenden Ressource (Code, bei einem Code mehrerer Ressourcen die IRI, ohne Code Praefixname oder IRI), den eines besessenen Kinds unter seinem Eigentuemer mit dem Feld, ueber das es erreicht wurde; ein Knoten ohne Eigentuemer, etwa ein Blank-Node-Waise, erscheint als gespeichert (`_:...`) und ist kein Handle, den `resource_get` annimmt.
  `domain.PrefixBindings` haelt die Praefixe der ausgelieferten Dateien mit ihren Namespaces; der Adapter liest sie aus den `@prefix`-Zeilen, im Code steht keiner.
- `arknet-resource-access-adapter-kogniordf`: Out-Adapter gegen den kognio-rdf-Store.
  `KognioRdfResourceRepositoryFactory` ist die einzige Klasse mit RDF4J: sie liest jeden `META-INF/arknet/ontology.index` auf dem Classpath, nimmt die dort genannten Dateien auf `-shapes.ttl` als Shapes und alle uebrigen ausser `arknet-resource.ttl` als Modell-Ontologien, laesst die per Dateiname genannten `project-shapes.ttl`, `arknet-project.ttl` und `arknet-provenance.ttl` weg (das System-Dataset schreibt die Komponente nicht), baut daraus ein Gate und den Funnel und liefert Schema und Turtle-Parser fuer den Kern.
  Die Dateien sind sortiert, Gate und Praefixe haengen also nicht an der Classpath-Reihenfolge; findet sie keine Shape-Datei, bricht sie ab.
  Sie baut ausserdem `DescribeService` (`describer`), dem sie zu den Modell-Ontologien `arknet-resource.ttl` gibt, und liest die Praefixe (`prefixes`) per Rio aus denselben Dateien: zuerst die Ontologien, ein Praefix oder Namespace, der schon gebunden ist, bleibt bei seiner ersten Lesart.
  `KognioRdfResourceRepositoryFactoryTest` gleicht die gefundenen Dateien gegen die `.ttl`-Dateien ab, die die Ontologiemodule auf dem Test-Classpath tatsaechlich ausliefern (gelesen aus Jar bzw. Verzeichnis neben dem Index, nicht aus dem Index).
  `KognioRdfResourceReader` setzt `ResourceReader` ueber `StoreReader#read` in einer Lesetransaktion je Aufruf um, `pointingAt`, `holding` (eingehende Kanten aufwaerts bis zur ersten IRI) und `typedWith` als `match` auf den Content-Graph derselben Transaktion, alles andere ueber die Transaktionsfassungen von `StoreReader`; die Factory baut daraus mit `reading` einen einzigen `ReadService`, der alle vier Lese-In-Ports traegt (ein `ResourceSchema` je Daemon-Start), und `handles` gibt ihrem `HandleResolver` keine Praefixe, weil `Prefixes.defaults()` die Kontext-Namespaces bindet.
  `KognioRdfResourceRepository` setzt `ResourceRepository` auf `VersionedWriteFunnel#writeAll` um und gibt Creator und Kommentar der `Authorship` als `EntryDetails` an jeden Historieneintrag des Batches, Publish wie Tombstone.
  `TransitionConditions` prueft fuer `ResourceBatch#violations` eine Uebergangsbedingung und meldet jede Verletzung einzeln, gerendert von `ShaclWriteGate#violations`: die Shapes des Gates ohne jede Zieldeklaration, die Bedingung mit dem Fokusknoten als einzigem Ziel, dieselben Axiome, Reasoning und Anzeigesprache wie das Gate.
  Fuer Tests mit eigenen Regeldaten nimmt `over` paketintern Shapes und Ontologien direkt statt aus den Indizes.
  `KognioRdfHandleLookup` (aus `handles`) setzt `HandleLookup` mit dem `HandleResolver` aus `arknet-persistence-support` um, demselben, den `impact_analysis` nutzt (fuer einen nackten Code dieselbe Regel, die auch `resource_get` anwendet); es laesst nur einen nackten Code durch und lehnt einen Handle mit `:`, `/` oder `#` ab, weil der Resolver Praefixnamen, IRIs und Blank-Node-Namen ungeprueft zurueckgaebe.
- `arknet-resource-access-adapter-mcp`: treibender Adapter mit den MCP-Werkzeugen; sieht vom Core nur `..application.port.in..` und keine RDF-Technologie, haengt an `arknet-mcp-support` fuer die Anker-Aufloesung.
  `ResourceAccessMcpTools` traegt `describe` und `submit` und rendert, was die In-Ports liefern.
  `submit` baut den `Submitter`: den Akteur aus dem Parameter `actor`, sonst aus dem Header `X-Arknet-Actor` (`ACTOR_HEADER`), den die Composition Root unter `ACTOR_KEY` in den Transport-Kontext legt, leer gilt als keiner; dazu `clientInfo` (Name und Version) aus dem Request-Kontext.
  Die Composition Root verdrahtet sie ohne Bedingung: `describe` und `submit` sind der einzige Schreibweg des Modells.
  `ResourceReadMcpTools` traegt `resource_get` (ein bis 50 Handles je Aufruf) und `resource_history` ueber `ReadResources`/`ResourceHistory`; `ReadingRenderer` macht daraus Text und nennt keinen Ressourcentyp.
  `ResourceListMcpTools` traegt `resource_list` ueber `ListResources` (`ListingRenderer`), `TextSearchMcpTools` traegt `text_search` ueber `FindText` (`TextSearchRenderer`, Ausgabe je Ressource gruppiert: Handle, Feld, Ausschnitt, am Ende eine `NOT SHOWN`-Zeile, wenn der Deckel schnitt).
  Diese Beans haengen an keiner Property: `resource_get`, `resource_history` und `text_search` ersetzen die gleichnamigen Werkzeuge, die jeder Daemon anbot, `resource_list` ist neu, und keines schreibt etwas. Dadurch baut jeder Daemon beim Start das `ResourceSchema`; ein Fehler in den Regeldaten stoppt ihn, nicht nur einen mit gesetzter Property.
  Die Bedingung gehoert an diese Bean, nicht ins Modul: ausser `arknet-app` traegt kein Modul eine Spring-Konfiguration.

## submit

Ein Dokument ist eine Tripelmenge ohne Reihenfolge und wird ganz oder gar nicht angewendet (ADR-59), in einem `writeAll`-Batch, mit je geaenderter Ressource einer Revision (ADR-66).
Die Engine baut zuerst alle Slices nach dem Dokument aus dem Stand davor, dann nennt sie die Writes; keine Aktivitaet sieht die Wirkung einer anderen.
Zwei Aktivitaeten auf demselben Feld einer Ressource, deren Ergebnis von ihrer Reihenfolge abhinge, lehnt sie ab; unabhaengig sind nur Sets verschiedener Sprachen und Listen-Aenderungen verschiedener Werte.
Eine neue Ressource steht im Dokument als Blank Node, die Engine vergibt IRI und, bei einem Typ mit Praefix, den naechsten freien Code ueber lebende und von geloeschten Ressourcen gehaltene Codes.
Ein besessenes Kind ist das Fragment `<Ressource>#<Art>-<Id>` und behaelt seinen Namen ueber jeden Write, der es behaelt; Positionen werden bei jedem Write auf das Feld lueckenlos ab 1 vergeben, die eines entfernten Kindes zaehlen im Stand vor dem Dokument.
UpdateIn aendert ein Kind an Ort und Stelle: es nennt Feld und Position im Stand vor dem Dokument und traegt `set`/`clear` mit derselben Semantik wie Update (ein Literal mit Sprachtag ersetzt nur seine Sprache); Name und Position des Kindes bleiben, seine Position schreibt es nicht.
Ein Feld ohne besessene Kinder, eine Position ohne Kind, zwei UpdateIn auf dasselbe Kind und ein UpdateIn auf ein Kind, das dasselbe Dokument entfernt, lehnt die Engine ab.
Ein Update nennt keinen erwarteten Stand: ein verlorener Commit laesst die Engine das ganze Dokument gegen den neuen Stand noch einmal anwenden, hoechstens `SubmitService.MAX_ATTEMPTS`-mal.
Ein Dokument darf jeden Praefix der ausgelieferten Dateien (`prefixes`) ohne `@prefix`-Zeile schreiben; die Engine stellt die Deklarationen in die erste Zeile des Dokuments, damit eine Zeilenangabe eines Parse-Fehlers die Zeile des Dokuments bleibt, und eine eigene Deklaration des Dokuments gewinnt.
Eine bestehende Ressource darf es ueber ihren Handle nennen, den Business-Code als relative IRI (`<REQ-12>`): Turtle kennt keinen nackten Namen, darum parst die Engine gegen die feste Basis `HandleReferences.BASE`, die nie gespeichert und nie gezeigt wird.
Die Handles loest sie vor dem Lesen der Aktivitaeten ausserhalb der Schreibtransaktion auf und lehnt das Dokument ab, wenn einer keine oder mehr als eine Ressource nennt, oder wenn ein Handle an der Stelle eines Felds steht; eine Ressource, die zwischen Aufloesung und Write geloescht wird, faengt der Write ab, weil der Verweis keinen Typ mehr findet.
Ein Dokument mit eigenem `@base` schreibt keine Handles.
Ein Dokument schreibt nur Felder: Create, Kind, Set (auch eines UpdateIn) und AddTo nennen nur Praedikate, die eine Property-Shape der Klasse des Knotens oder einer ihrer Oberklassen nennt (jede Schwere, wie in `describe`), dazu `rdf:type`; ein Kind gilt gegen seine Kind-Klasse, ein inline geschriebener Blank Node gegen die Klassen, mit denen er getypt ist.
Ein inline geschriebener Blank Node, der mit einer Klasse von Ressourcen getypt ist, wird abgelehnt: jede Ressource liegt unter einer eigenen IRI, nie als Blank Node im Slice einer anderen; sie entsteht mit eigenem Create, dessen Blank Node das Dokument als Wert nennen darf.
Ein Literal, das das Dokument in ein mehrsprachiges Feld schreibt (Property-Shape mit `sh:uniqueLang true`, an der Ressource wie an einem Kind; Create, Kind, Set, AddTo, inline geschriebener Wert), traegt ein Sprach-Tag, sonst wird das Dokument mit Feld und Ressource abgelehnt; ein gespeichertes Literal ohne Tag bleibt stehen und blockiert nichts (`ResourceSchema#multilingualFields`).
Die Shapes bleiben offen (kein `sh:closed`): geprueft wird das Dokument, nicht der gespeicherte Slice; ein gespeichertes Praedikat ausserhalb der Felder bleibt stehen, `clear` und RemoveFrom duerfen es entfernen.
Ein Delete wird abgelehnt, solange nach dem Dokument eine Kante auf die Ressource zeigt, eine gespeicherte oder eine, die dasselbe Dokument in eine angelegte oder geaenderte Ressource schreibt: ein Tripel einer anderen Ressource oder eines ihrer Kinder ueber eine Property, die eine Property-Shape per `sh:class` (auch in einem `sh:or`) oder die Ontologie per `rdfs:range` auf die Klasse der geloeschten Ressource oder eine Oberklasse richtet.
Eine gespeicherte Kante zaehlt nicht, wenn dasselbe Dokument ihren Halter loescht oder sie aus seinem Slice entfernt; das Gate faengt den Fall der gespeicherten Kante nicht selbst, weil es validiert, was geschrieben wird, und der Halter nicht geschrieben wird, und eine geschriebene Kante nur dann, wenn ihre Shape ein `sh:class` traegt.
Ein Typ, dessen Shapes ein Statusfeld auszeichnen, bewegt sich nur nach seinen Regeldaten; ein Typ ohne Statusfeld bleibt davon unberuehrt.
Ein Create ohne Status bekommt den Anfangsstatus, eines mit einem anderen wird abgelehnt.
Ein Update aendert den Status nur entlang eines deklarierten Uebergangs, vom einen Status vor dem Dokument auf genau einen danach; den Status, den die Ressource schon hat, erneut zu schreiben, ist keine Aenderung und prueft nichts, das Leeren des Status wird abgelehnt, und eine ohne Status gespeicherte Ressource nimmt zuerst den Anfangsstatus.
Die Bedingungen eines Uebergangs prueft die Engine nur an der geaenderten Ressource, im Stand nach dem Dokument zusammen mit den Slices, die sie dann erreicht (`ResourceBatch#violations`): nicht an einer nur referenzierten Ressource und nicht spaeter -- eine Bedingung, die nach dem Uebergang nicht mehr gilt, macht ihn nicht rueckgaengig; eine Bedingung an ein Kantenziel ist eine Shape, die der Kante per `sh:node` folgt.
Die Bedingungsdaten sind nur der vorwaerts erreichbare Abschluss (Slice plus transitiv ueber ausgehende Kanten erreichte Slices): eine Bedingung mit `sh:inversePath` oder SPARQL ueber eingehende Kanten sieht diese nicht und haelt dann womoeglich zu Unrecht.
Weil eine Bedingung kein eigenes Ziel traegt, prueft das Gate sie nie als Endzustandsregel.
Das Gate sieht nur den Stand nach dem Dokument; was ihn mit dem Stand davor vergleicht, prueft die Engine am Slice in der Schreibtransaktion.
Eine Feldgruppe ist in jedem Status, den sie nicht als `editableIn` nennt, gemessen am Status vor dem Dokument (ohne Status: Anfangsstatus), nur erweiterbar: ihre Felder behalten jeden Wert und nehmen nur Werte in einer Sprache auf, die keines der Gruppenfelder schon traegt (Vereinigung ueber die Gruppe); ein besessenes Feld der Gruppe behaelt jedes Kind samt Position und Werten, nimmt neue Kinder nur nach dem letzten auf, und ein behaltenes Kind nimmt nur Text in einer fuer dieses Kind neuen Sprache auf.
Ein Statuswechsel aus einem aenderbaren Status darf im selben Dokument die Gruppe noch aendern; ein Wechsel in einen aenderbaren Status gibt sie erst dem naechsten Dokument frei.
Ein unveraenderliches Feld der Ressource oder eines behaltenen Kinds behaelt genau die Werte, die das Anlegen schrieb; auch ein Wert in ein ohne Wert gespeichertes Feld ist eine Aenderung.
Ein genommener Uebergang schreibt seine Standardwerte in jedes Feld, das das Dokument fuer diese Ressource nicht nennt (Set, Clear, AddTo, RemoveFrom, UpdateIn), und ersetzt, was das Feld hielt; nach den Vorher/Nachher-Pruefungen, die nur die Wirkung des Dokuments betreffen, und vor den Bedingungen, die ihn sehen; ein anderer Uebergang in denselben Status schreibt nichts.
`arkres:today` ist der Tag aus der `Clock` von `SubmitService` in deren Zeitzone, je Lauf neu gelesen.
Ein Standardwert regelt nur, was sein Uebergang schreibt, nicht, wer das Feld danach aendern darf: gegen spaetere Aenderung schuetzt es erst eine Feldgruppe, die das Feld nur im Ausgangsstatus des Uebergangs freigibt (Muster fuer ein Entscheidungsdatum), bei Bedarf dazu eine Endzustands-Shape, die das Feld im Ausgangsstatus verbietet.
Ein `clear` des Felds im Dokument des Uebergangs gewinnt gegen den Standardwert und laesst das Feld leer; wer einen Wert verlangt, haengt eine Bedingung mit `sh:minCount 1` an den Uebergang, die die Standardwerte schon sieht.
Ein Delete in einem Status, den das Statusfeld nicht als loeschbar nennt, wird abgelehnt; nennt es keinen, ist jeder Status loeschbar, und eine ohne Status gespeicherte Ressource gilt dabei als im Anfangsstatus.
Aktivitaeten werden nicht als eigene Ressourcen gespeichert; die Spur ist der History-Eintrag der Bibliothek je geaenderter Ressource.
Ein `Submitter` darf einen Akteur per Business-Code nennen: die Engine loest ihn vor der Schreibtransaktion wie einen Handle im Projekt des Aufrufs auf und prueft in ihr, dass die genannte Ressource ueber die Ontologie eine Instanz von `prov:Agent` ist (W3C-Vokabular, kein Namespace eines Kontexts, ADR-69); der Actor erreicht das ueber `rdfs:subClassOf prov:Agent` in `arknet-actor.ttl`.
Der Akteur wird Creator jedes Historieneintrags des Dokuments, die Client-Software (`client: <Name> <Version>`) dessen Kommentar; ein Code ohne Akteur des Projekts -- unbekannt, aus einem anderen Projekt, ein Nicht-Agent oder zwischen Aufloesung und Write geloescht -- lehnt das Dokument ab, die Ablehnung nennt Code, Projekt und `resource_list` auf der speziellsten Klasse unter `prov:Agent`, die alle Agent-Ressourcentypen teilen (fuer arknet `arkact:Actor`).
Ohne Akteur wird das Dokument angewendet, die Eintraege tragen keinen Creator; die `submit`-Antwort sagt dazu nichts, `resource_history` zeigt je Eintrag den Creator als Code und Label oder `actor not given`.
Ein spaeter geloeschter Akteur bleibt Creator seiner Eintraege und erscheint dort mit seiner IRI. Beides ist Selbstauskunft und wird nicht verifiziert.
Jede Ablehnung nennt die volle IRI dessen, was sie betrifft, deklariert jeden Praefix, den ihr Text schreibt, und jeden Namespace, den sie nennt, als `@prefix`-Zeile und verweist auf `describe` (ADR-59, Folge 5); ein Dokument, das kein gueltiges Turtle ist, bekommt alle bekannten Praefixe.

Ein Gate prueft alle Ressourcentypen: die Shapes aller fuenf Dateien, die Modell-Ontologien als Axiome in den Daten, Subklassen-Reasoning an.
Ein Gate ueber alle Shapes kann einen referenzierten Nachbarn nicht nur mit seinem Typ in den Asserted Context setzen: der Typ allein aktivierte die Node-Shape des Nachbarn und scheiterte an dessen Pflichtfeldern.
Eine ADR mit Status Superseded verlangt ihre `supersededBy`-Kante (`ashapes:ADR-supersededNeedsSuccessor`); die Engine sieht die vollen Slices und prueft sie.
Die Engine setzt darum die Slices aller ueber Verweise erreichbaren Ressourcen nach dem Dokument in den Asserted Context, transitiv; ein Verweis auf eine Ressource, die es danach nicht gibt, findet keinen Typ und verletzt das `sh:class` seiner Shape.
Diese Nachbarn liest sie ueber den Batch in der Schreibtransaktion; `SubmitRealStoreConcurrencyTest` haelt fest, dass ein paralleler Loescher des Gelesenen die Engine ihren Commit kostet und der zweite Lauf den Verweis ablehnt.
Weil die Nachbarn mitvalidiert werden, blockiert eine gespeicherte Ressource, die ihre Shapes verletzt (etwa ein Altbegriff ohne Definition), jedes Dokument, das sie ueber einen Verweis erreicht, nicht nur Schreibvorgaenge an ihr selbst.

## Mehrsprachige Felder und Prosa

Was **in den Store**
geschrieben wird, ist fuer die zentralen benannten/beschreibenden Felder nativ
**mehrsprachig**: Glossarbegriffe (`prefLabel`/`definition`), die optionale
Projektbeschreibung (`project_add`/`project_update`), Requirement-`title`/
`description`/`rationale`/AcceptanceCriterion-`text`,
UseCase-`title`/`goal`/`scope`/`trigger`/`precondition`/`postcondition`/
Step-`text`/Extension-`text`, Constraint-`title`/`statement`, Role-`name`/
`description`, BoundedContext-`name`/`domainVision`, Actor-`name`/`description`
sowie die ADR-Felder `name`/`context`/`decision` samt Consequence- und
ConsideredOption-Texten tragen jeweils mehrere sprachgetaggte RDF-Literale je
Ressource. Ein `submit`-Dokument schreibt jedes Literal eines solchen Felds mit
Sprachtag (ohne Tag lehnt die Engine es ab), und ein gesetztes getaggtes Literal
ersetzt nur seine Sprache; beim Lesen loest die `DisplayLocale`-Fallback-Kette
auf. Ausgenommen von der Uebersetzung
ist das `prefLabel` eines Glossarbegriffs: es traegt unter jedem Sprachtag
dasselbe Wort, uebersetzt wird allein die Definition -- zwei Woerter fuer
denselben Begriff heben auf, wozu ein Glossar da ist. Die Shape
`ulshapes:Term-prefLabel-oneWord` erzwingt das; eine Umbenennung schreibt
das neue Wort unter jedem vorhandenen Sprachtag. Arknets **eigenes**
Modell in diesem Store -- Glossar, Requirements, Constraints, Use Cases und
die eigenen ADRs -- wird in **beiden** Sprachen gefuehrt, Deutsch und Englisch
gleichrangig: eine inhaltliche Aenderung an einem mehrsprachigen Feld ist erst
vollstaendig, wenn beide Sprachen sie tragen. Das ist eine Projektregel fuer
diesen Bestand, keine Werkzeugregel -- andere Projekte im selben Store duerfen
einsprachig bleiben. Die Werkzeugseite dieses Umstands ist ein Signal, kein
Zwang und sitzt allein an `project_update`: es haengt an seine Antwort, welche der
vom Projekt gefuehrten Sprachen (`arkprj:maintainedLanguage`) die geschriebene
Projektbeschreibung noch traegt, ohne dass dieser Aufruf sie geschrieben haette
-- also moeglicherweise veraltet ist (`StaleTranslationHint` + `FieldLanguageLookup`
in arknet-mcp-support, im Composition Root ueber den generischen Store-Lesepfad
bedient); `submit` meldet keinen solchen Hinweis. Der Mechanismus blockt
nie und behauptet keinen Stand je Sprachvariante -- die Versionierung fuehrt
Drafts und Versionen je Ressource, nicht je Literal. Das Gegenstueck dazu ist
`store_check LANGUAGE`: dort fehlt eine Sprache ganz, beim Hinweis ist sie da, aber
alt. Quer dazu akzeptiert **jedes**
Prosa-Feld ein enges Markdown-Subset (`**fett**`, `*kursiv*`, `` `code` ``,
`- `-Listen, Absaetze an Leerzeilen); Links, Ueberschriften, Tabellen und HTML
bleiben bewusst Text, weil ein handgeschriebener Link den modellvalidierten
Bezug (`usesTerm` & Co.) und damit die Luecken-Erkennung umginge. Das
Store-Literal bleibt roh -- geparst wird beim Lesen (`ProseMarkdown` in
`arknet-store-report-core`), nicht beim Schreiben.

## describe

`describe` liest einen Ressourcentyp allein aus Shapes und Ontologie (ADR-59, ADR-69).
Die Beschreibung deklariert jeden Praefix, den einer ihrer Texte schreibt, das Beispiel zusaetzlich seine eigenen.
Die Felder eines Typs sind die Property-Shapes aller Node-Shapes, die den Typ oder eine seiner Oberklassen (`rdfs:subClassOf` der Ontologie) als `sh:targetClass` nennen; mehrere Shapes auf einem Pfad verschmelzen zu einem Feld.
Pflicht ist ein Feld mit `sh:minCount` in einer Shape der Schwere Violation, empfohlen eines mit `sh:minCount` nur unter `sh:Warning`; `sh:maxCount` zaehlt nur aus Violation-Shapes.
Die Art eines Felds folgt aus den Shapes: besessen (Regeldaten `arkres:childKind`), Auswahl (`sh:in`), Kante (`sh:class`, `sh:or` ueber Klassen, `sh:nodeKind sh:IRI`), Text (`sh:uniqueLang` oder `rdf:langString`), sonst Wert.
`dcterms:identifier` eines Typs mit Code-Praefix gilt als von der Engine vergeben; ein Feld mit `arkres:immutable` traegt die Angabe, dass es behaelt, was das Anlegen schrieb.
Die Statusregeln eines Typs (`StatusRules`) liest `describe` aus demselben `ResourceSchema`, das `submit` anwendet: Statusfeld und Anfangsstatus, die Uebergaenge mit ihren Bedingungen (je benannte Shape mit den `sh:message` der Shape und ihrer Property- und SPARQL-Constraints, in der Anzeigesprache) und Standardwerten, die loeschbaren Status (keiner genannt: jeder) und die Feldgruppen mit ihren aenderbaren Status; ein Typ ohne Statusfeld hat keine.
Labels und Kommentare kommen aus der Ontologie, Regelsaetze aus `sh:message` der Shapes, jeweils in der Anzeigesprache ueber die `DisplayLocale`-Kette; das MCP-Werkzeug nimmt ohne `displayLocale` die Standardsprache des Projekts.
Ohne Typ liefert `describe` alle Ressourcentypen, das Aktivitaetsvokabular aus `arknet-resource.ttl` (ohne die Regeldaten) und die Praefix-Deklarationen.
Das Beispiel eines Typs legt eine Ressource mit allen Pflichtfeldern und je einem Kind in jedem besessenen Feld an, ein Pflicht-Statusfeld mit seinem Anfangsstatus statt dem ersten erlaubten Wert; eine Pflichtkante auf einen Ressourcentyp bekommt eine eigene Ressource im selben Dokument, damit das Beispiel gegen ein leeres Projekt laeuft.
Dazu kommen Aenderungsbeispiele, die dessen Ressource ueber den Platzhalter `ChangeExample.PLACEHOLDER` nennen und in ihrer Reihenfolge nach dem Beispiel laufen, sobald er durch Code oder IRI ersetzt ist, die `submit` fuer sie geliefert hat: ein Update setzt das erste Textfeld, sonst den ersten Wert oder die erste Auswahl ausser dem Statusfeld; ein Typ mit besessenen Kindern bekommt ein AddTo eines zweiten Kinds in sein erstes besessenes Feld, ein UpdateIn des ersten Kinds auf dessen erstes Textfeld (wenn es eines hat) und ein RemoveFrom des ersten; zuletzt ein Delete.
Ein fester Code wie `FR-1` traefe in einem nicht leeren Projekt eine fremde Ressource; unersetzt ist der Platzhalter ein Handle ohne Ressource, das Dokument wird abgelehnt.
`DescribeRealStoreTest` reicht das Beispiel jedes Typs und danach seine Aenderungsbeispiele gegen einen echten Store ein.

## Pruefung

Der Compiler sieht die Grenze eines Bounded Context fuer diese Komponente nicht; sie liegt in Namespace und Shapes und wird in `arknet-architecture-tests` geprueft (ADR-69, Folge 3).
`DependencyRulesTest` Regel 16 bis 19: keine Klasse nennt einen Typ eines Kontexts oder eines Vokabularmoduls (eine `Ark*Vocabulary`-Klasse faengt Regel 16 nur bei nicht-konstanter Nutzung, ihre String-Konstanten setzt javac ein); ausser ihr selbst nennt nur die Composition Root sie; ihr Core bleibt frei von RDF4J, Spring und `arknet-mcp-support`; keine Klasse ruft `Prefixes.defaults()` oder `StoreResource#label/status/priority`, die Kontext-Wissen aus `arknet-persistence-support` hereintruegen.
`ResourceAccessNamesNoModelNamespaceTest` durchsucht die Class-Files der drei Module nach jedem Namespace, den eine ausgelieferte Ontologie- oder Shape-Datei unter `https://w3id.org/arknet/` bindet, ausser `arkres:` -- ArchUnit sieht String-Konstanten nicht, auch keine eingesetzten `Ark*Vocabulary`-Konstanten; erst dieser Scan haelt sie fern.
`ResourceVocabularyMatchesOntologyTest` gleicht `ArkresVocabulary` beidseitig gegen `arknet-resource.ttl` ab.
Welche Regel als Shape, als Regeldatum, als Garantie der Engine oder als festgehaltene Ausnahme gilt, fuehrt `docs/rules-inventory.md` samt dem Test, der sie festhaelt; `RulesInventoryNamesShippedShapesTest` prueft jede dort genannte Shape gegen die ausgelieferten Dateien.
Die Regeltests je Kontext (`ProductRequirementsRulesRealStoreTest`, `DomainModellingRulesRealStoreTest`, `ArchitectureDecisionsRulesRealStoreTest`, `ActorRulesRealStoreTest`) reichen je Regel ein Dokument, das sie bricht, gegen einen echten Store ein und pruefen, dass `submit` ablehnt, die Regel nennt und den Store unveraendert laesst; die Statusregeln haelt `StatusTransitionsRealStoreTest` fest, die Vorher/Nachher-Regeln `BeforeAfterRulesRealStoreTest`.
Dort stehen auch die festgehaltenen Ausnahmen aus Abschnitt 6 von `docs/rules-inventory.md` (`X-3-repoint`, der Actor, der die Actor-Shapes bricht) und die Ablehnungen, in denen `submit` strenger ist als ein Kern es war (`already holds` beim AddTo eines schon gehaltenen Werts, die Gegenrichtung von `skos:related`).
Der offene Fund `F-bc-1` (dasselbe Tripel zweimal verknuepft ergibt zwei Beziehungen) steht in `SubmitLostUpdateRealStoreConcurrencyTest`.
`Document` (Testklasse im Paket `..adapter.kogniordf`) baut ein `submit`-Dokument aus Java heraus; es nutzen `SubmitRace` und die `Submit*RealStoreConcurrencyTest`.
Die Garantien der Engine, fuer die es keine Shape gibt (Code und IRI vergibt der Store, der Typ bleibt, keine Ressource inline, Positionen nummeriert die Engine), haelt `EngineGuaranteesRealStoreTest` fest, die Kanten- und Pflichtfeld-Shapes aller vier Kontexte `EdgeAndRequiredFieldRulesRealStoreTest`.

Die Verschraenkungen zweier Schreiber haelt `submit` in eigenen Tests fest: ein Schreiber pausiert hinter einem gewaehlten Read in seiner Schreibtransaktion (`PausingBatch`), bis der andere committet hat (`SubmitRace`); geprueft wird die Invariante, kein Graphvergleich.

Die Tests je Invariante:

| Invariante | Test |
|---|---|
| verschiedene Codes | `SubmitCodeAssignmentRealStoreConcurrencyTest#twoCreatesRacingForTheNextCodeGetDistinctCodes` (je Typ ein Fall) |
| kein verlorenes Update | `SubmitLostUpdateRealStoreConcurrencyTest#anActorNameAndDescriptionUpdatedByTwoRacersKeepBoth` |
| keine Sprache verloren | `SubmitLostUpdateRealStoreConcurrencyTest#aGermanNameAndAnEnglishDescriptionWrittenByTwoRacersLoseNoLanguage` |
| kein verlorenes Update | `SubmitLostUpdateRealStoreConcurrencyTest#aRoleNameAndDescriptionUpdatedByTwoRacersKeepBoth` |
| kein verlorenes Update | `SubmitLostUpdateRealStoreConcurrencyTest#aUseCaseTitleAndGoalUpdatedByTwoRacersKeepBoth` |
| beide Kanten bleiben | `SubmitLostUpdateRealStoreConcurrencyTest#twoTermsLinkedToABoundedContextByTwoRacersKeepBothEdges` |
| beide Felder bleiben | `SubmitLostUpdateRealStoreConcurrencyTest#aBoundedContextNameAndDomainVisionUpdatedByTwoRacersKeepBoth` |
| eine Beziehung je Tripel | Abweichung F-bc-1: `SubmitLostUpdateRealStoreConcurrencyTest#theSameTripleLinkedByTwoRacersLeavesTwoRelationshipsFindingFbc1` haelt zwei Beziehungen fest und kippt mit der Shape |
| veraltete Uebersetzung abgelehnt | `SubmitTermRealStoreConcurrencyTest#aTranslationOfAWordRenamedMeanwhileIsRejectedOnTheSecondRun` (`Term-prefLabel-oneWord`) |
| ein Schreiber abgelehnt (Write-Skew) | `SubmitTermRealStoreConcurrencyTest#twoRacersClosingATwoTermCycleLeaveTheSecondRejected` (`Term-broader-noCycle`) |
| keine haengende Kante | `SubmitRealStoreConcurrencyTest#anEdgeCommittedAfterTheDeleteReadTheEdgesKeepsTheResource` |
| keine haengende Kante | `SubmitRealStoreConcurrencyTest#aNeighbourDeletedAfterTheEngineReadItIsNotReferencedByTheCommit` |
