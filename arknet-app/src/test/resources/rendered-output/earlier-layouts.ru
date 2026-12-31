# Statements submit does not write but a store may hold: earlier layouts, blank nodes, data written past the tools.
# Applied on top of earlier-layouts.ttl. "zzz" words are what the searches of the test look for; each occurs once
# below a resource, because the children of one resource are found in the order of their names.
PREFIX rdf: <http://www.w3.org/1999/02/22-rdf-syntax-ns#>
PREFIX rdfs: <http://www.w3.org/2000/01/rdf-schema#>
PREFIX xsd: <http://www.w3.org/2001/XMLSchema#>
PREFIX dcterms: <http://purl.org/dc/terms/>
PREFIX skos: <http://www.w3.org/2004/02/skos/core#>
PREFIX arknet: <https://w3id.org/arknet/core#>
PREFIX arkreq: <https://w3id.org/arknet/requirements#>
PREFIX arkarch: <https://w3id.org/arknet/architecture#>
PREFIX arkddd: <https://w3id.org/arknet/ddd#>
PREFIX arkact: <https://w3id.org/arknet/actor#>
PREFIX id: <https://w3id.org/arknet/id/>
PREFIX old: <https://w3id.org/arknet/model/requirement/>
PREFIX ver: <https://w3id.org/kognio/rdf/versioning#>
PREFIX ex: <https://vocab.example.org/notes#>

INSERT DATA {
GRAPH <https://w3id.org/arknet/model/content> {
  # changed after its last publish
  id:fr-changed arkreq:rationale "Written past submit."@en .

  # an untagged title beside no other, statements outside the shapes, typed literals
  old:FR-7 a arkreq:FunctionalRequirement ;
    dcterms:identifier "FR-7" ;
    dcterms:title "Old login" ;
    arkreq:refinesTerm "kept as it is" ;
    ex:weight 3 ;
    ex:seenOn "2020-05-01"^^xsd:date ;
    ex:remark "Eine Bemerkung"@de , "A remark"@en ;
    ex:source <https://vocab.example.org/minutes/7> .

  # nothing but a type
  old:no-code a arkreq:FunctionalRequirement .

  # nothing but a code
  id:only-code dcterms:identifier "XX-1" .

  # an untagged label beside a tagged one
  id:term-mixed a skos:Concept ; dcterms:identifier "TERM-30" ;
    skos:prefLabel "Untagged" , "Gemischt"@de ; skos:definition "Untagged zzzmixed definition." .

  # a resource whose handle is a prefixed name
  <http://purl.org/dc/terms/LooseRule> a arkreq:BusinessConstraint ; dcterms:title "Prefixed"@en ;
    arkreq:statement "Has a short name."@en ; ex:about id:term-stock .

  # a blank node directly at a resource, one more below it, and an edge out of each
  id:fr-blank a arkreq:FunctionalRequirement ; dcterms:identifier "FR-8" ;
    dcterms:title "Holds a blank node"@en ;
    ex:note [ ex:text "A zzzdirect note."@en ; ex:about id:term-stock ;
              ex:detail [ ex:text "A zzznested note." ; ex:about id:fr-changed ] ] .

  # a blank node below a child fragment the versioning does not know, because nothing but this file wrote it
  id:fr-child-blank a arkreq:FunctionalRequirement ; dcterms:identifier "FR-9" ;
    dcterms:title "Holds a blank node below a child"@en ;
    arkreq:acceptanceCriterion <https://w3id.org/arknet/id/fr-child-blank#AC-1> .
  <https://w3id.org/arknet/id/fr-child-blank#AC-1> a arkreq:AcceptanceCriterion ; arknet:position 1 ;
    arkreq:criterionText "The criterion holds a note."@en ;
    ex:note [ ex:text "A zzzbelowchild note."@en ; ex:about id:term-stock ] .

  # a blank node below a fragment no owned field reaches
  id:term-part a skos:Concept ; dcterms:identifier "TERM-31" ; skos:prefLabel "Parts"@en ;
    ex:part <https://w3id.org/arknet/id/term-part#Part-1> .
  <https://w3id.org/arknet/id/term-part#Part-1> a ex:Part ; ex:text "A zzzpart."@en ;
    ex:whole id:term-part ;
    ex:note [ ex:text "A zzzbelowpart note."@en ] .

  # blank nodes as owned children
  id:uc-blank a arkreq:UseCase ; dcterms:identifier "UC30" ; dcterms:title "Steps are blank nodes"@en ;
    arkreq:goal "Is read."@en ;
    arkreq:mainStep [ a arkreq:Step ; arknet:position 1 ; arkreq:stepText "A zzzblankstep."@en ] .

  # owned children under IRIs of their own, one position twice, one missing, one no number
  id:uc-nodes a arkreq:UseCase ; dcterms:identifier "UC31" ; dcterms:title "Steps are nodes"@en ;
    arkreq:goal "Is read."@en ;
    arkreq:mainStep id:step-a , id:step-b , id:step-c , id:step-d .
  id:step-a a arkreq:Step ; arknet:position 2 ; arkreq:stepText "The zzznodestep."@en .
  id:step-b a arkreq:Step ; arknet:position 2 ; arkreq:stepText "The same position."@en ;
    ex:note [ ex:text "A zzzbelowstep note."@en ] .
  id:step-c a arkreq:Step ; arkreq:stepText "No position."@en .
  id:step-d a arkreq:Step ; arknet:position "first" ; arkreq:stepText "No number."@en .

  # owned children as fragments, one position twice, one missing, one no number, one more edge to the first
  id:uc-fragments a arkreq:UseCase ; dcterms:identifier "UC32" ; dcterms:title "Steps are fragments"@en ;
    arkreq:goal "Is read."@en ;
    ex:starts <https://w3id.org/arknet/id/uc-fragments#Step-1> ;
    arkreq:mainStep <https://w3id.org/arknet/id/uc-fragments#Step-1> , <https://w3id.org/arknet/id/uc-fragments#Step-2> ,
      <https://w3id.org/arknet/id/uc-fragments#Step-3> , <https://w3id.org/arknet/id/uc-fragments#Step-4> .
  <https://w3id.org/arknet/id/uc-fragments#Step-1> a arkreq:Step ; arkreq:stepText "No position."@en .
  <https://w3id.org/arknet/id/uc-fragments#Step-2> a arkreq:Step ; arknet:position 2 ;
    arkreq:stepText "The zzzfragmentstep."@en ; ex:remark "Outside the shapes." .
  <https://w3id.org/arknet/id/uc-fragments#Step-3> a arkreq:Step ; arknet:position 2 ;
    arkreq:stepText "The same position."@en ; arkreq:realises id:fr-changed .
  <https://w3id.org/arknet/id/uc-fragments#Step-4> arknet:position "first" ; arkreq:stepText "No number, no type."@en .

  # nodes nothing owns
  id:orphan rdfs:comment "A zzzorphan."@en .
  [] a skos:Concept ; skos:prefLabel "Loose zzzloose concept"@en .

  # one code on two living resources
  id:twin-one a arkreq:FunctionalRequirement ; dcterms:identifier "FR-10" ;
    dcterms:title "First twin zzztwin"@en .
  id:twin-two a arkreq:FunctionalRequirement ; dcterms:identifier "FR-10" ;
    dcterms:title "Second twin zzztwin"@en .

  # two codes on one resource
  id:two-codes a skos:Concept ; dcterms:identifier "TERM-33" , "TERM-32" ; skos:prefLabel "Two codes"@en .

  # two types that reach two status fields and two label fields
  id:two-status a arkreq:FunctionalRequirement , arkarch:ADR ; dcterms:identifier "FR-11" ;
    dcterms:title "As a requirement"@en ; arknet:name "As a zzztwostatus decision"@en ;
    arkreq:status arkreq:Proposed ; arkarch:status arkarch:Accepted .

  # two types that reach two label fields and one status field
  id:two-labels a arkreq:NonFunctionalRequirement , skos:Concept ; dcterms:identifier "NFR-11" ;
    dcterms:title "As a requirement"@en ; skos:prefLabel "As a zzztwolabels term"@en ;
    arkreq:status arkreq:Accepted .

  # two resource types that share label and status, and the class above both written out
  id:two-types a arkreq:FunctionalRequirement , arkreq:NonFunctionalRequirement , arkreq:Requirement ;
    dcterms:identifier "FR-12" ; dcterms:title "Both kinds"@en ; arkreq:status arkreq:Accepted ;
    arkreq:usesTerm id:two-labels , id:term-mixed , id:missing , old:no-code ;
    ex:relates id:two-status , id:twin-one .

  # a class no ontology knows
  id:unknown-type a ex:Thing ; dcterms:identifier "THING-1" ; dcterms:title "A thing"@en .

  # one status field with two values, one of them no status
  id:two-values a arkreq:FunctionalRequirement ; dcterms:identifier "FR-13" ; dcterms:title "Two values"@en ;
    arkreq:status arkreq:Accepted , arkreq:Proposed .

  # a symmetric edge from both ends, an inverse label on a resource of another type
  id:adr-left a arkarch:ADR ; dcterms:identifier "ADR-20" ; arknet:name "Left"@en ;
    arkarch:relatedTo id:adr-right ; arkarch:adrConsequences "Flat consequence text." .
  id:adr-right a arkarch:ADR ; dcterms:identifier "ADR-21" ; arknet:name "Right"@en ;
    arkarch:relatedTo id:adr-left ; arkarch:supersededBy id:term-stock .

  # a decision with several options and consequences, whose names do not follow their positions
  id:adr-options a arkarch:ADR ; dcterms:identifier "ADR-22" ; arknet:name "Weigh the options"@en ;
    arkarch:status arkarch:Accepted ; arkarch:decisionDate "2025-11-30"^^xsd:date ;
    arkarch:context "There were three."@en ; arkarch:decision "The second one."@en ;
    arkarch:consequence <https://w3id.org/arknet/id/adr-options#Consequence-a> ,
      <https://w3id.org/arknet/id/adr-options#Consequence-b> ;
    arkarch:consideredOption <https://w3id.org/arknet/id/adr-options#Option-a> ,
      <https://w3id.org/arknet/id/adr-options#Option-b> , <https://w3id.org/arknet/id/adr-options#Option-c> .
  <https://w3id.org/arknet/id/adr-options#Consequence-a> a arkarch:Consequence ; arknet:position 2 ;
    arkarch:statement "One more process."@en ; arkarch:consequenceType arkarch:Negative .
  <https://w3id.org/arknet/id/adr-options#Consequence-b> a arkarch:Consequence ; arknet:position 1 ;
    arkarch:statement "Searches are fast."@en ; arkarch:consequenceType arkarch:Positive .
  <https://w3id.org/arknet/id/adr-options#Option-a> a arkarch:ConsideredOption ; arknet:position 3 ;
    arknet:name "Paper"@en ; arkarch:rationale "Hard to search."@en ; arkarch:outcome arkarch:OptionRejected .
  <https://w3id.org/arknet/id/adr-options#Option-b> a arkarch:ConsideredOption ; arknet:position 1 ;
    arknet:name "Files"@en ; arkarch:rationale "Slow."@en ; arkarch:outcome arkarch:OptionRejected .
  <https://w3id.org/arknet/id/adr-options#Option-c> a arkarch:ConsideredOption ; arknet:position 2 ;
    arknet:name "Database"@en ; arkarch:rationale "Fast."@en ; arkarch:outcome arkarch:Chosen .

  # deleted through submit afterwards, blank node and all
  id:term-gone a skos:Concept ; dcterms:identifier "TERM-34" ; skos:prefLabel "Gone"@en ;
    skos:definition "Held a note."@en ; ex:note [ ex:text "A note that goes too."@en ] .
}

# the fragments of a resource the versioning knows; one missing here is not read as part of the resource
GRAPH <https://w3id.org/kognio/rdf/versioning/graph/history> {
  id:term-part ver:draftFragment <https://w3id.org/arknet/id/term-part#Part-1> .
  id:uc-fragments ver:draftFragment <https://w3id.org/arknet/id/uc-fragments#Step-1> ,
    <https://w3id.org/arknet/id/uc-fragments#Step-2> , <https://w3id.org/arknet/id/uc-fragments#Step-3> ,
    <https://w3id.org/arknet/id/uc-fragments#Step-4> .
  id:adr-options ver:draftFragment <https://w3id.org/arknet/id/adr-options#Consequence-a> ,
    <https://w3id.org/arknet/id/adr-options#Consequence-b> , <https://w3id.org/arknet/id/adr-options#Option-a> ,
    <https://w3id.org/arknet/id/adr-options#Option-b> , <https://w3id.org/arknet/id/adr-options#Option-c> .
}

# a code kept from a deletion before versioning
GRAPH <https://w3id.org/arknet/model/retained-codes> {
  <https://w3id.org/arknet/model/retained/TERM-40> dcterms:identifier "TERM-40" .
}
} ;

# a blank node below a child submit named
INSERT { GRAPH <https://w3id.org/arknet/model/content> {
  ?criterion ex:note [ ex:text "A zzzbelowowned note."@en ; ex:about id:term-stock ] } }
WHERE { GRAPH <https://w3id.org/arknet/model/content> { id:fr-noted arkreq:acceptanceCriterion ?criterion } }
