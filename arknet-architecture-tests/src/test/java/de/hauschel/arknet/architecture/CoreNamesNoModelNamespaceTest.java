// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package de.hauschel.arknet.architecture;

import static de.hauschel.arknet.architecture.support.OntologyFixtures.parse;
import static de.hauschel.arknet.architecture.support.OntologyFixtures.shippedOntologyResources;
import static de.hauschel.arknet.architecture.support.ProductionCode.DATASET_REGISTRY;
import static de.hauschel.arknet.architecture.support.ProductionCode.DATASET_STARTER;
import static de.hauschel.arknet.architecture.support.ProductionCode.KERNEL;
import static de.hauschel.arknet.architecture.support.ProductionCode.MCP_SUPPORT;
import static de.hauschel.arknet.architecture.support.ProductionCode.PERSISTENCE;
import static de.hauschel.arknet.architecture.support.ProductionCode.RENDERING;
import static de.hauschel.arknet.architecture.support.ProductionCode.RENDERING_PORTS;
import static de.hauschel.arknet.architecture.support.ProductionCode.RENDERING_STARTER;
import static de.hauschel.arknet.architecture.support.ProductionCode.RESOURCE_ACCESS;
import static de.hauschel.arknet.architecture.support.ProductionCode.STARTERS;
import static de.hauschel.arknet.architecture.support.ProductionCode.STORAGE_BACKENDS;
import static de.hauschel.arknet.architecture.support.ProductionCode.classesIn;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.regex.MatchResult;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import org.eclipse.rdf4j.model.Namespace;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

import com.tngtech.archunit.core.domain.JavaClass;
import com.tngtech.archunit.core.domain.JavaClasses;

import de.hauschel.arknet.architecture.support.ProductionCode;
import de.hauschel.arknet.architecture.support.ReactorModules;
import de.hauschel.arknet.modelanalysis.ArkreqVocabulary;
import de.hauschel.arknet.modelanalysis.ArknetVocabulary;
import io.kogn.resourceengine.dataset.adapter.kogniordf.ArkprjVocabulary;
import io.kogn.resourceengine.resource.domain.ArkresVocabulary;

/**
 * Nails down where ArchUnit cannot see it that the generic core names no IRI from the namespace of
 * a model context: generic resource access (ADR-69), the persistence support, the shared kernel,
 * the dataset registry, the tool adapter support, the resource store starters, the storage
 * backend, and any package added beside them.
 *
 * <p><strong>Why a scan of the class files.</strong> {@code DependencyRulesTest} rule 16 sees
 * types. An IRI is a string; written down as a literal, or as a constant of another class that
 * the compiler inlines, it leaves no dependency in the bytecode -- only an entry in the constant
 * pool of the class that uses it. This test reads that constant pool: the class file bytes of
 * every production class under each core package, searched for each namespace forbidden there.
 * Constant-pool strings are stored in modified UTF-8, which is byte-identical to ASCII for every
 * IRI arknet publishes.</p>
 *
 * <p><strong>Why the forbidden list is derived, not kept.</strong> The namespaces come from the
 * prefix declarations of every ontology and shapes file the ontology modules ship. A new namespace
 * is forbidden in every core package the moment a shipped file binds a prefix to it; a hand-kept
 * list of forbidden namespaces would be the forgotten line this test exists to catch. What is kept
 * by hand is the opposite, short list: the namespaces a core package may name because they are its
 * own. Every core package may name {@code arkres:}, and the dataset registry alone also its
 * {@code arkprj:} ({@link ArkprjVocabulary}). The packages themselves are not listed either, they are
 * read off the classes below the root of the core. None may name {@code arknet:}, the utility
 * vocabulary of the model contexts ({@link ArknetVocabulary}): what the core needs of it, the
 * application passes in.</p>
 *
 * <p><strong>What stays open.</strong> An IRI assembled at runtime from fragments (a namespace
 * split across two literals) does not appear in one piece and passes. That is deliberate
 * evasion rather than an accident, and it is a matter for review.</p>
 */
class CoreNamesNoModelNamespaceTest {

    private static final String ARKNET_BASE = "https://w3id.org/arknet/";

    private static final String ARKNET_NAMESPACE = ArknetVocabulary.NAMESPACE;

    /** The namespaces of the arknet base every core package may name. */
    private static final Set<String> CORE_OWN_NAMESPACES = Set.of(ArkresVocabulary.NAMESPACE);

    /** The core packages with a namespace of their own beside those. */
    private static final Map<String, Set<String>> FURTHER_OWN_NAMESPACES =
            Map.of(DATASET_REGISTRY, Set.of(ArkprjVocabulary.NAMESPACE));

    /**
     * An IRI under the arknet base that names stored data instead of a vocabulary: no {@code #} ends its
     * first segment. The base {@code HandleReferences} resolves a relative handle against is left out:
     * it is replaced before anything is stored.
     */
    private static final Pattern STORED_NAME =
            Pattern.compile(Pattern.quote(ARKNET_BASE) + "(?![a-z]+#|resource/handle/)[\\w/-]*");

    private static final Set<String> SHIPPED_NAMESPACES = shippedNamespaces();

    @ParameterizedTest
    @MethodSource("corePackages")
    void noClassOfTheCorePackageNamesANamespaceOfTheModel(final String corePackage) {
        final JavaClasses classes = classesIn(corePackage);
        final Set<String> forbidden = forbiddenIn(corePackage);

        final TreeMap<String, Set<String>> violations = new TreeMap<>();
        for (final JavaClass javaClass : classes) {
            final Set<String> named = namespacesNamedIn(classFileOf(javaClass), forbidden);
            if (!named.isEmpty()) {
                violations.put(javaClass.getName(), named);
            }
        }

        assertTrue(violations.isEmpty(),
                corePackage + " names a namespace of a model context in its code; the core reads the "
                        + "model at runtime from the ontology and the shapes, and the vocabularies of "
                        + "the model contexts live with model analysis. Found: " + violations);
    }

    /**
     * The application names what is stored (ADR-76): no class of the core builds in an IRI of arknet for
     * resources, datasets, graphs or the exporting software.
     */
    @ParameterizedTest
    @MethodSource("corePackages")
    void noClassOfTheCorePackageBuildsInANameForStoredData(final String corePackage) {
        final TreeMap<String, Set<String>> violations = new TreeMap<>();
        for (final JavaClass javaClass : classesIn(corePackage)) {
            final Set<String> named = storedNamesIn(classFileOf(javaClass));
            if (!named.isEmpty()) {
                violations.put(javaClass.getName(), named);
            }
        }

        assertTrue(violations.isEmpty(), corePackage + " builds in an IRI of arknet for stored data; the "
                + "application sets it through arknet.iri.*. Found: " + violations);
    }

    /** The scan bites: names of stored data are found, a vocabulary term and the handle base are not. */
    @Test
    void theScanFindsANameForStoredDataAndPassesAVocabularyTerm() {
        for (final String name : Set.of("id/", "model/content", "project/", "")) {
            assertEquals(Set.of(ARKNET_BASE + name),
                    storedNamesIn(("pool " + ARKNET_BASE + name).getBytes(StandardCharsets.ISO_8859_1)));
        }
        assertEquals(Set.of(), storedNamesIn(("pool " + ArkprjVocabulary.PROJECT_TYPE + " "
                + ARKNET_BASE + "resource/handle/").getBytes(StandardCharsets.ISO_8859_1)));
    }

    /** The derived packages hold every part of the core the rules name, or the scan would pass one over. */
    @Test
    void theScannedPackagesHoldEveryPartOfTheCoreTheRulesName() {
        final Set<String> named = Set.of(RESOURCE_ACCESS, PERSISTENCE, KERNEL, DATASET_REGISTRY, MCP_SUPPORT,
                STARTERS, STORAGE_BACKENDS);
        assertTrue(corePackages().containsAll(named), "scanned: " + corePackages() + ", named: " + named);
    }

    /** Every module of generic resource access is on the classpath, or its scan proves nothing. */
    @Test
    void theScanSeesAClassOfEveryModuleOfGenericResourceAccess() {
        final Set<String> packages = classesIn(RESOURCE_ACCESS).stream()
                .map(JavaClass::getPackageName)
                .collect(Collectors.toSet());

        assertTrue(packages.contains(RESOURCE_ACCESS + ".application.port.out"),
                "no class of resource-engine-access-core seen: " + packages);
        assertTrue(classesIn(RESOURCE_ACCESS).stream().anyMatch(type -> type.getSource()
                        .filter(source -> source.getUri().toString().contains(ReactorModules.ACCESS_API)).isPresent()),
                "no class of resource-engine-access-api seen: " + packages);
        assertTrue(packages.contains(RENDERING_PORTS),
                "no class of resource-engine-access-rendering-api seen: " + packages);
        assertTrue(packages.contains(RENDERING + ".application"),
                "no class of resource-engine-access-rendering seen: " + packages);
        assertTrue(packages.contains(RESOURCE_ACCESS + ".adapter.kogniordf"),
                "no class of resource-engine-access-adapter-kogniordf seen: " + packages);
        assertTrue(packages.contains(RESOURCE_ACCESS + ".adapter.mcp"),
                "no class of resource-engine-access-adapter-mcp seen: " + packages);
    }

    /** Every module of the dataset registry is on the classpath, or its scan proves nothing. */
    @Test
    void theScanSeesAClassOfEveryModuleOfTheDatasetRegistry() {
        final Set<String> packages = classesIn(DATASET_REGISTRY).stream()
                .map(JavaClass::getPackageName)
                .collect(Collectors.toSet());

        assertTrue(packages.stream().anyMatch(p -> !p.contains(".adapter")),
                "no class of resource-engine-dataset-core seen: " + packages);
        assertTrue(packages.contains(DATASET_REGISTRY + ".adapter.kogniordf"),
                "no class of resource-engine-dataset-adapter-kogniordf seen: " + packages);
        assertTrue(packages.contains(DATASET_REGISTRY + ".adapter.mcp"),
                "no class of resource-engine-dataset-adapter-mcp seen: " + packages);
    }

    /** Every resource store starter is on the classpath, or the scan of their package proves nothing. */
    @Test
    void theScanSeesAClassOfEveryResourceStoreStarter() {
        final Set<String> packages = classesIn(STARTERS).stream()
                .map(JavaClass::getPackageName)
                .collect(Collectors.toSet());

        assertTrue(packages.contains(STARTERS),
                "no class of resource-engine-starter seen: " + packages);
        assertTrue(packages.contains(RENDERING_STARTER),
                "no class of resource-engine-rendering-starter seen: " + packages);
        assertTrue(packages.contains(DATASET_STARTER),
                "no class of resource-engine-dataset-starter seen: " + packages);
    }

    /**
     * The derived lists reach the model contexts, forbid {@code arknet:} in the core, and leave
     * {@code arkprj:} to the dataset registry alone. Without this a broken derivation -- an
     * empty list -- would turn the scan green for any class.
     */
    @Test
    void theForbiddenNamespacesAreThoseOfTheModelAndNotThePackagesOwn() {
        final Set<String> resource = forbiddenIn(RESOURCE_ACCESS);
        assertTrue(resource.contains(ARKNET_NAMESPACE),
                "arknet: must be forbidden in generic resource access: " + resource);
        assertTrue(resource.contains(ArkreqVocabulary.NAMESPACE),
                "arkreq: must be forbidden in generic resource access: " + resource);
        assertTrue(resource.contains(ARKNET_BASE + "architecture#"),
                "arkarch: must be forbidden in generic resource access: " + resource);
        assertFalse(resource.contains(ArkresVocabulary.NAMESPACE),
                "arkres: is the component's own vocabulary: " + resource);

        final Set<String> persistence = forbiddenIn(PERSISTENCE);
        for (final String context : Set.of("requirements#", "ddd#", "architecture#", "actor#")) {
            assertTrue(persistence.contains(ARKNET_BASE + context),
                    context + " must be forbidden in the persistence support: " + persistence);
        }
        assertTrue(persistence.contains(ARKNET_NAMESPACE),
                "arknet: must be forbidden in the persistence support: " + persistence);
        assertTrue(persistence.contains(ArkprjVocabulary.NAMESPACE),
                "arkprj: must be forbidden in the persistence support: " + persistence);

        final Set<String> registry = forbiddenIn(DATASET_REGISTRY);
        assertTrue(registry.contains(ARKNET_NAMESPACE),
                "arknet: must be forbidden in the dataset registry: " + registry);
        assertFalse(registry.contains(ArkprjVocabulary.NAMESPACE),
                "arkprj: is the dataset registry's own vocabulary: " + registry);
    }

    /** The scan bites: an IRI of a context in a constant pool is found, one of arkres: is not. */
    @Test
    void theScanFindsAModelIriAndPassesAnArkresIri() {
        final Set<String> forbidden = forbiddenIn(RESOURCE_ACCESS);
        final byte[] modelIri = ("constant pool " + ArkreqVocabulary.FUNCTIONAL_REQUIREMENT_TYPE)
                .getBytes(StandardCharsets.ISO_8859_1);
        final byte[] ownIri = ("constant pool " + ArkresVocabulary.CREATE)
                .getBytes(StandardCharsets.ISO_8859_1);

        assertEquals(Set.of(ArkreqVocabulary.NAMESPACE), namespacesNamedIn(modelIri, forbidden));
        assertEquals(Set.of(), namespacesNamedIn(ownIri, forbidden));
    }

    private static Set<String> corePackages() {
        return ProductionCode.corePackages();
    }

    private static Set<String> forbiddenIn(final String corePackage) {
        final Set<String> further = FURTHER_OWN_NAMESPACES.getOrDefault(corePackage, Set.of());
        return SHIPPED_NAMESPACES.stream()
                .filter(namespace -> !CORE_OWN_NAMESPACES.contains(namespace) && !further.contains(namespace))
                .collect(Collectors.toCollection(TreeSet::new));
    }

    private static Set<String> namespacesNamedIn(final byte[] classFile, final Set<String> forbidden) {
        final String constants = new String(classFile, StandardCharsets.ISO_8859_1);
        return forbidden.stream()
                .filter(constants::contains)
                .collect(Collectors.toCollection(TreeSet::new));
    }

    private static Set<String> storedNamesIn(final byte[] classFile) {
        return STORED_NAME.matcher(new String(classFile, StandardCharsets.ISO_8859_1)).results()
                .map(MatchResult::group)
                .collect(Collectors.toCollection(TreeSet::new));
    }

    private static byte[] classFileOf(final JavaClass javaClass) {
        try (InputStream in = javaClass.getSource().orElseThrow().getUri().toURL().openStream()) {
            return in.readAllBytes();
        } catch (IOException e) {
            throw new UncheckedIOException("cannot read the class file of " + javaClass.getName(), e);
        }
    }

    private static Set<String> shippedNamespaces() {
        final Set<String> namespaces = new TreeSet<>();
        for (final String resource : shippedOntologyResources()) {
            parse(resource, CoreNamesNoModelNamespaceTest.class).getNamespaces().stream()
                    .map(Namespace::getName)
                    .filter(name -> name.startsWith(ARKNET_BASE))
                    .forEach(namespaces::add);
        }
        return namespaces;
    }
}
