// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package de.hauschel.arknet.architecture;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

import javax.xml.parsers.DocumentBuilderFactory;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.Node;

import de.hauschel.arknet.architecture.support.ProductionCode;
import de.hauschel.arknet.architecture.support.ReactorModules;

/**
 * The modules of the generic core depend on no module of arknet, at no scope, and name none of its
 * packages, so that the core can leave this build without a change to its code.
 *
 * <p>{@link DependencyRulesTest} rule 28 says the same of the production classes. It cannot see a
 * dependency that no class uses, nor any test of the core, for it reads the main class files alone. This
 * test reads the POMs and the source tree instead.</p>
 *
 * <p>The one tie left is the parent of the core's own parent POM: it hands the build settings and the
 * managed versions down. It must not hand a dependency down as well.</p>
 */
class CoreDependsOnNoArknetModuleTest {

    private static final String POM = "pom.xml";

    /** Every element of a POM that names an artifact the module gets on a classpath or builds with. */
    private static final List<String> NAMING_ELEMENTS = List.of("dependency", "plugin", "extension", "path");

    private static final Set<String> ARKNET_MODULES = arknetModules();

    @ParameterizedTest
    @MethodSource("coreModules")
    void aModuleOfTheCoreNamesNoArknetArtifact(final String module) {
        assertEquals(Set.of(), arknetArtifactsIn(pomOf(module)), module + " depends on arknet; the core must build "
                + "without it, tests included");
    }

    @ParameterizedTest
    @MethodSource("coreModules")
    void aModuleOfTheCoreCarriesTheNameAndTheGroupOfTheCore(final String module) {
        final Element project = pomOf(module).getDocumentElement();
        final Element parent = child(project, "parent");

        assertEquals(module, text(project, "artifactId"));
        assertTrue(module.startsWith(ReactorModules.CORE), module + " lies below " + ReactorModules.CORE);
        if (module.equals(ReactorModules.CORE)) {
            assertEquals(ProductionCode.CORE, text(project, "groupId"));
        } else {
            assertEquals("", text(project, "groupId"), module + " inherits its group");
            assertEquals(ProductionCode.CORE, text(parent, "groupId"), "the parent of " + module);
        }
    }

    /** What the parent POM of the whole build declares as a dependency would reach every module of the core. */
    @Test
    void theParentOfTheBuildHandsNoDependencyDown() {
        final Element root = parse(ReactorModules.root().resolve(POM)).getDocumentElement();
        assertEquals("", text(root, "dependencies").strip(), "the root POM must only manage versions");
    }

    @Test
    void noFileOfTheCoreNamesAPackageOfArknet() {
        final Path core = ReactorModules.directoryOf(ReactorModules.CORE);
        final List<Path> files = ReactorModules.files(file -> file.startsWith(core) && !file.endsWith(POM));
        assertFalse(files.isEmpty(), "no file found below " + core);

        final List<Path> naming = files.stream().filter(CoreDependsOnNoArknetModuleTest::namesAnArknetPackage).toList();
        assertEquals(List.of(), naming, "files of the core that name a package below " + ProductionCode.ARKNET);
    }

    /** The other way round, no arknet module ships a class in a package of the core. */
    @Test
    void theProductionPackagesOfTheCoreAreThoseOfItsModules() {
        final Path core = ReactorModules.directoryOf(ReactorModules.CORE);
        final Map<Boolean, Set<String>> packages = ReactorModules.productionPackages().entrySet().stream()
                .collect(Collectors.partitioningBy(entry -> entry.getKey().startsWith(core),
                        Collectors.flatMapping(entry -> entry.getValue().stream(), Collectors.toCollection(TreeSet::new))));
        assertFalse(packages.get(true).isEmpty(), "no production package found below " + core);

        packages.get(true).removeIf(name -> name.startsWith(ProductionCode.CORE + "."));
        packages.get(false).removeIf(name -> !name.startsWith(ProductionCode.CORE));
        assertEquals(Set.of(), packages.get(true), "production packages of the core outside " + ProductionCode.CORE);
        assertEquals(Set.of(), packages.get(false), "production packages of arknet inside " + ProductionCode.CORE);
    }

    /** Both searches bite: they find arknet where it is named. */
    @Test
    void theSearchesFindArknetInTheApplication() {
        assertFalse(coreModules().contains(ReactorModules.APPLICATION));
        final Set<String> artifacts = arknetArtifactsIn(pomOf(ReactorModules.APPLICATION));
        assertTrue(artifacts.size() > 1, "the application depends on arknet modules, found: " + artifacts);

        final Path application = ReactorModules.directoryOf(ReactorModules.APPLICATION);
        assertTrue(ReactorModules.files(file -> file.startsWith(application)).stream()
                .anyMatch(CoreDependsOnNoArknetModuleTest::namesAnArknetPackage));
    }

    /** The modules below the directory of the core, itself included. */
    private static Set<String> coreModules() {
        final Path core = ReactorModules.directoryOf(ReactorModules.CORE);
        final Set<String> modules = ReactorModules.directories().entrySet().stream()
                .filter(module -> module.getValue().startsWith(core))
                .map(Map.Entry::getKey)
                .collect(Collectors.toCollection(TreeSet::new));
        if (modules.size() < 2) {
            throw new IllegalStateException("no module found below " + core);
        }
        return modules;
    }

    private static Set<String> arknetModules() {
        final Set<String> modules = new TreeSet<>(ReactorModules.directories().keySet());
        modules.removeAll(coreModules());
        return modules;
    }

    /**
     * What a POM names of arknet: an artifact of its group, or of the name of one of its modules, should the
     * group be written as a property.
     */
    private static Set<String> arknetArtifactsIn(final Document pom) {
        final Set<String> named = new TreeSet<>();
        for (final String element : NAMING_ELEMENTS) {
            for (final Element naming : elements(pom, element)) {
                final String group = text(naming, "groupId");
                final String artifact = text(naming, "artifactId");
                if (group.startsWith(ProductionCode.ARKNET) || ARKNET_MODULES.contains(artifact)) {
                    named.add(group + ":" + artifact);
                }
            }
        }
        return named;
    }

    private static boolean namesAnArknetPackage(final Path file) {
        try {
            final String content = Files.readString(file, StandardCharsets.ISO_8859_1);
            return content.contains(ProductionCode.ARKNET)
                    || content.contains(ProductionCode.ARKNET.replace('.', '/'));
        } catch (IOException e) {
            throw new UncheckedIOException("failed to read " + file, e);
        }
    }

    private static Document pomOf(final String module) {
        return parse(ReactorModules.directoryOf(module).resolve(POM));
    }

    private static Document parse(final Path pom) {
        try {
            return DocumentBuilderFactory.newDefaultInstance().newDocumentBuilder().parse(pom.toFile());
        } catch (Exception e) {
            throw new IllegalStateException("failed to parse " + pom, e);
        }
    }

    private static List<Element> elements(final Document pom, final String name) {
        final var nodes = pom.getElementsByTagName(name);
        return IntStream.range(0, nodes.getLength()).mapToObj(index -> (Element) nodes.item(index)).toList();
    }

    /** The direct child of that name; an equally named element further down does not count. */
    private static Element child(final Element element, final String name) {
        for (Node node = element.getFirstChild(); node != null; node = node.getNextSibling()) {
            if (node instanceof Element candidate && candidate.getTagName().equals(name)) {
                return candidate;
            }
        }
        return null;
    }

    private static String text(final Element element, final String name) {
        final Element child = child(element, name);
        return child == null ? "" : child.getTextContent().strip();
    }
}
