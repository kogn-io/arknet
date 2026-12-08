// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package de.hauschel.arknet.resource.domain;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Set;

import org.junit.jupiter.api.Test;

import io.kogn.rdf.terms.BlankNode;
import io.kogn.rdf.terms.Graph;
import io.kogn.rdf.terms.IRI;
import io.kogn.rdf.terms.RDF;
import io.kogn.rdf.terms.SimpleRdf;
import io.kogn.rdf.terms.vocab.VocabRdf;

import de.hauschel.arknet.resource.domain.ResourceSchema.UniqueKey;

/**
 * Reading {@code arkres:uniqueKey} off a resource type, and the rule data that fails the schema
 * build: a key on a class that is no resource type, a key without a field, a key field the shapes do
 * not give the type or that owns its children, and a key without an edge to find the stored
 * resources to compare over.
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

    private final Graph shapes = baseShapes();
    private final Graph ontology = RDF_FACTORY.createGraph();

    @Test
    void aKeyIsReadWithItsFieldsSortedAndAnEdgeAsAnchorAndHoldsForSubclasses() {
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

    private void key(final IRI type, final IRI... fields) {
        BlankNode key = RDF_FACTORY.createBlankNode();
        shapes.add(type, RDF_FACTORY.createIRI(ArkresVocabulary.UNIQUE_KEY), key);
        for (IRI field : fields) {
            shapes.add(key, RDF_FACTORY.createIRI(ArkresVocabulary.KEY_FIELD), field);
        }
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
