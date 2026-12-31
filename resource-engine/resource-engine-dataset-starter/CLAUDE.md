# resource-engine-dataset-starter

Spring-Boot-Auto-Configuration ausserhalb jedes Bounded Context: setzt auf `resource-engine-starter` und `resource-engine-rendering-starter` auf und ergaenzt die Dataset-Registry (BC-5) und die MCP-Tools beider Komponenten, ohne Modellanalyse (ADR-73).
Wer den Starter zieht, bekommt `describe`, `submit`, `resource_get`, `resource_history`, `resource_list`, `text_search` und die `dataset_*`-Werkzeuge; den Transport, der den Anker je Aufruf liefert, bringt die Anwendung selbst mit.
Nicht deploybar, keine Anwendungslogik.
Klassendetails stehen im Javadoc von `ResourceStoreDatasetAutoConfiguration`.

## Grenzen

- Kein Modul der Modellanalyse, weder im POM (`CoreDependsOnNoArknetModuleTest`) noch im Code (ArchUnit-Regel 25); `ResourceStoreDatasetAutoConfigurationTest` bootet alle drei Starter und haelt die Werkzeugflaeche fest.
- Kein RDF4J (Regel 1) und kein Speicher-Backend (Regel 27); das bringt die Anwendung mit, die Basis prueft es.
- Das Modul oeffnet keinen Store: die Registry arbeitet auf dem `DatasetLifecycle` der Basis, eine dort ersetzte Speicheroeffnung gilt also auch hier.
- Registriert ueber `META-INF/spring/org.springframework.boot.autoconfigure.AutoConfiguration.imports`, geordnet nach den Auto-Configurations der beiden Starter darunter.

## Konfiguration

`arknet.export.dir`, der Zielordner von `dataset_export`, ist Pflicht und hat keinen Default: ohne den Wert bricht der Start mit einer Meldung ab, die die Property nennt.
`arknet.iri.registry-base` (Basis der IRIs von Datasets, Ankern und Exporten) und `arknet.iri.server-agent` (IRI, unter der ein Export die exportierende Software nennt) sind ebenso Pflicht, die zweite auch dann, wenn die Anwendung einen eigenen `ExportMetadata`-Bean stellt.
`arknet.rdf.storage`, `arknet.iri.resource-base` und `arknet.iri.graph-base` verlangt die Basis.
`arknet.export.host-dir` ist optional.

## Defaults, die eine Anwendung ersetzt

Neben den drei Defaults der Basis treten drei Beans per `@ConditionalOnMissingBean` zurueck, sobald die Anwendung einen eigenen Bean desselben Typs erklaert:

- `Prefixes`: der Default sind nur die generischen Bindungen; die Namespaces der Bounded Contexts registriert die Anwendung.
- `LabelPredicates`: der Default sind nur die generischen Praedikate; ein Label-Praedikat des eigenen Vokabulars registriert die Anwendung.
- `ExportMetadata`: der Default nennt Version `unknown`, keine Build-Zeit und keine Ontologie-Versionen.

`RegisteredAnchorDatasetResolver` (der `DatasetResolver` ueber `ResolveDataset`) und `StoreFieldLanguageLookup` (der `FieldLanguageLookup` hinter dem Uebersetzungs-Signal) liegen hier, weil nur Verdrahtung ausserhalb jedes BC Ressourcenzugriff und Dataset-Registry zusammen nennen darf.
Der Header-Name `X-Arknet-Dataset-Anchor` steht als `ResourceStoreDatasetAutoConfiguration.ANCHOR_HEADER` hier, weil die Fehlermeldung eines Aufrufs ohne Anker ihn nennt; der Transport der Anwendung liest ihn von hier.
