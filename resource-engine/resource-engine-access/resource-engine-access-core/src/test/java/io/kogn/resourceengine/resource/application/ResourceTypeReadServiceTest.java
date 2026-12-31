// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package io.kogn.resourceengine.resource.application;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import org.junit.jupiter.api.Test;

import io.kogn.rdf.terms.BlankNode;
import io.kogn.rdf.terms.Graph;
import io.kogn.rdf.terms.IRI;
import io.kogn.rdf.terms.RDF;
import io.kogn.rdf.terms.RDFTerm;
import io.kogn.rdf.terms.SimpleRdf;
import io.kogn.rdf.terms.vocab.VocabRdf;
import io.kogn.rdf.terms.vocab.VocabRdfs;

import io.kogn.resourceengine.kernel.DisplayLocale;
import io.kogn.resourceengine.kernel.LocalizedLiteral;
import io.kogn.resourceengine.resource.application.port.in.FieldDescription;
import io.kogn.resourceengine.resource.application.port.in.ReadResourceTypes.OwnedChildren;
import io.kogn.resourceengine.resource.application.port.in.ReadResourceTypes.ResourceFields;
import io.kogn.resourceengine.resource.application.port.in.ReadResourceTypes.StatusField;
import io.kogn.resourceengine.resource.domain.ArkresVocabulary;
import io.kogn.resourceengine.resource.domain.PrefixBindings;
import io.kogn.resourceengine.resource.domain.ResourceIriBase;
import io.kogn.resourceengine.resource.domain.ResourceSchema;

/**
 * What a rendering is told about the types of an invented vocabulary: a {@code Task} with a name, a status
 * and owned steps, a {@code Chore} below it sharing its code prefix, and a {@code Person} beside it.
 */
class ResourceTypeReadServiceTest {

    private static final RDF RDF_FACTORY = new SimpleRdf();
    private static final String EX = "https://example.org/vocab#";
    private static final String SHACL = "http://www.w3.org/ns/shacl#";
    private static final String OWL = "http://www.w3.org/2002/07/owl#";

    private static final IRI WORK = ex("Work");
    private static final IRI TASK = ex("Task");
    private static final IRI CHORE = ex("Chore");
    private static final IRI PERSON = ex("Person");
    private static final IRI STEP = ex("Step");
    private static final IRI NAME = ex("name");
    private static final IRI FULL_NAME = ex("fullName");
    private static final IRI STATUS = ex("status");
    private static final IRI MOOD = ex("mood");
    private static final IRI STEPS = ex("step");
    private static final IRI POSITION = ex("position");
    private static final IRI NOTE = ex("aNote");
    private static final IRI BLOCKS = ex("blocks");
    private static final IRI BLOCKED_BY = ex("blockedBy");
    private static final IRI RELATED = ex("related");

    private final Graph shapes = RDF_FACTORY.createGraph();
    private final Graph ontology = RDF_FACTORY.createGraph();
    private final ResourceSchema schema = schema();
    private final PrefixBindings prefixes = new PrefixBindings(Map.of("ex", EX));
    private final DescribeService describer = new DescribeService(shapes, ontology, schema, prefixes,
            new ResourceIriBase("https://example.org/id/"), DisplayLocale.DEFAULT);
    private final ResourceTypeReadService types =
            new ResourceTypeReadService(schema, ontology, prefixes, describer);

    @Test
    void theResourceTypesAreListedAndFoundUnderAClassAboveThem() {
        assertEquals(List.of(CHORE, PERSON, TASK), types.resourceTypes());
        assertEquals(List.of(CHORE, TASK), types.resourceTypesUnder(WORK));
        assertEquals(List.of(CHORE, TASK), types.resourceTypesUnder(TASK));
        assertEquals(List.of(), types.resourceTypesUnder(ex("Unknown")));
        assertEquals(List.of(CHORE, TASK, WORK), types.superclasses(CHORE));
    }

    @Test
    void theFieldsComeInTheOrderDescribeListsThem() {
        List<String> fields = types.fieldsOf(Set.of(TASK)).fields().stream()
                .map(field -> field.property().getIRIString()).toList();

        assertEquals(describer.describe("ex:Task", null).fields().stream().map(FieldDescription::iri).toList(),
                fields);
        assertEquals(NAME.getIRIString(), fields.getFirst(), "required before optional");
        assertTrue(fields.indexOf(NOTE.getIRIString()) > 0, "optional though first by name");
    }

    @Test
    void aClassBelowHasTheFieldsOfTheClassAboveAndAChildTypeItsOwn() {
        assertEquals(types.fieldsOf(Set.of(TASK)).fields(), types.fieldsOf(Set.of(CHORE)).fields());
        ResourceFields step = types.fieldsOf(Set.of(STEP));
        assertEquals(List.of(NOTE, POSITION), step.fields().stream().map(field -> field.property()).toList());
        assertEquals(List.of(), step.resourceType().candidates());
    }

    @Test
    void aFieldSaysWhetherItIsMultilingual() {
        types.fieldsOf(Set.of(TASK)).fields().forEach(field ->
                assertEquals(field.property().equals(NAME), field.multilingual(), field.property().getIRIString()));
    }

    @Test
    void anOwningPropertyNamesItsOrderAndItsChildClassWithoutAType() {
        assertEquals(Optional.of(new OwnedChildren(POSITION, STEP)), types.ownedChildren(STEPS));
        assertEquals(Optional.empty(), types.ownedChildren(NAME));
    }

    @Test
    void theLabelAndTheStatusFieldAreNamedWithTheStatusesTheInitialOneFirst() {
        ResourceFields task = types.fieldsOf(Set.of(TASK));

        assertEquals(Optional.of(NAME), task.label().agreed());
        assertEquals(Optional.of(new StatusField(STATUS, List.of(ex("Open"), ex("Dropped"), ex("Finished")))),
                task.status().agreed());
        assertEquals(Optional.of(TASK), task.resourceType().agreed());
    }

    @Test
    void contradictingTypesAreAnAnswerNotAnException() {
        ResourceFields both = types.fieldsOf(Set.of(TASK, PERSON));

        assertTrue(both.label().ambiguous());
        assertEquals(List.of(FULL_NAME, NAME), both.label().candidates());
        assertEquals(Optional.empty(), both.label().agreed());
        assertEquals(List.of(MOOD, STATUS),
                both.status().candidates().stream().map(StatusField::property).toList());
        assertEquals(List.of(PERSON, TASK), both.resourceType().candidates());
    }

    @Test
    void typesSharingTheirCodePrefixDoNotContradictEachOther() {
        ResourceFields both = types.fieldsOf(Set.of(TASK, CHORE));

        assertEquals(Optional.of(CHORE), both.resourceType().agreed());
        assertFalse(both.label().ambiguous());
        assertFalse(both.status().ambiguous());
    }

    @Test
    void aClassNoShapeKnowsHasNoFieldsAndNothingElse() {
        ResourceFields unknown = types.fieldsOf(Set.of(ex("Unknown")));

        assertEquals(List.of(), unknown.fields());
        assertEquals(Optional.empty(), unknown.label().agreed());
        assertFalse(unknown.label().ambiguous());
        assertEquals(List.of(), unknown.status().candidates());
    }

    @Test
    void theLabelsOfATermComeInEveryLanguage() {
        assertEquals(Set.of(LocalizedLiteral.tagged("blocks", "en"), LocalizedLiteral.tagged("blockiert", "de")),
                Set.copyOf(types.labels(BLOCKS)));
        assertEquals(List.of(LocalizedLiteral.tagged("needed by", "en")), types.inverseLabels(BLOCKS));
        assertEquals(List.of(), types.inverseLabels(RELATED));
        assertEquals(List.of(), types.labels(ex("unlabelled")));
    }

    @Test
    void inverseAndSymmetricPropertiesAreKnownInBothDirections() {
        assertEquals(Optional.of(BLOCKED_BY), types.inverse(BLOCKS));
        assertEquals(Optional.of(BLOCKS), types.inverse(BLOCKED_BY));
        assertEquals(Optional.empty(), types.inverse(RELATED));
        assertTrue(types.symmetric(RELATED));
        assertFalse(types.symmetric(BLOCKS));
    }

    private ResourceSchema schema() {
        for (IRI type : List.of(TASK, CHORE, PERSON)) {
            shapes.add(type, VocabRdf.TYPE, iri(ArkresVocabulary.RESOURCE_TYPE));
            shapes.add(type, iri(ArkresVocabulary.CODE_PREFIX),
                    RDF_FACTORY.createLiteral(type.equals(PERSON) ? "P-" : "T-"));
        }
        IRI required = sh("minCount");
        field(TASK, NAME, required, integer("1"), sh("uniqueLang"), bool(), iri(ArkresVocabulary.LABEL_FIELD), bool());
        field(TASK, NOTE);
        field(TASK, STEPS, sh("class"), STEP, iri(ArkresVocabulary.CHILD_KIND), RDF_FACTORY.createLiteral("Step"),
                iri(ArkresVocabulary.ORDERED_BY), POSITION);
        BlankNode done = RDF_FACTORY.createBlankNode();
        shapes.add(done, iri(ArkresVocabulary.FROM_STATUS), ex("Open"));
        shapes.add(done, iri(ArkresVocabulary.TO_STATUS), ex("Finished"));
        field(TASK, STATUS, iri(ArkresVocabulary.INITIAL_STATUS), ex("Open"), iri(ArkresVocabulary.TRANSITION), done,
                iri(ArkresVocabulary.DELETABLE_IN), ex("Dropped"));
        field(PERSON, FULL_NAME, iri(ArkresVocabulary.LABEL_FIELD), bool());
        field(PERSON, MOOD, iri(ArkresVocabulary.INITIAL_STATUS), ex("Calm"));
        field(STEP, NOTE);
        field(STEP, POSITION);
        ontology.add(TASK, RDF_FACTORY.createIRI(VocabRdfs.NAMESPACE + "subClassOf"), WORK);
        ontology.add(CHORE, RDF_FACTORY.createIRI(VocabRdfs.NAMESPACE + "subClassOf"), TASK);
        ontology.add(BLOCKS, VocabRdfs.LABEL, RDF_FACTORY.createLiteral("blocks", "en"));
        ontology.add(BLOCKS, VocabRdfs.LABEL, RDF_FACTORY.createLiteral("blockiert", "de"));
        ontology.add(BLOCKS, iri(ArkresVocabulary.INVERSE_LABEL), RDF_FACTORY.createLiteral("needed by", "en"));
        ontology.add(BLOCKS, iri(OWL + "inverseOf"), BLOCKED_BY);
        ontology.add(RELATED, VocabRdf.TYPE, iri(OWL + "SymmetricProperty"));
        return ResourceSchema.of(shapes, ontology);
    }

    private void field(final IRI type, final IRI path, final RDFTerm... constraints) {
        IRI node = iri(type.getIRIString() + "Shape");
        IRI property = iri(node.getIRIString() + "-" + path.getIRIString().substring(EX.length()));
        shapes.add(node, sh("targetClass"), type);
        shapes.add(node, sh("property"), property);
        shapes.add(property, sh("path"), path);
        for (int i = 0; i < constraints.length; i += 2) {
            shapes.add(property, (IRI) constraints[i], constraints[i + 1]);
        }
    }

    private static RDFTerm bool() {
        return RDF_FACTORY.createLiteral("true", iri("http://www.w3.org/2001/XMLSchema#boolean"));
    }

    private static RDFTerm integer(final String value) {
        return RDF_FACTORY.createLiteral(value, iri("http://www.w3.org/2001/XMLSchema#integer"));
    }

    private static IRI ex(final String localName) {
        return iri(EX + localName);
    }

    private static IRI sh(final String localName) {
        return iri(SHACL + localName);
    }

    private static IRI iri(final String iri) {
        return RDF_FACTORY.createIRI(iri);
    }
}
