# resource-engine-starter

Spring-Boot-Auto-Configuration ausserhalb jedes Bounded Context: verdrahtet den generischen Ressourcenzugriff (ADR-69) ueber einen geteilten `DatasetLifecycle`, ohne Aufbereitung, ohne Dataset-Registry, ohne MCP und ohne Modellanalyse (ADR-73, ADR-83).
Wer den Starter zieht, schreibt und liest Ressourcen direkt aus Java, ueber die In-Ports von `resource-engine-access-api`, gelesen als RDF; welche Ressourcentypen es gibt, entscheiden die Ontologie-Module auf dem Classpath.
Den `DatasetKey` jedes Aufrufs waehlt und verwaltet die Anwendung selbst: ein unbekannter wird nicht abgelehnt, sondern legt ein neues, leeres Dataset an.
Die lesbare Aufbereitung setzt `resource-engine-rendering-starter` darauf auf, Dataset-Registry und MCP-Tools `resource-engine-dataset-starter`.
Nicht deploybar, keine Anwendungslogik.
Klassendetails stehen im Javadoc von `ResourceStoreAutoConfiguration`.

## Grenzen

- Kein Modul der Aufbereitung, auch nicht im Test (Regel 30, `RenderingIsALayerOfItsOwnTest`).
- Weder Dataset-Registry noch MCP-Support, MCP-Adapter oder Spring AI, weder im POM noch im Code (ArchUnit-Regel 26); `ResourceStoreAutoConfigurationTest` bootet das Modul ohne sie auf dem Classpath.
- Kein Modul der Modellanalyse (Regel 25), kein RDF4J (Regel 1), keine Klasse eines Speicher-Backends (Regel 27).
- Regel 26 gilt fuer `io.kogn.resourceengine.starter` samt Unterpackages, ausser `io.kogn.resourceengine.starter.dataset`: das gehoert dem obersten Starter.
- Registriert ueber `META-INF/spring/org.springframework.boot.autoconfigure.AutoConfiguration.imports`.

## Speicher-Backend

Der Starter bringt kein Speicher-Backend mit (ADR-75): die Anwendung nimmt genau eines selbst in ihre Abhaengigkeiten auf, im Scope `runtime`, etwa `resource-engine-backend-rdf4j`; in der POM des Starters steht es nur im Test-Scope, gehalten von `StartersBringNoStorageBackendTest`.
Gearbeitet wird allein gegen dessen fuenf Ports `StorageBackend`, `TurtlePrefixes`, `ShaclValidation`, `GraphImport` und `GraphExport`.
`ExactlyOneStorageBackend` bricht den Start ab, wenn einer der Ports keinen oder mehr als einen Bean hat, mit einer Meldung, die sagt, was zu tun ist.
Die Pruefung liest die Bean-Definitionen, bevor ein Bean entsteht, also vor jeder Speicheroeffnung, auch vor der einer Anwendung, die ihren Store selbst oeffnet.
Sie ist noetig, weil Spring bei zwei Beans still den waehlt, der wie der Parameter heisst oder `@Primary` traegt; `@Primary` loest den Konflikt darum auch hier nicht.
`ResourceStoreAutoConfigurationTest` prueft beide Faelle und startet die Verdrahtung ausserdem mit einem Ersatz je Port, ohne Backend.

## Konfiguration

`arknet.rdf.storage` ist Pflicht und hat keinen Default: ohne den Wert bricht der Start mit einer Meldung ab, die die Property nennt.
Ein Default liesse zwei Anwendungen unbemerkt in denselben Store schreiben.
Erklaert die Anwendung einen eigenen `DatasetLifecycle`, wird die Property nicht gelesen.

`arknet.iri.resource-base` (Basis der IRIs neuer Ressourcen, ADR-76) und `arknet.iri.graph-base` (Basis der Namen der internen Graphen) sind Pflicht ohne Default, die Ressourcenbasis auch dann, wenn die Anwendung eine eigene `ResourceIdFactory` stellt: an ihr erkennt der Lesepfad haengende Verweise.
Gueltig ist eine absolute https-IRI, die auf `/` endet und weder `#` noch `?` enthaelt; `#` scheidet aus, weil Teilressourcen Fragmente ihrer Eltern-IRI sind (ADR-64).
Fehlt eine Angabe oder ist sie ungueltig, bricht der Start mit einer Meldung ab, die Property und erwartete Form nennt (`IriSettings`).
Eine geaenderte Basis zieht keine Daten um: neue Ressourcen liegen dann unter einer anderen Basis als bestehende, und Graphen unter der alten Basis werden nicht mehr gelesen.

## Defaults, die eine Anwendung ersetzt

Drei Beans treten per `@ConditionalOnMissingBean` zurueck, sobald die Anwendung einen eigenen Bean desselben Typs erklaert:

- `DatasetLifecycle`: die Speicheroeffnung, auch fuer die Module darueber die einzige Stelle, die einen Store oeffnet; der Default ist der blanke persistente Store des eingebundenen Backends ohne Sperre ueber den Speicherort, Schema-Migration und Schema-Waechter -- diese drei bringt arknet-app (`StoreStartup`).
- `ResourceIdFactory`: der Default vergibt UUIDs unter `arknet.iri.resource-base`.
- `DisplayLocale`: der Default liest `arknet.locale.requested` und `arknet.locale.default`, beide mit Default Englisch.
