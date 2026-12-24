# arknet-support

Aggregator (`packaging=pom`), kein Bounded Context: buendelt die vier technischen Module zwischen den Kontexten.
Kein Modell-Term haengt an einem der vier Module, darum ist keines davon Shared Kernel oder Vokabular.
Er haelt `arknet-persistence-support` (Support der kognio-rdf-Adapter), `arknet-resource-store-backend-rdf4j` (Speicher-Backend auf RDF4J, einziger Produktivcode mit RDF4J, von jeder Anwendung selbst eingebunden), `arknet-mcp-support` (Support der treibenden MCP-Adapter und des Composition Root) und `arknet-persistence-test-support` (Testseite von `arknet-persistence-support` und das Beispielvokabular fuer Tests des generischen Ressourcenzugriffs).
Kein eigenes `dependencyManagement`: die Root-POM fuehrt die Versionen aller vier Module bereits ueber ihre artifactIds.

Detail je Modul: `arknet-persistence-support/CLAUDE.md`, `arknet-resource-store-backend-rdf4j/CLAUDE.md`, `arknet-mcp-support/CLAUDE.md`, `arknet-persistence-test-support/CLAUDE.md`.
