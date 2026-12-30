// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package io.kogn.resourceengine.resource.application;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import io.kogn.rdf.terms.BlankNode;
import io.kogn.rdf.terms.Graph;
import io.kogn.rdf.terms.IRI;
import io.kogn.rdf.terms.RDF;
import io.kogn.rdf.terms.RDFTerm;
import io.kogn.rdf.terms.SimpleRdf;
import io.kogn.rdf.terms.vocab.VocabDct;
import io.kogn.rdf.terms.vocab.VocabRdf;
import io.kogn.rdf.terms.vocab.VocabXsd;

import io.kogn.resourceengine.kernel.ResourceId;
import io.kogn.resourceengine.resource.application.port.in.SubmittedChange;
import io.kogn.resourceengine.resource.application.port.in.SubmittedChange.Child;
import io.kogn.resourceengine.resource.application.port.in.SubmittedChange.WrittenText;
import io.kogn.resourceengine.resource.domain.ArkresVocabulary;
import io.kogn.resourceengine.resource.domain.ResourceIriBase;
import io.kogn.resourceengine.resource.domain.ResourceSchema;
import io.kogn.resourceengine.resource.domain.SubmittedDocument;

/**
 * What a change says about the languages the document wrote (kogn-io/arknet#863): each multilingual
 * field of a stored resource, and of a child changed in place, with the written languages, those
 * whose text changed, and those the field carried before and still carries. Fixture shapes, no
 * namespace of a bounded context.
 */
class DocumentApplicationWrittenTextsTest {

    private static final RDF RDF_FACTORY = new SimpleRdf();
    private static final String VOCAB = "https://example.org/vocab#";
    private static final String SHAPES = "https://example.org/shapes#";
    private static final String SHACL = "http://www.w3.org/ns/shacl#";
    private static final String STORE = "https://example.org/store/";

    private static final IRI THING = vocab("Thing");
    private static final IRI PART = vocab("Part");
    private static final IRI LABEL = vocab("label");
    private static final IRI REMARK = vocab("remark");
    private static final IRI PARTS = vocab("part");
    private static final IRI CAPTION = vocab("caption");
    private static final IRI POSITION = vocab("position");

    private static final IRI OBJECT = iri(ArkresVocabulary.OBJECT);

    private static final ResourceSchema SCHEMA = ResourceSchema.of(shapes(), RDF_FACTORY.createGraph());

    private static final IRI STORED = iri(STORE + "1");

    private final FakeBatch batch = new FakeBatch();
    private final Graph document = RDF_FACTORY.createGraph();

    @BeforeEach
    void storeAThingInTwoLanguages() {
        batch.add(STORED, VocabRdf.TYPE, THING);
        batch.add(STORED, VocabDct.IDENTIFIER, RDF_FACTORY.createLiteral("T-1"));
        batch.add(STORED, LABEL, text("Whale", "en"));
        batch.add(STORED, LABEL, text("Wal", "de"));
    }

    @Test
    void aCorrectedLanguageIsReportedWithTheLanguagesTheFieldKeeps() {
        // given
        document.add(update(), LABEL, text("Blauwal", "de"));

        // then
        assertEquals(List.of(label(Set.of("de"), Set.of("de"), Set.of("de", "en"))), textsOfTheUpdate());
    }

    @Test
    void theSameTextWrittenAgainIsWrittenButNotChanged() {
        // given
        document.add(update(), LABEL, text("Wal", "de"));

        // then
        assertEquals(List.of(label(Set.of("de"), Set.of(), Set.of("de", "en"))), textsOfTheUpdate());
    }

    @Test
    void aNewLanguageIsNotAmongTheKeptOnes() {
        // given
        document.add(update(), LABEL, text("Baleine", "fr"));

        // then
        assertEquals(List.of(label(Set.of("fr"), Set.of("fr"), Set.of("de", "en"))), textsOfTheUpdate());
    }

    @Test
    void bothLanguagesOfOneDocumentAreWrittenAlsoFromTwoActivities() {
        // given
        document.add(update(), LABEL, text("Blauwal", "de"));
        document.add(update(), LABEL, text("Blue whale", "en"));

        // then
        assertEquals(List.of(label(Set.of("de", "en"), Set.of("de", "en"), Set.of("de", "en"))), textsOfTheUpdate());
    }

    @Test
    void aLanguageTheDocumentRemovesIsNotKept() {
        // given
        listActivity(ArkresVocabulary.REMOVE_FROM, LABEL, text("Whale", "en"));
        listActivity(ArkresVocabulary.REMOVE_FROM, LABEL, text("Wal", "de"));
        listActivity(ArkresVocabulary.ADD_TO, LABEL, text("Blauwal", "de"));

        // then
        assertEquals(List.of(label(Set.of("de"), Set.of("de"), Set.of("de"))), textsOfTheUpdate());
    }

    @Test
    void aFieldThatIsNotMultilingualIsNotReported() {
        // given
        document.add(update(), REMARK, text("seen", "en"));

        // then
        assertEquals(List.of(), textsOfTheUpdate());
    }

    @Test
    void languageTagsAreComparedInLowerCase() {
        // given
        batch.add(STORED, LABEL, text("Walfisch", "de-ch"));
        document.add(update(), LABEL, text("Blauwal", "de-CH"));

        // then
        assertEquals(List.of(label(Set.of("de-ch"), Set.of("de-ch"), Set.of("de", "de-ch", "en"))), textsOfTheUpdate());
    }

    @Test
    void aCreatedResourceReportsNoText() {
        // given
        BlankNode activity = RDF_FACTORY.createBlankNode();
        BlankNode thing = RDF_FACTORY.createBlankNode();
        document.add(activity, VocabRdf.TYPE, iri(ArkresVocabulary.CREATE));
        document.add(activity, OBJECT, thing);
        document.add(thing, VocabRdf.TYPE, THING);
        document.add(thing, LABEL, text("Schiff", "de"));

        // then
        assertEquals(List.of(), textsOfTheUpdate());
    }

    @Test
    void eachChildChangedInPlaceIsReportedOnItsOwn() {
        // given: the first child carries both languages, the second only German
        storedPart(1, text("Head", "en"), text("Kopf", "de"));
        storedPart(2, text("Schwanz", "de"));
        updateIn(1, text("Schaedel", "de"));
        updateIn(2, text("Fluke", "de"));

        // then
        assertEquals(List.of(caption(1, Set.of("de"), Set.of("de"), Set.of("de", "en")),
                caption(2, Set.of("de"), Set.of("de"), Set.of("de"))), textsOfTheUpdate());
    }

    @Test
    void aKeptChildIsNamedByItsPositionAfterTheDocument() {
        // given
        storedPart(1, text("Head", "en"));
        storedPart(2, text("Tail", "en"), text("Schwanz", "de"));
        removePart(1);
        updateIn(2, text("Fluke", "de"));

        // then
        assertEquals(List.of(caption(1, Set.of("de"), Set.of("de"), Set.of("de", "en"))), textsOfTheUpdate());
    }

    @Test
    void aListReplacedAsAWholeReportsNoText() {
        // given
        storedPart(1, text("Head", "en"), text("Kopf", "de"));
        removePart(1);
        BlankNode part = RDF_FACTORY.createBlankNode();
        document.add(part, CAPTION, text("Schaedel", "de"));
        document.add(part, POSITION, integer(1));
        listActivity(ArkresVocabulary.ADD_TO, PARTS, part);

        // then
        assertEquals(List.of(), textsOfTheUpdate());
    }

    private List<WrittenText> textsOfTheUpdate() {
        List<SubmittedChange> changes = new DocumentApplication(
                SubmittedDocument.of(document, SCHEMA, new ResourceIriBase(STORE)), SCHEMA, batch,
                () -> ResourceId.of(STORE + UUID.randomUUID()), LocalDate.of(2026, 1, 1)).apply();
        assertEquals(1, changes.size());
        return changes.getFirst().texts();
    }

    private static WrittenText label(final Set<String> written, final Set<String> changed, final Set<String> kept) {
        return new WrittenText(Optional.empty(), LABEL.getIRIString(), written, changed, kept);
    }

    private static WrittenText caption(final int position, final Set<String> written, final Set<String> changed,
            final Set<String> kept) {
        return new WrittenText(Optional.of(new Child(PARTS.getIRIString(), position)), CAPTION.getIRIString(),
                written, changed, kept);
    }

    private BlankNode update() {
        BlankNode activity = RDF_FACTORY.createBlankNode();
        BlankNode values = RDF_FACTORY.createBlankNode();
        document.add(activity, VocabRdf.TYPE, iri(ArkresVocabulary.UPDATE));
        document.add(activity, OBJECT, STORED);
        document.add(activity, iri(ArkresVocabulary.SET), values);
        return values;
    }

    private BlankNode activityOn(final String type, final IRI field) {
        BlankNode activity = RDF_FACTORY.createBlankNode();
        document.add(activity, VocabRdf.TYPE, iri(type));
        document.add(activity, OBJECT, STORED);
        document.add(activity, iri(ArkresVocabulary.FIELD), field);
        return activity;
    }

    private void listActivity(final String type, final IRI field, final RDFTerm value) {
        document.add(activityOn(type, field), iri(ArkresVocabulary.VALUE), value);
    }

    private void removePart(final int position) {
        document.add(activityOn(ArkresVocabulary.REMOVE_FROM, PARTS), iri(ArkresVocabulary.POSITION),
                integer(position));
    }

    private void updateIn(final int position, final RDFTerm caption) {
        BlankNode activity = activityOn(ArkresVocabulary.UPDATE_IN, PARTS);
        BlankNode values = RDF_FACTORY.createBlankNode();
        document.add(activity, iri(ArkresVocabulary.POSITION), integer(position));
        document.add(activity, iri(ArkresVocabulary.SET), values);
        document.add(values, CAPTION, caption);
    }

    private void storedPart(final int position, final RDFTerm... captions) {
        IRI part = iri(STORED.getIRIString() + "#Part-" + position);
        batch.add(STORED, PARTS, part);
        batch.add(part, VocabRdf.TYPE, PART);
        batch.add(part, POSITION, integer(position));
        for (RDFTerm caption : captions) {
            batch.add(part, CAPTION, caption);
        }
    }

    private static Graph shapes() {
        Graph shapes = RDF_FACTORY.createGraph();
        shapes.add(THING, VocabRdf.TYPE, iri(ArkresVocabulary.RESOURCE_TYPE));
        shapes.add(THING, iri(ArkresVocabulary.CODE_PREFIX), RDF_FACTORY.createLiteral("T-"));
        property(shapes, THING, LABEL, true);
        property(shapes, THING, REMARK, false);
        IRI owned = property(shapes, THING, PARTS, false);
        shapes.add(owned, iri(SHACL + "class"), PART);
        shapes.add(owned, iri(ArkresVocabulary.CHILD_KIND), RDF_FACTORY.createLiteral("Part"));
        shapes.add(owned, iri(ArkresVocabulary.ORDERED_BY), POSITION);
        property(shapes, PART, CAPTION, true);
        property(shapes, PART, POSITION, false);
        return shapes;
    }

    private static IRI property(final Graph shapes, final IRI target, final IRI field, final boolean multilingual) {
        IRI node = iri(SHAPES + target.getIRIString().substring(VOCAB.length()));
        IRI property = iri(node.getIRIString() + "-" + field.getIRIString().substring(VOCAB.length()));
        shapes.add(node, iri(SHACL + "targetClass"), target);
        shapes.add(node, iri(SHACL + "property"), property);
        shapes.add(property, iri(SHACL + "path"), field);
        if (multilingual) {
            shapes.add(property, iri(SHACL + "uniqueLang"), RDF_FACTORY.createLiteral("true", VocabXsd.BOOLEAN));
        }
        return property;
    }

    private static IRI vocab(final String localName) {
        return iri(VOCAB + localName);
    }

    private static IRI iri(final String iri) {
        return RDF_FACTORY.createIRI(iri);
    }

    private static RDFTerm text(final String text, final String language) {
        return RDF_FACTORY.createLiteral(text, language);
    }

    private static RDFTerm integer(final int number) {
        return RDF_FACTORY.createLiteral(Integer.toString(number), VocabXsd.INTEGER);
    }
}
