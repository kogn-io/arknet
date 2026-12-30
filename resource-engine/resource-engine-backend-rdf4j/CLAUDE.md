# resource-engine-backend-rdf4j

Speicher-Backend auf RDF4J (ADR-74): implementiert die technologieneutralen Ports, ueber die alles andere den Store oeffnet, sichert, prueft, Turtle liest und Graphen schreibt.
Der einzige Produktivcode, der RDF4J (`org.eclipse.rdf4j`) oder die RDF4J-Umsetzungen von kognio-rdf (`io.kogn.rdf.rdf4j`) nennt, gehalten von `DependencyRulesTest` Regel 1.
Gehoert zu keiner Komponente und keinem Bounded Context; Package `io.kogn.resourceengine.storebackend.rdf4j`.
Haengt an `resource-engine-persistence`, nie umgekehrt.

## Die fuenf Ports

| Port | Herkunft | Umsetzung |
|---|---|---|
| `StorageBackend` (Store oeffnen, Sicherung vor einer Migration) | `resource-engine-persistence` | `Rdf4jStorageBackend`, `StorageFolderBackup` |
| `TurtlePrefixes` (Praefixe eines Turtle-Dokuments) | `resource-engine-persistence` | `Rdf4jTurtlePrefixes` |
| `ShaclValidation` | kognio-rdf | `ShaclValidationRdf4j` |
| `GraphImport` | kognio-rdf | `GraphImportRdf4j` |
| `GraphExport` (bestimmt, in welchen Formaten eine Ressource lesbar ist) | kognio-rdf | `GraphExportRdf4j` |

Wer an einem dieser Ports arbeitet, bekommt ihn uebergeben; keine Produktivklasse ausserhalb nennt eine Klasse dieses Moduls (Regel 27).

## Einbinden

Eine Anwendung nimmt das Modul selbst in ihre Abhaengigkeiten auf, im Scope `runtime` (ADR-75); die Ressourcen-Store-Starter bringen kein Backend mit.
`Rdf4jStorageBackendAutoConfiguration` liefert je Port einen Bean, registriert ueber `META-INF/spring/org.springframework.boot.autoconfigure.AutoConfiguration.imports`.
Kein Bean traegt `@ConditionalOnMissingBean`: damit traete ein Backend neben einem zweiten still zurueck, Port fuer Port.
Die Bean-Namen tragen das Praefix `rdf4j`, damit eine gleichnamige Definition eines anderen Backends sie nicht ersetzt.
Fehlt das Backend oder sind es zwei, bricht `resource-engine-starter` den Start ab, bevor ein Store geoeffnet ist.
Das Modul oeffnet von sich aus keinen Store: wann geoeffnet wird, ob eine Sperre den Speicherort schuetzt und ob migriert wird, entscheidet der Aufrufer.

## Die Sicherung vor einer Migration

`StorageFolderBackup` setzt `MigrationBackup` als byte-genaue Kopie des Dataset-Verzeichnisses um: Dataset per `shutDown` schliessen (noch offen, also `STILL_LEASED`: keine Kopie), kopieren nach `<storage>/.arknet-backups/<Verzeichnisname>/<Zeitstempel UTC>/<Verzeichnisname>`, daneben `backup.txt` mit Dataset-ID, Dataset-Name (aus dem Identity-Graph des Datasets, sonst ein Hinweis), Daemon-Version, faelligen Schritten, Zeit und Rueckweg.
Geschrieben wird unter `<Zeitstempel>.incomplete` und erst am Ende umbenannt; `discardIncomplete` entfernt solche Reste beim naechsten Lauf, eine fertige Sicherung loescht nichts automatisch.
Der Ort liegt im Storage-Root, weil nur er sicher existiert, beschreibbar ist und einen Container ueberlebt (im Image `/data/rdf`); der Punkt im Namen liegt ausserhalb des Base64url-Alphabets, darum uebergeht die Bibliothek den Ordner beim Auflisten.
Den Verzeichnisnamen eines Datasets (Dataset-ID, UTF-8, Base64url ohne Padding) nennt der neutrale Port nicht; `directoryName` wiederholt die Kodierung der Bibliothek, `StorageFolderBackupTest` haelt beide gleich und prueft gegen einen echten `NativeStore`, dass die Kopie eines geschlossenen Datasets mit denselben Daten oeffnet.
Den ganzen Weg aus Oeffnen, Sichern und Migrieren prueft `StoreStartupTest` in `arknet-app`.
