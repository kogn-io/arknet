// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package io.kogn.resourceengine.resource.adapter.kogniordf;

import static io.kogn.resourceengine.resource.adapter.kogniordf.OnRdf4j.RESOURCES;
import static io.kogn.resourceengine.resource.adapter.kogniordf.OnRdf4j.TURTLE;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;
import java.time.Clock;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Stream;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

import io.kogn.rdf.dataset.hosting.DatasetLifecycle;
import io.kogn.rdf.dataset.hosting.DatasetStoreConfig;
import io.kogn.rdf.rdf4j.dataset.hosting.DatasetLifecycleRdf4j;
import io.kogn.rdf.terms.BlankNode;
import io.kogn.rdf.terms.Graph;
import io.kogn.rdf.terms.IRI;
import io.kogn.rdf.terms.SimpleRdf;
import io.kogn.rdf.terms.vocab.VocabDct;
import io.kogn.rdf.terms.vocab.VocabRdf;

import io.kogn.resourceengine.kernel.DisplayLocale;
import io.kogn.resourceengine.kernel.UuidResourceIdFactory;
import io.kogn.resourceengine.permission.User;
import io.kogn.resourceengine.persistence.StoreReader;
import io.kogn.resourceengine.persistence.testsupport.LibraryVocabulary;
import io.kogn.resourceengine.resource.application.SubmitService;
import io.kogn.resourceengine.resource.application.port.in.DescribeResourceType;
import io.kogn.resourceengine.resource.application.port.in.FieldDescription.Kind;
import io.kogn.resourceengine.resource.application.port.in.FieldDescription.Presence;
import io.kogn.resourceengine.resource.application.port.in.ResourceTypeDescription;
import io.kogn.resourceengine.resource.application.port.in.SubmittedChange;
import io.kogn.resourceengine.resource.application.port.out.Authorship;
import io.kogn.resourceengine.resource.domain.ResourceIriBase;
import io.kogn.resourceengine.resource.domain.ResourceSchema;
import io.kogn.resourceengine.resource.rendering.application.ReadService;
import io.kogn.resourceengine.resource.rendering.application.port.in.HistoryReading;
import io.kogn.resourceengine.resource.rendering.application.port.in.ReadResources;
import io.kogn.resourceengine.resource.rendering.application.port.in.RenderedField;
import io.kogn.resourceengine.resource.rendering.application.port.in.RenderedResource;
import io.kogn.resourceengine.resource.rendering.application.port.in.RenderedValue;
import io.kogn.resourceengine.resource.rendering.application.port.in.ResourceHistory;
import io.kogn.resourceengine.resource.rendering.application.port.in.ResourceReading;

/**
 * The generic read against the example shapes and a real store: every resource type reads back what
 * its {@code describe} example wrote, and the reader port answers each of its reads in one
 * transaction of the real store.
 */
class ResourceReadRealStoreTest {

    private static final DescribeResourceType DESCRIBER =
            RESOURCES.describer(DisplayLocale.DEFAULT);
    private static final ResourceSchema SCHEMA = RESOURCES.schema();
    private static final SimpleRdf RDF = new SimpleRdf();
    private static final String LIB = LibraryVocabulary.NAMESPACE;
    private static final String TOP = LibraryVocabulary.TOPICS_NAMESPACE;
    private static final String POLICY_CLASS = LIB + "Policy";
    private static final String EFFECT = LIB + "effect";
    private static final String SEE_ALSO = LIB + "seeAlso";

    @TempDir
    Path storageRoot;

    private DatasetLifecycle lifecycle;
    private SubmitService submit;
    private ReadResources read;
    private ResourceHistory history;

    @BeforeEach
    void setUp() {
        lifecycle = new DatasetLifecycleRdf4j(DatasetStoreConfig.persistentDefault(), storageRoot);
        submit = new SubmitService(SCHEMA, RESOURCES.over(lifecycle, DisplayLocale.DEFAULT),
                TURTLE, new UuidResourceIdFactory(ExampleIris.STORE.resourceBase()),
                new ResourceIriBase(ExampleIris.STORE.resourceBase()),
                RESOURCES.prefixes(), KognioRdfResourceRepositoryFactory.handles(lifecycle, ExampleIris.STORE),
                Clock.systemDefaultZone());
        ReadService reading = new ReadService(RESOURCES.stored(lifecycle), RESOURCES.types(), DisplayLocale.DEFAULT);
        read = reading;
        history = reading;
    }

    @AfterEach
    void tearDown() {
        lifecycle.shutDownAll();
    }

    static Stream<String> resourceTypes() {
        return DESCRIBER.catalog(null).types().stream().map(type -> type.name());
    }

    @ParameterizedTest
    @MethodSource("resourceTypes")
    void everyTypeReadsBackWhatItsExampleWrote(final String type) {
        // given
        ResourceTypeDescription description = DESCRIBER.describe(type, "en");
        Optional<String> codePrefix = description.summary().codePrefix();
        SubmittedChange created = submit.submit(SubmitRealStoreTest.DATASET, description.example()).changes().stream()
                .filter(change -> codePrefix.map(prefix -> change.code() != null && change.code().startsWith(prefix))
                        .orElse(change.code() == null))
                .findFirst().orElseThrow();
        String handle = created.code() != null ? created.code() : created.iri();

        // when
        RenderedResource resource = found(handle);

        // then
        assertEquals(handle, resource.handle());
        assertEquals(description.summary().label(), resource.typeLabel());
        IRI typeIri = new SimpleRdf().createIRI(description.summary().iri());
        assertEquals(!SCHEMA.labelFields(Set.of(typeIri)).isEmpty(), resource.label().isPresent(),
                resource.toString());
        if (resource.label().isEmpty()) {
            assertEquals(resource.typeLabel() + " " + handle, resource.displayLabel());
        }
        assertTrue(resource.created().isPresent(), "every write publishes");
        description.fields().stream().filter(field -> field.kind() == Kind.CHILDREN).forEach(owned -> assertTrue(
                values(resource.fields(), owned.iri()).stream().allMatch(RenderedValue.Child.class::isInstance),
                owned.name()));
        assertTrue(resource.fields().stream().map(RenderedField::iri).toList()
                .containsAll(description.fields().stream()
                        .filter(field -> field.presence() == Presence.REQUIRED)
                        .map(field -> field.iri())
                        .toList()),
                "every required field the example wrote is rendered");
    }

    @Test
    void theLabelIsTheFieldTheShapeOfTheTypeMarks() {
        // given
        submit.submit(SubmitRealStoreTest.DATASET, "[] a arkres:Create ; arkres:object _:book .\n"
                + "_:book a lib:Book ; lib:title \"Moby-Dick\"@en ; lib:summary \"A captain hunts a whale.\"@en ;"
                + " lib:chapter [ lib:position 1 ; lib:heading \"Loomings\"@en ] .\n");

        // when
        RenderedResource book = found("BOOK-1");

        // then
        assertEquals("Moby-Dick", book.displayLabel());
    }

    @Test
    void childrenComeInOrderAndASymmetricEdgeIsReadFromBothEnds() {
        // given
        submit.submit(SubmitRealStoreTest.DATASET, policy("\"Lend novels\"@en",
                "lib:effect " + effect(2, "Second.") + " , " + effect(1, "First.")));
        submit.submit(SubmitRealStoreTest.DATASET, policy("\"Lend atlases\"@en",
                "lib:effect " + effect(1, "Only.") + " ; lib:seeAlso <POLICY-1>"));

        // when
        RenderedResource first = found("POLICY-1");

        // then
        assertEquals("Lend novels", first.displayLabel());
        List<RenderedValue> effects = values(first.fields(), EFFECT);
        assertEquals(List.of(Optional.of(1), Optional.of(2)),
                effects.stream().map(child -> ((RenderedValue.Child) child).position()).toList());
        RenderedValue.Reference related = (RenderedValue.Reference) values(first.fields(), SEE_ALSO).get(0);
        assertEquals("POLICY-2", related.handle());
        assertEquals("Lend atlases", related.label());
        assertTrue(first.incoming().stream().noneMatch(field -> field.iri().equals(SEE_ALSO)));
    }

    @Test
    void aDeletedResourceAnswersWithItsDeletionAndHistory() {
        // given
        submit.submit(SubmitRealStoreTest.DATASET, policy("\"Lend novels\"@en", "lib:effect "
                + effect(1, "Only.")));
        submit.submit(SubmitRealStoreTest.DATASET, "[] a arkres:Delete ; arkres:object <POLICY-1> .");

        // when
        ResourceReading reading = read.read(SubmitRealStoreTest.DATASET, User.NOT_NAMED,
                List.of("POLICY-1"), "en", false).get(0);
        HistoryReading entries = history.history(SubmitRealStoreTest.DATASET, User.NOT_NAMED, "POLICY-1", "en");

        // then
        ResourceReading.Deleted deleted = assertInstanceOf(ResourceReading.Deleted.class, reading);
        assertTrue(deleted.deletedAt().isPresent());
        assertEquals(Optional.of("POLICY-1"), deleted.code());
        assertFalse(deleted.lastVersion().isEmpty());
        assertOwnedEffect(deleted);
        assertEquals("DELETED", entries.publishState());
        assertTrue(entries.entries().get(entries.entries().size() - 1).tombstone());
        assertOwnedEffect(entries.deleted().orElseThrow());
    }

    /** The last version shows the owned child under the resource's own IRI, with its content. */
    private static void assertOwnedEffect(final ResourceReading.Deleted deleted) {
        List<RenderedValue> effects = values(deleted.lastVersion(), EFFECT);
        assertEquals(1, effects.size(), effects.toString());
        RenderedValue.Child child = assertInstanceOf(RenderedValue.Child.class, effects.get(0));
        assertTrue(child.iri().startsWith(deleted.iri() + "#"), child.iri());
        assertEquals(List.of("Only."), values(child.fields(), LIB + "statement").stream()
                .map(value -> assertInstanceOf(RenderedValue.Text.class, value).text())
                .toList());
    }

    @Test
    void theReaderListsATypeAndFindsLiteralsInTheSameStore() {
        // given
        submit.submit(SubmitRealStoreTest.DATASET, policy("\"Lend novels\"@en", "lib:effect "
                + effect(1, "Fewer reminders are sent.")));
        KognioRdfResourceReader reader = new KognioRdfResourceReader(new StoreReader(lifecycle, ExampleIris.STORE),
                ExampleIris.STORE);
        SimpleRdf rdf = new SimpleRdf();

        // when
        Set<IRI> policies = reader.read(SubmitRealStoreTest.DATASET,
                snapshot -> snapshot.typedWith(Set.of(rdf.createIRI(POLICY_CLASS))));
        long hits = reader.read(SubmitRealStoreTest.DATASET, snapshot -> snapshot.literalsContaining("FEWER REMINDERS")
                .size());

        // then
        assertEquals(1, policies.size());
        assertEquals(1, hits);
    }

    @Test
    void anEdgeOutOfTheStoreIsAFieldWithTheExternalIri() {
        // given
        String external = "https://vocab.example.org/commerce#Order";
        submit.submit(SubmitRealStoreTest.DATASET, "[] a arkres:Create ; arkres:object _:t .\n"
                + "_:t a top:Topic ; top:word \"Order\"@en ; top:meaning \"A request to buy.\"@en ;"
                + " top:sameAsIn <" + external + "> .\n");

        // when
        RenderedResource topic = found("TOPIC-1");

        // then
        RenderedValue.Reference target = assertInstanceOf(RenderedValue.Reference.class,
                values(topic.fields(), TOP + "sameAsIn").get(0));
        assertEquals(external, target.iri());
        assertEquals(external, target.handle());
        assertEquals(external, target.label());
        assertTrue(topic.otherStatements().stream().noneMatch(field -> field.iri().startsWith(TOP)),
                topic.otherStatements().toString());
    }

    @Test
    void anEdgeWithAnInverseLabelIsAFieldOfItsTargetUnderThatLabel() {
        // given
        submit.submit(SubmitRealStoreTest.DATASET, "[] a arkres:Create ; arkres:object _:animals .\n"
                + "_:animals a top:Topic ; top:word \"Animals\"@en ; top:meaning \"Living beings.\"@en .\n");
        submit.submit(SubmitRealStoreTest.DATASET, "[] a arkres:Create ; arkres:object _:whales .\n"
                + "_:whales a top:Topic ; top:word \"Whales\"@en ; top:meaning \"Large sea mammals.\"@en ;"
                + " top:broader <TOPIC-1> .\n");

        // when
        RenderedResource broader = found("TOPIC-1");

        // then
        RenderedField narrower = broader.fields().stream().filter(RenderedField::inverse).findFirst().orElseThrow();
        assertEquals(TOP + "broader", narrower.iri());
        assertEquals("narrower topics", narrower.label());
        assertEquals("TOPIC-2", assertInstanceOf(RenderedValue.Reference.class, narrower.values().get(0)).handle());
        assertTrue(broader.incoming().stream().noneMatch(field -> field.iri().equals(TOP + "broader")));
    }

    @Test
    void aFragmentNoOwnedFieldReachesIsRenderedInPlace() {
        // given: a section with a department node, which no shape describes
        SimpleRdf rdf = new SimpleRdf();
        IRI section = rdf.createIRI("https://example.org/id/0b6c1b70-4a39-4f0e-9d1a-5a7c3e1f2d11");
        IRI department = rdf.createIRI(section.getIRIString() + "#Department");
        Graph slice = rdf.createGraph();
        slice.add(section, VocabRdf.TYPE, rdf.createIRI(LIB + "Section"));
        slice.add(section, VocabDct.IDENTIFIER, rdf.createLiteral("SECTION-1"));
        slice.add(section, rdf.createIRI(LIB + "name"), rdf.createLiteral("Novels", "en"));
        slice.add(section, rdf.createIRI(LIB + "purpose"),
                rdf.createLiteral("Lends novels.", "en"));
        slice.add(section, rdf.createIRI(LIB + "partOf"), department);
        slice.add(department, VocabRdf.TYPE, rdf.createIRI(LIB + "Department"));
        slice.add(department, rdf.createIRI(LIB + "size"), rdf.createIRI(LIB + "Large"));
        RESOURCES.over(lifecycle, DisplayLocale.DEFAULT).writeAll(
                SubmitRealStoreTest.DATASET, Authorship.NONE,
                batch -> batch.create(section, "SECTION-1", slice, rdf.createGraph()));

        // when
        RenderedResource resource = found("SECTION-1");

        // then
        RenderedValue.Child part = assertInstanceOf(RenderedValue.Child.class, values(
                Stream.concat(resource.fields().stream(), resource.otherStatements().stream()).toList(),
                LIB + "partOf").get(0));
        assertEquals(department.getIRIString(), part.iri());
        assertEquals(LIB + "Large", ((RenderedValue.Reference) values(
                Stream.concat(part.fields().stream(), part.otherStatements().stream()).toList(),
                LIB + "size").get(0)).iri());
    }

    @Test
    void anIncomingEdgeFromABlankNodeIsAttributedToTheResourceHoldingIt() {
        // given: SECTION-2 reaches SECTION-1 through a blank node of its own slice, SECTION-1 reaches
        // itself through one
        IRI note = RDF.createIRI("https://example.org/fixture#note");
        IRI mentions = RDF.createIRI("https://example.org/fixture#mentions");
        IRI first = RDF.createIRI("https://example.org/id/1d8b8e52-0c4b-4b8e-9a51-6f0b8f5c1a01");
        IRI second = RDF.createIRI("https://example.org/id/2e9c9f63-1d5c-4c9f-8b62-7a1c9a6d2b02");
        Graph firstSlice = section(first, "SECTION-1");
        BlankNode own = RDF.createBlankNode();
        firstSlice.add(first, note, own);
        firstSlice.add(own, mentions, first);
        Graph secondSlice = section(second, "SECTION-2");
        BlankNode across = RDF.createBlankNode();
        secondSlice.add(second, note, across);
        secondSlice.add(across, mentions, first);
        RESOURCES.over(lifecycle, DisplayLocale.DEFAULT).writeAll(
                SubmitRealStoreTest.DATASET, Authorship.NONE, batch -> {
                    batch.create(first, "SECTION-1", firstSlice, RDF.createGraph());
                    batch.create(second, "SECTION-2", secondSlice, RDF.createGraph());
                });

        // when
        RenderedResource resource = found("SECTION-1");

        // then
        assertEquals(List.of("SECTION-2"), values(resource.incoming(), mentions.getIRIString()).stream()
                .map(value -> assertInstanceOf(RenderedValue.Reference.class, value).handle())
                .toList());
    }

    private static Graph section(final IRI section, final String code) {
        Graph slice = RDF.createGraph();
        slice.add(section, VocabRdf.TYPE, RDF.createIRI(LIB + "Section"));
        slice.add(section, VocabDct.IDENTIFIER, RDF.createLiteral(code));
        slice.add(section, RDF.createIRI(LIB + "name"), RDF.createLiteral(code, "en"));
        slice.add(section, RDF.createIRI(LIB + "purpose"), RDF.createLiteral("Holds one part of the library.", "en"));
        return slice;
    }

    private RenderedResource found(final String handle) {
        return assertInstanceOf(ResourceReading.Found.class,
                read.read(SubmitRealStoreTest.DATASET, User.NOT_NAMED, List.of(handle), "en", false).get(0)).resource();
    }

    private static String policy(final String name, final String more) {
        return "[] a arkres:Create ; arkres:object _:policy .\n_:policy a lib:Policy ;"
                + " lib:name " + name + " ; lib:reason \"Novels are long.\"@en ;"
                + " lib:rule \"A novel is lent for a month.\"@en ; " + more + " .\n";
    }

    private static String effect(final int position, final String text) {
        return "[ lib:position " + position + " ; lib:statement \"" + text + "\"@en ;"
                + " lib:tone lib:Welcome ]";
    }

    private static List<RenderedValue> values(final List<RenderedField> fields, final String property) {
        return fields.stream().filter(field -> field.iri().equals(property))
                .findFirst()
                .map(RenderedField::values)
                .orElseThrow(() -> new AssertionError("no field " + property + " in " + fields));
    }
}
