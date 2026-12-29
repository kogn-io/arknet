// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package io.kogn.resourceengine.resource.domain;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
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
import io.kogn.rdf.terms.vocab.VocabRdfs;

/**
 * The guards of the rule data: an owned field names exactly one class for its children, since that
 * class is what puts a new child under its node shape. And the two readings over shapes and
 * ontology: the fields of a type, and the edges pointing at it. And the status rule data: which field
 * is the status of a type, with its initial value, its transitions and the statuses a resource may be
 * deleted in.
 */
class ResourceSchemaTest {

    private static final RDF RDF_FACTORY = new SimpleRdf();
    private static final String SHACL = "http://www.w3.org/ns/shacl#";
    private static final IRI PATH = RDF_FACTORY.createIRI(SHACL + "path");
    private static final IRI SHACL_CLASS = RDF_FACTORY.createIRI(SHACL + "class");
    private static final IRI OWNING_SHAPE = RDF_FACTORY.createIRI("https://example.org/shapes#Parent-child");
    private static final IRI NARROWER_SHAPE = RDF_FACTORY.createIRI("https://example.org/shapes#Parent-child-narrow");
    private static final IRI CHILD_EDGE = RDF_FACTORY.createIRI("https://example.org/vocab#child");
    private static final IRI CHILD_CLASS = RDF_FACTORY.createIRI("https://example.org/vocab#Child");
    private static final IRI OTHER_CLASS = RDF_FACTORY.createIRI("https://example.org/vocab#Other");
    private static final String SHAPES = "https://example.org/shapes#";
    private static final IRI SPECIAL = RDF_FACTORY.createIRI("https://example.org/vocab#Special");
    private static final IRI BASE = RDF_FACTORY.createIRI("https://example.org/vocab#Base");
    private static final IRI SPECIAL_FIELD = RDF_FACTORY.createIRI("https://example.org/vocab#specialField");
    private static final IRI BASE_FIELD = RDF_FACTORY.createIRI("https://example.org/vocab#baseField");
    private static final IRI UNRELATED_FIELD = RDF_FACTORY.createIRI("https://example.org/vocab#unrelated");
    private static final IRI SHAPED_EDGE = RDF_FACTORY.createIRI("https://example.org/vocab#shapedEdge");
    private static final IRI EITHER_EDGE = RDF_FACTORY.createIRI("https://example.org/vocab#eitherEdge");
    private static final IRI RANGED_EDGE = RDF_FACTORY.createIRI("https://example.org/vocab#rangedEdge");
    private static final IRI SUB_CLASS_OF = RDF_FACTORY.createIRI(VocabRdfs.NAMESPACE + "subClassOf");
    private static final IRI SEVERITY = RDF_FACTORY.createIRI(SHACL + "severity");
    private static final IRI WARNING = RDF_FACTORY.createIRI(SHACL + "Warning");
    private static final IRI STATE = RDF_FACTORY.createIRI("https://example.org/vocab#state");
    private static final IRI OPEN = RDF_FACTORY.createIRI("https://example.org/vocab#Open");
    private static final IRI DONE = RDF_FACTORY.createIRI("https://example.org/vocab#Done");
    private static final IRI CLOSED = RDF_FACTORY.createIRI("https://example.org/vocab#Closed");
    private static final IRI STATE_SHAPE = RDF_FACTORY.createIRI(SHAPES + "Base-state");
    private static final IRI CONDITION_SHAPE = RDF_FACTORY.createIRI(SHAPES + "DoneNeedsNote");

    @Test
    void anOwnedFieldTakesTheOneClassItsShapesName() {
        Graph shapes = owningShape();
        shapes.add(OWNING_SHAPE, SHACL_CLASS, CHILD_CLASS);

        ResourceSchema.OwnedField field = ResourceSchema.of(shapes, RDF_FACTORY.createGraph()).ownedField(CHILD_EDGE).orElseThrow();

        assertEquals(CHILD_CLASS, field.childClass());
        assertEquals("Child", field.childKind());
    }

    @Test
    void anOwnedFieldWithoutChildClassFailsTheSchema() {
        IllegalStateException failure = assertThrows(IllegalStateException.class,
                () -> ResourceSchema.of(owningShape(), RDF_FACTORY.createGraph()));

        assertTrue(failure.getMessage().contains("exactly one sh:class"), failure.getMessage());
    }

    @Test
    void anOwnedFieldWhoseShapesNameTwoClassesFailsTheSchema() {
        Graph shapes = owningShape();
        shapes.add(OWNING_SHAPE, SHACL_CLASS, CHILD_CLASS);
        shapes.add(NARROWER_SHAPE, PATH, CHILD_EDGE);
        shapes.add(NARROWER_SHAPE, SHACL_CLASS, OTHER_CLASS);

        IllegalStateException failure = assertThrows(IllegalStateException.class, () -> ResourceSchema.of(shapes, RDF_FACTORY.createGraph()));

        assertTrue(failure.getMessage().contains(OTHER_CLASS.getIRIString()), failure.getMessage());
    }

    @Test
    void theFieldsOfATypeIncludeThoseOfTheShapesOnItsSuperclassesAtAnySeverity() {
        Graph shapes = RDF_FACTORY.createGraph();
        nodeShape(shapes, "Special", SPECIAL, SPECIAL_FIELD);
        nodeShape(shapes, "Base", BASE, BASE_FIELD);
        shapes.add(RDF_FACTORY.createIRI(SHAPES + "Base"), SEVERITY, WARNING);
        nodeShape(shapes, "Unrelated", OTHER_CLASS, UNRELATED_FIELD);
        Graph ontology = RDF_FACTORY.createGraph();
        ontology.add(SPECIAL, SUB_CLASS_OF, BASE);

        Set<IRI> fields = ResourceSchema.of(shapes, ontology).fields(Set.of(SPECIAL));

        assertEquals(Set.of(SPECIAL_FIELD, BASE_FIELD), fields);
    }

    @Test
    void theEdgesToATypeComeFromShClassShOrAndRdfsRangeOnItOrASuperclass() {
        Graph shapes = RDF_FACTORY.createGraph();
        IRI classShape = RDF_FACTORY.createIRI(SHAPES + "Holder-shaped");
        shapes.add(classShape, PATH, SHAPED_EDGE);
        shapes.add(classShape, SHACL_CLASS, BASE);
        IRI orShape = RDF_FACTORY.createIRI(SHAPES + "Holder-either");
        IRI alternative = RDF_FACTORY.createIRI(SHAPES + "Holder-either-special");
        IRI otherAlternative = RDF_FACTORY.createIRI(SHAPES + "Holder-either-other");
        IRI firstCell = RDF_FACTORY.createIRI(SHAPES + "cell-1");
        IRI secondCell = RDF_FACTORY.createIRI(SHAPES + "cell-2");
        shapes.add(orShape, PATH, EITHER_EDGE);
        shapes.add(orShape, RDF_FACTORY.createIRI(SHACL + "or"), firstCell);
        shapes.add(firstCell, VocabRdf.FIRST, otherAlternative);
        shapes.add(firstCell, VocabRdf.REST, secondCell);
        shapes.add(secondCell, VocabRdf.FIRST, alternative);
        shapes.add(secondCell, VocabRdf.REST, VocabRdf.NIL);
        shapes.add(otherAlternative, SHACL_CLASS, OTHER_CLASS);
        shapes.add(alternative, SHACL_CLASS, SPECIAL);
        IRI unrelatedShape = RDF_FACTORY.createIRI(SHAPES + "Holder-other");
        shapes.add(unrelatedShape, PATH, UNRELATED_FIELD);
        shapes.add(unrelatedShape, SHACL_CLASS, OTHER_CLASS);
        Graph ontology = RDF_FACTORY.createGraph();
        ontology.add(SPECIAL, SUB_CLASS_OF, BASE);
        ontology.add(RANGED_EDGE, RDF_FACTORY.createIRI(VocabRdfs.NAMESPACE + "range"), BASE);

        Set<IRI> edges = ResourceSchema.of(shapes, ontology).edgesTo(Set.of(SPECIAL));

        assertEquals(Set.of(SHAPED_EDGE, EITHER_EDGE, RANGED_EDGE), edges);
    }

    @Test
    void theStatusFieldOfATypeIsReadOffTheShapeOfASuperclass() {
        Graph shapes = statusShapes();
        Graph ontology = RDF_FACTORY.createGraph();
        ontology.add(SPECIAL, SUB_CLASS_OF, BASE);

        ResourceSchema.StatusField status = ResourceSchema.of(shapes, ontology).statusField(Set.of(SPECIAL))
                .orElseThrow();

        assertEquals(STATE, status.property());
        assertEquals(OPEN, status.initial());
        assertEquals(List.of(CONDITION_SHAPE), status.transition(OPEN, DONE).orElseThrow().conditions());
        assertTrue(status.transition(DONE, OPEN).orElseThrow().conditions().isEmpty());
        assertTrue(status.transition(OPEN, CLOSED).isEmpty());
        assertTrue(status.deletableIn(OPEN));
        assertFalse(status.deletableIn(DONE));
    }

    @Test
    void aTypeWithoutStatusRuleDataHasNoStatusField() {
        Graph shapes = statusShapes();
        nodeShape(shapes, "Unrelated", OTHER_CLASS, UNRELATED_FIELD);

        assertTrue(ResourceSchema.of(shapes, RDF_FACTORY.createGraph()).statusField(Set.of(OTHER_CLASS)).isEmpty());
    }

    @Test
    void aStatusFieldNamingNoDeletableStatusLeavesDeletionOpen() {
        Graph shapes = statusShapes();
        removeAll(shapes, STATE_SHAPE, RDF_FACTORY.createIRI(ArkresVocabulary.DELETABLE_IN), OPEN);

        ResourceSchema.StatusField status = ResourceSchema.of(shapes, RDF_FACTORY.createGraph())
                .statusField(Set.of(BASE)).orElseThrow();

        assertTrue(status.deletableIn(DONE));
    }

    @Test
    void aTransitionWithoutTargetStatusFailsTheSchema() {
        Graph shapes = statusShapes();
        BlankNode broken = RDF_FACTORY.createBlankNode();
        shapes.add(STATE_SHAPE, RDF_FACTORY.createIRI(ArkresVocabulary.TRANSITION), broken);
        shapes.add(broken, RDF_FACTORY.createIRI(ArkresVocabulary.FROM_STATUS), DONE);

        IllegalStateException failure = assertThrows(IllegalStateException.class,
                () -> ResourceSchema.of(shapes, RDF_FACTORY.createGraph()));

        assertTrue(failure.getMessage().contains(ArkresVocabulary.TO_STATUS), failure.getMessage());
    }

    @Test
    void aTransitionOnAShapeThatMarksNoStatusFieldFailsTheSchema() {
        Graph shapes = statusShapes();
        removeAll(shapes, STATE_SHAPE, RDF_FACTORY.createIRI(ArkresVocabulary.INITIAL_STATUS), OPEN);

        IllegalStateException failure = assertThrows(IllegalStateException.class,
                () -> ResourceSchema.of(shapes, RDF_FACTORY.createGraph()));

        assertTrue(failure.getMessage().contains(ArkresVocabulary.INITIAL_STATUS), failure.getMessage());
    }

    @Test
    void aConditionThatIsNoNamedShapeFailsTheSchema() {
        Graph shapes = statusShapes();
        BlankNode transition = RDF_FACTORY.createBlankNode();
        shapes.add(STATE_SHAPE, RDF_FACTORY.createIRI(ArkresVocabulary.TRANSITION), transition);
        shapes.add(transition, RDF_FACTORY.createIRI(ArkresVocabulary.FROM_STATUS), DONE);
        shapes.add(transition, RDF_FACTORY.createIRI(ArkresVocabulary.TO_STATUS), CLOSED);
        shapes.add(transition, RDF_FACTORY.createIRI(ArkresVocabulary.CONDITION), RDF_FACTORY.createBlankNode());

        IllegalStateException failure = assertThrows(IllegalStateException.class,
                () -> ResourceSchema.of(shapes, RDF_FACTORY.createGraph()));

        assertTrue(failure.getMessage().contains(ArkresVocabulary.CONDITION), failure.getMessage());
    }

    @Test
    void aConditionNamingNoDeclaredShapeFailsTheSchema() {
        Graph shapes = statusShapes();
        removeAll(shapes, CONDITION_SHAPE, null, null);

        IllegalStateException failure = assertThrows(IllegalStateException.class,
                () -> ResourceSchema.of(shapes, RDF_FACTORY.createGraph()));

        assertTrue(failure.getMessage().contains(CONDITION_SHAPE.getIRIString()), failure.getMessage());
    }

    @Test
    void aConditionWithATargetOfItsOwnFailsTheSchema() {
        Graph shapes = statusShapes();
        shapes.add(CONDITION_SHAPE, RDF_FACTORY.createIRI(SHACL + "targetClass"), BASE);

        IllegalStateException failure = assertThrows(IllegalStateException.class,
                () -> ResourceSchema.of(shapes, RDF_FACTORY.createGraph()));

        assertTrue(failure.getMessage().contains("no target of its own"), failure.getMessage());
    }

    @Test
    void twoStatusFieldsAcrossTheClassHierarchyFailTheSchema() {
        Graph shapes = statusShapes();
        IRI special = RDF_FACTORY.createIRI(SHAPES + "Special");
        IRI specialState = RDF_FACTORY.createIRI(SHAPES + "Special-state");
        shapes.add(special, RDF_FACTORY.createIRI(SHACL + "targetClass"), SPECIAL);
        shapes.add(special, RDF_FACTORY.createIRI(SHACL + "property"), specialState);
        shapes.add(specialState, PATH, UNRELATED_FIELD);
        shapes.add(specialState, RDF_FACTORY.createIRI(ArkresVocabulary.INITIAL_STATUS), OPEN);
        Graph ontology = RDF_FACTORY.createGraph();
        ontology.add(SPECIAL, SUB_CLASS_OF, BASE);

        IllegalStateException failure = assertThrows(IllegalStateException.class,
                () -> ResourceSchema.of(shapes, ontology));

        assertTrue(failure.getMessage().contains(SPECIAL.getIRIString()), failure.getMessage());
    }

    @Test
    void aClassInheritingTwoStatusFieldsFromTwoSuperclassesFailsTheSchema() {
        Graph shapes = statusShapes();
        IRI other = RDF_FACTORY.createIRI(SHAPES + "Other");
        IRI otherState = RDF_FACTORY.createIRI(SHAPES + "Other-state");
        shapes.add(other, RDF_FACTORY.createIRI(SHACL + "targetClass"), OTHER_CLASS);
        shapes.add(other, RDF_FACTORY.createIRI(SHACL + "property"), otherState);
        shapes.add(otherState, PATH, UNRELATED_FIELD);
        shapes.add(otherState, RDF_FACTORY.createIRI(ArkresVocabulary.INITIAL_STATUS), OPEN);
        Graph ontology = RDF_FACTORY.createGraph();
        ontology.add(SPECIAL, SUB_CLASS_OF, BASE);
        ontology.add(SPECIAL, SUB_CLASS_OF, OTHER_CLASS);

        IllegalStateException failure = assertThrows(IllegalStateException.class,
                () -> ResourceSchema.of(shapes, ontology));

        assertTrue(failure.getMessage().contains(SPECIAL.getIRIString()), failure.getMessage());
    }

    @Test
    void aNodeTypedWithTwoUnrelatedClassesWithStatusFieldsIsRejected() {
        Graph shapes = statusShapes();
        IRI other = RDF_FACTORY.createIRI(SHAPES + "Other");
        IRI otherState = RDF_FACTORY.createIRI(SHAPES + "Other-state");
        shapes.add(other, RDF_FACTORY.createIRI(SHACL + "targetClass"), OTHER_CLASS);
        shapes.add(other, RDF_FACTORY.createIRI(SHACL + "property"), otherState);
        shapes.add(otherState, PATH, UNRELATED_FIELD);
        shapes.add(otherState, RDF_FACTORY.createIRI(ArkresVocabulary.INITIAL_STATUS), OPEN);
        ResourceSchema schema = ResourceSchema.of(shapes, RDF_FACTORY.createGraph());

        SubmitRejectedException rejected = assertThrows(SubmitRejectedException.class,
                () -> schema.statusField(Set.of(BASE, OTHER_CLASS)));

        assertTrue(rejected.getMessage().contains(STATE.getIRIString()), rejected.getMessage());
        assertTrue(rejected.getMessage().contains(UNRELATED_FIELD.getIRIString()), rejected.getMessage());
    }

    @Test
    void aStatusOfTheRuleDataOutsideTheFieldsShInFailsTheSchema() {
        Graph shapes = statusShapes();
        shapes.add(STATE_SHAPE, RDF_FACTORY.createIRI(SHACL + "in"), list(shapes, OPEN));

        IllegalStateException failure = assertThrows(IllegalStateException.class,
                () -> ResourceSchema.of(shapes, RDF_FACTORY.createGraph()));

        assertTrue(failure.getMessage().contains(DONE.getIRIString()), failure.getMessage());
        assertTrue(failure.getMessage().contains("sh:in"), failure.getMessage());
    }

    @Test
    void statusesWithinTheFieldsShInPassTheSchema() {
        Graph shapes = statusShapes();
        shapes.add(STATE_SHAPE, RDF_FACTORY.createIRI(SHACL + "in"), list(shapes, OPEN, DONE));

        assertEquals(OPEN, ResourceSchema.of(shapes, RDF_FACTORY.createGraph()).statusField(Set.of(BASE))
                .orElseThrow().initial());
    }

    @Test
    void twoStatusFieldsOnOneTypeFailTheSchema() {
        Graph shapes = statusShapes();
        IRI second = RDF_FACTORY.createIRI(SHAPES + "Base-other");
        shapes.add(RDF_FACTORY.createIRI(SHAPES + "Base"), RDF_FACTORY.createIRI(SHACL + "property"), second);
        shapes.add(second, PATH, UNRELATED_FIELD);
        shapes.add(second, RDF_FACTORY.createIRI(ArkresVocabulary.INITIAL_STATUS), OPEN);

        IllegalStateException failure = assertThrows(IllegalStateException.class,
                () -> ResourceSchema.of(shapes, RDF_FACTORY.createGraph()));

        assertTrue(failure.getMessage().contains(BASE.getIRIString()), failure.getMessage());
    }

    private static Graph statusShapes() {
        Graph shapes = RDF_FACTORY.createGraph();
        IRI node = RDF_FACTORY.createIRI(SHAPES + "Base");
        shapes.add(node, RDF_FACTORY.createIRI(SHACL + "targetClass"), BASE);
        shapes.add(node, RDF_FACTORY.createIRI(SHACL + "property"), STATE_SHAPE);
        shapes.add(STATE_SHAPE, PATH, STATE);
        shapes.add(STATE_SHAPE, RDF_FACTORY.createIRI(ArkresVocabulary.INITIAL_STATUS), OPEN);
        shapes.add(STATE_SHAPE, RDF_FACTORY.createIRI(ArkresVocabulary.DELETABLE_IN), OPEN);
        BlankNode toDone = transition(shapes, OPEN, DONE);
        shapes.add(toDone, RDF_FACTORY.createIRI(ArkresVocabulary.CONDITION), CONDITION_SHAPE);
        shapes.add(CONDITION_SHAPE, VocabRdf.TYPE, RDF_FACTORY.createIRI(SHACL + "NodeShape"));
        transition(shapes, DONE, OPEN);
        return shapes;
    }

    private static BlankNode list(final Graph shapes, final IRI... items) {
        BlankNode head = RDF_FACTORY.createBlankNode();
        BlankNode cell = head;
        for (int index = 0; index < items.length; index++) {
            shapes.add(cell, VocabRdf.FIRST, items[index]);
            BlankNode next = RDF_FACTORY.createBlankNode();
            if (index == items.length - 1) {
                shapes.add(cell, VocabRdf.REST, VocabRdf.NIL);
            } else {
                shapes.add(cell, VocabRdf.REST, next);
                cell = next;
            }
        }
        return head;
    }

    private static void removeAll(final Graph graph, final IRI subject, final IRI predicate, final IRI object) {
        graph.stream(subject, predicate, object).toList().forEach(graph::remove);
    }

    private static BlankNode transition(final Graph shapes, final IRI from, final IRI to) {
        BlankNode transition = RDF_FACTORY.createBlankNode();
        shapes.add(STATE_SHAPE, RDF_FACTORY.createIRI(ArkresVocabulary.TRANSITION), transition);
        shapes.add(transition, RDF_FACTORY.createIRI(ArkresVocabulary.FROM_STATUS), from);
        shapes.add(transition, RDF_FACTORY.createIRI(ArkresVocabulary.TO_STATUS), to);
        return transition;
    }

    private static void nodeShape(final Graph shapes, final String name, final IRI target, final IRI field) {
        IRI node = RDF_FACTORY.createIRI(SHAPES + name);
        IRI property = RDF_FACTORY.createIRI(SHAPES + name + "-field");
        shapes.add(node, RDF_FACTORY.createIRI(SHACL + "targetClass"), target);
        shapes.add(node, RDF_FACTORY.createIRI(SHACL + "property"), property);
        shapes.add(property, PATH, field);
    }

    private static Graph owningShape() {
        Graph shapes = RDF_FACTORY.createGraph();
        shapes.add(OWNING_SHAPE, PATH, CHILD_EDGE);
        shapes.add(OWNING_SHAPE, RDF_FACTORY.createIRI(ArkresVocabulary.CHILD_KIND), RDF_FACTORY.createLiteral("Child"));
        shapes.add(OWNING_SHAPE, RDF_FACTORY.createIRI(ArkresVocabulary.ORDERED_BY),
                RDF_FACTORY.createIRI("https://example.org/vocab#position"));
        return shapes;
    }
}
