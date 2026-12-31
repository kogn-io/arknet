# resource-engine-mcp-support

Technischer Support der treibenden MCP-Adapter und des Composition Root -- Package `io.kogn.resourceengine.mcpsupport`, acht Typen, reines JDK plus `resource-engine-kernel`.
Was hier liegt, nennt kein `*-core`; die Aufrufer sind ausschliesslich die `*-adapter-mcp`-Module und `arknet-app`.
Das ist die Abgrenzung zum Shared Kernel (ADR-56): dort nur Modellbegriffe, die mindestens zwei Kontexte tragen, hier die Mechanik, die keiner von ihnen braucht.
Die Kante zeigt in eine Richtung -- dieses Modul kennt den Kernel (`DatasetKey`, `LanguageTag`), der Kernel kennt dieses Modul nicht, und `arknet-architecture-tests` (`DependencyRulesTest`, Regeln 11/12) haelt beides fest.
Keine Abhaengigkeit auf `resource-engine-persistence`: nichts hier fasst einen Store an, alle Store-Zugriffe laufen ueber Ports, die der Composition Root bedient.

**Anker-Aufloesung.**
`DatasetResolver` (`String anchor -> ResolvedDataset`, Konstante `ANCHOR_KEY`) ist der Port, ueber den jeder `@McpTool`-Adapter pro Aufruf ermittelt, welches Dataset der Aufruf trifft.
`DatasetKey` ist **kein** Prozess-Singleton: ein Daemon bedient alle Datasets der Maschine, also traegt jeder Request seinen Anker mit.
Die Aufloesung ist ein Registry-Nachschlagen auf den ganzen, uninterpretierten Wert -- nichts wird abgeleitet, gekuerzt oder geraten.
Die Implementierung `RegisteredAnchorDatasetResolver` in `resource-engine-dataset-starter` adaptiert dafuer den `ResolveDataset`-In-Port der Dataset-Registry (`resource-engine-dataset`); die Modell-BCs sehen nur diesen neutralen Port und haengen nie an jenem BC.
Fehlender oder unbekannter Anker ist ein Fehler (`UnresolvedDatasetAnchorException`, damit die Uebersetzung der BC-eigenen `UnknownAnchorException` an der Portgrenze stattfindet) -- es gibt keinen Default, keinen Rueckfall auf ein Server-Arbeitsverzeichnis und bewusst auch keine `Optional`-Variante der Methode, die an der Aufrufstelle wieder zum Erfinden eines Fallbacks einladen wuerde.

`ResolvedDataset` ist das Ergebnis: Record `id: DatasetKey`, `defaultLanguage: String` (nullable), `maintainedLanguages: List<String>` (nie null, moeglicherweise leer) und `label: String` (nullable, gelesen ueber `displayName()` mit Rueckfall auf den Id-Wert).
Alle vier Werte kommen aus demselben Registry-Read, den jeder Tool-Aufruf ohnehin fuer das Routing macht -- ein eigener Lookup-Port je Frage haette je Aufruf einen zweiten Store-Read gekostet, fuer Antworten, die dieser eine schon hielt.
`defaultLanguage` bedient zwei Rollen: lesend waehlt es, welche Sprachvariante ein Lesepfad ohne explizite Anfrage bevorzugt zeigt; schreibend ist es der Fallback, auf den `LanguageTag#resolveWriteLanguage` ein weggelassenes `language`-Argument aufloest.
`maintainedLanguages` sagt etwas anderes: `defaultLanguage` ist ein **Rueckfall** (unter welcher Sprache ein Aufruf ohne eigene landet), `maintainedLanguages` eine **Zusage** (welche Sprachen das Dataset zu fuehren erklaert).
Erst die Zusage macht Unvollstaendigkeit definierbar -- ein Feld mit nur einer Sprache ist gegen einen Rueckfall nicht falsch, nur unvollstaendig.
Zwei nicht-kanonische Konstruktoren setzen `maintainedLanguages` auf leer bzw. `label` auf `null`, damit Aufrufstellen ohne Interesse daran unveraendert bleiben.

**Uebersetzungs-Signal.**
`StaleTranslationHint` beantwortet fuer `dataset_update` und `submit` die Frage "welche vom Dataset gefuehrte Sprache traegt dieses Feld noch, die dieser Aufruf nicht schreibt" -- ein Hinweisblock an der Antwort, nie eine Ablehnung.
Beide Wege fragen dieselbe Regel (`staleLanguages`).
Ein Hinweis entsteht nur, wenn alle vier Eingaben etwas sagen: der Aufruf schreibt eine Sprache, das Dataset fuehrt eine andere (`ResolvedDataset#maintainedLanguages`), das Feld trug die geschriebene Sprache schon vorher, und es traegt die andere tatsaechlich.
Traegt es die andere nicht, ist das eine **Luecke**, die `store_check LANGUAGE` meldet, und sie hier "veraltet" zu nennen waere dieselbe Aussage doppelt und einmal falsch.
Trug es die geschriebene Sprache vorher nicht, wird **uebersetzt**, nicht korrigiert: die vorhandene Variante ist die Quelle der Uebersetzung, nichts ist veraltet -- der zweite Aufruf des eigenen Zwei-Aufrufe-Workflows endet ohne Hinweis, und bei einer ADR ausserhalb `PROPOSED` ist genau dieser Write der einzige, den die Textfelder noch annehmen.
Diese dritte Bedingung ist nur am Zustand **vor** dem Write entscheidbar -- danach traegt das Feld die Sprache so oder so.
Darum fragt der In-Adapter von `dataset_update` den Hinweis vor dem Service-Aufruf ab und haengt ihn nach dessen Rueckkehr an: ein Store-Read mehr, wenn der Write scheitert, und ein Schnappschuss, den ein nebenlaeufiger Schreiber altern lassen kann -- beides traegt ein Hinweis.
`submit` braucht weder Lookup noch Momentaufnahme: `forDocument` bekommt je geschriebenem Feld (`WrittenField`) die geschriebenen, die im Text geaenderten und die vorher wie nachher getragenen Sprachen, die die Engine in der Schreibtransaktion gelesen hat, und rendert je Ressource eine Zeile.
Ein unveraendert wieder geschriebener Text ist dort keine Korrektur, bestaetigt aber seine Sprache; eine im Dokument entfernte Sprache gilt nicht als getragen.
Die Formulierung bleibt bewusst bei "dieser Aufruf hat sie nicht geschrieben": die Versionierung fuehrt Drafts und Versionen je Ressource, nie je Literal, also gibt es keinen Stand je Sprachvariante, an dem sich "aelter" belegen liesse.
Die Feldschluessel von `dataset_update` stehen in der privaten `MULTILINGUAL_FIELDS`-Liste seines Adapters, die `arknet-architecture-tests` (`StaleTranslationFieldsMatchShapesTest`) reflektiv gegen die `sh:uniqueLang`-Properties der ausgelieferten Shapes haelt.

`FieldLanguageLookup` ist der Port fuer das eine, was ein In-Adapter selbst nicht weiss -- welche Tags ein Feld schon traegt.
Er liegt hier und wird im obersten Ressourcen-Store-Starter ueber den generischen Store-Lesepfad implementiert (`StoreFieldLanguageLookup` in `resource-engine-dataset-starter`), dieselbe Richtung wie bei `DatasetResolver`: ein Port neben den Adaptern, eine Implementierung in der Verdrahtung ausserhalb jedes BC, konsumiert von jedem BC-In-Adapter, ohne eine einzige neue Modulkante.
Die Alternative -- je BC ein eigener Lookup-Port samt Out-Adapter-Methode -- waere siebenmal dieselbe Frage in sieben Kopien.
Feldschluessel sind Modell-Feldnamen, also die Local Names der dahinterliegenden Praedikate (`definition`, `title`, `goal`, ...), dasselbe Vokabular, unter dem `store_check` seine Sprachluecken meldet; ein Feld, dessen Werte auf einer besessenen Kind-Ressource liegen (Akzeptanzkriterium, Use-Case-Schritt, ADR-Konsequenz), wird unter der **Kante** gefuehrt, die es besitzt (`acceptanceCriterion`, `mainStep`, `consequence`), weil der Aufrufer solche Listen geschlossen schreibt.
Genau dieses Poolen ist die eine Stelle, an der die Vor-dem-Write-Momentaufnahme nicht traegt: ein Write laesst die Varianten anderer Sprachen eines **direkten** Literalfeldes stehen, aber derselbe `*_update` kann ein Kind anlegen und ein anderes entfernen, und mit dem entfernten faellt womoeglich der letzte Traeger einer Sprache weg, den die Momentaufnahme schon gezaehlt hat.
Aufgeloest wird das beim Aufrufer, nicht im Mechanismus: ein Tool meldet eine Kind-Kante nur dann als geschrieben, wenn derselbe Aufruf unter ihr nichts entfernt.
Die zweite Port-Methode `ofDatasetRegistration(String datasetLabel)` ist kein Sonderfall aus Bequemlichkeit: der Registry-Record eines Datasets liegt im reservierten Registry-Dataset, dessen Id `DatasetKey` per Konstruktion nicht halten darf.

**Schreibende Antworten.**
`WriteResponse` traegt die Formen, aus denen eine schreibende Antwort besteht: `withDataset` schliesst sie mit einer Leerzeile und `dataset: <name>`, `listFieldDiff` nennt, was ein im Ganzen ersetztes Listenfeld verloren und gewonnen hat.
Die Dataset-Zeile nutzen `submit` und die schreibenden `dataset_*`-Werkzeuge, den Diff allein `dataset_update`.

**Dateinamen.**
`FileNameSanitizer` macht aus einem vom Client bestimmten Wert (Dataset-Label, `DatasetKey`) ein dateisystemsicheres Pfadsegment; `uniqueSegment` haengt einen SHA-256-Auszug an, weil `sanitize` allein nicht injektiv ist. Genutzt von `dataset_export` (Dataset-Registry) und `store_overview` (`arknet-app`).

**Tool-Parameter-Texte.**
`ToolParameterDescriptions` traegt die kurzen `@McpToolParam`-Beschreibungstexte fuer `datasetAnchor`, `language` und `displayLocale` -- der querschnittliche Teil des Tool-Schemas jedes `*-adapter-mcp`-Moduls.
Sie sind bewusst kurz und sagen nur, *wann* ein Aufrufer den Parameter setzt; die ausfuehrliche Erklaerung (`datasetAnchor` als Override des `X-Arknet-Dataset-Anchor`-Headers, der Dataset-Default als Rueckfall von `language` und `displayLocale`) steht einmal in `arknet-app`s `spring.ai.mcp.server.instructions`, die volle `displayLocale`-Fallback-Kette am `DisplayLocale#select` des Kernels.
Der Grund fuer die eine Quelle ist Payload: Spring AI inlint jedes Parameter-Schema je Tool statt eines `$ref`, und die frueher je Adapter ausformulierte `datasetAnchor`-Beschreibung machte allein 19,7 % der `tools/list`-Antwort des Servers aus.
