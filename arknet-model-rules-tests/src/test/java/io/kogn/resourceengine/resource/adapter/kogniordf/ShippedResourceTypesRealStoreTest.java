// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package io.kogn.resourceengine.resource.adapter.kogniordf;

import static io.kogn.resourceengine.resource.adapter.kogniordf.OnRdf4j.RESOURCES;
import static io.kogn.resourceengine.resource.adapter.kogniordf.OnRdf4j.TURTLE;
import static io.kogn.resourceengine.resource.adapter.kogniordf.ShippedModelFixtures.iriOf;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;
import java.time.Clock;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;

import io.kogn.rdf.dataset.hosting.DatasetLifecycle;
import io.kogn.rdf.dataset.hosting.DatasetStoreConfig;
import io.kogn.rdf.rdf4j.dataset.hosting.DatasetLifecycleRdf4j;

import io.kogn.resourceengine.kernel.DatasetKey;
import io.kogn.resourceengine.kernel.DisplayLocale;
import io.kogn.resourceengine.kernel.UuidResourceIdFactory;
import io.kogn.resourceengine.persistence.RdfNode;
import io.kogn.resourceengine.persistence.StoreReader;
import io.kogn.resourceengine.persistence.Triple;
import io.kogn.resourceengine.persistence.VersionEntry;
import io.kogn.resourceengine.resource.adapter.kogniordf.KognioRdfResourceRepositoryFactory.IndexEntry;
import io.kogn.resourceengine.resource.application.SubmitService;
import io.kogn.resourceengine.resource.application.port.in.SubmitResult;
import io.kogn.resourceengine.resource.application.port.in.SubmittedChange;
import io.kogn.resourceengine.resource.application.port.in.Submitter;
import io.kogn.resourceengine.resource.domain.ResourceIriBase;
import io.kogn.resourceengine.resource.domain.SubmitRejectedException;

/**
 * The resource types arknet ships, against a real store: exactly these types are open to generic
 * access, one document creates them wired to each other, and each is created, changed and deleted.
 */
class ShippedResourceTypesRealStoreTest {

    private static final DatasetKey DATASET = ShippedModelFixtures.DATASET;
    private static final String PREFIXES = ShippedModelFixtures.PREFIXES;
    private static final String REQ = "https://w3id.org/arknet/requirements#";
    private static final String ARCH = "https://w3id.org/arknet/architecture#";
    private static final String RDF_TYPE = "http://www.w3.org/1999/02/22-rdf-syntax-ns#type";

    @TempDir
    Path storageRoot;

    private DatasetLifecycle lifecycle;
    private SubmitService submit;
    private StoreReader reader;

    @BeforeEach
    void setUp() {
        lifecycle = new DatasetLifecycleRdf4j(DatasetStoreConfig.persistentDefault(), storageRoot);
        submit = new SubmitService(RESOURCES.schema(),
                RESOURCES.over(lifecycle, DisplayLocale.DEFAULT),
                TURTLE, new UuidResourceIdFactory(ArknetIris.STORE.resourceBase()),
                new ResourceIriBase(ArknetIris.STORE.resourceBase()),
                RESOURCES.prefixes(), KognioRdfResourceRepositoryFactory.handles(lifecycle, ArknetIris.STORE),
                Clock.systemDefaultZone());
        reader = new StoreReader(lifecycle, ArknetIris.STORE);
    }

    @AfterEach
    void tearDown() {
        lifecycle.shutDownAll();
    }

    @Test
    void theShippedShapesDeclareExactlyTheseResourceTypes() {
        assertEquals(Set.of(
                "https://w3id.org/arknet/requirements#FunctionalRequirement",
                "https://w3id.org/arknet/requirements#NonFunctionalRequirement",
                "https://w3id.org/arknet/requirements#TechnicalConstraint",
                "https://w3id.org/arknet/requirements#BusinessConstraint",
                "https://w3id.org/arknet/requirements#RegulatoryConstraint",
                "https://w3id.org/arknet/requirements#UseCase",
                "http://www.w3.org/2004/02/skos/core#Concept",
                "https://w3id.org/arknet/architecture#ADR",
                "https://w3id.org/arknet/actor#HumanActor",
                "https://w3id.org/arknet/actor#SystemActor",
                "https://w3id.org/arknet/actor#LegalActor",
                "https://w3id.org/arknet/actor#GroupActor",
                "https://w3id.org/arknet/actor#Role",
                "https://w3id.org/arknet/ddd#BoundedContext",
                "https://w3id.org/arknet/ddd#ContextRelationship"),
                RESOURCES.schema().resourceTypes());
    }

    /**
     * The exact set: a marked file is missing from gate, schema and descriptions without any error, so
     * the ontology of a bounded context marked by mistake has to turn up here.
     */
    @Test
    void onlyTheDatasetRegistryAndTheProvenanceVocabularyAreMarkedAsOutsideGenericAccess() {
        assertEquals(Set.of("/arknet-project.ttl", "/arknet-provenance.ttl", "/project-shapes.ttl"),
                KognioRdfResourceRepositoryFactory.indexedFiles().stream()
                        .filter(IndexEntry::outsideGenericAccess)
                        .map(IndexEntry::name)
                        .collect(Collectors.toSet()));
    }

    @Test
    void theDatasetRegistryAndTheProvenanceVocabularyStayOutsideGenericAccess() {
        // when
        Set<String> prefixes = RESOURCES.prefixes().byPrefix().keySet();

        // then
        assertTrue(prefixes.containsAll(Set.of("arkreq", "arkddd", "arkarch", "arkact")), prefixes.toString());
        assertFalse(prefixes.contains("arkprj"), prefixes.toString());
        assertFalse(prefixes.contains("arkprov"), prefixes.toString());
    }

    @Test
    void oneDocumentCreatesAResourceOfEveryTypeWiredToEachOther() {
        // when
        SubmitResult result = submit.submit(DATASET, PREFIXES + """
                [] a arkres:Create ; arkres:object _:term .
                _:term a skos:Concept ; skos:prefLabel "Resource"@en ; skos:definition "Kept under an identity."@en .
                [] a arkres:Create ; arkres:object _:con .
                _:con a arkreq:TechnicalConstraint ; dcterms:title "Java 25"@en ;
                    arkreq:statement "Runs on Java 25."@en .
                [] a arkres:Create ; arkres:object _:fr .
                _:fr a arkreq:FunctionalRequirement ; dcterms:title "Write a resource"@en ;
                    dcterms:description "The user writes a resource."@en ;
                    arkreq:usesTerm _:term ; oslc_rm:constrainedBy _:con ;
                    arkreq:acceptanceCriterion [ arknet:position 2 ; arkreq:criterionText "Readable afterwards."@en ] ,
                                               [ arknet:position 1 ; arkreq:criterionText "Accepted at once."@en ] .
                [] a arkres:Create ; arkres:object _:nfr .
                _:nfr a arkreq:NonFunctionalRequirement ; dcterms:title "Fast"@en ;
                    dcterms:description "Within a second."@en ; arkreq:qualityCategory "performance" ;
                    arkreq:acceptanceCriterion [ arknet:position 1 ; arkreq:criterionText "Below one second."@en ] .
                [] a arkres:Create ; arkres:object _:actor .
                _:actor a arkact:HumanActor ; arknet:name "Architect"@en .
                [] a arkres:Create ; arkres:object _:role .
                _:role a arkact:Role ; arknet:name "Modeller"@en ; arkact:filledBy _:actor .
                [] a arkres:Create ; arkres:object _:uc .
                _:uc a arkreq:UseCase ; dcterms:title "Model a decision"@en ;
                    arkreq:goal "A decision is recorded."@en ; arkreq:primaryRole _:role ;
                    oslc_rm:satisfies _:fr ;
                    arkreq:mainStep [ arknet:position 1 ; arkreq:stepText "Writes the decision."@en ;
                                      arkreq:realises _:fr ] ;
                    arkreq:extensionStep [ arknet:position 1 ; arkreq:stepText "The store is down."@en ] .
                [] a arkres:Create ; arkres:object _:bc1 .
                _:bc1 a arkddd:BoundedContext ; arknet:name "Modelling"@en ;
                    arkddd:domainVision "Keeps the model consistent."@en .
                [] a arkres:Create ; arkres:object _:bc2 .
                _:bc2 a arkddd:BoundedContext ; arknet:name "Export"@en ;
                    arkddd:domainVision "Turns the model into documents."@en .
                [] a arkres:Create ; arkres:object _:rel .
                _:rel a arkddd:ContextRelationship ; arkddd:upstream _:bc1 ; arkddd:downstream _:bc2 ;
                    arkddd:relationshipType arkddd:CustomerSupplier .
                [] a arkres:Create ; arkres:object _:adr .
                _:adr a arkarch:ADR ; arknet:name "Store resources as RDF"@en ;
                    arkarch:status arkarch:Proposed ;
                    arkarch:context "Resources need identities."@en ;
                    arkarch:decision "Every resource is an RDF resource."@en ;
                    arkarch:addressesRequirement _:fr ; arkarch:affectsContext _:bc1 ; arkarch:usesTerm _:term ;
                    arkarch:consequence [ arknet:position 1 ; arkarch:statement "Links are first-class."@en ;
                                          arkarch:consequenceType arkarch:Positive ] ;
                    arkarch:consideredOption [ arknet:position 1 ; arknet:name "RDF"@en ;
                                               arkarch:rationale "Links are first-class."@en ;
                                               arkarch:outcome arkarch:Chosen ] .
                """);

        // then
        assertEquals(Set.of("TERM-1", "TCON-1", "FR-1", "NFR-1", "ACTOR-1", "ROLE-1", "UC1", "BC-1", "BC-2", "ADR-1"),
                result.changes().stream().map(SubmittedChange::code).filter(code -> code != null)
                        .collect(Collectors.toSet()));
        assertEquals(11, result.changes().size());
        assertTrue(result.changes().stream().allMatch(change -> change.kind() == SubmittedChange.Kind.CREATED));
        for (SubmittedChange change : result.changes()) {
            assertEquals(1, history(change.iri()).size(), "one revision for " + change);
        }

        String fr = iriOf(result, "FR-1");
        Map<String, Set<String>> requirement = fields(fr);
        assertEquals(Set.of(REQ + "FunctionalRequirement"), requirement.get(RDF_TYPE));
        assertEquals(Set.of(iriOf(result, "TERM-1")), requirement.get(REQ + "usesTerm"));
        Set<String> criteria = requirement.get(REQ + "acceptanceCriterion");
        assertEquals(2, criteria.size());
        assertTrue(criteria.stream().allMatch(child -> child.startsWith(fr + "#AC-")), criteria.toString());
        Map<Integer, String> textByPosition = criteria.stream().collect(Collectors.toMap(
                child -> Integer.valueOf(single(fields(child), "https://w3id.org/arknet/core#position")),
                child -> single(fields(child), REQ + "criterionText")));
        assertEquals(Map.of(1, "Accepted at once.@en", 2, "Readable afterwards.@en"), textByPosition);
        criteria.forEach(child -> assertEquals(Set.of(REQ + "AcceptanceCriterion"), fields(child).get(RDF_TYPE)));

        String adr = iriOf(result, "ADR-1");
        assertTrue(single(fields(adr), ARCH + "consequence").startsWith(adr + "#Consequence-"));
        assertTrue(single(fields(adr), ARCH + "consideredOption").startsWith(adr + "#Option-"));
        String uc = iriOf(result, "UC1");
        assertTrue(single(fields(uc), REQ + "mainStep").startsWith(uc + "#Step-"));
        assertTrue(single(fields(uc), REQ + "extensionStep").startsWith(uc + "#Extension-"));
    }

    static Stream<Arguments> everyResourceType() {
        return Stream.of(
                Arguments.of("skos:Concept ; skos:prefLabel \"Resource\"@en ; skos:definition \"Old text.\"@en",
                        "skos:definition", "TERM-1"),
                Arguments.of("arkreq:TechnicalConstraint ; dcterms:title \"Java 25\"@en ;"
                        + " arkreq:statement \"Old text.\"@en", "arkreq:statement", "TCON-1"),
                Arguments.of("arkreq:BusinessConstraint ; dcterms:title \"Budget\"@en ;"
                        + " arkreq:statement \"Old text.\"@en", "arkreq:statement", "BCON-1"),
                Arguments.of("arkreq:RegulatoryConstraint ; dcterms:title \"GDPR\"@en ;"
                        + " arkreq:statement \"Old text.\"@en", "arkreq:statement", "RCON-1"),
                Arguments.of("arkreq:FunctionalRequirement ; dcterms:title \"Write\"@en ;"
                        + " dcterms:description \"Old text.\"@en ; arkreq:acceptanceCriterion"
                        + " [ arknet:position 1 ; arkreq:criterionText \"It works.\"@en ]",
                        "dcterms:description", "FR-1"),
                Arguments.of("arkreq:NonFunctionalRequirement ; dcterms:title \"Fast\"@en ;"
                        + " dcterms:description \"Old text.\"@en ; arkreq:qualityCategory \"performance\" ;"
                        + " arkreq:acceptanceCriterion [ arknet:position 1 ; arkreq:criterionText \"Fast enough.\"@en ]",
                        "dcterms:description", "NFR-1"),
                Arguments.of("arkact:SystemActor ; arknet:name \"Mailer\"@en ; arknet:description \"Old text.\"@en",
                        "arknet:description", "ACTOR-1"),
                Arguments.of("arkact:Role ; arknet:name \"Modeller\"@en ; arknet:description \"Old text.\"@en",
                        "arknet:description", "ROLE-1"),
                Arguments.of("arkddd:BoundedContext ; arknet:name \"Export\"@en ;"
                        + " arkddd:domainVision \"Old text, long enough.\"@en", "arkddd:domainVision", "BC-1"),
                Arguments.of("arkarch:ADR ; arknet:name \"Use RDF\"@en ;"
                        + " arkarch:status arkarch:Proposed ; arkarch:context \"Old text.\"@en ;"
                        + " arkarch:decision \"Use RDF.\"@en", "arkarch:context", "ADR-1"));
    }

    @ParameterizedTest
    @MethodSource("everyResourceType")
    void aResourceOfEachTypeIsCreatedUpdatedAndDeleted(final String typeAndFields, final String field,
            final String code) {
        // given
        String iri = iriOf(submit.submit(DATASET, PREFIXES
                + "[] a arkres:Create ; arkres:object _:new .\n_:new a " + typeAndFields + " .\n"), code);

        // when
        submit.submit(DATASET, PREFIXES + "[] a arkres:Update ; arkres:object <" + iri + "> ;"
                + " arkres:set [ " + field + " \"New text, long enough.\"@en ] .\n");

        // then
        assertTrue(fields(iri).values().stream().flatMap(Set::stream).anyMatch("New text, long enough.@en"::equals));
        assertTrue(fields(iri).values().stream().flatMap(Set::stream).noneMatch(value -> value.startsWith("Old text")));
        assertEquals(2, history(iri).size());

        // when
        SubmitResult deleted = submit.submit(DATASET, PREFIXES + "[] a arkres:Delete ; arkres:object <" + iri + "> .\n");

        // then
        assertEquals(List.of(new SubmittedChange(SubmittedChange.Kind.DELETED, iri, code)), deleted.changes());
        assertTrue(StoreReads.outgoing(reader, DATASET, iri).isEmpty());
        assertTrue(history(iri).get(history(iri).size() - 1).tombstone());
    }

    @Test
    void aContextRelationshipWithoutCodeIsCreatedUpdatedAndDeleted() {
        // given
        SubmitResult contexts = submit.submit(DATASET, PREFIXES + """
                [] a arkres:Create ; arkres:object _:a .
                _:a a arkddd:BoundedContext ; arknet:name "Modelling"@en ; arkddd:domainVision "Keeps the model."@en .
                [] a arkres:Create ; arkres:object _:b .
                _:b a arkddd:BoundedContext ; arknet:name "Export"@en ; arkddd:domainVision "Writes documents."@en .
                [] a arkres:Create ; arkres:object _:rel .
                _:rel a arkddd:ContextRelationship ; arkddd:upstream _:a ; arkddd:downstream _:b ;
                    arkddd:relationshipType arkddd:CustomerSupplier .
                """);
        SubmittedChange relationship = contexts.changes().stream().filter(change -> change.code() == null)
                .findFirst().orElseThrow();
        assertNull(relationship.code());

        // when
        submit.submit(DATASET, PREFIXES + "[] a arkres:Update ; arkres:object <" + relationship.iri() + "> ;"
                + " arkres:set [ arkddd:relationshipType arkddd:Conformist ] .\n");

        // then
        assertEquals(Set.of("https://w3id.org/arknet/ddd#Conformist"),
                fields(relationship.iri()).get("https://w3id.org/arknet/ddd#relationshipType"));

        // when
        submit.submit(DATASET, PREFIXES + "[] a arkres:Delete ; arkres:object <" + relationship.iri() + "> .\n");

        // then
        assertTrue(StoreReads.outgoing(reader, DATASET, relationship.iri()).isEmpty());
    }

    static Stream<Arguments> everyOwnedField() {
        return Stream.of(
                Arguments.of("arkreq:UseCase ; dcterms:title \"Model\"@en ; arkreq:goal \"Recorded.\"@en ;"
                        + " arkreq:primaryRole <ROLE> ; arkreq:extensionStep", "arknet:position 1 ; arkreq:stepText",
                        "#Extension-", REQ + "stepText"),
                Arguments.of("arkreq:UseCase ; dcterms:title \"Model\"@en ; arkreq:goal \"Recorded.\"@en ;"
                        + " arkreq:primaryRole <ROLE> ; arkreq:mainStep", "arknet:position 1 ; arkreq:stepText",
                        "#Step-", REQ + "stepText"),
                Arguments.of("arkreq:FunctionalRequirement ; dcterms:title \"Write\"@en ;"
                        + " dcterms:description \"Writes it.\"@en ; arkreq:acceptanceCriterion",
                        "arknet:position 1 ; arkreq:criterionText", "#AC-", REQ + "criterionText"),
                Arguments.of("arkarch:ADR ; arknet:name \"Use RDF\"@en ;"
                        + " arkarch:status arkarch:Proposed ; arkarch:context \"Needs links.\"@en ;"
                        + " arkarch:decision \"Use RDF.\"@en ; arkarch:consequence",
                        "arknet:position 1 ; arkarch:consequenceType arkarch:Positive ; arkarch:statement",
                        "#Consequence-", ARCH + "statement"),
                Arguments.of("arkarch:ADR ; arknet:name \"Use RDF\"@en ;"
                        + " arkarch:status arkarch:Proposed ; arkarch:context \"Needs links.\"@en ;"
                        + " arkarch:decision \"Use RDF.\"@en ; arkarch:consideredOption",
                        "arknet:position 1 ; arknet:name \"RDF\"@en ; arkarch:outcome arkarch:Chosen ;"
                                + " arkarch:rationale", "#Option-", ARCH + "rationale"));
    }

    @ParameterizedTest
    @MethodSource("everyOwnedField")
    void anUntypedChildIsValidatedByTheShapeOfItsField(final String ownerAndField, final String childFields,
            final String fragmentKind, final String textProperty) {
        // given
        String role = iriOf(submit.submit(DATASET, PREFIXES
                + "[] a arkres:Create ; arkres:object _:r .\n_:r a arkact:Role ; arknet:name \"Modeller\"@en .\n"),
                "ROLE-1");
        String owner = "[] a arkres:Create ; arkres:object _:new .\n_:new a " + ownerAndField.replace("ROLE", role);

        // when - a child without rdf:type whose text breaks its shape (too short, twice in one language)
        SubmitRejectedException rejected = assertThrows(SubmitRejectedException.class, () -> submit.submit(DATASET,
                PREFIXES + owner + " [ " + childFields + " \"x\"@en , \"y\"@en ] .\n"));

        // then - the child's own node shape rejected its text
        assertChildTextRejected(rejected, fragmentKind, textProperty);
        assertEquals(List.of(), reader.findByIdentifier(DATASET, "UC1"));
        assertEquals(List.of(), reader.findByIdentifier(DATASET, "FR-1"));
        assertEquals(List.of(), reader.findByIdentifier(DATASET, "ADR-1"));
    }

    @Test
    void anUnknownActorCodeIsRejectedNamingTheTypeTheActorsAreListedBy() {
        // when
        SubmitRejectedException rejected = assertThrows(SubmitRejectedException.class,
                () -> submit.submit(DATASET, PREFIXES + "[] a arkres:Create ; arkres:object _:t .\n"
                        + "_:t a skos:Concept ; skos:prefLabel \"Resource\"@en ; skos:definition \"Kept.\"@en .\n",
                        new Submitter(Optional.of("ACTOR-9"), Optional.empty())));

        // then
        assertTrue(rejected.getMessage().contains("resource_list with type <https://w3id.org/arknet/actor#Actor>"),
                rejected.getMessage());
    }

    @ParameterizedTest
    @ValueSource(strings = {"HumanActor", "SystemActor", "LegalActor", "GroupActor"})
    void everyKindOfActorCanBeTheCreatorOfAWrite(final String kind) {
        // given
        SubmittedChange actor = submit.submit(DATASET, PREFIXES + "[] a arkres:Create ; arkres:object _:a .\n"
                + "_:a a arkact:" + kind + " ; arknet:name \"Fred\"@en .\n").changes().get(0);

        // when
        String term = iriOf(submit.submit(DATASET, PREFIXES + "[] a arkres:Create ; arkres:object _:t .\n"
                + "_:t a skos:Concept ; skos:prefLabel \"Resource\"@en ; skos:definition \"Kept.\"@en .\n",
                new Submitter(Optional.of(actor.code()), Optional.empty())), "TERM-1");

        // then
        assertEquals(actor.iri(), history(term).get(0).creator());
    }

    private static void assertChildTextRejected(final SubmitRejectedException rejected, final String fragmentKind,
            final String textProperty) {
        String message = rejected.getMessage();
        assertTrue(message.matches("(?s).*focusNode=https://w3id\\.org/arknet/id/[^,#]+" + fragmentKind
                + "[^,]*, path=<?" + java.util.regex.Pattern.quote(textProperty) + ".*"), message);
    }

    Map<String, Set<String>> fields(final String iri) {
        Map<String, Set<String>> fields = new TreeMap<>();
        for (Triple triple : StoreReads.outgoing(reader, DATASET, iri)) {
            fields.computeIfAbsent(triple.predicate(), key -> new TreeSet<>()).add(render(triple.object()));
        }
        return fields;
    }

    private static String single(final Map<String, Set<String>> fields, final String property) {
        Set<String> values = fields.get(property);
        assertEquals(1, values == null ? 0 : values.size(), property + " in " + fields);
        return values.iterator().next();
    }

    private static String render(final RdfNode node) {
        return switch (node) {
            case RdfNode.Resource resource -> resource.iri();
            case RdfNode.Literal literal -> literal.lexicalForm()
                    + (literal.languageTag() == null || literal.languageTag().isEmpty() ? "" : "@" + literal.languageTag());
        };
    }

    List<VersionEntry> history(final String iri) {
        return StoreReads.history(reader, DATASET, iri);
    }
}
