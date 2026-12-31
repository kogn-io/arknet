# resource-engine

Der generische Kern: schreibt und liest Ressourcen jeder Ontologie, fuehrt eine Dataset-Registry und bietet beides als MCP-Tools an.
Parent (`packaging=pom`), nur Aggregation, kein Code; GroupId und Package-Wurzel aller Module sind `io.kogn.resourceengine`, die Modulnamen beginnen mit `resource-engine-`.
arknet ist eine Anwendung darauf: `arknet-app` verdrahtet den Kern mit den Ontologien der Modellkontexte und der Modellanalyse.

## Grenze zu arknet

Kein Modul haengt an einem `arknet-*`-Modul, in keinem Scope, auch nicht im Test, und keine Datei ausser den POMs nennt ein Package von arknet.
`DependencyRulesTest` Regel 28 haelt das fuer die Klassen, `CoreDependsOnNoArknetModuleTest` fuer POMs, Quellen und Tests (beide in `arknet-architecture-tests`).
Die eine Verbindung ist der Parent dieses POMs, `arknet-parent`: von dort kommen Build-Einstellungen und verwaltete Versionen, keine Abhaengigkeit.
Welche Namensraeume der Kern nennen darf, haelt `CoreNamesNoModelNamespaceTest`: `arkres:` ueberall, `arkprj:` nur in der Dataset-Registry, `arknet:` und die Namensraeume der Modellkontexte nirgends.

Diese Namen des Kerns beginnen mit `arknet`, weil sie Vertrag gegenueber Betrieb, Clients oder gespeicherten Daten sind: die Properties `arknet.*`, die Header `X-Arknet-Dataset-Anchor` und `X-Arknet-Actor`, die Vokabular-IRIs unter `https://w3id.org/arknet/`, die Dateien `arknet-resource.ttl` und `arknet-project.ttl` (ihre Namen sind veroeffentlichte Adressen), die Dataset-Id `urn:arknet:system` und der Ordner `.arknet-backups`.
Kein Vertrag sind die Schluessel des MCP-Transport-Kontexts (`arknet.dataset.anchor`, `arknet.resource-access.actor`, `arknet.resource-access.user`) und das Wort arknet in Meldungstexten.

## Module

| Modul | Rolle |
|---|---|
| `resource-engine-kernel` | Shared Kernel (ADR-56) |
| `resource-engine-permission` | der Nutzer, in dessen Namen eine Anwendung aufruft (ADR-81) |
| `resource-engine-ontology` | das Vokabular `arkres:` des generischen Ressourcenzugriffs |
| `resource-engine-persistence` | technische Bibliothek der kognio-rdf-Adapter: SHACL-Gate, Schreibtrichter, Lesepfad, Migration |
| `resource-engine-persistence-test` | deren Testseite und das Beispielvokabular, nur im Test-Scope |
| `resource-engine-mcp-support` | technische Bibliothek der treibenden MCP-Adapter und des Composition Root |
| `resource-engine-backend-rdf4j` | Speicher-Backend, einziger Produktivcode mit RDF4J (ADR-74), von jeder Anwendung selbst eingebunden (ADR-75) |
| `resource-engine-access` | Komponente ausserhalb jedes Bounded Context (ADR-69): generischer Ressourcenzugriff |
| `resource-engine-dataset` | Bounded Context Dataset-Registry (BC-5, ADR-53) mit seiner einen Komponente |
| `resource-engine-starter` | Auto-Configuration des generischen Ressourcenzugriffs, gelesen als RDF (ADR-73) |
| `resource-engine-rendering-starter` | darauf die lesbare Aufbereitung (ADR-83) |
| `resource-engine-dataset-starter` | darauf Dataset-Registry und MCP-Tools (ADR-73) |

Das Package folgt dem Modulnamen, mit vier Ausnahmen: `resource` (`-access`), `mcpsupport` (`-mcp-support`), `storebackend.rdf4j` (`-backend-rdf4j`) und `persistence.testsupport` (`-persistence-test`); der Starter der Aufbereitung liegt in `starter.rendering`, der oberste in `starter.dataset`.
Kein eigenes `dependencyManagement`: die Versionen der geteilten Module fuehrt die Root-POM.
Detail je Modul in dessen `CLAUDE.md`.
