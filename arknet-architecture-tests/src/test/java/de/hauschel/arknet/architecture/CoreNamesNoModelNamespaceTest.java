// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package de.hauschel.arknet.architecture;

import static de.hauschel.arknet.architecture.support.OntologyFixtures.parse;
import static de.hauschel.arknet.architecture.support.OntologyFixtures.shippedOntologyResources;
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
import org.junit.jupiter.params.provider.ValueSource;

import com.tngtech.archunit.core.domain.JavaClass;
import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;

import de.hauschel.arknet.modelanalysis.ArkreqVocabulary;
import de.hauschel.arknet.modelanalysis.ArknetVocabulary;
import de.hauschel.arknet.prj.adapter.kogniordf.ArkprjVocabulary;
import de.hauschel.arknet.resource.domain.ArkresVocabulary;

/**
 * Nails down where ArchUnit cannot see it that the generic core names no IRI from the namespace of
 * a model context: generic resource access (ADR-69), the persistence support, the shared kernel,
 * the project registry, the tool adapter support, the resource store starters and the storage
 * backend.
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
 * own. Every core package may name {@code arkres:}, and the project registry alone also its
 * {@code arkprj:} ({@link ArkprjVocabulary}). None may name {@code arknet:}, the utility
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

    private static final Set<String> CORE_OWN_NAMESPACES = Set.of(ArkresVocabulary.NAMESPACE);

    /** Each core package with the namespaces of the arknet base it may name, its own. */
    private static final Map<String, Set<String>> OWN_NAMESPACES = Map.of(
            "de.hauschel.arknet.resource", CORE_OWN_NAMESPACES,
            "de.hauschel.arknet.persistence", CORE_OWN_NAMESPACES,
            "de.hauschel.arknet.kernel", CORE_OWN_NAMESPACES,
            "de.hauschel.arknet.prj", Set.of(ArkresVocabulary.NAMESPACE, ArkprjVocabulary.NAMESPACE),
            "de.hauschel.arknet.mcpsupport", CORE_OWN_NAMESPACES,
            "de.hauschel.arknet.resourcestore", CORE_OWN_NAMESPACES,
            "de.hauschel.arknet.storebackend", CORE_OWN_NAMESPACES);

    /**
     * An IRI under the arknet base that names stored data instead of a vocabulary: no {@code #} ends its
     * first segment. The base {@code HandleReferences} resolves a relative handle against is left out:
     * it is replaced before anything is stored.
     */
    private static final Pattern STORED_NAME =
            Pattern.compile(Pattern.quote(ARKNET_BASE) + "(?![a-z]+#|resource/handle/)[\\w/-]*");

    private static final Set<String> SHIPPED_NAMESPACES = shippedNamespaces();

    @ParameterizedTest
    @ValueSource(strings = {
            "de.hauschel.arknet.resource",
            "de.hauschel.arknet.persistence",
            "de.hauschel.arknet.kernel",
            "de.hauschel.arknet.prj",
            "de.hauschel.arknet.mcpsupport",
            "de.hauschel.arknet.resourcestore",
            "de.hauschel.arknet.storebackend"})
    void noClassOfTheCorePackageNamesANamespaceOfTheModel(final String corePackage) {
        final JavaClasses classes = productionClassesOf(corePackage);
        assertFalse(classes.isEmpty(), "no production class seen under " + corePackage);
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
     * resources, projects, graphs or the exporting software.
     */
    @ParameterizedTest
    @ValueSource(strings = {
            "de.hauschel.arknet.resource",
            "de.hauschel.arknet.persistence",
            "de.hauschel.arknet.kernel",
            "de.hauschel.arknet.prj",
            "de.hauschel.arknet.mcpsupport",
            "de.hauschel.arknet.resourcestore",
            "de.hauschel.arknet.storebackend"})
    void noClassOfTheCorePackageBuildsInANameForStoredData(final String corePackage) {
        final TreeMap<String, Set<String>> violations = new TreeMap<>();
        for (final JavaClass javaClass : productionClassesOf(corePackage)) {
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

    /** Every module of generic resource access is on the classpath, or its scan proves nothing. */
    @Test
    void theScanSeesAClassOfEveryModuleOfGenericResourceAccess() {
        final Set<String> packages = productionClassesOf("de.hauschel.arknet.resource").stream()
                .map(JavaClass::getPackageName)
                .collect(Collectors.toSet());

        assertTrue(packages.stream().anyMatch(p -> !p.contains(".adapter")),
                "no class of arknet-resource-access-core seen: " + packages);
        assertTrue(packages.contains("de.hauschel.arknet.resource.adapter.kogniordf"),
                "no class of arknet-resource-access-adapter-kogniordf seen: " + packages);
        assertTrue(packages.contains("de.hauschel.arknet.resource.adapter.mcp"),
                "no class of arknet-resource-access-adapter-mcp seen: " + packages);
    }

    /** Every module of the project registry is on the classpath, or its scan proves nothing. */
    @Test
    void theScanSeesAClassOfEveryModuleOfTheProjectRegistry() {
        final Set<String> packages = productionClassesOf("de.hauschel.arknet.prj").stream()
                .map(JavaClass::getPackageName)
                .collect(Collectors.toSet());

        assertTrue(packages.stream().anyMatch(p -> !p.contains(".adapter")),
                "no class of arknet-project-core seen: " + packages);
        assertTrue(packages.contains("de.hauschel.arknet.prj.adapter.kogniordf"),
                "no class of arknet-project-adapter-kogniordf seen: " + packages);
        assertTrue(packages.contains("de.hauschel.arknet.prj.adapter.mcp"),
                "no class of arknet-project-adapter-mcp seen: " + packages);
    }

    /** Both resource store starters are on the classpath, or the scan of their package proves nothing. */
    @Test
    void theScanSeesAClassOfBothResourceStoreStarters() {
        final Set<String> packages = productionClassesOf("de.hauschel.arknet.resourcestore").stream()
                .map(JavaClass::getPackageName)
                .collect(Collectors.toSet());

        assertTrue(packages.contains("de.hauschel.arknet.resourcestore"),
                "no class of arknet-resource-store-starter seen: " + packages);
        assertTrue(packages.contains("de.hauschel.arknet.resourcestore.project"),
                "no class of arknet-resource-store-project-starter seen: " + packages);
    }

    /**
     * The derived lists reach the model contexts, forbid {@code arknet:} in the core, and leave
     * {@code arkprj:} to the project registry alone. Without this a broken derivation -- an
     * empty list -- would turn the scan green for any class.
     */
    @Test
    void theForbiddenNamespacesAreThoseOfTheModelAndNotThePackagesOwn() {
        final Set<String> resource = forbiddenIn("de.hauschel.arknet.resource");
        assertTrue(resource.contains(ARKNET_NAMESPACE),
                "arknet: must be forbidden in generic resource access: " + resource);
        assertTrue(resource.contains(ArkreqVocabulary.NAMESPACE),
                "arkreq: must be forbidden in generic resource access: " + resource);
        assertTrue(resource.contains(ARKNET_BASE + "architecture#"),
                "arkarch: must be forbidden in generic resource access: " + resource);
        assertFalse(resource.contains(ArkresVocabulary.NAMESPACE),
                "arkres: is the component's own vocabulary: " + resource);

        final Set<String> persistence = forbiddenIn("de.hauschel.arknet.persistence");
        for (final String context : Set.of("requirements#", "ddd#", "architecture#", "actor#")) {
            assertTrue(persistence.contains(ARKNET_BASE + context),
                    context + " must be forbidden in the persistence support: " + persistence);
        }
        assertTrue(persistence.contains(ARKNET_NAMESPACE),
                "arknet: must be forbidden in the persistence support: " + persistence);
        assertTrue(persistence.contains(ArkprjVocabulary.NAMESPACE),
                "arkprj: must be forbidden in the persistence support: " + persistence);

        final Set<String> registry = forbiddenIn("de.hauschel.arknet.prj");
        assertTrue(registry.contains(ARKNET_NAMESPACE),
                "arknet: must be forbidden in the project registry: " + registry);
        assertFalse(registry.contains(ArkprjVocabulary.NAMESPACE),
                "arkprj: is the project registry's own vocabulary: " + registry);
    }

    /** The scan bites: an IRI of a context in a constant pool is found, one of arkres: is not. */
    @Test
    void theScanFindsAModelIriAndPassesAnArkresIri() {
        final Set<String> forbidden = forbiddenIn("de.hauschel.arknet.resource");
        final byte[] modelIri = ("constant pool " + ArkreqVocabulary.FUNCTIONAL_REQUIREMENT_TYPE)
                .getBytes(StandardCharsets.ISO_8859_1);
        final byte[] ownIri = ("constant pool " + ArkresVocabulary.CREATE)
                .getBytes(StandardCharsets.ISO_8859_1);

        assertEquals(Set.of(ArkreqVocabulary.NAMESPACE), namespacesNamedIn(modelIri, forbidden));
        assertEquals(Set.of(), namespacesNamedIn(ownIri, forbidden));
    }

    private static JavaClasses productionClassesOf(final String corePackage) {
        return new ClassFileImporter()
                .withImportOption(ImportOption.Predefined.DO_NOT_INCLUDE_TESTS)
                .importPackages(corePackage);
    }

    private static Set<String> forbiddenIn(final String corePackage) {
        final Set<String> own = OWN_NAMESPACES.get(corePackage);
        return SHIPPED_NAMESPACES.stream()
                .filter(namespace -> !own.contains(namespace))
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
