# resource-engine-rendering-starter

Spring-Boot-Auto-Configuration ausserhalb jedes Bounded Context: setzt auf `resource-engine-starter` auf und ergaenzt die lesbare Aufbereitung des generischen Ressourcenzugriffs (ADR-73, ADR-83).
Wer den Starter zieht, liest Ressourcen aus Java zusaetzlich ueber die In-Ports von `resource-engine-access-rendering-api`: `ReadResources`, `ListResources`, `ResourceHistory` und `FindText`.
Eine Anwendung, die nur RDF braucht oder selbst aufbereitet, nimmt `resource-engine-starter` ohne ihn.
Nicht deploybar, keine Anwendungslogik.
Klassendetails stehen im Javadoc von `ResourceStoreRenderingAutoConfiguration`.

## Grenzen

- Ein Bean, `ReadService`, traegt alle vier In-Ports ueber `ReadStoredResources` und `ReadResourceTypes` der Basis; das Modul nennt weder Core noch Store-Adapter und oeffnet keinen Store.
- Weder Dataset-Registry noch MCP (ArchUnit-Regel 26), kein Modul der Modellanalyse (Regel 25), kein RDF4J (Regel 1), kein Speicher-Backend (Regel 27, `StartersBringNoStorageBackendTest`).
- `ResourceStoreRenderingAutoConfigurationTest` bootet das Modul mit der Basis und einem Backend und liest ueber die Aufbereitung.
- Registriert ueber `META-INF/spring/org.springframework.boot.autoconfigure.AutoConfiguration.imports`, geordnet nach der Auto-Configuration der Basis.

Eigene Konfiguration hat es nicht; die Pflichtangaben und die Anzeigesprache (`DisplayLocale`) kommen von der Basis.
