# arknet-resource-store-starter

Spring-Boot-Auto-Configuration ausserhalb jedes Bounded Context: verdrahtet den generischen Ressourcenzugriff (ADR-69) und die Projekt-Registry (BC-5) ueber einen geteilten `DatasetLifecycle`.
Wer den Starter zieht, bekommt einen Ressourcen-Store mit `describe`, `submit`, `resource_get`, `resource_history`, `resource_list`, `text_search` und den `project_*`-Werkzeugen; welche Ressourcentypen es gibt, entscheiden die Ontologie-Module auf dem Classpath.
Nicht deploybar, keine Anwendungslogik (ADR-70); hinter dem Schnitt -- ein Starter statt eines je Komponente -- steht kein ADR.
Klassendetails stehen im Javadoc von `ResourceStoreAutoConfiguration`.

## Grenzen

- Kein Modul der Modellanalyse, weder im POM noch im Code (ArchUnit-Regel 25); `ResourceStoreAutoConfigurationTest` bootet den Starter ohne sie auf dem Classpath.
- Neben der Composition Root das einzige Modul, das den generischen Ressourcenzugriff nennen darf (Regel 17); kein RDF4J (Regel 5).
- Registriert ueber `META-INF/spring/org.springframework.boot.autoconfigure.AutoConfiguration.imports`.

## Defaults, die eine Anwendung ersetzt

Vier Beans treten per `@ConditionalOnMissingBean` zurueck, sobald die Anwendung einen eigenen Bean desselben Typs erklaert:

- `DatasetLifecycle`: der Default ist der blanke persistente Store unter `arknet.rdf.storage`, ohne Speicher-Sperre, Schema-Migration und Schema-Waechter; diese drei bringt arknet-app (`StoreStartup`).
- `Prefixes`: der Default sind nur die generischen Bindungen; die Namespaces der Bounded Contexts registriert die Anwendung.
- `LabelPredicates`: der Default sind nur die generischen Praedikate; ein Label-Praedikat des eigenen Vokabulars registriert die Anwendung.
- `ExportMetadata`: der Default nennt Version `unknown`, keine Build-Zeit und keine Ontologie-Versionen.

`RegisteredAnchorProjectResolver` (der `ProjectResolver` ueber `ResolveProject`) und `StoreFieldLanguageLookup` (der `FieldLanguageLookup` hinter dem Uebersetzungs-Signal) liegen hier, weil nur Verdrahtung ausserhalb jedes BC Ressourcenzugriff und Projekt-Registry zusammen nennen darf.
Der Header-Name `X-Arknet-Project-Anchor` steht als `ResourceStoreAutoConfiguration.ANCHOR_HEADER` hier, weil die Fehlermeldung eines Aufrufs ohne Anker ihn nennt; der Transport der Anwendung liest ihn von hier.
