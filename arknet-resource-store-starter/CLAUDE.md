# arknet-resource-store-starter

Spring-Boot-Auto-Configuration ausserhalb jedes Bounded Context: verdrahtet den generischen Ressourcenzugriff (ADR-69) ueber einen geteilten `DatasetLifecycle`, ohne Projekt-Registry, ohne MCP und ohne Modellanalyse (ADR-73).
Wer den Starter zieht, schreibt und liest Ressourcen direkt aus Java, ueber die In-Ports von `arknet-resource-access-core`; welche Ressourcentypen es gibt, entscheiden die Ontologie-Module auf dem Classpath.
Die `ProjectId` jedes Aufrufs waehlt und verwaltet die Anwendung selbst: eine unbekannte wird nicht abgelehnt, sondern legt ein neues, leeres Dataset an.
Projekt-Registry und MCP-Tools setzt `arknet-resource-store-project-starter` darauf auf.
Nicht deploybar, keine Anwendungslogik.
Klassendetails stehen im Javadoc von `ResourceStoreAutoConfiguration`.

## Grenzen

- Weder Projekt-Registry noch MCP-Support, MCP-Adapter oder Spring AI, weder im POM noch im Code (ArchUnit-Regel 26); `ResourceStoreAutoConfigurationTest` bootet das Modul ohne sie auf dem Classpath.
- Kein Modul der Modellanalyse (Regel 25), kein RDF4J (Regel 5).
- Regel 26 gilt fuer `de.hauschel.arknet.resourcestore` samt Unterpackages, ausser `de.hauschel.arknet.resourcestore.project`: das gehoert dem Modul darueber.
- Registriert ueber `META-INF/spring/org.springframework.boot.autoconfigure.AutoConfiguration.imports`.

## Konfiguration

`arknet.rdf.storage` ist Pflicht und hat keinen Default: ohne den Wert bricht der Start mit einer Meldung ab, die die Property nennt.
Ein Default liesse zwei Anwendungen unbemerkt in denselben Store schreiben.
Erklaert die Anwendung einen eigenen `DatasetLifecycle`, wird die Property nicht gelesen.

## Defaults, die eine Anwendung ersetzt

Drei Beans treten per `@ConditionalOnMissingBean` zurueck, sobald die Anwendung einen eigenen Bean desselben Typs erklaert:

- `DatasetLifecycle`: die Speicheroeffnung, auch fuer das Modul darueber die einzige Stelle, die einen Store oeffnet; der Default ist der blanke persistente Store ohne Sperre ueber den Speicherort, Schema-Migration und Schema-Waechter -- diese drei bringt arknet-app (`StoreStartup`).
- `ResourceIdFactory`: der Default vergibt UUIDs.
- `DisplayLocale`: der Default liest `arknet.locale.requested` und `arknet.locale.default`, beide mit Default Englisch.
