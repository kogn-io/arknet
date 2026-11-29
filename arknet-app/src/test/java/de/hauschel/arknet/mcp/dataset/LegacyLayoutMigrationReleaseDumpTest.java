// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package de.hauschel.arknet.mcp.dataset;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import de.hauschel.arknet.actor.adapter.kogniordf.KognioRdfActorRepositoryFactory;
import de.hauschel.arknet.adr.adapter.kogniordf.KognioRdfAdrRepositoryFactory;
import de.hauschel.arknet.bc.adapter.kogniordf.KognioRdfBoundedContextRepositoryFactory;
import de.hauschel.arknet.bc.adapter.kogniordf.migration.SubdomainFlatStep;
import de.hauschel.arknet.bc.adapter.kogniordf.KognioRdfContextRelationshipRepositoryFactory;
import de.hauschel.arknet.uc.adapter.kogniordf.KognioRdfUseCaseRepositoryFactory;
import de.hauschel.arknet.ul.adapter.kogniordf.KognioRdfTermRepositoryFactory;
import de.hauschel.arknet.actor.application.RoleService;
import de.hauschel.arknet.actor.application.port.in.RoleDetail;
import de.hauschel.arknet.actor.domain.RoleCode;
import de.hauschel.arknet.adr.application.AdrService;
import de.hauschel.arknet.adr.application.port.in.AdrDetail;
import de.hauschel.arknet.adr.domain.AdrCode;
import de.hauschel.arknet.adr.domain.AdrStatus;
import de.hauschel.arknet.dm.shared.TermCode;
import de.hauschel.arknet.kernel.DisplayLocale;
import de.hauschel.arknet.kernel.ProjectId;
import de.hauschel.arknet.mcp.ArknetMcpConfiguration;
import de.hauschel.arknet.persistence.ContentGraph;
import de.hauschel.arknet.persistence.MappingTableStep;
import de.hauschel.arknet.persistence.SchemaMigration;
import de.hauschel.arknet.persistence.SchemaMigrationReport;
import de.hauschel.arknet.persistence.SchemaMigrationStep;
import de.hauschel.arknet.persistence.SchemaMigrationSteps;
import de.hauschel.arknet.persistence.SchemaStateException;
import de.hauschel.arknet.persistence.ShaclWriteGate;
import de.hauschel.arknet.persistence.Slices;
import de.hauschel.arknet.resource.adapter.kogniordf.KognioRdfResourceRepositoryFactory;
import de.hauschel.arknet.persistence.VersionedWriteFunnel;
import de.hauschel.arknet.prj.application.ProjectService;
import de.hauschel.arknet.prj.domain.Anchor;
import de.hauschel.arknet.prj.domain.AnchorType;
import de.hauschel.arknet.resource.adapter.mcp.ResourceReadMcpTools;
import de.hauschel.arknet.req.adapter.kogniordf.KognioRdfRequirementRepositoryFactory;
import de.hauschel.arknet.uc.application.UseCaseService;
import de.hauschel.arknet.uc.domain.UseCase;
import de.hauschel.arknet.uc.domain.UseCaseCode;
import de.hauschel.arknet.ul.application.TermService;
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
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;
import java.util.function.Predicate;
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
import org.eclipse.rdf4j.model.vocabulary.RDF;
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
 * content graph must then hold every triple of them - only the child IRIs renamed - and every
 * service must read the resources back.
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
    private static final String ARKDDD = "https://w3id.org/arknet/ddd#";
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
    void theServicesReadTheMigratedResourcesWithTheirChildrenAndEdges() {
        loadDump();

        inDaemon(context -> {
            VersionedWriteFunnel funnel = context.getBean("requirementsWriteFunnel", VersionedWriteFunnel.class);
            List<String> resources = resourceIris(context.getBean(DatasetLifecycle.class));
            assertThat(resources).hasSize(18);
            for (String resource : resources) {
                assertThat(funnel.history(DATASET, resource)).as(resource).hasSize(1);
                assertThat(funnel.publishState(DATASET, resource)).as(resource)
                        .isEqualTo(PublishState.PUBLISHED_UNCHANGED);
            }

            AdrService adrs = context.getBean(AdrService.class);
            AdrDetail superseded = adrs.get(PROJECT, new AdrCode("ADR-1"), EN).orElseThrow();
            assertThat(superseded.adr().status()).isEqualTo(AdrStatus.SUPERSEDED);
            assertThat(superseded.supersededBy()).containsExactly(new AdrCode("ADR-3"));
            assertThat(superseded.adr().consequences()).hasSize(2);
            assertThat(superseded.adr().consideredOptions()).hasSize(2);
            assertThat(superseded.adr().addressesRequirements()).hasSize(1);
            assertThat(superseded.adr().affectsContexts()).hasSize(1);
            assertThat(superseded.adr().usesTerms()).hasSize(1);
            assertThat(adrs.get(PROJECT, new AdrCode("ADR-2"), EN).orElseThrow().relatedTo())
                    .containsExactly(new AdrCode("ADR-1"));

            RoleDetail role = context.getBean(RoleService.class).get(PROJECT, new RoleCode("ROLE-1"), EN)
                    .orElseThrow();
            assertThat(role.filledByActors()).extracting(actor -> actor.code().value()).containsExactly("ACTOR-1");

            UseCase useCase = context.getBean(UseCaseService.class).get(PROJECT, new UseCaseCode("UC1"), "de")
                    .orElseThrow();
            assertThat(useCase.goal()).isEqualTo("Der Empfaenger erfaehrt, wo das Paket ist.");
            assertThat(useCase.steps()).hasSize(2);
            assertThat(useCase.extensions()).hasSize(1);
            assertThat(useCase.supportingRoles()).hasSize(1);
            assertThat(useCase.constrainedBy()).hasSize(1);

            assertThat(context.getBean(TermService.class).get(PROJECT, new TermCode("TERM-1"), "de").orElseThrow()
                    .definition()).isEqualTo("Ein versiegeltes Paket, das zur Zustellung uebergeben wird.");
        });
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
        DatasetLifecycle raw = KognioRdfRequirementRepositoryFactory.persistentLifecycle(storageDir);
        try (DatasetHandle handle = raw.acquire(DATASET)) {
            content = handle.transactor().inTransaction(tx ->
                    Slices.copyOf(tx.snapshot(new SimpleRdf().createIRI(ContentGraph.GRAPH_IRI))));
        } finally {
            raw.shutDownAll();
        }
        ShaclWriteGate currentRules = KognioRdfResourceRepositoryFactory.gate(
                new DisplayLocale(Locale.ENGLISH, Locale.ENGLISH));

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

    /**
     * Step 0000 gives each subdomain node of the released layout its fragment name, step 0510 then
     * moves the classification onto the bounded context: both contexts carry their flat
     * {@code arkddd:subdomainType}, and no subdomain node or {@code arkddd:partOf} edge is left.
     */
    @Test
    void theSubdomainNodesOfTheReleasedLayoutBecomeAFlatFieldAfterStep0510() {
        loadDump();

        LegacyLayoutRun run = migrateDirectly(new SubdomainFlatStep(), vocabularyRenames());

        assertThat(run.schema().violations()).isEmpty();
        Model content = contentGraph();
        assertThat(content.filter(null, VALUES.createIRI(ARKDDD + "subdomainType"), null).objects())
                .containsExactlyInAnyOrder(VALUES.createIRI(ARKDDD + "CoreDomain"),
                        VALUES.createIRI(ARKDDD + "SupportingDomain"));
        assertThat(content.filter(null, VALUES.createIRI(ARKDDD + "subdomainType"), null).subjects())
                .allSatisfy(subject -> assertThat(content.contains(subject, RDF.TYPE,
                        VALUES.createIRI(ARKDDD + "BoundedContext"))).isTrue());
        assertThat(content.filter(null, VALUES.createIRI(ARKDDD + "partOf"), null)).isEmpty();
        assertThat(content.filter(null, RDF.TYPE, VALUES.createIRI(ARKDDD + "Subdomain"))).isEmpty();
    }

    @Test
    void theDaemonRefusesADatasetThatRecordsAMigrationStepItDoesNotKnow() {
        loadDump();
        migrateDirectly();
        DatasetLifecycle raw = KognioRdfRequirementRepositoryFactory.persistentLifecycle(storageDir);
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

    /** {@code skos:inScheme}: shape {@code ulshapes:Term-inScheme} removed, edges removed by step 0320. */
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
     * The released layout after every step of the daemon, step 0900 last: the current rules of every
     * resource type hold, and no triple names an IRI the table renamed away (#745 acceptance).
     */
    @Test
    void theReleasedLayoutMeetsTheCurrentRulesAfterEveryStepAndNoRenamedIriIsLeft() {
        loadDump();

        LegacyLayoutRun run = migrateDirectly(laterSteps(id -> true));

        assertThat(run.outcome()).isEqualTo(SchemaMigrationReport.Outcome.MIGRATED);
        assertThat(run.schema().violations()).isEmpty();
        Graph content = contentSnapshot();
        assertThat(violations(KognioRdfResourceRepositoryFactory.gate(
                new DisplayLocale(Locale.ENGLISH, Locale.ENGLISH)), content)).isEmpty();
        assertThat(content.stream()
                .filter(triple -> VOCABULARY_RENAMES_TABLE.containsKey(triple.getPredicate().getIRIString())
                        || triple.getObject() instanceof IRI object
                                && VOCABULARY_RENAMES_TABLE.containsKey(object.getIRIString()))
                .toList()).isEmpty();
    }

    /**
     * The history keeps the vocabulary each version was written in (#739): a resource migrated by the
     * steps before 0900, then renamed by the daemon's start, still answers {@code resource_history}
     * with both versions and {@code resource_get} with its fields.
     */
    @Test
    void aResourceWhoseEarlierVersionPredatesTheRenamesIsReadWithItsWholeHistory() throws IOException {
        loadDump();
        migrateDirectly(laterSteps(id -> !id.equals(VOCABULARY_RENAMES)));
        Path anchor = Files.createDirectories(storageDir.resolve("anchor"));

        inDaemon(context -> {
            context.getBean(ProjectService.class).adopt(PROJECT, "Legacy migration",
                    new Anchor(anchor.toString(), AnchorType.PATH));
            ResourceReadMcpTools tools = context.getBean(ResourceReadMcpTools.class);

            String history = tools.resourceHistory(null, "ADR-1", null, anchor.toString());
            String get = tools.resourceGet(null, "ADR-1", null, null, anchor.toString());

            assertThat(history).contains("## History (2)").doesNotContain("NOT FOUND");
            assertThat(get).contains("Tracking needs the full event history of a parcel.")
                    .doesNotContain("NOT FOUND");
        });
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
        DatasetLifecycle raw = KognioRdfRequirementRepositoryFactory.persistentLifecycle(storageDir);
        try {
            DisplayLocale english = new DisplayLocale(Locale.ENGLISH, Locale.ENGLISH);
            Set<String> declared = Stream.of(
                    KognioRdfRequirementRepositoryFactory.buildFunnel(raw, english),
                    KognioRdfUseCaseRepositoryFactory.buildFunnel(raw, english),
                    KognioRdfTermRepositoryFactory.buildFunnel(raw, english),
                    KognioRdfBoundedContextRepositoryFactory.buildFunnel(raw, english),
                    KognioRdfContextRelationshipRepositoryFactory.buildFunnel(raw, english),
                    KognioRdfAdrRepositoryFactory.buildFunnel(raw, english),
                    KognioRdfActorRepositoryFactory.buildFunnel(raw, english))
                    .flatMap(funnel -> funnel.objectProperties().stream())
                    .collect(Collectors.toCollection(HashSet::new));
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
        DatasetLifecycle raw = KognioRdfRequirementRepositoryFactory.persistentLifecycle(storageDir);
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
        DatasetLifecycle raw = KognioRdfRequirementRepositoryFactory.persistentLifecycle(storageDir);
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

    /** The daemon's steps after step 0, in their order, those whose id {@code included} accepts. */
    private static SchemaMigrationStep[] laterSteps(Predicate<String> included) {
        String stepZero = new LegacyLayoutMigration().id();
        return SchemaMigrationSteps.fromClasspath(LegacyLayoutMigrationReleaseDumpTest.class.getClassLoader())
                .steps().stream()
                .filter(step -> !step.id().equals(stepZero))
                .filter(step -> included.test(step.id()))
                .toArray(SchemaMigrationStep[]::new);
    }

    /** A working copy of the content graph of {@link #DATASET}. */
    private Graph contentSnapshot() {
        DatasetLifecycle raw = KognioRdfRequirementRepositoryFactory.persistentLifecycle(storageDir);
        try (DatasetHandle handle = raw.acquire(DATASET)) {
            return handle.transactor().inTransaction(tx ->
                    Slices.copyOf(tx.snapshot(new SimpleRdf().createIRI(ContentGraph.GRAPH_IRI))));
        } finally {
            raw.shutDownAll();
        }
    }

    private Model contentGraph() {
        DatasetLifecycle raw = KognioRdfRequirementRepositoryFactory.persistentLifecycle(storageDir);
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

    private void inDaemon(Consumer<ApplicationContext> work) {
        contextRunner.withPropertyValues("arknet.rdf.storage=" + storageDir).run(context -> {
            assertThat(context).hasNotFailed();
            work.accept(context);
        });
    }
}
