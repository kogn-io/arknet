// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package de.hauschel.arknet.mcp.dataset;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import de.hauschel.arknet.kernel.DisplayLocale;
import de.hauschel.arknet.kernel.ProjectId;
import de.hauschel.arknet.mcp.ArknetMcpConfiguration;
import de.hauschel.arknet.mcp.SubmitSeed;
import de.hauschel.arknet.persistence.ContentGraph;
import de.hauschel.arknet.persistence.MappingTableStep;
import de.hauschel.arknet.persistence.SchemaMigration;
import de.hauschel.arknet.persistence.SchemaMigrationReport;
import de.hauschel.arknet.persistence.SchemaMigrationStep;
import de.hauschel.arknet.persistence.SchemaMigrationSteps;
import de.hauschel.arknet.persistence.SchemaStateException;
import de.hauschel.arknet.persistence.ShaclWriteGate;
import de.hauschel.arknet.persistence.Slices;
import de.hauschel.arknet.persistence.VersionedWriteFunnel;
import de.hauschel.arknet.resource.adapter.kogniordf.KognioRdfResourceRepositoryFactory;
import de.hauschel.arknet.resource.application.ReadService;
import de.hauschel.arknet.resource.application.port.in.HistoryReading;
import de.hauschel.arknet.resource.application.port.in.RenderedField;
import de.hauschel.arknet.resource.application.port.in.RenderedResource;
import de.hauschel.arknet.resource.application.port.in.RenderedValue;
import de.hauschel.arknet.resource.application.port.in.ResourceReading;
import io.kogn.rdf.dataset.hosting.DatasetHandle;
import io.kogn.rdf.dataset.hosting.DatasetId;
import io.kogn.rdf.dataset.hosting.DatasetLifecycle;
import io.kogn.rdf.terms.Graph;
import io.kogn.rdf.terms.IRI;
import io.kogn.rdf.terms.ReadableGraph;
import io.kogn.rdf.terms.SimpleRdf;
import io.kogn.rdf.terms.vocab.VocabDct;
import io.kogn.rdf.versioning.PublishState;
import java.io.IOException;
import java.io.InputStream;
import java.io.StringReader;
import java.io.StringWriter;
import java.io.UncheckedIOException;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.eclipse.rdf4j.model.Model;
import org.eclipse.rdf4j.model.Resource;
import org.eclipse.rdf4j.model.Statement;
import org.eclipse.rdf4j.model.Value;
import org.eclipse.rdf4j.model.ValueFactory;
import org.eclipse.rdf4j.model.impl.LinkedHashModel;
import org.eclipse.rdf4j.model.impl.SimpleValueFactory;
import org.eclipse.rdf4j.model.util.Models;
import org.eclipse.rdf4j.rio.RDFFormat;
import org.eclipse.rdf4j.rio.Rio;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.ApplicationContext;

/**
 * The startup migration against a store a released arknet actually wrote, not one rebuilt through
 * this version's services: {@code legacy-layout-v0.12.0.trig} is a frozen {@code project_export} of
 * a synthetic project from the v0.12.0 image. Its graphs are loaded as they are, migrated, and the
 * content graph must then hold every triple of them - only the child IRIs renamed - and the read
 * path must show the resources back.
 *
 * <p>Only steps 0000 and 0900 run, never the classpath list between them: those steps belong to
 * components that retire them.</p>
 *
 * <p>The class and property IRIs below are spelled out as v0.12.0 stored them, for the reason the
 * migration spells out its own: a test of a migration step reads the vocabulary of the layout it
 * migrates, not the live constants.</p>
 */
class LegacyLayoutMigrationReleaseDumpTest {

    private static final String DUMP = "legacy-layout-v0.12.0.trig";
    private static final ProjectId PROJECT = new ProjectId("legacy-v0-12-0");
    private static final DatasetId DATASET = new DatasetId(PROJECT.value());
    private static final String EN = "en";
    private static final DisplayLocale ENGLISH = new DisplayLocale(Locale.ENGLISH, Locale.ENGLISH);
    private static final String GLOSSARY_SCHEME = "https://w3id.org/arknet/model/glossary";

    /** The edges from a resource to a child the migration renames, as v0.12.0 stored them. */
    private static final Set<String> CHILD_EDGES = Set.of(
            "https://w3id.org/arknet/requirements#acceptanceCriterion",
            "https://w3id.org/arknet/requirements#mainStep",
            "https://w3id.org/arknet/requirements#extensionStep",
            "https://w3id.org/arknet/architecture#consequence",
            "https://w3id.org/arknet/architecture#consideredOption",
            "https://w3id.org/arknet/ddd#partOf");

    private static final ValueFactory VALUES = SimpleValueFactory.getInstance();

    private static final String VOCABULARY_RENAMES = "0900-vocabulary-renames";
    private static final String PROCESS = "https://w3id.org/arknet/process#";
    private static final String ACTOR = "https://w3id.org/arknet/actor#";
    private static final String ARCH = "https://w3id.org/arknet/architecture#";
    private static final String REQ = "https://w3id.org/arknet/requirements#";

    /** The table of step 0900 as frozen for 0.13.0 (#745, #442), all three parts, spelled out. */
    private static final Map<String, String> VOCABULARY_RENAMES_TABLE = Map.ofEntries(
            Map.entry(PROCESS + "Actor", ACTOR + "Actor"),
            Map.entry(PROCESS + "HumanActor", ACTOR + "HumanActor"),
            Map.entry(PROCESS + "SystemActor", ACTOR + "SystemActor"),
            Map.entry(PROCESS + "LegalActor", ACTOR + "LegalActor"),
            Map.entry(PROCESS + "GroupActor", ACTOR + "GroupActor"),
            Map.entry(PROCESS + "Role", ACTOR + "Role"),
            Map.entry(PROCESS + "filledBy", ACTOR + "filledBy"),
            Map.entry(ARCH + "ArchitectureDecisionRecord", ARCH + "ADR"),
            Map.entry(ARCH + "adrContext", ARCH + "context"),
            Map.entry(ARCH + "adrDecision", ARCH + "decision"),
            Map.entry(ARCH + "adrStatus", ARCH + "status"),
            Map.entry(ARCH + "consequenceStatement", ARCH + "statement"),
            Map.entry(ARCH + "optionRationale", ARCH + "rationale"),
            Map.entry(ARCH + "optionOutcome", ARCH + "outcome"),
            Map.entry(REQ + "useCaseGoal", REQ + "goal"),
            Map.entry(REQ + "useCasePrecondition", REQ + "precondition"),
            Map.entry(REQ + "useCasePostcondition", REQ + "postcondition"),
            Map.entry(REQ + "constraintStatement", REQ + "statement"),
            Map.entry(REQ + "stepRealises", REQ + "realises"),
            Map.entry(REQ + "position", "https://w3id.org/arknet/core#position"));

    /** Every violation of the current rules in the migrated v0.12.0 store, focus node left out, sorted; none today. */
    private static final List<String> EXPECTED_VIOLATIONS_OF_THE_RELEASED_LAYOUT = List.of();

    @TempDir
    Path storageDir;

    private final ApplicationContextRunner contextRunner = new ApplicationContextRunner()
            .withUserConfiguration(ArknetMcpConfiguration.class);

    @Test
    void everyResourceOfTheReleasedLayoutIsMigratedAndNothingIsDroppedButTheSchemeDeclaration() {
        loadDump();

        LegacyLayoutRun run = migrateDirectly(vocabularyRenames());
        LegacyLayoutMigrationReport report = run.moved();

        assertThat(run.outcome()).isEqualTo(SchemaMigrationReport.Outcome.MIGRATED);
        assertThat(report.resourcesByType()).containsExactlyInAnyOrderEntriesOf(Map.of(
                "requirement", 2, "constraint", 2, "use case", 1, "glossary term", 3, "bounded context", 2,
                "context relationship", 1, "architecture decision", 3, "actor", 2, "role", 2));
        assertThat(report.droppedEdges()).isEmpty();
        assertThat(report.droppedSubjects()).singleElement().asString().contains(GLOSSARY_SCHEME);
        // the end state is checked once, as a whole: ADR-2, related to ADR-1, which ADR-3 supersedes,
        // is checked with ADR-3 as stored, not with a bare type of it (#779)
        assertThat(run.schema().violations()).isEmpty();
        assertThat(report.convertedCriteria()).isEmpty();
        assertThat(report.retainedCodes()).containsExactly("TERM-4");
    }

    @Test
    void theContentGraphHoldsEveryTripleOfTheReleasedLayoutWithOnlyTheChildIrisRenamed() {
        Model legacy = loadDump();

        migrateDirectly();

        Model expected = new LinkedHashModel();
        legacy.stream()
                .filter(statement -> !LegacyLayoutFixture.PROVENANCE.equals(String.valueOf(statement.getContext())))
                .filter(statement -> !GLOSSARY_SCHEME.equals(statement.getSubject().stringValue()))
                .forEach(statement -> expected.add(statement.getSubject(), statement.getPredicate(),
                        statement.getObject()));
        Set<Value> legacyChildren = expected.stream()
                .filter(statement -> CHILD_EDGES.contains(statement.getPredicate().stringValue()))
                .map(Statement::getObject)
                .collect(Collectors.toSet());
        Model migrated = contentGraph();
        Set<Value> migratedChildren = migrated.stream()
                .map(Statement::getSubject)
                .filter(subject -> subject.stringValue().contains("#"))
                .collect(Collectors.toSet());

        assertThat(migratedChildren).hasSameSizeAs(legacyChildren);
        assertThat(Models.isomorphic(blankNodes(expected, legacyChildren), blankNodes(migrated, migratedChildren)))
                .as("content graph equals the released layout up to the child IRIs")
                .isTrue();
    }

    @Test
    void theReadPathShowsTheMigratedResourcesWithTheirChildrenAndEdges() {
        loadDump();
        migrateDirectly(vocabularyRenames());

        DatasetLifecycle raw = KognioRdfResourceRepositoryFactory.persistentLifecycle(storageDir);
        try {
            VersionedWriteFunnel funnel = new VersionedWriteFunnel(raw, KognioRdfResourceRepositoryFactory.gate(
                    ENGLISH), ContentGraph.GRAPH_IRI, VersionedWriteFunnel.DEFAULT_WRITE_CONFLICT);
            List<String> resources = resourceIris(raw);
            assertThat(resources).hasSize(18);
            for (String resource : resources) {
                assertThat(funnel.history(DATASET, resource)).as(resource).hasSize(1);
                assertThat(funnel.publishState(DATASET, resource)).as(resource)
                        .isEqualTo(PublishState.PUBLISHED_UNCHANGED);
            }
            ReadService reading = new SubmitSeed(raw).reading(ENGLISH);

            RenderedResource superseded = found(reading, "ADR-1", EN);
            assertThat(superseded.status()).hasValueSatisfying(
                    status -> assertThat(status.iri()).isEqualTo(ARCH + "Superseded"));
            assertThat(handles(values(superseded, ARCH + "supersededBy"))).containsExactly("ADR-3");
            assertThat(values(superseded, ARCH + "consequence")).hasSize(2);
            assertThat(values(superseded, ARCH + "consideredOption")).hasSize(2);
            assertThat(values(superseded, ARCH + "addressesRequirement")).hasSize(1);
            assertThat(values(superseded, ARCH + "affectsContext")).hasSize(1);
            assertThat(values(superseded, ARCH + "usesTerm")).hasSize(1);
            RenderedResource related = found(reading, "ADR-2", EN);
            assertThat(handles(Stream.concat(values(related, ARCH + "relatedTo").stream(),
                    incoming(related, ARCH + "relatedTo").stream()).toList())).containsExactly("ADR-1");

            assertThat(handles(values(found(reading, "ROLE-1", EN), ACTOR + "filledBy"))).containsExactly("ACTOR-1");

            RenderedResource useCase = found(reading, "UC1", "de");
            assertThat(values(useCase, REQ + "goal")).singleElement().isInstanceOfSatisfying(RenderedValue.Text.class,
                    goal -> assertThat(goal.text()).isEqualTo("Der Empfaenger erfaehrt, wo das Paket ist."));
            assertThat(values(useCase, REQ + "mainStep")).hasSize(2);
            assertThat(values(useCase, REQ + "extensionStep")).hasSize(1);
            assertThat(values(useCase, REQ + "supportingRole")).hasSize(1);
            assertThat(values(useCase, "http://open-services.net/ns/rm#constrainedBy")).hasSize(1);

            assertThat(values(found(reading, "TERM-1", "de"), "http://www.w3.org/2004/02/skos/core#definition"))
                    .singleElement().isInstanceOfSatisfying(RenderedValue.Text.class, definition -> assertThat(
                            definition.text()).isEqualTo("Ein versiegeltes Paket, das zur Zustellung uebergeben wird."));
        } finally {
            raw.shutDownAll();
        }
    }

    /**
     * The released layout, migrated, against the current rules of every resource type - the gate the
     * schema migration checks a changed resource against. The list below is every violation the
     * migrated v0.12.0 store has today. A change that makes a stored resource fail a rule it passed
     * turns this test red, and the pull request changing the list has to say what happens to such a
     * stored resource: a step heals it, the refusal on its next write names the way out, or no stored
     * resource can have that form.
     *
     * <p>Never change the list just to turn the test green: an entry added without one of those three
     * answers is a stored resource that silently stops being writable for every user who upgrades.</p>
     */
    @Test
    void theMigratedReleasedLayoutViolatesTheCurrentRulesOnlyWhereThisListSays() {
        loadDump();
        migrateDirectly(vocabularyRenames());

        Graph content;
        DatasetLifecycle raw = KognioRdfResourceRepositoryFactory.persistentLifecycle(storageDir);
        try (DatasetHandle handle = raw.acquire(DATASET)) {
            content = handle.transactor().inTransaction(tx ->
                    Slices.copyOf(tx.snapshot(new SimpleRdf().createIRI(ContentGraph.GRAPH_IRI))));
        } finally {
            raw.shutDownAll();
        }
        ShaclWriteGate currentRules = KognioRdfResourceRepositoryFactory.gate(ENGLISH);

        assertThat(violations(currentRules, content)).containsExactlyElementsOf(
                EXPECTED_VIOLATIONS_OF_THE_RELEASED_LAYOUT);
        // the check is not vacuous: without their business codes the same resources fail the rules
        content.stream(null, VocabDct.IDENTIFIER, null).toList().forEach(content::remove);
        assertThat(violations(currentRules, content)).isNotEmpty();
    }

    private static List<String> violations(ShaclWriteGate gate, ReadableGraph content) {
        return gate.focusedViolations(content, new SimpleRdf().createGraph()).stream()
                .map(violation -> violation.description().replaceAll("^focusNode=[^,]*, ", ""))
                .sorted()
                .toList();
    }

    @Test
    void theDaemonRefusesADatasetThatRecordsAMigrationStepItDoesNotKnow() {
        loadDump();
        migrateDirectly();
        DatasetLifecycle raw = KognioRdfResourceRepositoryFactory.persistentLifecycle(storageDir);
        try (DatasetHandle handle = raw.acquire(DATASET)) {
            handle.transactor().inTransaction(tx -> {
                SchemaMigration.stamp(tx, List.of("9999-from-a-later-version"), java.time.Instant.now());
                return null;
            });
        } finally {
            raw.shutDownAll();
        }

        inDaemon(context -> assertThatThrownBy(() -> context.getBean(DatasetLifecycle.class).acquire(DATASET))
                .isInstanceOf(SchemaStateException.class)
                .hasMessageContaining("9999-from-a-later-version"));
    }

    /**
     * Step 0900 is found on the daemon's classpath, its three parts read as the one table frozen
     * above, and a step or acceptance criterion carrying both {@code position} properties keeps its own.
     */
    @Test
    void theDaemonCarriesTheVocabularyRenamesWithEveryPartOfTheirTable() {
        MappingTableStep renames = vocabularyRenames();

        assertThat(renames.renames()).isEqualTo(VOCABULARY_RENAMES_TABLE);
        assertThat(renames.oldWins()).isEqualTo(Map.of(REQ + "position",
                Set.of(REQ + "Step", REQ + "AcceptanceCriterion")));
    }

    /**
     * The released layout after steps 0000 and 0900: no triple names an IRI the table renamed away
     * (#745 acceptance).
     */
    @Test
    void noRenamedIriIsLeftAfterStep0900() {
        loadDump();

        LegacyLayoutRun run = migrateDirectly(vocabularyRenames());

        assertThat(run.outcome()).isEqualTo(SchemaMigrationReport.Outcome.MIGRATED);
        assertThat(contentSnapshot().stream()
                .filter(triple -> VOCABULARY_RENAMES_TABLE.containsKey(triple.getPredicate().getIRIString())
                        || triple.getObject() instanceof IRI object
                                && VOCABULARY_RENAMES_TABLE.containsKey(object.getIRIString()))
                .toList()).isEmpty();
    }

    /**
     * The history keeps the vocabulary each version was written in (#739): a resource migrated by
     * step 0000 in one start and renamed by step 0900 in the next still answers its history with
     * both versions and its reading with its fields.
     */
    @Test
    void aResourceWhoseEarlierVersionPredatesTheRenamesIsReadWithItsWholeHistory() {
        loadDump();
        migrateDirectly();

        DatasetLifecycle raw = KognioRdfResourceRepositoryFactory.persistentLifecycle(storageDir);
        try {
            SchemaMigrationReport renamed = LegacyLayoutRun.schemaMigration(raw, storageDir,
                    List.of(new LegacyLayoutMigration(), vocabularyRenames())).migrate(raw, DATASET);
            assertThat(renamed.steps()).containsExactly(VOCABULARY_RENAMES);
            ReadService reading = new SubmitSeed(raw).reading(ENGLISH);

            HistoryReading history = reading.history(PROJECT, "ADR-1", EN);
            RenderedResource adr = found(reading, "ADR-1", EN);

            assertThat(history.entries()).hasSize(2);
            assertThat(values(adr, ARCH + "context")).singleElement().isInstanceOfSatisfying(RenderedValue.Text.class,
                    context -> assertThat(context.text()).isEqualTo("Tracking needs the full event history of a parcel."));
        } finally {
            raw.shutDownAll();
        }
    }

    private static final Set<String> DROPPED_SINCE_THE_FREEZE = Set.of("http://www.w3.org/2004/02/skos/core#inScheme");

    /**
     * The frozen {@link LegacyLayoutVocabulary#OBJECT_PROPERTIES} were the set the shapes declared
     * when the step was frozen. Should the shapes name other properties one day, the frozen set
     * stays as it is: the migration then has to map its names onto the new ones, and this test maps
     * the shapes' names back through the table of step 0900 (#745). A property whose
     * shape was removed after the freeze is listed in {@link #DROPPED_SINCE_THE_FREEZE} with the
     * step that removed its edges.
     */
    @Test
    void theFrozenObjectPropertiesAreTheOnesTheShapesDeclaredWhenTheStepWasFrozen() {
        DatasetLifecycle raw = KognioRdfResourceRepositoryFactory.persistentLifecycle(storageDir);
        try {
            Set<String> declared = new HashSet<>(new VersionedWriteFunnel(raw,
                    KognioRdfResourceRepositoryFactory.gate(ENGLISH), ContentGraph.GRAPH_IRI,
                    VersionedWriteFunnel.DEFAULT_WRITE_CONFLICT).objectProperties());
            declared.addAll(DROPPED_SINCE_THE_FREEZE);
            // the shapes name the properties after step 0900; the frozen set names them before it
            Map<String, String> before = vocabularyRenames().renames().entrySet().stream()
                    .collect(Collectors.toMap(Map.Entry::getValue, Map.Entry::getKey));
            Set<String> frozenNames = declared.stream()
                    .map(property -> before.getOrDefault(property, property))
                    .collect(Collectors.toSet());

            assertThat(LegacyLayoutVocabulary.OBJECT_PROPERTIES).isEqualTo(frozenNames);
        } finally {
            raw.shutDownAll();
        }
    }

    // --- fixture ------------------------------------------------------------------------------

    /** Loads the graphs of the dump the dataset held into {@link #DATASET}, and returns them. */
    private Model loadDump() {
        Model legacy = new LinkedHashModel();
        parseDump().stream()
                .filter(statement -> statement.getContext() != null
                        && LegacyLayoutVocabulary.GRAPHS
                                .contains(statement.getContext().stringValue()))
                .forEach(legacy::add);
        StringBuilder insert = new StringBuilder("INSERT DATA {\n");
        legacy.contexts().forEach(graph -> {
            Model triples = new LinkedHashModel();
            legacy.filter(null, null, null, graph)
                    .forEach(statement -> triples.add(statement.getSubject(), statement.getPredicate(),
                            statement.getObject()));
            StringWriter ntriples = new StringWriter();
            Rio.write(triples, ntriples, RDFFormat.NTRIPLES);
            insert.append("GRAPH <").append(graph.stringValue()).append("> {\n").append(ntriples).append("}\n");
        });
        insert.append('}');
        DatasetLifecycle raw = KognioRdfResourceRepositoryFactory.persistentLifecycle(storageDir);
        try (DatasetHandle handle = raw.acquire(DATASET)) {
            handle.transactor().inTransaction(tx -> {
                tx.update(insert.toString());
                return null;
            });
            assertThat(LegacyLayoutRun.holdsLegacyLayout(handle)).isTrue();
        } finally {
            raw.shutDownAll();
        }
        return legacy;
    }

    private static Model parseDump() {
        try (InputStream in = LegacyLayoutMigrationReleaseDumpTest.class.getResourceAsStream(DUMP)) {
            assertThat(in).as(DUMP).isNotNull();
            return Rio.parse(in, RDFFormat.TRIG);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private LegacyLayoutRun migrateDirectly(SchemaMigrationStep... later) {
        DatasetLifecycle raw = KognioRdfResourceRepositoryFactory.persistentLifecycle(storageDir);
        try {
            return LegacyLayoutRun.migrate(raw, DATASET, storageDir, later);
        } finally {
            raw.shutDownAll();
        }
    }

    /** Step 0900 as the daemon finds it on its classpath. */
    private static MappingTableStep vocabularyRenames() {
        return (MappingTableStep) SchemaMigrationSteps.fromClasspath(
                        LegacyLayoutMigrationReleaseDumpTest.class.getClassLoader()).steps().stream()
                .filter(step -> step.id().equals(VOCABULARY_RENAMES))
                .findFirst()
                .orElseThrow();
    }

    /** A working copy of the content graph of {@link #DATASET}. */
    private Graph contentSnapshot() {
        DatasetLifecycle raw = KognioRdfResourceRepositoryFactory.persistentLifecycle(storageDir);
        try (DatasetHandle handle = raw.acquire(DATASET)) {
            return handle.transactor().inTransaction(tx ->
                    Slices.copyOf(tx.snapshot(new SimpleRdf().createIRI(ContentGraph.GRAPH_IRI))));
        } finally {
            raw.shutDownAll();
        }
    }

    private Model contentGraph() {
        DatasetLifecycle raw = KognioRdfResourceRepositoryFactory.persistentLifecycle(storageDir);
        try (DatasetHandle handle = raw.acquire(DATASET)) {
            String triples = handle.sparqlQuery().select("SELECT ?s ?p ?o WHERE { GRAPH <" + ContentGraph.GRAPH_IRI
                    + "> { ?s ?p ?o } }")
                    .map(row -> row.getValue("s").orElseThrow().ntriplesString() + " "
                            + row.getValue("p").orElseThrow().ntriplesString() + " "
                            + row.getValue("o").orElseThrow().ntriplesString() + " .")
                    .collect(Collectors.joining("\n"));
            return Rio.parse(new StringReader(triples), RDFFormat.NTRIPLES);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        } finally {
            raw.shutDownAll();
        }
    }

    /** {@code model} with each IRI of {@code children} replaced by one blank node of its own. */
    private static Model blankNodes(Model model, Set<Value> children) {
        Map<Value, Value> blank = new HashMap<>();
        children.forEach(child -> blank.put(child, VALUES.createBNode()));
        Model replaced = new LinkedHashModel();
        model.forEach(statement -> {
            Value subject = blank.getOrDefault(statement.getSubject(), statement.getSubject());
            replaced.add((Resource) subject, statement.getPredicate(),
                    blank.getOrDefault(statement.getObject(), statement.getObject()));
        });
        return replaced;
    }

    private static List<String> resourceIris(DatasetLifecycle lifecycle) {
        try (DatasetHandle handle = lifecycle.acquire(DATASET)) {
            return handle.sparqlQuery().select("SELECT DISTINCT ?s WHERE { GRAPH <" + ContentGraph.GRAPH_IRI
                    + "> { ?s a ?type } FILTER(!CONTAINS(STR(?s), \"#\")) }")
                    .map(row -> ((IRI) row.getValue("s").orElseThrow()).getIRIString())
                    .sorted()
                    .collect(Collectors.toList());
        }
    }

    private static RenderedResource found(ReadService reading, String handle, String locale) {
        ResourceReading read = reading.read(PROJECT, List.of(handle), locale, false).getFirst();
        assertThat(read).as(handle).isInstanceOf(ResourceReading.Found.class);
        return ((ResourceReading.Found) read).resource();
    }

    /** The values {@code resource} shows for the property {@code iri}. */
    private static List<RenderedValue> values(RenderedResource resource, String iri) {
        return resource.fields().stream().filter(field -> field.iri().equals(iri))
                .map(RenderedField::values).flatMap(List::stream).toList();
    }

    /** The values pointing at {@code resource} over the property {@code iri}. */
    private static List<RenderedValue> incoming(RenderedResource resource, String iri) {
        return resource.incoming().stream().filter(field -> field.iri().equals(iri))
                .map(RenderedField::values).flatMap(List::stream).toList();
    }

    private static List<String> handles(List<RenderedValue> values) {
        return values.stream().map(value -> ((RenderedValue.Reference) value).handle()).toList();
    }

    private void inDaemon(Consumer<ApplicationContext> work) {
        contextRunner.withPropertyValues("arknet.rdf.storage=" + storageDir).run(context -> {
            assertThat(context).hasNotFailed();
            work.accept(context);
        });
    }
}
