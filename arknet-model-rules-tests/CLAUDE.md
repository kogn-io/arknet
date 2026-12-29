# arknet-model-rules-tests

Tests der Regeln in den ausgelieferten Ontologien und Shapes, gegen den generischen Ressourcenzugriff `resource-engine-access`.
Nur `src/test`, kein Produktivcode, von niemandem konsumiert.
Hierher gehoert ein Test, der die ausgelieferten Ontologien oder Shapes ueber den generischen Ressourcenzugriff prueft; ein Abgleich der Dateien ohne ihn gehoert nach `arknet-architecture-tests`.
Ein Test der Engine selbst, der mit dem Beispielvokabular auskommt, gehoert nach `resource-engine-access-adapter-kogniordf`.
`resource-engine-persistence-test` gehoert nicht in die POM: die Factory des Store-Adapters laedt jede Ontologie, die ein `META-INF/resource-engine/ontology.index` auf dem Classpath nennt, das Beispielvokabular kaeme also in das SHACL-Gate dieser Tests.
Die Tests liegen im Package des Store-Adapters (`io.kogn.resourceengine.resource.adapter.kogniordf`), weil sie package-private Methoden seiner Factory nutzen (`indexedFiles`, `shapes`).
`StoreReads` und `OnRdf4j` (die Factory auf dem RDF4J-Backend) sind Kopien der gleichnamigen Klassen aus den Tests des Store-Adapters; der Grund steht in ihrem Javadoc.
