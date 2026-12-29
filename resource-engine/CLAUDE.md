# resource-engine

Aggregator (`packaging=pom`), kein Bounded Context: buendelt die vier technischen Module zwischen den Kontexten.
Kein Modell-Term haengt an einem der vier Module, darum ist keines davon Shared Kernel oder Vokabular.
Er haelt `resource-engine-persistence` (Support der kognio-rdf-Adapter), `resource-engine-backend-rdf4j` (Speicher-Backend auf RDF4J, einziger Produktivcode mit RDF4J, von jeder Anwendung selbst eingebunden), `resource-engine-mcp-support` (Support der treibenden MCP-Adapter und des Composition Root) und `resource-engine-persistence-test` (Testseite von `resource-engine-persistence` und das Beispielvokabular fuer Tests des generischen Ressourcenzugriffs).
Kein eigenes `dependencyManagement`: die Root-POM fuehrt die Versionen aller vier Module bereits ueber ihre artifactIds.

Detail je Modul: `resource-engine-persistence/CLAUDE.md`, `resource-engine-backend-rdf4j/CLAUDE.md`, `resource-engine-mcp-support/CLAUDE.md`, `resource-engine-persistence-test/CLAUDE.md`.
