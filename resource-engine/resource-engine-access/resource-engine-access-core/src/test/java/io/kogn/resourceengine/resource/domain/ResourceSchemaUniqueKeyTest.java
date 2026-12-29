// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package io.kogn.resourceengine.resource.domain;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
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

import io.kogn.resourceengine.resource.domain.ResourceSchema.UniqueKey;
import io.kogn.resourceengine.resource.domain.ResourceSchema.UnorderedPair;

/**
 * Reading {@code arkres:uniqueKey} off a resource type, and the rule data that fails the schema
 * build: a key on a class that is no resource type, a key without a field, a key field the shapes do
 * not give the type or that owns its children, and a key without an edge to find the stored
 * resources to compare over; and an unordered pair ({@code arkres:unorderedPair}) on a key, with the
 * rule data that fails the build: a pair without exactly two pair fields, a pair field that is no key
 * field or no edge naming a class, a when field that is missing, no key field or a pair field, a pair
 * without a when value or with one the {@code sh:in} of the when field does not allow, and two pairs
 * on one key.
 */
class ResourceSchemaUniqueKeyTest {

    private static final RDF RDF_FACTORY = new SimpleRdf();
    private static final String VOCAB = "https://example.org/vocab#";
    private static final String SHAPES = "https://example.org/shapes#";
    private static final String SHACL = "http://www.w3.org/ns/shacl#";

    private static final IRI NODE = vocab("Node");
    private static final IRI LINK = vocab("Link");
    private static final IRI SPECIAL_LINK = vocab("SpecialLink");
    private static final IRI FROM = vocab("from");
    private static final IRI TO = vocab("to");
    private static final IRI KIND = vocab("kind");
    private static final IRI PARTS = vocab("parts");
    private static final IRI POSITION = vocab("position");
    private static final IRI PART = vocab("Part");
    private static final IRI STRONG = vocab("Strong");
    private static final IRI WEAK = vocab("Weak");

    private final Graph shapes = baseShapes();
    private final Graph ontology = RDF_FACTORY.createGraph();

    @Test
    void aKeyIsReadWithItsFieldsSortedAndALookupEdgeAndHoldsForSubclasses() {
        // given
        key(LINK, KIND, TO, FROM);
        ontology.add(SPECIAL_LINK, RDF_FACTORY.createIRI("http://www.w3.org/2000/01/rdf-schema#subClassOf"), LINK);

        // when
        ResourceSchema schema = ResourceSchema.of(shapes, ontology);

        // then
        UniqueKey expected = new UniqueKey(LINK, List.of(FROM, KIND, TO), FROM);
        assertEquals(List.of(expected), schema.uniqueKeys(Set.of(LINK)));
        assertEquals(List.of(expected), schema.uniqueKeys(Set.of(SPECIAL_LINK)));
        assertEquals(List.of(), schema.uniqueKeys(Set.of(NODE)));
    }

    @Test
    void aKeyOnAClassThatIsNoResourceTypeFailsTheBuild() {
        key(PART, POSITION);

        IllegalStateException failure = assertThrows(IllegalStateException.class,
                () -> ResourceSchema.of(shapes, ontology));

        assertTrue(failure.getMessage().contains("is no " + ArkresVocabulary.RESOURCE_TYPE), failure.getMessage());
    }

    @Test
    void aKeyWithoutAFieldFailsTheBuild() {
        key(LINK);

        IllegalStateException failure = assertThrows(IllegalStateException.class,
                () -> ResourceSchema.of(shapes, ontology));

        assertTrue(failure.getMessage().contains("names no " + ArkresVocabulary.KEY_FIELD), failure.getMessage());
    }

    @Test
    void aKeyFieldTheShapesDoNotGiveTheTypeFailsTheBuild() {
        key(LINK, FROM, POSITION);

        IllegalStateException failure = assertThrows(IllegalStateException.class,
                () -> ResourceSchema.of(shapes, ontology));

        assertTrue(failure.getMessage().contains("which is no field the shapes give it"), failure.getMessage());
    }

    @Test
    void aKeyFieldOwningItsChildrenFailsTheBuild() {
        key(LINK, FROM, PARTS);

        IllegalStateException failure = assertThrows(IllegalStateException.class,
                () -> ResourceSchema.of(shapes, ontology));

        assertTrue(failure.getMessage().contains("owns its children"), failure.getMessage());
    }

    @Test
    void aKeyWithoutAnEdgeNamingAClassFailsTheBuild() {
        key(LINK, KIND);

        IllegalStateException failure = assertThrows(IllegalStateException.class,
                () -> ResourceSchema.of(shapes, ontology));

        assertTrue(failure.getMessage().contains("names no edge whose shapes name a sh:class"), failure.getMessage());
    }

    @Test
    void anUnorderedPairIsReadWithItsPairFieldsSortedItsWhenFieldAndItsWhenValues() {
        // given
        BlankNode key = key(LINK, KIND, TO, FROM);
        unorderedPair(key, List.of(TO, FROM), List.of(KIND), STRONG, WEAK);

        // when
        ResourceSchema schema = ResourceSchema.of(shapes, ontology);

        // then
        UnorderedPair pair = new UnorderedPair(List.of(FROM, TO), KIND, Set.<RDFTerm>of(STRONG, WEAK));
        assertEquals(List.of(new UniqueKey(LINK, List.of(FROM, KIND, TO), FROM, Optional.of(pair))),
                schema.uniqueKeys(Set.of(LINK)));
    }

    @Test
    void anUnorderedPairWithOnePairFieldFailsTheBuild() {
        BlankNode key = key(LINK, FROM, TO, KIND);
        unorderedPair(key, List.of(FROM), List.of(KIND), STRONG);

        assertBuildFails("names 1 " + ArkresVocabulary.PAIR_FIELD);
    }

    @Test
    void anUnorderedPairNamingAPairFieldThatIsNoKeyFieldFailsTheBuild() {
        BlankNode key = key(LINK, FROM, KIND);
        unorderedPair(key, List.of(FROM, TO), List.of(KIND), STRONG);

        assertBuildFails("names the pair field " + TO.getIRIString() + ", which is no "
                + ArkresVocabulary.KEY_FIELD + " of the key");
    }

    @Test
    void anUnorderedPairNamingAPairFieldThatIsNoClassEdgeFailsTheBuild() {
        BlankNode key = key(LINK, FROM, TO, KIND);
        unorderedPair(key, List.of(FROM, KIND), List.of(TO), STRONG);

        assertBuildFails("names the pair field " + KIND.getIRIString() + ", which is no edge whose shapes name a"
                + " sh:class");
    }

    @Test
    void anUnorderedPairWithoutAWhenFieldFailsTheBuild() {
        BlankNode key = key(LINK, FROM, TO, KIND);
        unorderedPair(key, List.of(FROM, TO), List.of(), STRONG);

        assertBuildFails("names 0 " + ArkresVocabulary.WHEN_FIELD);
    }

    @Test
    void anUnorderedPairNamingAWhenFieldThatIsNoKeyFieldFailsTheBuild() {
        BlankNode key = key(LINK, FROM, TO);
        unorderedPair(key, List.of(FROM, TO), List.of(KIND), STRONG);

        assertBuildFails("names the when field " + KIND.getIRIString() + ", which is no "
                + ArkresVocabulary.KEY_FIELD + " of the key");
    }

    @Test
    void anUnorderedPairWhoseWhenFieldIsAPairFieldFailsTheBuild() {
        BlankNode key = key(LINK, FROM, TO, KIND);
        unorderedPair(key, List.of(FROM, TO), List.of(TO), STRONG);

        assertBuildFails("names the when field " + TO.getIRIString() + ", which is one of its pair fields");
    }

    @Test
    void anUnorderedPairWithoutAWhenValueFailsTheBuild() {
        BlankNode key = key(LINK, FROM, TO, KIND);
        unorderedPair(key, List.of(FROM, TO), List.of(KIND));

        assertBuildFails("names no " + ArkresVocabulary.WHEN_VALUE);
    }

    @Test
    void anUnorderedPairWithAWhenValueTheShInOfTheWhenFieldDoesNotAllowFailsTheBuild() {
        // given
        BlankNode list = RDF_FACTORY.createBlankNode();
        shapes.add(list, VocabRdf.FIRST, STRONG);
        shapes.add(list, VocabRdf.REST, VocabRdf.NIL);
        shapes.add(RDF_FACTORY.createIRI(SHAPES + "Link-kind"), shacl("in"), list);
        BlankNode key = key(LINK, FROM, TO, KIND);
        unorderedPair(key, List.of(FROM, TO), List.of(KIND), STRONG, WEAK);

        // when / then
        assertBuildFails("names the when value " + WEAK.getIRIString() + ", which the sh:in of "
                + KIND.getIRIString() + " does not allow");
    }

    @Test
    void twoUnorderedPairsOnOneKeyFailTheBuild() {
        BlankNode key = key(LINK, FROM, TO, KIND);
        unorderedPair(key, List.of(FROM, TO), List.of(KIND), STRONG);
        unorderedPair(key, List.of(FROM, TO), List.of(KIND), WEAK);

        assertBuildFails("carries 2 " + ArkresVocabulary.UNORDERED_PAIR);
    }

    private void assertBuildFails(final String message) {
        IllegalStateException failure = assertThrows(IllegalStateException.class,
                () -> ResourceSchema.of(shapes, ontology));

        assertTrue(failure.getMessage().contains(message), failure.getMessage());
    }

    private void unorderedPair(final BlankNode key, final List<IRI> pairFields, final List<IRI> whenFields,
            final IRI... whenValues) {
        BlankNode pair = RDF_FACTORY.createBlankNode();
        shapes.add(key, RDF_FACTORY.createIRI(ArkresVocabulary.UNORDERED_PAIR), pair);
        pairFields.forEach(field -> shapes.add(pair, RDF_FACTORY.createIRI(ArkresVocabulary.PAIR_FIELD), field));
        whenFields.forEach(field -> shapes.add(pair, RDF_FACTORY.createIRI(ArkresVocabulary.WHEN_FIELD), field));
        for (IRI value : whenValues) {
            shapes.add(pair, RDF_FACTORY.createIRI(ArkresVocabulary.WHEN_VALUE), value);
        }
    }

    private BlankNode key(final IRI type, final IRI... fields) {
        BlankNode key = RDF_FACTORY.createBlankNode();
        shapes.add(type, RDF_FACTORY.createIRI(ArkresVocabulary.UNIQUE_KEY), key);
        for (IRI field : fields) {
            shapes.add(key, RDF_FACTORY.createIRI(ArkresVocabulary.KEY_FIELD), field);
        }
        return key;
    }

    private static Graph baseShapes() {
        Graph shapes = RDF_FACTORY.createGraph();
        shapes.add(NODE, VocabRdf.TYPE, RDF_FACTORY.createIRI(ArkresVocabulary.RESOURCE_TYPE));
        shapes.add(LINK, VocabRdf.TYPE, RDF_FACTORY.createIRI(ArkresVocabulary.RESOURCE_TYPE));
        IRI linkShape = RDF_FACTORY.createIRI(SHAPES + "Link");
        shapes.add(linkShape, shacl("targetClass"), LINK);
        for (IRI field : List.of(FROM, TO, KIND, PARTS)) {
            IRI property = RDF_FACTORY.createIRI(SHAPES + "Link-" + field.getIRIString().substring(VOCAB.length()));
            shapes.add(linkShape, shacl("property"), property);
            shapes.add(property, shacl("path"), field);
            if (FROM.equals(field) || TO.equals(field)) {
                shapes.add(property, shacl("class"), NODE);
            }
            if (PARTS.equals(field)) {
                shapes.add(property, shacl("class"), PART);
                shapes.add(property, RDF_FACTORY.createIRI(ArkresVocabulary.CHILD_KIND), RDF_FACTORY.createLiteral("part"));
                shapes.add(property, RDF_FACTORY.createIRI(ArkresVocabulary.ORDERED_BY), POSITION);
            }
        }
        IRI partShape = RDF_FACTORY.createIRI(SHAPES + "Part");
        shapes.add(partShape, shacl("targetClass"), PART);
        IRI position = RDF_FACTORY.createIRI(SHAPES + "Part-position");
        shapes.add(partShape, shacl("property"), position);
        shapes.add(position, shacl("path"), POSITION);
        return shapes;
    }

    private static IRI vocab(final String localName) {
        return RDF_FACTORY.createIRI(VOCAB + localName);
    }

    private static IRI shacl(final String localName) {
        return RDF_FACTORY.createIRI(SHACL + localName);
    }
}
