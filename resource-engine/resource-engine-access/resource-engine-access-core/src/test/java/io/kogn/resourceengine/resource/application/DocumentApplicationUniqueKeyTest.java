// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package io.kogn.resourceengine.resource.application;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.Test;

import io.kogn.rdf.terms.BlankNode;
import io.kogn.rdf.terms.Graph;
import io.kogn.rdf.terms.IRI;
import io.kogn.rdf.terms.RDF;
import io.kogn.rdf.terms.RDFTerm;
import io.kogn.rdf.terms.SimpleRdf;
import io.kogn.rdf.terms.vocab.VocabDct;
import io.kogn.rdf.terms.vocab.VocabRdf;

import io.kogn.resourceengine.kernel.ResourceId;
import io.kogn.resourceengine.resource.domain.ArkresVocabulary;
import io.kogn.resourceengine.resource.domain.ResourceIriBase;
import io.kogn.resourceengine.resource.domain.ResourceSchema;
import io.kogn.resourceengine.resource.domain.SubmitRejectedException;
import io.kogn.resourceengine.resource.domain.SubmittedDocument;

/**
 * The unique keys of the engine, driven by rule data alone: a resource the document creates, or whose
 * key fields it changes, is rejected when another resource of the key's type holds the same values
 * in every key field after the document - stored or written by the same document. The fixture key
 * compares {@code from} and {@code to} as an unordered pair while {@code kind} is {@code Strong}
 * ({@code arkres:unorderedPair}): a link of that kind holds the key of a link from its target to its
 * source as well, a {@code Weak} one does not. Fixture shapes, no namespace of a bounded context; the
 * shipped key of the context relationship is pinned by {@code DomainModellingRulesRealStoreTest}.
 */
class DocumentApplicationUniqueKeyTest {

    private static final RDF RDF_FACTORY = new SimpleRdf();
    private static final String VOCAB = "https://example.org/vocab#";
    private static final String SHAPES = "https://example.org/shapes#";
    private static final String SHACL = "http://www.w3.org/ns/shacl#";
    private static final String STORE = "https://example.org/store/";

    private static final IRI NODE = vocab("Node");
    private static final IRI LINK = vocab("Link");
    private static final IRI SPECIAL_LINK = vocab("SpecialLink");
    private static final IRI WIRE = vocab("Wire");
    private static final IRI FROM = vocab("from");
    private static final IRI TO = vocab("to");
    private static final IRI KIND = vocab("kind");
    private static final IRI NOTE = vocab("note");
    private static final IRI STRONG = vocab("Strong");
    private static final IRI WEAK = vocab("Weak");

    private static final ResourceSchema SCHEMA = ResourceSchema.of(shapes(), ontology());

    private final FakeBatch batch = new FakeBatch();
    private final Graph document = RDF_FACTORY.createGraph();
    private final IRI first = storedNode("N-1");
    private final IRI second = storedNode("N-2");
    private final IRI third = storedNode("N-3");

    @Test
    void aCreateHoldingTheKeyOfAStoredResourceIsRejectedNamingIt() {
        // given
        IRI stored = storedLink("L-1", first, second, STRONG);
        link(first, second, STRONG);

        // when
        SubmitRejectedException rejected = assertThrows(SubmitRejectedException.class, this::apply);

        // then
        assertTrue(rejected.getMessage().contains("L-1 " + stored.getIRIString() + " already holds the same "
                + FROM.getIRIString() + ", " + KIND.getIRIString() + ", " + TO.getIRIString()), rejected.getMessage());
        assertTrue(rejected.getMessage().contains(ArkresVocabulary.UNIQUE_KEY + " of " + LINK.getIRIString()),
                rejected.getMessage());
        assertTrue(rejected.getMessage().contains("(created by this document)"), rejected.getMessage());
        assertTrue(batch.created.isEmpty());
    }

    @Test
    void aCreateDifferingFromEveryStoredResourceInOneKeyFieldIsAccepted() {
        // given
        storedLink("L-1", first, second, STRONG);
        storedLink("L-2", second, first, STRONG);
        storedLink("L-3", first, third, STRONG);
        link(first, second, WEAK);

        // when / then
        assertDoesNotThrow(this::apply);
        assertEquals(1, batch.created.size());
    }

    @Test
    void twoCreatesHoldingTheSameKeyInOneDocumentAreRejectedOnce() {
        // given
        link(first, second, STRONG);
        link(first, second, STRONG);

        // when
        SubmitRejectedException rejected = assertThrows(SubmitRejectedException.class, this::apply);

        // then
        assertEquals(1, occurrences(rejected.getMessage(), " already holds the same "), rejected.getMessage());
        assertTrue(batch.created.isEmpty());
    }

    @Test
    void anUpdateChangingAKeyFieldIntoTheKeyOfAnotherResourceIsRejected() {
        // given
        storedLink("L-1", first, second, STRONG);
        IRI changed = storedLink("L-2", first, second, WEAK);
        BlankNode values = update(changed);
        document.add(values, KIND, STRONG);

        // when
        SubmitRejectedException rejected = assertThrows(SubmitRejectedException.class, this::apply);

        // then
        assertTrue(rejected.getMessage().startsWith("L-2 " + changed.getIRIString() + " is not written: L-1 "),
                rejected.getMessage());
        assertTrue(batch.updated.isEmpty());
    }

    @Test
    void anUpdateLeavingTheKeyOfAStoredDuplicateAsItIsIsAccepted() {
        // given
        storedLink("L-1", first, second, STRONG);
        IRI duplicate = storedLink("L-2", first, second, STRONG);
        BlankNode values = update(duplicate);
        document.add(values, NOTE, RDF_FACTORY.createLiteral("kept apart on purpose"));

        // when / then
        assertDoesNotThrow(this::apply);
        assertTrue(batch.updated.containsKey(duplicate));
    }

    @Test
    void aCreateTakingTheKeyOfAResourceTheSameDocumentDeletesIsAccepted() {
        // given
        IRI stored = storedLink("L-1", first, second, STRONG);
        delete(stored);
        link(first, second, STRONG);

        // when / then
        assertDoesNotThrow(this::apply);
        assertEquals(List.of(stored), batch.deleted);
    }

    @Test
    void aCreateTakingTheKeyAStoredResourceGivesUpInTheSameDocumentIsAccepted() {
        // given
        IRI stored = storedLink("L-1", first, second, STRONG);
        BlankNode values = update(stored);
        document.add(values, KIND, WEAK);
        link(first, second, STRONG);

        // when / then
        assertDoesNotThrow(this::apply);
    }

    @Test
    void aResourceOfASubclassOfTheKeyTypeHoldingTheSameValuesIsADuplicate() {
        // given
        IRI stored = storedLink("L-1", first, second, STRONG);
        forget(stored, VocabRdf.TYPE);
        batch.add(stored, VocabRdf.TYPE, SPECIAL_LINK);
        link(first, second, STRONG);

        // when / then
        assertThrows(SubmitRejectedException.class, this::apply);
    }

    @Test
    void aResourceOfAnotherTypeHoldingTheSameValuesIsNoDuplicate() {
        // given
        IRI wire = RDF_FACTORY.createIRI(STORE + "wire");
        batch.add(wire, VocabRdf.TYPE, WIRE);
        batch.add(wire, FROM, first);
        batch.add(wire, TO, second);
        batch.add(wire, KIND, STRONG);
        link(first, second, STRONG);

        // when / then
        assertDoesNotThrow(this::apply);
    }

    @Test
    void aCreateMirroringAStoredResourceWhoseKindMakesThePairUnorderedIsRejectedNamingIt() {
        // given
        IRI stored = storedLink("L-1", first, second, STRONG);
        link(second, first, STRONG);

        // when
        SubmitRejectedException rejected = assertThrows(SubmitRejectedException.class, this::apply);

        // then
        assertTrue(rejected.getMessage().contains("L-1 " + stored.getIRIString() + " already holds the same "
                + FROM.getIRIString() + ", " + KIND.getIRIString() + ", " + TO.getIRIString()
                + " with " + FROM.getIRIString() + " and " + TO.getIRIString() + " swapped, which count as the same"
                + " in either order because " + KIND.getIRIString() + " holds " + List.of(STRONG)
                + ", one of " + List.of(STRONG)), rejected.getMessage());
        assertTrue(batch.created.isEmpty());
    }

    @Test
    void aCreateMirroringAStoredResourceWhoseKindKeepsThePairOrderedIsAccepted() {
        // given
        storedLink("L-1", first, second, WEAK);
        link(second, first, WEAK);

        // when / then
        assertDoesNotThrow(this::apply);
        assertEquals(1, batch.created.size());
    }

    @Test
    void aCreateMirroringAStoredResourceOfAnotherKindIsAccepted() {
        // given
        storedLink("L-1", first, second, STRONG);
        link(second, first, WEAK);

        // when / then
        assertDoesNotThrow(this::apply);
    }

    @Test
    void anUpdateChangingAPairFieldSoTheResourceMirrorsAnotherIsRejectedNamingIt() {
        // given
        storedLink("L-1", first, second, STRONG);
        IRI changed = storedLink("L-2", second, third, STRONG);
        BlankNode values = update(changed);
        document.add(values, TO, first);

        // when
        SubmitRejectedException rejected = assertThrows(SubmitRejectedException.class, this::apply);

        // then
        assertTrue(rejected.getMessage().startsWith("L-2 " + changed.getIRIString() + " is not written: L-1 "),
                rejected.getMessage());
        assertTrue(rejected.getMessage().contains(" swapped"), rejected.getMessage());
        assertTrue(batch.updated.isEmpty());
    }

    @Test
    void anUpdateChangingTheKindSoThePairTurnsUnorderedAndMirrorsAnotherIsRejected() {
        // given
        storedLink("L-1", first, second, STRONG);
        IRI changed = storedLink("L-2", second, first, WEAK);
        BlankNode values = update(changed);
        document.add(values, KIND, STRONG);

        // when
        SubmitRejectedException rejected = assertThrows(SubmitRejectedException.class, this::apply);

        // then
        assertTrue(rejected.getMessage().startsWith("L-2 " + changed.getIRIString() + " is not written: L-1 "),
                rejected.getMessage());
        assertTrue(batch.updated.isEmpty());
    }

    @Test
    void twoCreatesMirroringEachOtherInOneDocumentAreRejectedOnce() {
        // given
        link(first, second, STRONG);
        link(second, first, STRONG);

        // when
        SubmitRejectedException rejected = assertThrows(SubmitRejectedException.class, this::apply);

        // then
        assertEquals(1, occurrences(rejected.getMessage(), " already holds the same "), rejected.getMessage());
        assertTrue(batch.created.isEmpty());
    }

    @Test
    void anUpdateLeavingTheKeyOfAStoredMirroredPairAsItIsIsAccepted() {
        // given
        storedLink("L-1", first, second, STRONG);
        IRI mirror = storedLink("L-2", second, first, STRONG);
        BlankNode values = update(mirror);
        document.add(values, NOTE, RDF_FACTORY.createLiteral("kept apart on purpose"));

        // when / then
        assertDoesNotThrow(this::apply);
        assertTrue(batch.updated.containsKey(mirror));
    }

    @Test
    void swappingThePairOfAResourceWhoseKindMakesItUnorderedLeavesItsKeyAndIsAccepted() {
        // given
        storedLink("L-1", first, second, STRONG);
        IRI mirror = storedLink("L-2", second, first, STRONG);
        BlankNode values = update(mirror);
        document.add(values, FROM, first);
        document.add(values, TO, second);

        // when / then
        assertDoesNotThrow(this::apply);
        assertTrue(batch.updated.containsKey(mirror));
    }

    @Test
    void aResourceWithoutAValueInAKeyFieldIsNotCompared() {
        // given
        IRI stored = storedLink("L-1", first, second, STRONG);
        forget(stored, KIND);
        BlankNode link = create(LINK);
        document.add(link, FROM, first);
        document.add(link, TO, second);

        // when / then
        assertDoesNotThrow(this::apply);
    }

    private void apply() {
        new DocumentApplication(SubmittedDocument.of(document, SCHEMA, new ResourceIriBase(STORE)),
                SCHEMA, batch,
                () -> ResourceId.of(STORE + UUID.randomUUID()), LocalDate.EPOCH).apply();
    }

    private void link(final IRI from, final IRI to, final IRI kind) {
        BlankNode link = create(LINK);
        document.add(link, FROM, from);
        document.add(link, TO, to);
        document.add(link, KIND, kind);
    }

    private BlankNode create(final IRI type) {
        BlankNode activity = RDF_FACTORY.createBlankNode();
        BlankNode resource = RDF_FACTORY.createBlankNode();
        document.add(activity, VocabRdf.TYPE, arkres(ArkresVocabulary.CREATE));
        document.add(activity, arkres(ArkresVocabulary.OBJECT), resource);
        document.add(resource, VocabRdf.TYPE, type);
        return resource;
    }

    private BlankNode update(final IRI resource) {
        BlankNode activity = RDF_FACTORY.createBlankNode();
        BlankNode values = RDF_FACTORY.createBlankNode();
        document.add(activity, VocabRdf.TYPE, arkres(ArkresVocabulary.UPDATE));
        document.add(activity, arkres(ArkresVocabulary.OBJECT), resource);
        document.add(activity, arkres(ArkresVocabulary.SET), values);
        return values;
    }

    private void delete(final IRI resource) {
        BlankNode activity = RDF_FACTORY.createBlankNode();
        document.add(activity, VocabRdf.TYPE, arkres(ArkresVocabulary.DELETE));
        document.add(activity, arkres(ArkresVocabulary.OBJECT), resource);
    }

    private IRI storedNode(final String code) {
        IRI resource = RDF_FACTORY.createIRI(STORE + code);
        batch.add(resource, VocabRdf.TYPE, NODE);
        batch.add(resource, VocabDct.IDENTIFIER, RDF_FACTORY.createLiteral(code));
        return resource;
    }

    private IRI storedLink(final String code, final IRI from, final IRI to, final IRI kind) {
        IRI resource = RDF_FACTORY.createIRI(STORE + code);
        batch.add(resource, VocabRdf.TYPE, LINK);
        batch.add(resource, VocabDct.IDENTIFIER, RDF_FACTORY.createLiteral(code));
        batch.add(resource, FROM, from);
        batch.add(resource, TO, to);
        batch.add(resource, KIND, kind);
        return resource;
    }

    private void forget(final IRI subject, final IRI property) {
        batch.store().stream(subject, property, null).toList().forEach(batch.store()::remove);
    }

    private static int occurrences(final String text, final String part) {
        return text.split(java.util.regex.Pattern.quote(part), -1).length - 1;
    }

    private static Graph shapes() {
        Graph shapes = RDF_FACTORY.createGraph();
        shapes.add(NODE, VocabRdf.TYPE, arkres(ArkresVocabulary.RESOURCE_TYPE));
        shapes.add(NODE, arkres(ArkresVocabulary.CODE_PREFIX), literal("N-"));
        shapes.add(LINK, VocabRdf.TYPE, arkres(ArkresVocabulary.RESOURCE_TYPE));
        shapes.add(LINK, arkres(ArkresVocabulary.CODE_PREFIX), literal("L-"));
        shapes.add(WIRE, VocabRdf.TYPE, arkres(ArkresVocabulary.RESOURCE_TYPE));
        BlankNode key = RDF_FACTORY.createBlankNode();
        shapes.add(LINK, arkres(ArkresVocabulary.UNIQUE_KEY), key);
        for (IRI field : List.of(FROM, TO, KIND)) {
            shapes.add(key, arkres(ArkresVocabulary.KEY_FIELD), field);
        }
        BlankNode pair = RDF_FACTORY.createBlankNode();
        shapes.add(key, arkres(ArkresVocabulary.UNORDERED_PAIR), pair);
        shapes.add(pair, arkres(ArkresVocabulary.PAIR_FIELD), FROM);
        shapes.add(pair, arkres(ArkresVocabulary.PAIR_FIELD), TO);
        shapes.add(pair, arkres(ArkresVocabulary.WHEN_FIELD), KIND);
        shapes.add(pair, arkres(ArkresVocabulary.WHEN_VALUE), STRONG);
        IRI nodeShape = RDF_FACTORY.createIRI(SHAPES + "Node");
        shapes.add(nodeShape, shacl("targetClass"), NODE);
        for (IRI type : List.of(LINK, WIRE)) {
            IRI typeShape = RDF_FACTORY.createIRI(SHAPES + local(type));
            shapes.add(typeShape, shacl("targetClass"), type);
            for (IRI field : List.of(FROM, TO, KIND, NOTE)) {
                IRI property = RDF_FACTORY.createIRI(SHAPES + local(type) + "-" + local(field));
                shapes.add(typeShape, shacl("property"), property);
                shapes.add(property, shacl("path"), field);
                if (FROM.equals(field) || TO.equals(field)) {
                    shapes.add(property, shacl("class"), NODE);
                }
            }
        }
        return shapes;
    }

    private static Graph ontology() {
        Graph ontology = RDF_FACTORY.createGraph();
        ontology.add(SPECIAL_LINK, RDF_FACTORY.createIRI("http://www.w3.org/2000/01/rdf-schema#subClassOf"), LINK);
        return ontology;
    }

    private static String local(final IRI iri) {
        return iri.getIRIString().substring(VOCAB.length());
    }

    private static IRI vocab(final String localName) {
        return RDF_FACTORY.createIRI(VOCAB + localName);
    }

    private static IRI arkres(final String iri) {
        return RDF_FACTORY.createIRI(iri);
    }

    private static IRI shacl(final String localName) {
        return RDF_FACTORY.createIRI(SHACL + localName);
    }

    private static RDFTerm literal(final String text) {
        return RDF_FACTORY.createLiteral(text);
    }
}
