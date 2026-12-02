# arknet-store-report

Zweite Komponente des Bounded Context Modellanalyse (BC-6), rein lesend, besitzt keine Ressource.
Sie stellt das Modell eines Projekts dar: den Entwickler-Report (`/report`, `store-report.html`), die Spezifikation fuer Fachleser (`/specification`, `store-specification.html`) und den Text-Digest von `store_overview`.
Package `de.hauschel.arknet.report`; Modulverzeichnis == artifactId.

## Module

- `arknet-store-report-core`: frameworkfrei, haengt an `arknet-shared-kernel` und `arknet-persistence-support` (das typunabhaengige Lesemodell `StoreSnapshot`/`StoreResource`/`Triple`, `Prefixes` und die `Ark*Vocabulary`-Konstanten, aus denen Rohbereich und Digest gerendert werden -- dieselbe Praezedenz wie `arknet-model-evaluation-core`).
  - `report.domain`: das render-neutrale Praesentationsmodell -- `ModelSection`, `ModelCard`, `Block`, `Badge`, `BulletItem`, `FlowStep`, `Ref`, `RichText`, `Span`, `ProsePart`, `ReportSections` (die Abschnitte samt Lesefehlern, die beide HTML-Renderer zeichnen) -- sowie `ProseMarkdown` (das zugelassene Markdown-Subset der Prosa-Felder) und die geteilten Schluessel `SectionTitles` (Abschnittstitel) und `CardLabels` (Block-Labels), ueber die ein Renderer Abschnitte und Bloecke auswaehlt.
  - `report.application`: `HtmlReportRenderer`, `SpecificationRenderer` (mit den zweisprachigen festen Texten `SpecificationTexts`), `DigestRenderer` (mit `ResourceHandles`, der Drill-down-Regel fuer `resource_get`).
  - Ressourcen `report/specification.css` und `report/specification.js`, inline in die Spezifikation gesetzt.

Die Kartenquellen (`*Cards`, `ModelViews`, `Glossary`, `CodeReferences`, `UnmentionedTerms`), das Tool `store_overview` und die HTTP-Endpunkte liegen im Composition Root (`arknet-app`, `mcp/report/` und `mcp/store/`) und rufen den Kern.

## Grenzen

- Der Kern nennt kein Modul eines Modellkontexts (`req`/`ul`/`uc`/`bc`/`adr`/`prj`/`actor`, Vokabularmodule) -- Regel 13 in `arknet-architecture-tests` gilt fuer beide Komponenten von BC-6.
- Kein RDF4J/kognio-rdf (Regel 3), kein `arknet-mcp-support` (Regel 11), kein Spring und kein generischer Ressourcenzugriff (Regel 20) ausserhalb von `..adapter..`; nichts von der Schreibseite von `arknet-persistence-support` (Regel 14).
- Die Renderer sind reiner String-Bau; zwei treibende Wege (Tool und HTTP) brauchen dieselbe Ausgabe, darum liegen sie im Kern und nicht in einem Adapter.
