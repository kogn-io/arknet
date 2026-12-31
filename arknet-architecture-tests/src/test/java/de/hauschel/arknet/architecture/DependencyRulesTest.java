// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package de.hauschel.arknet.architecture;

import static com.tngtech.archunit.base.DescribedPredicate.not;
import static com.tngtech.archunit.core.domain.JavaClass.Predicates.resideInAPackage;
import static com.tngtech.archunit.core.domain.JavaClass.Predicates.resideInAnyPackage;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.methods;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;
import static de.hauschel.arknet.architecture.support.ProductionCode.ARKNET;
import static de.hauschel.arknet.architecture.support.ProductionCode.COMPOSITION_ROOT;
import static de.hauschel.arknet.architecture.support.ProductionCode.CORE;
import static de.hauschel.arknet.architecture.support.ProductionCode.DATASET_REGISTRY;
import static de.hauschel.arknet.architecture.support.ProductionCode.DATASET_STARTER;
import static de.hauschel.arknet.architecture.support.ProductionCode.KERNEL;
import static de.hauschel.arknet.architecture.support.ProductionCode.MCP_SUPPORT;
import static de.hauschel.arknet.architecture.support.ProductionCode.MODEL_ANALYSIS_VOCABULARY;
import static de.hauschel.arknet.architecture.support.ProductionCode.MODEL_EVALUATION;
import static de.hauschel.arknet.architecture.support.ProductionCode.PERMISSION;
import static de.hauschel.arknet.architecture.support.ProductionCode.PERSISTENCE;
import static de.hauschel.arknet.architecture.support.ProductionCode.RDF4J_BACKEND;
import static de.hauschel.arknet.architecture.support.ProductionCode.RENDERING;
import static de.hauschel.arknet.architecture.support.ProductionCode.RENDERING_PORTS;
import static de.hauschel.arknet.architecture.support.ProductionCode.RENDERING_STARTER;
import static de.hauschel.arknet.architecture.support.ProductionCode.RESOURCE_ACCESS;
import static de.hauschel.arknet.architecture.support.ProductionCode.STARTERS;
import static de.hauschel.arknet.architecture.support.ProductionCode.STORAGE_BACKENDS;
import static de.hauschel.arknet.architecture.support.ProductionCode.STORE_REPORT;

import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import com.tngtech.archunit.base.DescribedPredicate;
import com.tngtech.archunit.core.domain.JavaClass;
import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.junit.AnalyzeClasses;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchCondition;
import com.tngtech.archunit.lang.ArchRule;
import com.tngtech.archunit.lang.ConditionEvents;
import com.tngtech.archunit.lang.SimpleConditionEvent;

import de.hauschel.arknet.architecture.support.ProductionCode;

/**
 * Nails down the dependency invariants that the Maven module cut cannot express.
 *
 * <p><strong>What is deliberately absent.</strong> A rule like "a core does not depend on its
 * adapters" is not here: Maven already enforces it harder than ArchUnit could, because the
 * adapter module is simply not on the core's compile classpath. Restating it would be
 * ceremony. "No bounded context depends on another" used to be phrased the same blanket way;
 * the invariant was later precised to bind the {@code *-core} modules, not every module of a
 * bounded context. A driving (In-) adapter is the gate into its own hexagon, not part of
 * its core, and may call a neighbour bounded context's driving port (the requirements tools once
 * did so to render a linked term's business code; those tools are gone). ADR-49 retires that pattern -- every read of
 * a neighbour runs over the reader's own out-port against the neighbour's published language.
 * Rules 9 and 10 once nailed that down for the two-component model contexts; they went with those
 * components, which the generic resource access replaced. Maven still enforces the narrower,
 * {@code *-core}-scoped claim without any help from this module: none of the {@code *-core}
 * POMs declares a dependency on a sibling bounded context. Every rule below guards a property
 * that lives <em>inside</em> a module or <em>across</em> a seam Maven cannot see, and that
 * would therefore erode silently -- today they hold only by reviewer attention.</p>
 *
 * <p><strong>What these rules do and do not see.</strong> They read bytecode, not source and not
 * POMs. Two things therefore stay green: an RDF4J dependency added to a module's POM but never
 * used, and even an {@code import} statement that no code references -- an unused import leaves
 * no trace in the class file. Neither is a false negative: the architectural property breaks on
 * <em>use</em>, and use is exactly what is checked. Anything that touches an RDF4J type for real
 * -- a field, a parameter, a return type, a call -- is caught. Closing the POM-level gap would
 * need {@code maven-enforcer-plugin} ({@code bannedDependencies}); that was consciously left out
 * of scope.</p>
 *
 * <p><strong>Verifying a rule still bites.</strong> A rule that can no longer turn red is
 * decoration, and one that silently matches zero classes is worse than none. The latter is
 * covered twice: ArchUnit fails a rule whose {@code that()} clause matches nothing, and
 * {@link DependencyRulesNameRealCodeTest} fails for every single package or class in the description of
 * a rule -- in its {@code should()} part and its exceptions too -- that matches nothing; its Javadoc
 * says what a description does not show. For the former, break the
 * invariant on purpose -- add a {@code private org.eclipse.rdf4j.model.Model x;} field to
 * {@code ShaclWriteGate}, to a {@code KognioRdf*RepositoryFactory} or to any other class outside the
 * storage backend (rule 1), to a {@code *-core} class (rule 3), to a {@code *-adapter-mcp} class
 * (rule 4), or to a {@code io.kogn.resourceengine.kernel} class (rule 6) -- and confirm the rule fails
 * before trusting it. All of them were confirmed to fail this way when introduced. Rule 13 is broken the
 * same way, by naming a neighbour's type in a {@code de.hauschel.arknet.analysis} or
 * {@code de.hauschel.arknet.report} class, and rule 14 by naming {@code VersionedWriteFunnel}
 * there, rule 15 by calling {@code migratePublished} from any class of its package but the
 * schema migration. Rule 16 is broken by naming a type of a bounded context in a
 * {@code io.kogn.resourceengine.resource} class, rule 17 by naming a class of that package from any
 * bounded context, rule 18 by naming an RDF4J or Spring type in its core, rule 19 by calling
 * {@code StoreResource#label} from one of its classes, rule 20 by naming a Spring type in a
 * {@code de.hauschel.arknet.report} class outside its adapters, rule 21 by naming a
 * {@code de.hauschel.arknet.report} type in a {@code de.hauschel.arknet.analysis} class, rule 22 by naming a
 * type of {@code io.kogn.resourceengine.resource} outside {@code rendering.application.port.in} in the store
 * report's resource-access adapter, which takes a dependency on the module of that type first,
 * rule 23 by naming a type of {@code de.hauschel.arknet.analysis} other than
 * {@code LabelMentions} in a {@code de.hauschel.arknet.report} class, rule 24 by naming a type of
 * {@code org.springframework.web} in a {@code de.hauschel.arknet.report} class outside its web adapter,
 * rule 25 by naming a type of model analysis in a {@code io.kogn.resourceengine.starter} class,
 * rule 26 by naming a type of the dataset registry in a class of that very package, rule 27 by naming
 * a class of the storage backend in any class outside it (in {@code arknet-app} that takes a compile
 * scope on the backend first), rule 28 by naming a class of model analysis in a class of the core, which
 * takes a dependency of its module on arknet first, rule 29 by naming any library type in
 * {@code User}, rule 30 by naming {@code ListResources} in {@code ResourceStoreAutoConfiguration}, which
 * takes a dependency on the rendering first, rule 31 by naming any library type in {@code RenderedResource}.
 * Rule 12 is the one
 * rule that does not need the exercise: it turns red on any class in the kernel package whose
 * name is not on its list, which is the whole of what it claims.</p>
 *
 * <p><strong>Why tests are excluded.</strong> The rules describe production code. Test code
 * legitimately reaches for concrete technology -- the {@code KognioRdf*RepositoryTest} classes
 * build a real store via {@code DatasetLifecycleRdf4j}, which rule 1 would otherwise flag.
 * Two mechanisms keep them out: this module only sees the other modules' main artifacts, and
 * {@link ImportOption.DoNotIncludeTests} guards against test classes reaching the import
 * through any other route.</p>
 */
@AnalyzeClasses(
        locations = ProductionCode.class,
        importOptions = ImportOption.DoNotIncludeTests.class)
class DependencyRulesTest {

    /**
     * RDF4J in every shape: the library itself and kognio-rdf's RDF4J-backed implementations.
     * The technology-neutral kognio-rdf ports ({@code io.kogn.rdf.terms}, {@code .shacl},
     * {@code .dataset}) are explicitly not part of this -- they are what the neutral code
     * is allowed to know.
     */
    private static final String[] RDF4J_PACKAGES = {
            "org.eclipse.rdf4j..",
            "io.kogn.rdf.rdf4j.."
    };

    /** Every root of the production code, as package patterns. */
    private static final String[] EVERY_ROOT =
            ProductionCode.ROOTS.stream().map(root -> root + "..").toArray(String[]::new);

    /** The storage backends, one package each: the only production code that may name RDF4J (ADR-74). */
    private static final String ANY_STORAGE_BACKEND = STORAGE_BACKENDS + "..";

    /**
     * The terms ADR-56 admits to the shared kernel, by simple name -- the whole content of
     * {@code io.kogn.resourceengine.kernel}, as a list rather than as a predicate (rule 12).
     */
    private static final Set<String> SHARED_KERNEL_TERMS = Set.of(
            "DatasetKey",
            "ResourceId",
            "ResourceIdFactory",
            "DefaultResourceId",
            "UuidResourceIdFactory",
            "CodeCounter",
            "LanguageTag",
            "InvalidLanguageTagException",
            "MissingDefaultLanguageException",
            "DisplayLocale",
            "LocalizedLiteral");

    /**
     * The write half of {@code resource-engine-persistence}, by simple name -- everything in
     * {@code io.kogn.resourceengine.persistence} that serves a write rather than the type-independent
     * read path (rule 14).
     */
    private static final Set<String> PERSISTENCE_WRITE_TYPES = Set.of(
            "ShaclWriteGate",
            "VersionedWriteFunnel",
            "Slices",
            "WriteConstraintViolationException",
            "SparqlTerms");

    /**
     * The bounded contexts with Java code, by the package abbreviation of each of their components
     * (see CLAUDE.md); model analysis has two, {@code analysis} and {@code report}, plus its
     * vocabulary module {@code modelanalysis}. The four model contexts carry no component of their
     * own, only an ontology module. Rule 11 binds this set to the hexagon interiors: its
     * {@code ..adapter..} exclusion turns the context packages into the cores.
     */
    private static final String[] BOUNDED_CONTEXT_PACKAGES = {
            DATASET_REGISTRY + "..",
            MODEL_ANALYSIS_VOCABULARY + "..",
            MODEL_EVALUATION + "..",
            STORE_REPORT + ".."
    };

    /**
     * The contexts that own a piece of the architecture model -- everything model analysis reads
     * but must not name (rule 13). Deliberately not {@link #BOUNDED_CONTEXT_PACKAGES}: that set
     * contains the components of model analysis themselves, and a rule cannot ban a context from
     * depending on its own packages.
     */
    private static final String[] MODEL_CONTEXT_PACKAGES = {
            DATASET_REGISTRY + ".."
    };

    /** The modules of model analysis: its vocabulary module, the evaluation and the store report. */
    private static final String[] MODEL_ANALYSIS_PACKAGES = {
            MODEL_ANALYSIS_VOCABULARY + "..",
            MODEL_EVALUATION + "..",
            STORE_REPORT + ".."
    };

    /**
     * Rule 1 -- RDF4J is named in the RDF4J backend and nowhere else (ADR-74).
     *
     * <p>Everything that works on the store -- the out-adapters, the persistence support with its
     * write gate, the resource store starters, the composition root -- gets the technology-neutral
     * ports handed in: kognio-rdf's own, and {@code StorageBackend} and {@code TurtlePrefixes} where
     * kognio-rdf has none. Bound to every production class on the classpath of this module
     * rather than to a list of packages: a new module is covered as soon as this module's POM depends
     * on it, without a change to the rule. There is no exception list; a class that needs RDF4J belongs
     * into the backend, behind a port.</p>
     *
     * <p>Maven keeps RDF4J off the compile classpath of those modules today, but one dependency in a
     * POM changes that, and no test would answer.</p>
     */
    @ArchTest
    static final ArchRule rdf4j_is_named_only_in_the_storage_backend =
            noClasses()
                    .that().resideOutsideOfPackage(RDF4J_BACKEND + "..")
                    .should().dependOnClassesThat().resideInAnyPackage(RDF4J_PACKAGES)
                    .because("the storage technology lives in the backend module alone; everything else "
                            + "works against technology-neutral ports, so another backend changes "
                            + "no component and no wiring (ADR-74)");

    /**
     * Rule 27 -- no production code names a class of a storage backend (ADR-75).
     *
     * <p>An application chooses its backend by including the module at runtime scope; the wiring and
     * the composition root get its ports as beans. Rule 1 does not see a class that skips the ports and
     * calls the backend's own types, which carry no RDF4J type in their signature. Named by one class,
     * the backend could no longer be exchanged by a dependency.</p>
     */
    @ArchTest
    static final ArchRule no_production_code_names_a_storage_backend =
            noClasses()
                    .that().resideOutsideOfPackage(ANY_STORAGE_BACKEND)
                    .should().dependOnClassesThat().resideInAPackage(ANY_STORAGE_BACKEND)
                    .because("an application includes its storage backend as a runtime dependency and "
                            + "reaches it through the ports only (ADR-75)");

    /**
     * Rule 3 -- the hexagon interiors stay technology-free.
     *
     * <p>True today by construction: each {@code *-core} POM declares nothing but
     * {@code resource-engine-kernel} and JUnit. Maven therefore backs this rule up for the
     * <em>current</em> POMs, but it does not state it: adding a dependency to a core POM is a
     * one-line change that no test would answer. Nailed down as a rule instead of left to
     * chance -- note it bans all of {@code io.kogn.rdf}, not just the RDF4J-backed part: a core
     * that reaches even for the neutral RDF ports has left the domain.</p>
     */
    @ArchTest
    static final ArchRule bounded_context_cores_stay_free_of_rdf_technology =
            noClasses()
                    .that().resideInAnyPackage(BOUNDED_CONTEXT_PACKAGES)
                    .and().resideOutsideOfPackage("..adapter..")
                    .should().dependOnClassesThat().resideInAnyPackage(
                            "org.eclipse.rdf4j..", "io.kogn.rdf..")
                    .because("domain and application layers of a bounded context are "
                            + "technology-neutral; RDF is an out-adapter concern");

    /**
     * Rule 4 -- the driving (In-) adapters stay technology-free too, mirroring rule 3's claim
     * for the opposite side of the hexagon.
     *
     * <p>{@code ..adapter..} in rule 3's exclusion covers both the out-adapters (which need
     * the RDF ports -- that is their job) and the in-adapters (which do not: {@code *-adapter-mcp}
     * translates MCP tool calls into its own bounded context's in-port, nothing more). Rule 3
     * therefore leaves the in-adapters - {@code *-adapter-mcp}, and the store report's
     * {@code *-adapter-web} serving its pages over HTTP - unguarded against reaching straight past their own
     * hexagon into RDF4J or {@code io.kogn.rdf} instead of going through the out-port/service. This
     * does not forbid an in-adapter depending on a neighbour bounded context's in-port as a
     * Borrowed In-Port -- that neighbour port is domain-level, not RDF technology.</p>
     */
    @ArchTest
    static final ArchRule driving_adapters_stay_free_of_rdf_technology =
            noClasses()
                    .that().resideInAnyPackage("..adapter.mcp..", "..adapter.web..")
                    .should().dependOnClassesThat().resideInAnyPackage(
                            "org.eclipse.rdf4j..", "io.kogn.rdf..")
                    .because("a driving MCP or web adapter talks to its own bounded context through "
                            + "its in-port (or, as a Borrowed In-Port, a neighbour's in-port); "
                            + "RDF is an out-adapter concern");

    /**
     * Rule 6 -- the shared kernel stays technology-free too, mirroring rule 3's claim for the
     * one module every {@code *-core} depends on.
     *
     * <p>True today by construction: {@code resource-engine-kernel}'s POM declares nothing but
     * JUnit. Left unguarded, that would only hold by reviewer attention -- a one-line dependency
     * addition "for a helper type" would leak RDF technology into all six {@code *-core} modules
     * through their shared dependency, without any test turning red. Unlike rule 3, there is no
     * {@code ..adapter..} exception: the kernel has no adapter package.</p>
     */
    @ArchTest
    static final ArchRule shared_kernel_stays_free_of_rdf_technology =
            noClasses()
                    .that().resideInAPackage(KERNEL + "..")
                    .should().dependOnClassesThat().resideInAnyPackage(
                            "org.eclipse.rdf4j..", "io.kogn.rdf..")
                    .because("the shared kernel is depended on by every bounded context core and "
                            + "must stay technology-neutral for the same reason rule 3 binds the "
                            + "cores themselves");

    /**
     * Rule 8 -- a driving (In-) adapter sees only the in-ports of its core, never its application
     * services or out-ports (ADR-58).
     *
     * <p>Without an {@code api} module there is no Maven boundary between a component's in-port
     * interfaces and the rest of its core: the adapter has the whole core on its classpath and
     * could call the service class directly, or implement an out-port itself. That is the price
     * ADR-58 names for not building the module, and this rule is what it is paid with. Domain
     * types stay allowed -- an adapter renders a {@code BoundedContext}; it is the application
     * layer past {@code port.in} that is off limits.</p>
     */
    @ArchTest
    static final ArchRule driving_adapters_see_only_the_in_ports_of_their_core =
            noClasses()
                    .that().resideInAnyPackage("..adapter.mcp..", "..adapter.web..")
                    .should().dependOnClassesThat(resideInAPackage("..application..")
                            .and(not(resideInAPackage("..application.port.in.."))))
                    .because("a driving adapter is the gate to its hexagon's in-ports; without an "
                            + "api module only this rule keeps it out of the rest of the core");

    /**
     * Rule 11 -- no core depends on {@code resource-engine-mcp-support} (ADR-56).
     *
     * <p>The support module of the driving adapters holds what the shared kernel used to carry
     * alongside its model terms: resolving a client anchor to a dataset, the stale-translation
     * signal and the field-language lookup behind it, the shapes of a writing tool's answer, the
     * shared tool parameter texts. None of it is a term any {@code *-core} speaks, and the split
     * is only worth its module as long as it stays that way. Maven backs it today -- no
     * {@code *-core} POM names the module -- but a one-line dependency would end it silently,
     * and every driving adapter has the module on its classpath already, one step from the core
     * it sits in front of.</p>
     */
    @ArchTest
    static final ArchRule cores_stay_off_the_tool_adapter_support =
            noClasses()
                    .that().resideInAnyPackage(BOUNDED_CONTEXT_PACKAGES)
                    .and().resideOutsideOfPackage("..adapter..")
                    .should().dependOnClassesThat().resideInAPackage(MCP_SUPPORT + "..")
                    .because("anchor resolution, the translation signal and a tool's answer "
                            + "format are mechanics of the driving adapters; a core that reaches "
                            + "for them has taken the transport into the hexagon");

    /**
     * Rule 12 -- the shared kernel holds exactly the terms admitted to it (ADR-56).
     *
     * <p>ADR-56's admission rule -- a term enters only if at least two contexts carry it, and
     * that two carry it is not by itself enough -- is a judgement per term, not a property of a
     * class file. Two contexts using a type is the closest mechanical proxy, and it is the wrong
     * one in both directions: it would pass any technical helper two adapters happen to share,
     * and it would fail {@code MissingDefaultLanguageException}, which is thrown inside the
     * kernel and named by the cores in prose rather than in bytecode.</p>
     *
     * <p>So the rule is a list instead of a predicate, and that is the point: adding a type to
     * the kernel turns this test red, and the only way to green is to write the new name here.
     * The check is the review it forces, not the condition it states -- the same shape a
     * deletion-guard list or an ontology-constant comparison has elsewhere in this module.
     * Renaming or removing a term turns it red too, which is the cheap half of the same
     * bargain.</p>
     */
    @ArchTest
    static final ArchRule shared_kernel_holds_only_the_terms_admitted_to_it =
            classes()
                    .that().resideInAPackage(KERNEL + "..")
                    .should(beOneOfTheAdmittedSharedKernelTerms())
                    .because("ADR-56 makes admission to the shared kernel a decision per term; "
                            + "an unlisted type in the kernel is a decision nobody made");

    /**
     * Rule 13 -- model analysis names no module of the contexts it reads (ADR-54, ADR-49), in
     * either of its components: the evaluation ({@code analysis}) and the store report
     * ({@code report}).
     *
     * <p>It is the one context that knows the metamodel of every other, and it knows it the only
     * way a context may know a neighbour: as the published language in the store, read through
     * its own out-port and addressed by the {@code Ark*Vocabulary} predicate constants. The
     * moment a class here names a requirement, a term, a use case, a bounded context, a decision,
     * an actor or a dataset -- the component has stopped reading a published language and started
     * depending on its neighbours, which is the construction it was cut out of the composition
     * root to end.</p>
     *
     * <p>The rule reads bytecode, not POMs, like every rule here: a dependency declared but never
     * used stays green. Closing that half would need {@code maven-enforcer-plugin}
     * ({@code bannedDependencies}), which this module has deliberately stayed out of; today no
     * POM of the component names any of these modules, and the property breaks on use.</p>
     */
    @ArchTest
    static final ArchRule model_analysis_names_no_module_of_the_contexts_it_reads =
            noClasses()
                    .that().resideInAnyPackage(MODEL_ANALYSIS_PACKAGES)
                    .should().dependOnClassesThat().resideInAnyPackage(MODEL_CONTEXT_PACKAGES)
                    .because("model analysis owns no resource and reads every context over its "
                            + "published language in the store, never over one of its modules");

    /**
     * Rule 14 -- the one context that never writes stays off the write half of
     * {@code resource-engine-persistence}.
     *
     * <p>Model analysis is the only bounded context whose cores depend on that module: its subject
     * is the published language itself, so it speaks the type-independent read model. The module carries more than that, and the same dependency
     * hands a read-only context the SHACL write gate, the write funnel and the SPARQL term
     * serialisation. Rule 3 does not catch it -- these are not {@code io.kogn.rdf} or RDF4J types --
     * so the gap is the exact counterpart of what rule 11 closes for
     * {@code resource-engine-mcp-support}.</p>
     *
     * <p>A list of names rather than a package, because the split runs through one package: today
     * the structural fix (a module of its own for the read model, so Maven carries the rule) is
     * not cut, and until it is, this rule is what stands in for it. A new write-side type in
     * {@code io.kogn.resourceengine.persistence} is not covered until it is named here -- the price of
     * a deny list, and the reason the module split stays on the table.</p>
     */
    @ArchTest
    static final ArchRule model_analysis_stays_off_the_write_half_of_the_persistence_support =
            noClasses()
                    .that().resideInAnyPackage(MODEL_ANALYSIS_PACKAGES)
                    .should().dependOnClassesThat(theWriteHalfOfThePersistenceSupport())
                    .because("a context that owns no resource and never writes has no business "
                            + "with the write gate, the write funnel or the SPARQL term "
                            + "serialisation it gets on its classpath along with the read path");

    /**
     * Rule 15 -- the one write past the SHACL gate is reachable from the schema migration only.
     *
     * <p>{@code VersionedWriteFunnel#migratePublished} publishes a slice without validating it, so the
     * schema migration can carry a stored record over that an earlier version kept past its own gate:
     * the migration checks the end state of a whole dataset against the gate itself and lists every
     * violation. Every migration step reaches the store through that one caller, never through the
     * method. The method is package-private, its caller lives in the funnel's package; this rule is
     * what keeps it from becoming a way around the gate for another class of that package.</p>
     */
    @ArchTest
    static final ArchRule only_the_schema_migration_publishes_past_the_gate =
            methods()
                    .that().haveName("migratePublished")
                    .and().areDeclaredInClassesThat()
                    .haveFullyQualifiedName(PERSISTENCE + ".VersionedWriteFunnel")
                    .should().onlyBeCalled().byClassesThat()
                    .haveFullyQualifiedName(PERSISTENCE + ".SchemaMigration")
                    .because("every regular write faces the SHACL gate; only the schema migration, which "
                            + "lists every violation of the end state, may carry a stored record over");

    /**
     * Rule 16 -- generic resource access names no module of a bounded context (ADR-69).
     *
     * <p>The component reads every resource type at runtime from the ontology and the shapes and
     * belongs to no bounded context. The moment one of its classes names a type of a context or
     * one of the {@code Ark*Vocabulary} classes of model analysis that mirror a context's namespace
     * (a type in {@code BOUNDED_CONTEXT_PACKAGES} already), it has started
     * to know a resource type in code -- the construction ADR-69 rules out. Its own vocabulary is
     * {@code ArkresVocabulary} in its core, which this rule does not touch.</p>
     *
     * <p>ArchUnit sees types, not string constants: an IRI of a context's namespace written down as
     * a literal leaves no dependency in the bytecode. The same holds for the {@code Ark*Vocabulary}
     * classes, whose members are compile-time {@code String} constants: javac inlines a use such
     * as {@code ArkreqVocabulary.REQUIREMENT}, so this rule catches only a non-constant use of
     * such a class. {@code CoreNamesNoModelNamespaceTest} closes both gaps by scanning the class
     * files themselves.</p>
     */
    @ArchTest
    static final ArchRule resource_access_names_no_module_of_a_bounded_context =
            noClasses()
                    .that().resideInAPackage(RESOURCE_ACCESS + "..")
                    .should().dependOnClassesThat().resideInAnyPackage(BOUNDED_CONTEXT_PACKAGES)
                    .because("generic resource access reads every resource type at runtime from "
                            + "the ontology and the shapes; a type of a bounded context in its code "
                            + "is a resource type it knows at build time (ADR-69)");

    /**
     * Rule 17 -- only the composition root and the resource store starters name generic resource
     * access, with one named exception: the store report's resource-access adapter.
     *
     * <p>The component writes the resources of every bounded context; a context that depended on
     * it would reach its neighbours' resources through it, past every boundary the module cut
     * draws. The composition root wires it like every other component (ADR-70); the
     * resource store starters ({@code io.kogn.resourceengine.starter..}) are the composition units
     * outside every bounded context that ADR-73 lets wire it for any application; rule 25 keeps them
     * off model analysis, rule 26 keeps all but the last off the dataset registry and MCP. No bounded context
     * has a reason to name it - except to read: the store report shows every resource type
     * as cards, and generic resource access is the one read path that renders a resource of any
     * type from the ontology and the shapes. Its out-adapter
     * {@code de.hauschel.arknet.report.adapter.resourceaccess} reads through the ports of the rendering,
     * provisionally (ADR-84); rule 22 holds it to them, so the exception never reaches the write path. The
     * package of generic resource access includes its rendering ({@code ..resource.rendering}); rule 30 says
     * who may name that.</p>
     */
    @ArchTest
    static final ArchRule only_the_composition_root_names_resource_access =
            noClasses()
                    .that().resideOutsideOfPackages(RESOURCE_ACCESS + "..",
                            COMPOSITION_ROOT + "..", STARTERS + "..",
                            STORE_REPORT + ".adapter.resourceaccess..")
                    .should().dependOnClassesThat().resideInAPackage(RESOURCE_ACCESS + "..")
                    .because("generic resource access is wired by the composition root or the resource "
                            + "store starters and called "
                            + "through its own tools, never by a bounded context; the store report "
                            + "reads through it from one out-adapter, which rule 22 holds to "
                            + "the ports of the rendering");

    /**
     * Rule 18 -- the core of generic resource access stays free of Spring and the tool adapter
     * support.
     *
     * <p>Rules 3 and 11 do not reach it: their package lists name the bounded contexts, and this
     * component is none. Unlike a context's core it may know the technology-neutral kognio-rdf
     * ports -- it works on triples by decision (ADR-69, consequence 4) -- so this rule bans Spring and
     * {@code resource-engine-mcp-support} alone; RDF4J is rule 1.</p>
     */
    @ArchTest
    static final ArchRule resource_access_core_stays_free_of_spring_and_tool_support =
            noClasses()
                    .that().resideInAPackage(RESOURCE_ACCESS + "..")
                    .and().resideOutsideOfPackage("..adapter..")
                    .should().dependOnClassesThat().resideInAnyPackage(
                            "org.springframework..", MCP_SUPPORT + "..")
                    .because("the core of generic resource access works on the neutral RDF ports; "
                            + "the framework and the transport stay in its adapters");

    static final String STORE_RESOURCE = PERSISTENCE + ".StoreResource";
    static final String LABEL_METHOD = "label";
    static final String DISPLAY_LOCALE = KERNEL + ".DisplayLocale";
    private static final String LABEL_MENTIONS = MODEL_EVALUATION + ".domain.LabelMentions";

    /**
     * Rule 19 -- generic resource access takes no context knowledge from the persistence support.
     *
     * <p>{@code resource-engine-persistence} serves the model analysis too and carries a heuristic the
     * component must not borrow: {@code StoreResource#label} reads the label predicates the
     * application registered, among them {@code arknet:name}. ({@code Prefixes} binds only the generic
     * namespaces; the domain prefixes are registered by the application.) {@code CoreNamesNoModelNamespaceTest} scans the class files of the
     * component's own modules for a namespace and cannot see such a call. Label, status and handles
     * come from the shapes' rule data and the prefixes of the shipped files instead.</p>
     */
    @ArchTest
    static final ArchRule resource_access_takes_no_context_knowledge_from_the_persistence_support =
            noClasses()
                    .that().resideInAPackage(RESOURCE_ACCESS + "..")
                    .should().callMethod(STORE_RESOURCE, LABEL_METHOD, DISPLAY_LOCALE)
                    .because("generic resource access reads label, status and handles from the shapes and "
                            + "the shipped prefixes, not from the label predicates registered "
                            + "for the persistence support (ADR-69)");

    /**
     * Rule 20 -- the core of the store report stays free of Spring, the tool adapter support and
     * generic resource access.
     *
     * <p>The counterpart of rule 18 for the second component of model analysis. Rule 3 keeps RDF
     * technology out of it and rule 11 the tool adapter support, but no rule keeps a context's
     * core off Spring: the other cores hold it by their POMs alone. This one renders whole pages,
     * and the HTTP endpoints and the {@code store_overview} tool that serve them sit one step
     * away. Generic resource access is named here as well as by rule 17, so that this rule states
     * on its own what the core may not reach for: the component may reach it from an
     * out-adapter only, never from its core.</p>
     */
    @ArchTest
    static final ArchRule store_report_core_stays_free_of_spring_tool_support_and_resource_access =
            noClasses()
                    .that().resideInAPackage(STORE_REPORT + "..")
                    .and().resideOutsideOfPackage("..adapter..")
                    .should().dependOnClassesThat().resideInAnyPackage(
                            "org.springframework..", MCP_SUPPORT + "..",
                            RESOURCE_ACCESS + "..")
                    .because("the core of the store report builds and renders the presentation "
                            + "model; the framework, the transport and the read path through "
                            + "generic resource access stay in its adapters");

    /**
     * Rule 21 -- the model evaluation names nothing of the store report.
     *
     * <p>The two components of model analysis share a Maven parent, which is aggregation, not
     * permission.
     * The evaluation has no reason to know how the model is presented. The other direction is
     * narrower than a ban: rule 23 allows the store report exactly one type of the evaluation's
     * core.</p>
     */
    @ArchTest
    static final ArchRule model_evaluation_stays_off_the_store_report =
            noClasses()
                    .that().resideInAPackage(MODEL_EVALUATION + "..")
                    .should().dependOnClassesThat().resideInAPackage(STORE_REPORT + "..")
                    .because("the evaluation of the model knows nothing of its presentation");

    /**
     * Rule 22 -- the store report reads generic resource access through the ports of its rendering only.
     *
     * <p>Rule 17 lets the store report's resource-access adapter name the engine at all; this rule
     * is what keeps that exception a read. The adapter may name the ports and objects of the rendering, the
     * package {@code resource.rendering.application.port.in}, in which nothing writes. Everything else of the
     * engine is banned: the write path ({@code SubmitDocument} and its types), the read of the stored
     * statements, every service and every out-port. ADR-84 allows this one edge until the engine is a
     * project of its own; the module graph says the same of the dependencies,
     * {@link RenderingIsALayerOfItsOwnTest}.</p>
     */
    @ArchTest
    static final ArchRule store_report_reads_resource_access_through_the_ports_of_the_rendering_only =
            noClasses()
                    .that().resideInAPackage(STORE_REPORT + ".adapter.resourceaccess..")
                    .should().dependOnClassesThat(resideInAPackage(RESOURCE_ACCESS + "..")
                            .and(not(resideInAPackage(RENDERING_PORTS))))
                    .because("the store report only reads, and only what is rendered: it names "
                            + "the ports of the rendering, never the write path, the stored statements, "
                            + "a service or an out-port (ADR-84)");

    /**
     * Rule 23 -- the store report uses exactly one type of the evaluation's core: {@code LabelMentions}.
     *
     * <p>The glossary of the report and its code references find labels and business codes in
     * prose with the same matcher the evaluation's co-occurrence analysis uses, and the matching
     * rules live there once. That is the whole of what the store report takes from its sibling
     * component; the Maven dependency hands it the evaluation's entire core, so this list is what
     * keeps the dependency from growing. Adding a type here is a decision, not a side effect.</p>
     */
    @ArchTest
    static final ArchRule store_report_takes_only_label_mentions_from_the_model_evaluation =
            noClasses()
                    .that().resideInAPackage(STORE_REPORT + "..")
                    .should().dependOnClassesThat(resideInAPackage(MODEL_EVALUATION + "..")
                            .and(not(aClassOrNestedClassOf(LABEL_MENTIONS))))
                    .because("the store report shares the label matcher with the model evaluation "
                            + "and nothing else of it");

    /**
     * Rule 24 -- Spring Web stays in the HTTP adapter of the store report and the composition root.
     *
     * <p>The store report serves its pages over HTTP from {@code *-adapter-web}; the composition
     * root configures the MCP transport. Nothing else in arknet speaks HTTP, and rule 20 keeps only
     * the report's core off Spring - a driving MCP adapter or an out-adapter that started to answer
     * HTTP requests would pass every other rule.</p>
     */
    @ArchTest
    static final ArchRule spring_web_stays_in_the_report_web_adapter_and_the_composition_root =
            noClasses()
                    .that().resideOutsideOfPackages(STORE_REPORT + ".adapter.web..",
                            COMPOSITION_ROOT + "..")
                    .and().resideInAnyPackage(EVERY_ROOT)
                    .should().dependOnClassesThat().resideInAPackage("org.springframework.web..")
                    .because("HTTP is served by the store report's web adapter and configured by the "
                            + "composition root, nowhere else");

    /**
     * Rule 25 -- the resource store starters name no module of model analysis.
     *
     * <p>The starters exist so that an application can boot a working resource store without model
     * analysis on its classpath (ADR-73). {@link CoreDependsOnNoArknetModuleTest} proves that for the
     * Maven dependencies; this rule keeps a single import from creeping back, which would make the starters' classpath
     * carry model analysis again without any build error.</p>
     */
    @ArchTest
    static final ArchRule resource_store_starters_name_no_module_of_model_analysis =
            noClasses()
                    .that().resideInAPackage(STARTERS + "..")
                    .should().dependOnClassesThat().resideInAnyPackage(MODEL_ANALYSIS_PACKAGES)
                    .because("the resource store starters boot without model analysis; model analysis "
                            + "is wired by the composition root");

    /**
     * Rule 26 -- the base of the resource store starters and the rendering starter name neither the
     * dataset registry nor MCP.
     *
     * <p>An application that writes and reads resources from Java gets neither of them nor their
     * technology line (ADR-73), whether it reads them rendered or not; the dataset starter adds both. The
     * tests of the two modules prove the same for their Maven dependencies. The rule covers every subpackage
     * but {@code dataset}: the dataset starter lives there and is the module that does name them. Naming
     * that package is ruled out too, or a starter would depend on what is built on top of it.</p>
     */
    @ArchTest
    static final ArchRule resource_store_base_names_neither_dataset_registry_nor_mcp =
            noClasses()
                    .that().resideInAPackage(STARTERS + "..")
                    .and().resideOutsideOfPackage(DATASET_STARTER + "..")
                    .should().dependOnClassesThat().resideInAnyPackage(
                            DATASET_REGISTRY + "..", MCP_SUPPORT + "..",
                            RESOURCE_ACCESS + ".adapter.mcp..",
                            DATASET_STARTER + "..",
                            "org.springframework.ai..", "io.modelcontextprotocol..")
                    .because("the base and the rendering starter wire resource access only; dataset "
                            + "registry and MCP tools are added by resource-engine-dataset-starter (ADR-73)");

    /**
     * Rule 28 -- the generic core names no class of arknet.
     *
     * <p>The core is what an application other than arknet builds on; the application, model analysis and
     * the ontology modules stand on top of it, never below. Rules 16, 25 and 26 keep single parts of the
     * core apart from single parts of arknet and from each other; this one binds every module of the core
     * and every package of arknet, so a new module on either side is covered without an entry. A
     * dependency no class uses and the tests of the core are out of its sight;
     * {@link CoreDependsOnNoArknetModuleTest} reads the POMs and the sources for those.</p>
     */
    @ArchTest
    static final ArchRule the_core_names_no_class_of_arknet =
            noClasses()
                    .that().resideInAPackage(CORE + "..")
                    .should().dependOnClassesThat().resideInAPackage(ARKNET + "..")
                    .because("the generic core is used by arknet and must be usable without it");

    /**
     * Rule 29 -- the module of the user names nothing but itself, the shared kernel and the JDK (ADR-81).
     *
     * <p>It belongs to no component, and the cores of two depend on it, as do modules that only have to
     * name the user. Whatever it named would reach all of them.</p>
     */
    @ArchTest
    static final ArchRule permission_names_nothing_but_the_shared_kernel =
            classes()
                    .that().resideInAPackage(PERMISSION + "..")
                    .should().onlyDependOnClassesThat().resideInAnyPackage(
                            PERMISSION + "..", KERNEL + "..", "java..")
                    .because("whoever only has to name the user depends on no core and on no "
                            + "technology for it (ADR-81)");

    /**
     * Rule 30 -- the rendering is named by those who show resources, and by nobody below it (ADR-83).
     *
     * <p>It is a layer an application can leave out: the core of generic resource access, its store adapter
     * and the base starter must not know it. Whoever names it is listed here: the reading MCP tools, the two
     * starters on top of the base, the composition root and, provisionally, one out-adapter of the store
     * report (ADR-84). {@link RenderingIsALayerOfItsOwnTest} says the same of the Maven dependencies, which
     * no class has to use.</p>
     */
    @ArchTest
    static final ArchRule nobody_below_the_rendering_names_it =
            noClasses()
                    .that().resideOutsideOfPackages(RENDERING + "..",
                            RESOURCE_ACCESS + ".adapter.mcp..",
                            RENDERING_STARTER + "..", DATASET_STARTER + "..",
                            COMPOSITION_ROOT + "..", STORE_REPORT + ".adapter.resourceaccess..")
                    .should().dependOnClassesThat().resideInAPackage(RENDERING + "..")
                    .because("an application can leave the rendering out or put another one beside it, so "
                            + "nothing it builds on may know it (ADR-83)");

    /**
     * Rule 31 -- the ports of the rendering name nothing but themselves, the user, the shared kernel and the
     * JDK (ADR-83).
     *
     * <p>A caller outside the component gets objects for display. An RDF type or a type of the read of the
     * stored statements in a signature would hand it the layer below.</p>
     */
    @ArchTest
    static final ArchRule rendering_ports_name_nothing_but_the_user_and_the_shared_kernel =
            classes()
                    .that().resideInAPackage(RENDERING_PORTS + "..")
                    .should().onlyDependOnClassesThat().resideInAnyPackage(
                            RENDERING_PORTS + "..", PERMISSION + "..", KERNEL + "..", "java..")
                    .because("whoever shows a rendered resource needs neither RDF nor the read of the "
                            + "stored statements for it (ADR-83)");

    /** The class {@code name} or one nested in it. */
    private static DescribedPredicate<JavaClass> aClassOrNestedClassOf(final String name) {
        return new DescribedPredicate<>(quoted(Stream.of(name)) + " or a class nested in it") {
            @Override
            public boolean test(final JavaClass input) {
                return input.getName().equals(name) || input.getName().startsWith(name + "$");
            }
        };
    }

    private static DescribedPredicate<JavaClass> theWriteHalfOfThePersistenceSupport() {
        return new DescribedPredicate<>("the write half of resource-engine-persistence "
                + quoted(PERSISTENCE_WRITE_TYPES.stream().map(name -> PERSISTENCE + "." + name))) {
            @Override
            public boolean test(final JavaClass input) {
                return input.getPackageName().startsWith(PERSISTENCE)
                        && PERSISTENCE_WRITE_TYPES.contains(topLevelSimpleName(input));
            }
        };
    }

    private static ArchCondition<JavaClass> beOneOfTheAdmittedSharedKernelTerms() {
        return new ArchCondition<>("be one of the terms ADR-56 admits to the shared kernel "
                + quoted(SHARED_KERNEL_TERMS.stream().map(name -> KERNEL + "." + name))) {
            @Override
            public void check(final JavaClass item, final ConditionEvents events) {
                final String topLevelName = topLevelSimpleName(item);
                events.add(new SimpleConditionEvent(item, SHARED_KERNEL_TERMS.contains(topLevelName),
                        "%s is %sadmitted to the shared kernel".formatted(item.getName(),
                                SHARED_KERNEL_TERMS.contains(topLevelName) ? "" : "not ")));
            }
        };
    }

    /**
     * The names in quotes, as ArchUnit quotes a name in the description of its own predicates:
     * {@link DependencyRulesNameRealCodeTest} reads them there and requires a class for each.
     */
    private static String quoted(final Stream<String> names) {
        return names.sorted().map(name -> "'" + name + "'").collect(Collectors.joining(", "));
    }

    /**
     * The simple name of the outermost class {@code item} belongs to, so that a nested record or
     * interface counts as part of the term that encloses it rather than as a term of its own.
     */
    private static String topLevelSimpleName(final JavaClass item) {
        final String simpleName = item.getName().substring(item.getName().lastIndexOf('.') + 1);
        final int nested = simpleName.indexOf('$');
        return nested < 0 ? simpleName : simpleName.substring(0, nested);
    }
}
