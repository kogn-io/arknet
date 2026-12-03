# arknet-shared-kernel

DDD Shared Kernel -- technologieneutrale, von mehreren Bausteinen geteilte Domain-Bausteine, bewusst winzig.
- `ProjectId` (siehe unten) sowie die opake Ressourcen-Identitaet `ResourceId` (sealed, `of(String)` wrapt eine bestehende `https://`-IRI und validiert im Konstruktor vollstaendig: `https://`-Prefix, keine Whitespace UND keine der IRIREF-verbotenen Zeichen `<>"{}|^\`\`+Steuerzeichen -- dieselbe Zeichenregel wie `SparqlTerms.isValidIriReference` in `arknet-persistence-support`, notwendig dupliziert, da der Kernel nicht am Support haengen darf).
- `ResourceIdFactory`-Port und `UuidResourceIdFactory` (mintet flach unter `https://w3id.org/arknet/id/<uuid>`, kein BC-/Typ-Segment -- der Typ lebt in `rdf:type`).
- `DisplayLocale` (Record `requested`/`systemDefault: Locale`, statische `DEFAULT`-Instanz, Methode `select(Collection<LocalizedLiteral>)`) und `LocalizedLiteral` (Record `value`/`languageTag`, technologieneutrale Projektion eines sprachgetaggten RDF-Literals): die Anzeige-Sprachauswahl fuer mehrsprachige Literale ueber eine vierstufige Fallback-Kette -- angefordertes Locale, System-Default, ungetaggtes Literal, deterministischer Fallback ueber eine stabile Sortierung (nie ein hartes `FILTER`, das eine Ressource ohne Label in der angeforderten Sprache stumm verschluckt).
  `DisplayLocale`/`LocalizedLiteral` liegen im Kernel, weil sie ein Wert pro Prozess sind, einmal im Composition Root konfiguriert und in die Module injiziert.
- `CodeAssignment` (`createRetryingOnCodeCollision`): die "naechsten Business-Code lesen-berechnen, `create()`, bei Kollision neu berechnen"-Schleife, generisch ueber Ressourcentyp und Kollisions-Exception; heute ruft sie der Out-Adapter von `arknet-project` (`PRJ`-Codes).
  Sie liegt im Kernel und nicht in `arknet-persistence-support`: persistence-support traegt `io.kogn.rdf`-Compile-Deps, die Kernel-Helfer bleiben reines JDK (ArchUnit Regel 3).
- `CodeCounter` und `LanguageTag` (unten).

`ProjectId` traegt die Invariante `RESERVED_SYSTEM_DATASET` (`urn:arknet:system`, das Dataset der
Projekt-Registry) und lehnt genau diesen Wert im Konstruktor ab. Die Konstante liegt hier und nicht
im `arknet-project-core`, obwohl dort der Lebenszyklus des Bezeichneten verwaltet wird: die
Module, die auf dieser Identitaet routen, duerfen nicht an `arknet-project` haengen,
waehrend der Kernel das eine Modul ist, an dem sie ohnehin haengen. Die Form des Werts ist
sonst unbeschraenkt (nur non-blank) -- neue Projekte minten eine UUID, aus der alten Slug-Ableitung
gewachsene Ids wie `arknet` bleiben gueltige opake Werte und werden nie migriert.

Der pure Helfer `LanguageTag` (`canonicalize(String)`) kanonisiert jeden von aussen kommenden `language`-Wert auf seine normalisierte BCP-47-Form (`"DE"` -> `"de"`), bevor ein
Out-Adapter ihn schreibt oder einen sprachscoped Delete-Filter damit baut -- der Grund liegt hier,
`language`-Wert (Term/Project) auf seine normalisierte BCP-47-Form (`"DE"` -> `"de"`), bevor ein
Out-Adapter ihn schreibt oder einen sprachscoped Delete-Filter damit baut -- der Grund liegt hier,
nicht in `Locale.forLanguageTag`: dessen eigenes Javadoc nennt es bewusst nachsichtig, es wirft nie
und laesst einen nicht parsbaren Rest fallen, sodass ein Tippfehler wie `"de_DE"` (Java-`Locale`s
eigene `toString()`-Konvention nutzt Unterstrich, BCP-47 Bindestrich) stillschweigend bis `"und"`
(unbestimmt) degradiert. `LanguageTag` nutzt stattdessen `Locale.Builder#setLanguageTag`, das exakt
auf diesem Fall wirft, und uebersetzt das in die eigene `InvalidLanguageTagException`, statt einen
`java.util`-Typ ueber die Port-Grenze lecken zu lassen. Liegt im Kernel, weil mehrere Module denselben Helfer brauchen (`arknet-project`, `arknet-persistence-support`, `arknet-mcp-support`, die Modellanalyse) und ein nicht
kanonisierter Tag sonst asymmetrisch zwischen Schreiben und dem zugehoerigen sprachscoped Delete
divergieren kann (zwei verschieden gecaste Literale fuer dieselbe Sprache statt einer Korrektur).

`LanguageTag#canonicalizeOrKeep` ist das lesende Gegenstueck: kognio-rdf 0.4.0 speichert jeden Sprach-Tag lower-case (`de-CH` -> `@de-ch`), also kanonisiert es einen aus dem Store gelesenen Tag zurueck (`de-ch` -> `de-CH`), wirft bei einem fehlerhaften Tag aber nicht und verwirft ihn auch nicht (er wuerde sonst ungetaggt aussehen), sondern reicht ihn unveraendert durch. Weil `Locale.Builder` auch veraltete Tags ersetzt (`iw` -> `he`), ist das mehr als eine Schreibweisen-Korrektur. `LocalizedLiteral` ruft es im Konstruktor auf, sodass jedes Literal im Domaenenmodell den kanonischen Tag traegt, egal ob es aus einem Aufruf oder aus dem Store stammt.


`LanguageTag#resolveWriteLanguage(String explicit, String projectDefaultLanguage)` ermittelt, unter welchem Tag ein Feld geschrieben wird: `explicit` (kanonisiert) gewinnt, sonst `projectDefaultLanguage` (kanonisiert), sonst wirft die Methode `MissingDefaultLanguageException` (ebenfalls im Kernel), statt still ein ungetaggtes Literal zu schreiben.
`LanguageTag#writtenLanguage(String explicit, String projectDefaultLanguage)` trifft dieselbe Entscheidung ohne Ablehnung: sie liefert `null`, wo jene `MissingDefaultLanguageException` wirft.
Der Unterschied ist die Zustaendigkeit: `resolveWriteLanguage` entscheidet, ob ein Schreiben stattfinden darf, `writtenLanguage` benennt nur, unter welchem Tag es landet.

`CodeCounter` (`runningNumber(codePrefix, code)`, `highestRunningNumber(codePrefix, codes, codeValue)`) ist die Lesehaelfte des Code-Zaehlers; ihn rufen die Modellanalyse, der Store-Bericht und der Resource-Access-Adapter.
Der Aufrufer uebergibt genau das Praefix-Literal, mit dem er auch praegt (`TERM-`, `UC`, `FR-`, `ACTOR-`), sodass Praegen und Zaehlen dieselbe Konstante lesen und der Helfer ohne Trennzeichen-Konvention auskommt.
Der Match ist **am Anfang verankert**: ein Code, der nicht mit dem Praefix beginnt, zaehlt nicht, und was auf das Praefix folgt, muss reine Ziffern sein (sonst 0); `FR-` trifft nie `NFR-3`.
Die Partition steckt damit im Code selbst, sodass der Zaehler nicht davon abhaengt, ob das Typ-Tripel einer Ressource lesbar ist.
Der Helfer ist reines JDK, weil er im Kernel liegt (ArchUnit Regel 3).

**Aufnahmeregel (ADR-56).**
Dies ist das einzige Modul, das die Kerne verschiedener Bausteine teilen, und es haelt Werte und ihre Regeln, sonst nichts.
Ein Begriff kommt nur hinein, wenn mindestens zwei Kontexte ihn tragen -- notwendig, nicht hinreichend: dass zwei ihn tragen, genuegt nicht, denn ein Begriff kann Sprache eines Kontexts bleiben, auch wenn ein anderer ihn ebenfalls fuehrt.
Die Aufnahme ist je Begriff eine Entscheidung, und weil eine Entscheidung je Begriff kein Praedikat ueber Class-Files ist, steht sie als Liste im Test: `DependencyRulesTest` (arknet-architecture-tests, Regel 12) zaehlt die zwoelf zugelassenen Typen namentlich auf, sodass ein neuer Typ im Kernel-Package den Test rot faerbt und nur gruen wird, wenn jemand seinen Namen dort eintraegt.
Regel 11 haelt die Gegenrichtung: kein `*-core` und kein Vokabularmodul haengt am Support-Modul der Werkzeugadapter.

Die Mechanik der Werkzeugadapter liegt nicht hier, sondern in `arknet-mcp-support` (ADR-56): Anker-Aufloesung (`ProjectResolver`/`ResolvedProject`/`UnresolvedProjectAnchorException`), das Uebersetzungs-Signal (`StaleTranslationHint`/`FieldLanguageLookup`), die Antwortformen der schreibenden Tools (`WriteResponse`) und die geteilten Tool-Parameter-Texte (`ToolParameterDescriptions`).
Kein Kern nennt einen dieser Typen; ihre Aufrufer sind die treibenden MCP-Adapter und der Composition Root.

`LocalizedLiteral` bleibt dagegen hier, obwohl es nur von Out-Adaptern und dem Support-Modul gelesen und geschrieben wird: `DisplayLocale#select(Collection<LocalizedLiteral>)` fuehrt den Kandidatentyp in seiner eigenen Signatur, und `DisplayLocale` ist ein Kernel-Begriff (jeder `*-core` nimmt es als Parameter seiner Out-Ports entgegen).
Ein Umzug nach `arknet-persistence-support` hiesse, dass der Kernel am Support haengt -- die Kante, die genau nicht existieren darf.
`LocalizedLiteral` ist der Wert, auf dem die Regel von `DisplayLocale` arbeitet, und teilt deshalb dessen Ort.
