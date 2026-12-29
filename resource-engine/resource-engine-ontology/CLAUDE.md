# resource-engine-ontology

Das Vokabular `arkres:` des generischen Ressourcenzugriffs als Turtle, nur `.ttl`-Ressource, kein Java: `arknet-resource.ttl` beschreibt die Aktivitaeten von `submit` und die Regeldaten, die Shape-Dateien fuer den generischen Zugriff tragen.
Dateiname und Namespace-IRI sind veroeffentlichte Adressen: `https://w3id.org/arknet/resource` leitet auf genau diese Datei weiter, eine Aenderung an einem von beiden aendert die Weiterleitung mit.
`META-INF/resource-engine/ontology.index` nennt die Datei; `OntologyIndexListsEveryShippedFileTest` haelt ihn gegen den Modulinhalt fest.
Im Compile-Scope haengt allein `resource-engine-access-adapter-kogniordf` daran.
Die Java-Konstanten stehen in `ArkresVocabulary` (`resource-engine-access-core`), `ResourceVocabularyMatchesOntologyTest` gleicht beide Seiten ab.
