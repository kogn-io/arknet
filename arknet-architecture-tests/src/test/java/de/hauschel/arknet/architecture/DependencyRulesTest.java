// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package de.hauschel.arknet.architecture;

import static com.tngtech.archunit.base.DescribedPredicate.not;
import static com.tngtech.archunit.core.domain.JavaClass.Predicates.resideInAPackage;
import static com.tngtech.archunit.core.domain.JavaClass.Predicates.resideInAnyPackage;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.methods;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

import java.util.Arrays;
import java.util.Set;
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
 * a neighbour runs over the reader's own out-port against the neighbour's published language --
 * and rule 9 below nails the result down for the two components of the Domain Modelling context,
 * the first to be converted. Maven still enforces the narrower,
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
 * covered: ArchUnit fails a rule whose {@code that()} clause matches nothing, so a broken
 * classpath surfaces as a failure rather than a vacuous pass. For the former, break the
 * invariant on purpose -- add a {@code private org.eclipse.rdf4j.model.Model x;} field to
 * {@code ShaclWriteGate} (rule 1), to a {@code KognioRdf*Repository} (rule 2), to a
 * {@code *-core} class (rule 3), to a {@code *-adapter-mcp} class (rule 4), to a
 * {@code de.hauschel.arknet.mcp} class such as {@code ArknetMcpConfiguration} (rule 5), or to a
 * {@code de.hauschel.arknet.kernel} class (rule 6) -- and confirm the rule fails before
 * trusting it. All six were confirmed to fail this way when introduced. Rule 13 is broken the
 * same way, by naming a neighbour's type in a {@code de.hauschel.arknet.analysis} or
 * {@code de.hauschel.arknet.report} class, and
 * rule 14 by naming {@code VersionedWriteFunnel} there, rule 15 by calling
 * {@code migratePublished} from any class of its package but the schema migration. Rule 16 is broken by
 * naming a type of a bounded context in a {@code de.hauschel.arknet.resource} class, rule 17 by naming a class of that package from any
 * bounded context, rule 18 by naming an RDF4J or Spring type in its core, rule 19 by calling
 * {@code Prefixes.defaults()} from one of its classes, rule 20 by naming a Spring type in a
 * {@code de.hauschel.arknet.report} class outside its adapters, rule 21 by naming a
 * {@code de.hauschel.arknet.report} type in a {@code de.hauschel.arknet.analysis} class, rule 22 by naming a
 * type of {@code de.hauschel.arknet.resource} outside {@code application.port.in} in the store report's
 * resource-access adapter, rule 23 by naming a type of {@code de.hauschel.arknet.analysis} other than
 * {@code LabelMentions} in a {@code de.hauschel.arknet.report} class, rule 24 by naming a type of
 * {@code org.springframework.web} in a {@code de.hauschel.arknet.report} class outside its web adapter.
 * Rule 12 is the one
 * rule that does not need the exercise: it turns red on any class in the kernel package whose
 * name is not on its list, which is the whole of what it claims.</p>
 *
 * <p><strong>Why tests are excluded.</strong> The rules describe production code. Test code
 * legitimately reaches for concrete technology -- the {@code KognioRdf*RepositoryTest} classes
 * build a real store via {@code DatasetLifecycleRdf4j}, which rule 2 would otherwise flag.
 * Two mechanisms keep them out: this module only sees the other modules' main artifacts, and
 * {@link ImportOption.DoNotIncludeTests} guards against test classes reaching the import
 * through any other route.</p>
 */
@AnalyzeClasses(
        packages = "de.hauschel.arknet",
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

    /**
     * The terms ADR-56 admits to the shared kernel, by simple name -- the whole content of
     * {@code de.hauschel.arknet.kernel}, as a list rather than as a predicate (rule 12).
     */
    private static final Set<String> SHARED_KERNEL_TERMS = Set.of(
            "ProjectId",
            "ResourceId",
            "ResourceIdFactory",
            "DefaultResourceId",
            "UuidResourceIdFactory",
            "CodeCounter",
            "CodeAssignment",
            "LanguageTag",
            "InvalidLanguageTagException",
            "MissingDefaultLanguageException",
            "DisplayLocale",
            "LocalizedLiteral");

    /**
     * The write half of {@code arknet-persistence-support}, by simple name -- everything in
     * {@code de.hauschel.arknet.persistence} that serves a write rather than the type-independent
     * read path (rule 14).
     */
    private static final Set<String> PERSISTENCE_WRITE_TYPES = Set.of(
            "ShaclWriteGate",
            "VersionedWriteFunnel",
            "Slices",
            "WriteConstraintViolationException",
            "UnresolvedReferenceException",
            "SparqlTerms");

    /**
     * The bounded contexts, by the package abbreviation of each of their components (see
     * CLAUDE.md); model analysis has two, {@code analysis} and {@code report}.
     */
    private static final String[] BOUNDED_CONTEXT_PACKAGES = {
            "de.hauschel.arknet.req..",
            "de.hauschel.arknet.ul..",
            "de.hauschel.arknet.uc..",
            "de.hauschel.arknet.bc..",
            "de.hauschel.arknet.adr..",
            "de.hauschel.arknet.prj..",
            "de.hauschel.arknet.actor..",
            "de.hauschel.arknet.analysis..",
            "de.hauschel.arknet.report.."
    };

    /**
     * The contexts that own a piece of the architecture model, and their vocabulary modules --
     * everything model analysis reads but must not name (rule 13). Deliberately not
     * {@link #BOUNDED_CONTEXT_PACKAGES}: that set contains the components of model analysis
     * themselves, and a rule cannot ban a context from depending on its own packages.
     */
    private static final String[] MODEL_CONTEXT_PACKAGES = {
            "de.hauschel.arknet.req..",
            "de.hauschel.arknet.ul..",
            "de.hauschel.arknet.uc..",
            "de.hauschel.arknet.bc..",
            "de.hauschel.arknet.adr..",
            "de.hauschel.arknet.prj..",
            "de.hauschel.arknet.actor..",
            "de.hauschel.arknet.*.shared.."
    };

    /** The components of model analysis: the evaluation and the store report. */
    private static final String[] MODEL_ANALYSIS_PACKAGES = {
            "de.hauschel.arknet.analysis..",
            "de.hauschel.arknet.report.."
    };

    /**
     * The hexagon interiors and the vocabulary modules together -- everything a bounded context
     * holds apart from its adapters. Rule 11 binds this set; the {@code ..adapter..} exclusion
     * there is what turns the context packages into the cores.
     */
    private static final String[] CORE_AND_VOCABULARY_PACKAGES = {
            "de.hauschel.arknet.req..",
            "de.hauschel.arknet.ul..",
            "de.hauschel.arknet.uc..",
            "de.hauschel.arknet.bc..",
            "de.hauschel.arknet.adr..",
            "de.hauschel.arknet.prj..",
            "de.hauschel.arknet.actor..",
            "de.hauschel.arknet.analysis..",
            "de.hauschel.arknet.report..",
            "de.hauschel.arknet.*.shared.."
    };

    /**
     * Rule 1 -- the property that justifies {@code arknet-persistence-support} existing as its
     * own module rather than being merged into the shared kernel.
     *
     * <p>The write gate is shared by all three out-adapters, every one of which depends on
     * RDF4J. The gate itself must not: it knows only the {@code io.kogn.rdf.shacl}/{@code terms}
     * ports, while RDF4J stays in the repository factories. This hangs by a thread -- it takes
     * one {@code rdf4j-rio-turtle} in the module POM plus an import, and the property is gone
     * with no test turning red. The {@code dependency:tree} counter-check is manual and nobody
     * runs it.</p>
     */
    @ArchTest
    static final ArchRule persistence_support_stays_free_of_rdf4j =
            noClasses()
                    .that().resideInAPackage("de.hauschel.arknet.persistence..")
                    .should().dependOnClassesThat().resideInAnyPackage(RDF4J_PACKAGES)
                    .because("the shared SHACL write gate is technology-neutral by design: "
                            + "it knows only the kognio-rdf ports, RDF4J lives in "
                            + "the repository factories of the out-adapters");

    /**
     * Rule 2 -- makes good on a claim the out-adapters make in their own Javadoc: the factory
     * "is the single place that names RDF4J-backed types".
     *
     * <p>This is an intra-module rule, so Maven cannot see it in principle: the adapter needs
     * RDF4J on its classpath, and nothing stops a second class in the same package from
     * reaching for it. Keeping the technology in one file is what lets the repository itself
     * stay port-neutral.</p>
     */
    @ArchTest
    static final ArchRule only_the_repository_factory_names_rdf4j =
            noClasses()
                    .that().resideInAPackage("de.hauschel.arknet..adapter.kogniordf..")
                    .and().haveSimpleNameNotEndingWith("RepositoryFactory")
                    .should().dependOnClassesThat().resideInAnyPackage(RDF4J_PACKAGES)
                    .because("each out-adapter concentrates RDF4J in its repository factory, "
                            + "so the repository and the write gate it calls stay port-neutral");

    /**
     * Rule 3 -- the hexagon interiors stay technology-free.
     *
     * <p>True today by construction: each {@code *-core} POM declares nothing but
     * {@code arknet-shared-kernel} and JUnit. Maven therefore backs this rule up for the
     * <em>current</em> POMs, but it does not state it: adding a dependency to a core POM is a
     * one-line change that no test would answer. Nailed down as a rule instead of left to
     * chance -- note it bans all of {@code io.kogn}, not just the RDF4J-backed part: a core
     * that reaches even for the neutral RDF ports has left the domain.</p>
     */
    @ArchTest
    static final ArchRule bounded_context_cores_stay_free_of_rdf_technology =
            noClasses()
                    .that().resideInAnyPackage(BOUNDED_CONTEXT_PACKAGES)
                    .and().resideOutsideOfPackage("..adapter..")
                    .should().dependOnClassesThat().resideInAnyPackage(
                            "org.eclipse.rdf4j..", "io.kogn..")
                    .because("domain and application layers of a bounded context are "
                            + "technology-neutral; RDF is an out-adapter concern");

    /**
     * Rule 4 -- the driving (In-) adapters stay technology-free too, mirroring rule 3's claim
     * for the opposite side of the hexagon.
     *
     * <p>{@code ..adapter..} in rule 3's exclusion covers both the out-adapters (which need
     * RDF4J -- that is their job) and the in-adapters (which do not: {@code *-adapter-mcp}
     * translates MCP tool calls into its own bounded context's in-port, nothing more). Rule 3
     * therefore leaves the in-adapters - {@code *-adapter-mcp}, and the store report's
     * {@code *-adapter-web} serving its pages over HTTP - unguarded against reaching straight past their own
     * hexagon into RDF4J or {@code io.kogn} instead of going through the out-port/service. This
     * does not forbid an in-adapter depending on a neighbour bounded context's in-port as a
     * Borrowed In-Port -- that neighbour port is domain-level, not RDF technology.</p>
     */
    @ArchTest
    static final ArchRule driving_adapters_stay_free_of_rdf_technology =
            noClasses()
                    .that().resideInAnyPackage("..adapter.mcp..", "..adapter.web..")
                    .should().dependOnClassesThat().resideInAnyPackage(
                            "org.eclipse.rdf4j..", "io.kogn..")
                    .because("a driving MCP or web adapter talks to its own bounded context through "
                            + "its in-port (or, as a Borrowed In-Port, a neighbour's in-port); "
                            + "RDF is an out-adapter concern");

    /**
     * Rule 5 -- the composition root stays free of direct RDF4J, mirroring the claim its own
     * Javadoc already makes ({@code ArknetMcpConfiguration}, {@code StoreReader},
     * {@code TraceabilityGraph}; #185).
     *
     * <p>Unlike rules 3 and 4, this does not ban {@code io.kogn} wholesale: the composition
     * root wires the generic store-read path and builds the dataset lifecycle over the
     * technology-neutral kognio-rdf ports, so only {@link
     * #RDF4J_PACKAGES} -- RDF4J itself and kognio-rdf's RDF4J-backed implementations -- is
     * checked here.</p>
     */
    @ArchTest
    static final ArchRule composition_root_stays_free_of_rdf4j =
            noClasses()
                    .that().resideInAPackage("de.hauschel.arknet.mcp..")
                    .should().dependOnClassesThat().resideInAnyPackage(RDF4J_PACKAGES)
                    .because("arknet-app (package de.hauschel.arknet.mcp) wires the out-adapters "
                            + "but does not itself reach for RDF4J-backed types; its generic "
                            + "read path uses only the technology-neutral kognio-rdf ports");

    /**
     * Rule 6 -- the shared kernel stays technology-free too, mirroring rule 3's claim for the
     * one module every {@code *-core} depends on.
     *
     * <p>True today by construction: {@code arknet-shared-kernel}'s POM declares nothing but
     * JUnit. Left unguarded, that would only hold by reviewer attention -- a one-line dependency
     * addition "for a helper type" would leak RDF technology into all six {@code *-core} modules
     * through their shared dependency, without any test turning red. Unlike rule 3, there is no
     * {@code ..adapter..} exception: the kernel has no adapter package.</p>
     */
    @ArchTest
    static final ArchRule shared_kernel_stays_free_of_rdf_technology =
            noClasses()
                    .that().resideInAPackage("de.hauschel.arknet.kernel..")
                    .should().dependOnClassesThat().resideInAnyPackage(
                            "org.eclipse.rdf4j..", "io.kogn..")
                    .because("the shared kernel is depended on by every bounded context core and "
                            + "must stay technology-neutral for the same reason rule 3 binds the "
                            + "cores themselves");

    /**
     * Rule 7 -- a context's vocabulary module ({@code <context>-shared}) depends on nothing but
     * the shared kernel (ADR-57).
     *
     * <p>It holds the typed business codes more than one component of the context speaks: values
     * and their rules, no behaviour. Its whole value is that it is safe for two cores to share,
     * and that is exactly what one added dependency would end -- a vocabulary module that reaches
     * for a core, an adapter or a framework drags all of it into every core of the context. Maven
     * states the current POM, not the rule; phrased over the package name so it covers every
     * context's vocabulary module, present and future.</p>
     */
    @ArchTest
    static final ArchRule vocabulary_modules_depend_on_nothing_but_the_shared_kernel =
            classes()
                    .that().resideInAPackage("de.hauschel.arknet.*.shared..")
                    .should().onlyDependOnClassesThat().resideInAnyPackage(
                            "java..", "de.hauschel.arknet.kernel..", "de.hauschel.arknet.*.shared..")
                    .because("a vocabulary module is the language of its bounded context as code; "
                            + "two cores can only share it while it carries no dependency of its own");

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
     * Rule 9 -- no module of the bounded-context component depends on a module of the
     * ubiquitous-language component, or the other way round (ADR-49).
     *
     * <p>They are the two components of the Domain Modelling context, and they share a Maven
     * parent -- which is aggregation, not permission. Everything either needs from the other it
     * reads through its own out-port from the neighbour's published language in the shared store,
     * the same mechanism it would use across a context boundary. Before ADR-49 the
     * bounded-context MCP adapter borrowed the glossary's own in-port for display; the rule below
     * is what keeps that from creeping back, on either side and in any module, not just in the
     * core. Rule 10 says the same for the components of Product &amp; Requirements.</p>
     */
    @ArchTest
    static final ArchRule bounded_context_component_stays_off_the_glossary_component =
            noClasses()
                    .that().resideInAPackage("de.hauschel.arknet.bc..")
                    .should().dependOnClassesThat().resideInAPackage("de.hauschel.arknet.ul..")
                    .because("a component reads its neighbour through its own out-port over the "
                            + "published language, never through one of its modules");

    /** Rule 9, the other direction: the glossary component knows nothing of its neighbour. */
    @ArchTest
    static final ArchRule glossary_component_stays_off_the_bounded_context_component =
            noClasses()
                    .that().resideInAPackage("de.hauschel.arknet.ul..")
                    .should().dependOnClassesThat().resideInAPackage("de.hauschel.arknet.bc..")
                    .because("a component reads its neighbour through its own out-port over the "
                            + "published language, never through one of its modules");

    /**
     * Rule 10 -- no module of the requirements component depends on a module of the use-cases
     * component, or the other way round (ADR-49).
     *
     * <p>The same invariant as rule 9, for the two components of the Product &amp; Requirements
     * context, and written the same way on purpose: two directed rules rather than one clever
     * symmetric one, so a violation names the direction it came from. Before ADR-49 the use-cases
     * MCP adapter borrowed the requirements component's own in-ports to display a realised
     * requirement's and a linked constraint's business code; since then the use-cases core asks
     * its own {@code RequirementLookup}/{@code ConstraintLookup} out-ports, served over the
     * neighbour's published language. Their shared Maven parent is aggregation, not
     * permission.</p>
     */
    @ArchTest
    static final ArchRule use_cases_component_stays_off_the_requirements_component =
            noClasses()
                    .that().resideInAPackage("de.hauschel.arknet.uc..")
                    .should().dependOnClassesThat().resideInAPackage("de.hauschel.arknet.req..")
                    .because("a component reads its neighbour through its own out-port over the "
                            + "published language, never through one of its modules");

    /** Rule 10, the other direction: the requirements component knows nothing of its neighbour. */
    @ArchTest
    static final ArchRule requirements_component_stays_off_the_use_cases_component =
            noClasses()
                    .that().resideInAPackage("de.hauschel.arknet.req..")
                    .should().dependOnClassesThat().resideInAPackage("de.hauschel.arknet.uc..")
                    .because("a component reads its neighbour through its own out-port over the "
                            + "published language, never through one of its modules");

    /**
     * Rule 11 -- no core and no vocabulary module depends on {@code arknet-mcp-support}
     * (ADR-56).
     *
     * <p>The support module of the driving adapters holds what the shared kernel used to carry
     * alongside its model terms: resolving a client anchor to a project, the stale-translation
     * signal and the field-language lookup behind it, the shapes of a writing tool's answer, the
     * shared tool parameter texts. None of it is a term any {@code *-core} speaks, and the split
     * is only worth its module as long as it stays that way. Maven backs it today -- no
     * {@code *-core} POM names the module -- but a one-line dependency would end it silently,
     * and every driving adapter has the module on its classpath already, one step from the core
     * it sits in front of.</p>
     */
    @ArchTest
    static final ArchRule cores_and_vocabulary_modules_stay_off_the_tool_adapter_support =
            noClasses()
                    .that().resideInAnyPackage(CORE_AND_VOCABULARY_PACKAGES)
                    .and().resideOutsideOfPackage("..adapter..")
                    .should().dependOnClassesThat().resideInAPackage("de.hauschel.arknet.mcpsupport..")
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
                    .that().resideInAPackage("de.hauschel.arknet.kernel..")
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
     * an actor or a project -- or one of the vocabulary modules those contexts share -- the
     * component has stopped reading a published language and started depending on its
     * neighbours, which is the construction it was cut out of the composition root to end.</p>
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
     * {@code arknet-persistence-support}.
     *
     * <p>Model analysis is the only bounded context whose cores depend on that module: its subject
     * is the published language itself, so it speaks the type-independent read model and the
     * {@code Ark*Vocabulary} constants. The module carries more than that, and the same dependency
     * hands a read-only context the SHACL write gate, the write funnel and the SPARQL term
     * serialisation. Rule 3 does not catch it -- these are not {@code io.kogn} or RDF4J types --
     * so the gap is the exact counterpart of what rule 11 closes for
     * {@code arknet-mcp-support}.</p>
     *
     * <p>A list of names rather than a package, because the split runs through one package: today
     * the structural fix (a module of its own for the read model, so Maven carries the rule) is
     * not cut, and until it is, this rule is what stands in for it. A new write-side type in
     * {@code de.hauschel.arknet.persistence} is not covered until it is named here -- the price of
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
     * violation. Every migration step - step 0 included, the move of the storage layout up to v0.12.0
     * in {@code arknet-app} - reaches the store through that one caller, never through the method. The
     * method is package-private, its caller lives in the funnel's package; this rule is what keeps it
     * from becoming a way around the gate for another class of that package.</p>
     */
    @ArchTest
    static final ArchRule only_the_schema_migration_publishes_past_the_gate =
            methods()
                    .that().haveName("migratePublished")
                    .and().areDeclaredInClassesThat()
                    .haveFullyQualifiedName("de.hauschel.arknet.persistence.VersionedWriteFunnel")
                    .should().onlyBeCalled().byClassesThat()
                    .haveFullyQualifiedName("de.hauschel.arknet.persistence.SchemaMigration")
                    .because("every regular write faces the SHACL gate; only the schema migration, which "
                            + "lists every violation of the end state, may carry a stored record over");

    /**
     * Rule 16 -- generic resource access names no module of a bounded context (ADR-69).
     *
     * <p>The component reads every resource type at runtime from the ontology and the shapes and
     * belongs to no bounded context. The moment one of its classes names a type of a context, of a
     * vocabulary module, or one of the {@code Ark*Vocabulary} classes that mirror a context's
     * namespace, it has started to know a resource type in code -- the construction ADR-69 rules
     * out. Its own vocabulary is {@code ArkresVocabulary} in its core, which this rule does not
     * touch.</p>
     *
     * <p>ArchUnit sees types, not string constants: an IRI of a context's namespace written down as
     * a literal leaves no dependency in the bytecode. The same holds for the {@code Ark*Vocabulary}
     * classes, whose members are compile-time {@code String} constants: javac inlines a use such
     * as {@code ArkreqVocabulary.REQUIREMENT}, so this rule catches only a non-constant use of
     * such a class. {@code ResourceAccessNamesNoModelNamespaceTest} closes both gaps by scanning
     * the class files themselves.</p>
     */
    @ArchTest
    static final ArchRule resource_access_names_no_module_of_a_bounded_context =
            noClasses()
                    .that().resideInAPackage("de.hauschel.arknet.resource..")
                    .should().dependOnClassesThat(resideInAnyPackage(boundedContextModulePackages())
                            .or(aVocabularyMirrorOfABoundedContext()))
                    .because("generic resource access reads every resource type at runtime from "
                            + "the ontology and the shapes; a type of a bounded context in its code "
                            + "is a resource type it knows at build time (ADR-69)");

    /**
     * Rule 17 -- only the composition root names generic resource access, with one named exception:
     * the store report's resource-access adapter.
     *
     * <p>The component writes the resources of every bounded context; a context that depended on
     * it would reach its neighbours' resources through it, past every boundary the module cut
     * draws. The composition root wires it like every other component (ADR-70), and no bounded
     * context has a reason to name it - except to read: the store report shows every resource type
     * as cards, and generic resource access is the one read path that renders a resource of any
     * type from the ontology and the shapes. Its out-adapter
     * {@code de.hauschel.arknet.report.adapter.resourceaccess} reads through the engine's read types;
     * rule 22 holds it to them, so the exception never reaches the write path.</p>
     */
    @ArchTest
    static final ArchRule only_the_composition_root_names_resource_access =
            noClasses()
                    .that().resideOutsideOfPackages("de.hauschel.arknet.resource..",
                            "de.hauschel.arknet.mcp..", "de.hauschel.arknet.report.adapter.resourceaccess..")
                    .should().dependOnClassesThat().resideInAPackage("de.hauschel.arknet.resource..")
                    .because("generic resource access is wired by the composition root and called "
                            + "through its own tools, never by a bounded context; the store report "
                            + "reads through it from one out-adapter, which rule 22 holds to its read types");

    /**
     * Rule 18 -- the core of generic resource access stays free of RDF4J, Spring and the tool
     * adapter support.
     *
     * <p>Rules 3 and 11 do not reach it: their package lists name the bounded contexts, and this
     * component is none. Unlike a context's core it may know the technology-neutral kognio-rdf
     * ports -- it works on triples by decision (ADR-69, consequence 4) -- so this rule bans only
     * RDF4J itself and kognio-rdf's RDF4J-backed implementations, next to Spring and
     * {@code arknet-mcp-support}.</p>
     */
    @ArchTest
    static final ArchRule resource_access_core_stays_free_of_rdf4j_spring_and_tool_support =
            noClasses()
                    .that().resideInAPackage("de.hauschel.arknet.resource..")
                    .and().resideOutsideOfPackage("..adapter..")
                    .should().dependOnClassesThat().resideInAnyPackage(RDF4J_PACKAGES)
                    .orShould().dependOnClassesThat().resideInAnyPackage(
                            "org.springframework..", "de.hauschel.arknet.mcpsupport..")
                    .because("the core of generic resource access works on the neutral RDF ports; "
                            + "the store technology, the framework and the transport stay in its "
                            + "adapters");

    private static final String PREFIXES = "de.hauschel.arknet.persistence.Prefixes";
    private static final String STORE_RESOURCE = "de.hauschel.arknet.persistence.StoreResource";
    private static final String LABEL_MENTIONS = "de.hauschel.arknet.analysis.domain.LabelMentions";
    private static final String RESOURCE_ACCESS_IN_PORTS = "de.hauschel.arknet.resource.application.port.in.";
    private static final String[] RESOURCE_ACCESS_READ_TYPES = {
        RESOURCE_ACCESS_IN_PORTS + "ListResources",
        RESOURCE_ACCESS_IN_PORTS + "ResourceListing",
        RESOURCE_ACCESS_IN_PORTS + "ResourceReading",
        RESOURCE_ACCESS_IN_PORTS + "RenderedResource",
        RESOURCE_ACCESS_IN_PORTS + "RenderedField",
        RESOURCE_ACCESS_IN_PORTS + "RenderedValue",
    };

    /**
     * Rule 19 -- generic resource access takes no context knowledge from the persistence support.
     *
     * <p>{@code arknet-persistence-support} serves the typed adapters too and carries knowledge of
     * the bounded contexts the component must not borrow: {@code Prefixes#defaults()} binds their
     * namespaces, {@code StoreResource#label}, {@code #status} and {@code #priority} read fixed
     * predicates of their vocabularies. {@code ResourceAccessNamesNoModelNamespaceTest} scans only the
     * class files of the component's own modules and cannot see such a call. Label, status and handles
     * come from the shapes' rule data and the prefixes of the shipped files instead.</p>
     */
    @ArchTest
    static final ArchRule resource_access_takes_no_context_knowledge_from_the_persistence_support =
            noClasses()
                    .that().resideInAPackage("de.hauschel.arknet.resource..")
                    .should().callMethod(PREFIXES, "defaults")
                    .orShould().callMethod(STORE_RESOURCE, "label", "de.hauschel.arknet.kernel.DisplayLocale")
                    .orShould().callMethod(STORE_RESOURCE, "status")
                    .orShould().callMethod(STORE_RESOURCE, "priority")
                    .because("generic resource access reads label, status and handles from the shapes and "
                            + "the shipped prefixes; the persistence support's defaults name the bounded "
                            + "contexts (ADR-69)");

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
                    .that().resideInAPackage("de.hauschel.arknet.report..")
                    .and().resideOutsideOfPackage("..adapter..")
                    .should().dependOnClassesThat().resideInAnyPackage(
                            "org.springframework..", "de.hauschel.arknet.mcpsupport..",
                            "de.hauschel.arknet.resource..")
                    .because("the core of the store report builds and renders the presentation "
                            + "model; the framework, the transport and the read path through "
                            + "generic resource access stay in its adapters");

    /**
     * Rule 21 -- the model evaluation names nothing of the store report.
     *
     * <p>The two components of model analysis share a Maven parent, which is aggregation, not
     * permission (rules 9 and 10 say the same for the other two contexts with two components).
     * The evaluation has no reason to know how the model is presented. The other direction is
     * narrower than a ban: rule 23 allows the store report exactly one type of the evaluation's
     * core.</p>
     */
    @ArchTest
    static final ArchRule model_evaluation_stays_off_the_store_report =
            noClasses()
                    .that().resideInAPackage("de.hauschel.arknet.analysis..")
                    .should().dependOnClassesThat().resideInAPackage("de.hauschel.arknet.report..")
                    .because("the evaluation of the model knows nothing of its presentation");

    /**
     * Rule 22 -- the store report reads generic resource access through its read types only.
     *
     * <p>Rule 17 lets the store report's resource-access adapter name the engine at all; this rule
     * is what keeps that exception a read. The adapter may name exactly the read types it uses:
     * {@code ListResources}, its result {@code ResourceListing} with the {@code ResourceReading}s in
     * it, and the rendered form of a resource ({@code RenderedResource}, {@code RenderedField},
     * {@code RenderedValue}). Everything else of the engine is banned, including the rest of its
     * in-ports: the write path ({@code SubmitDocument}, {@code Submitter}, {@code SubmitResult},
     * {@code SubmittedChange}) sits in the same package as the read ports, so a package boundary
     * would not hold it. Its services and out-ports are banned too; an adapter that reached them
     * would depend on the engine's interior the way a context must not depend on a neighbour's
     * core. Adding a type here is a decision, not a side effect.</p>
     */
    @ArchTest
    static final ArchRule store_report_reads_resource_access_through_its_read_types_only =
            noClasses()
                    .that().resideInAPackage("de.hauschel.arknet.report.adapter.resourceaccess..")
                    .should().dependOnClassesThat(resideInAPackage("de.hauschel.arknet.resource..")
                            .and(not(aReadTypeOfResourceAccess())))
                    .because("the store report only reads through generic resource access: it names "
                            + "the listing and the rendered resource, never the write path "
                            + "(SubmitDocument and its types), a service or an out-port");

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
                    .that().resideInAPackage("de.hauschel.arknet.report..")
                    .should().dependOnClassesThat(resideInAPackage("de.hauschel.arknet.analysis..")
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
                    .that().resideOutsideOfPackages("de.hauschel.arknet.report.adapter.web..",
                            "de.hauschel.arknet.mcp..")
                    .and().resideInAPackage("de.hauschel.arknet..")
                    .should().dependOnClassesThat().resideInAPackage("org.springframework.web..")
                    .because("HTTP is served by the store report's web adapter and configured by the "
                            + "composition root, nowhere else");

    /** Every module of a bounded context: its components' packages and the vocabulary modules. */
    private static String[] boundedContextModulePackages() {
        return Stream.concat(Arrays.stream(BOUNDED_CONTEXT_PACKAGES),
                Stream.of("de.hauschel.arknet.*.shared..")).toArray(String[]::new);
    }

    /**
     * The {@code Ark*Vocabulary} classes of {@code arknet-persistence-support}: each mirrors the
     * namespace of a bounded context as string constants.
     */
    private static DescribedPredicate<JavaClass> aVocabularyMirrorOfABoundedContext() {
        return new DescribedPredicate<>("an Ark*Vocabulary class of arknet-persistence-support") {
            @Override
            public boolean test(final JavaClass input) {
                final String name = topLevelSimpleName(input);
                return "de.hauschel.arknet.persistence".equals(input.getPackageName())
                        && name.startsWith("Ark") && name.endsWith("Vocabulary");
            }
        };
    }

    /** One of the {@code RESOURCE_ACCESS_READ_TYPES} of generic resource access, or a class nested in it. */
    private static DescribedPredicate<JavaClass> aReadTypeOfResourceAccess() {
        return new DescribedPredicate<>("a read type of generic resource access") {
            @Override
            public boolean test(final JavaClass input) {
                return Arrays.stream(RESOURCE_ACCESS_READ_TYPES)
                        .anyMatch(name -> aClassOrNestedClassOf(name).test(input));
            }
        };
    }

    /** The class {@code name} or one nested in it. */
    private static DescribedPredicate<JavaClass> aClassOrNestedClassOf(final String name) {
        return new DescribedPredicate<>(name + " or a class nested in it") {
            @Override
            public boolean test(final JavaClass input) {
                return input.getName().equals(name) || input.getName().startsWith(name + "$");
            }
        };
    }

    private static DescribedPredicate<JavaClass> theWriteHalfOfThePersistenceSupport() {
        return new DescribedPredicate<>("the write half of arknet-persistence-support") {
            @Override
            public boolean test(final JavaClass input) {
                return input.getPackageName().startsWith("de.hauschel.arknet.persistence")
                        && PERSISTENCE_WRITE_TYPES.contains(topLevelSimpleName(input));
            }
        };
    }

    private static ArchCondition<JavaClass> beOneOfTheAdmittedSharedKernelTerms() {
        return new ArchCondition<>("be one of the terms ADR-56 admits to the shared kernel") {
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
     * The simple name of the outermost class {@code item} belongs to, so that a nested record or
     * interface counts as part of the term that encloses it rather than as a term of its own.
     */
    private static String topLevelSimpleName(final JavaClass item) {
        final String simpleName = item.getName().substring(item.getName().lastIndexOf('.') + 1);
        final int nested = simpleName.indexOf('$');
        return nested < 0 ? simpleName : simpleName.substring(0, nested);
    }
}
