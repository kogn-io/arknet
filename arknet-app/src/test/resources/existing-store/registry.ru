# What v0.15.2 wrote to disk, as one SPARQL update. Never regenerate it from current code: it stands for the stores already out there.
INSERT DATA {
GRAPH <https://w3id.org/arknet/model/project-registry> {
  <https://w3id.org/arknet/project/92ddcf29-9408-4e6a-ae49-7a8de33ec0f0> a <https://w3id.org/arknet/project#Project>;
    <http://purl.org/dc/terms/identifier> "existing";
    <https://w3id.org/arknet/project#anchor> <https://w3id.org/arknet/anchor/e3da03e9500ee7fd0fd60af2b256eff6424e48f6528c55d796109f0c2a3c352b>,
      <https://w3id.org/arknet/anchor/6a53d425b803b2b6f7c1ff5b3bb6f8a72c0fce0a307abf46bf5db3c1d4289972>;
    <http://purl.org/dc/terms/description> "An existing store."@en;
    <https://w3id.org/arknet/project#defaultLanguage> "en";
    <https://w3id.org/arknet/project#maintainedLanguage> "en", "de" .

  <https://w3id.org/arknet/anchor/e3da03e9500ee7fd0fd60af2b256eff6424e48f6528c55d796109f0c2a3c352b>
    a <https://w3id.org/arknet/project#Anchor>;
    <https://w3id.org/arknet/project#anchorValue> "/home/test/existing";
    <https://w3id.org/arknet/project#anchorType> <https://w3id.org/arknet/project#PathAnchor> .

  <https://w3id.org/arknet/anchor/6a53d425b803b2b6f7c1ff5b3bb6f8a72c0fce0a307abf46bf5db3c1d4289972>
    a <https://w3id.org/arknet/project#Anchor>;
    <https://w3id.org/arknet/project#anchorValue> "/home/test/worktree";
    <https://w3id.org/arknet/project#anchorType> <https://w3id.org/arknet/project#PathAnchor> .
}
}
