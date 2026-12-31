// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package de.hauschel.arknet.architecture;

import static de.hauschel.arknet.architecture.support.ReactorModules.ACCESS_CORE;
import static de.hauschel.arknet.architecture.support.ReactorModules.ACCESS_STORE_ADAPTER;
import static de.hauschel.arknet.architecture.support.ReactorModules.APPLICATION;
import static de.hauschel.arknet.architecture.support.ReactorModules.BASE_STARTER;
import static de.hauschel.arknet.architecture.support.ReactorModules.RENDERING;
import static de.hauschel.arknet.architecture.support.ReactorModules.RENDERING_API;
import static de.hauschel.arknet.architecture.support.ReactorModules.RENDERING_STARTER;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Collectors;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;

import de.hauschel.arknet.architecture.support.ModuleGraph;
import de.hauschel.arknet.architecture.support.ProductionCode;
import de.hauschel.arknet.architecture.support.ReactorModules;

/**
 * The rendering is a layer on top of generic resource access that an application can leave out (ADR-83), and
 * the store report stands on it without the core (ADR-84), read off the dependencies the POMs declare.
 *
 * <p>{@link DependencyRulesTest} rules 17, 22, 30 and 31 say the same of the classes. They cannot see a
 * dependency no class uses, although it reaches every application that includes the module, nor what a test
 * uses. This test follows the dependencies between the modules of the build, transitively.</p>
 */
class RenderingIsALayerOfItsOwnTest {

    private static final Set<String> RENDERING_MODULES = Set.of(RENDERING_API, RENDERING, RENDERING_STARTER);
    private static final String REPORT = "arknet-store-report";

    private static final ModuleGraph MODULES = ModuleGraph.ofTheBuild();

    @ParameterizedTest
    @ValueSource(strings = {ACCESS_CORE, ACCESS_STORE_ADAPTER, BASE_STARTER})
    void nothingBelowTheRenderingShipsWithIt(final String module) {
        assertEquals(Set.of(), renderingAmong(MODULES.shippedWith(module)), module + " brings the rendering along");
    }

    /** The store adapter may read back through the rendering in its tests; these two must not even do that. */
    @ParameterizedTest
    @ValueSource(strings = {ACCESS_CORE, BASE_STARTER})
    void theCoreAndTheBaseStarterDoNotTestWithItEither(final String module) {
        assertEquals(Set.of(), renderingAmong(MODULES.testedWith(module)), "the tests of " + module
                + " use the rendering");
    }

    /** The objects of the rendering are in no other module, the core included. */
    @Test
    void thePackagesOfTheRenderingLieInItsOwnModulesAlone() {
        final Set<String> modules = ReactorModules.productionPackages().entrySet().stream()
                .filter(module -> module.getValue().stream()
                        .anyMatch(name -> (name + ".").startsWith(ProductionCode.RENDERING + ".")))
                .map(module -> module.getKey().getFileName().toString())
                .collect(Collectors.toCollection(TreeSet::new));

        assertEquals(new TreeSet<>(Set.of(RENDERING_API, RENDERING)), modules);
    }

    @Test
    void theRenderingShipsWithoutTheCore() {
        assertFalse(MODULES.shippedWith(RENDERING).contains(ACCESS_CORE),
                RENDERING + " must stand on the in-ports, as a rendering of somebody else does");
    }

    /** The store adapter tests with the rendering, so the rendering must not test with the store adapter. */
    @Test
    void theRenderingKnowsTheStoreAdapterNotEvenInTests() {
        final Set<String> used = new TreeSet<>(MODULES.testedWith(RENDERING));
        used.addAll(MODULES.shippedWith(RENDERING));
        assertFalse(used.contains(ACCESS_STORE_ADAPTER), RENDERING + " depends on " + ACCESS_STORE_ADAPTER);
    }

    @Test
    void thePortsOfTheRenderingDependOnTheKernelAndTheUserAlone() {
        assertEquals(Set.of(ReactorModules.CORE + "-kernel", ReactorModules.CORE + "-permission"),
                MODULES.declaredIn(RENDERING_API));
    }

    @ParameterizedTest
    @MethodSource("reportModules")
    void noModuleOfTheStoreReportHasTheCoreOnItsClasspath(final String module) {
        assertFalse(MODULES.shippedWith(module).contains(ACCESS_CORE), module + " ships with " + ACCESS_CORE);
        assertFalse(MODULES.testedWith(module).contains(ACCESS_CORE), module + " tests with " + ACCESS_CORE);
    }

    /** The search bites: it finds the core and the rendering where they are, directly and further down. */
    @Test
    void theGraphFindsWhatIsThere() {
        assertTrue(MODULES.shippedWith(APPLICATION).containsAll(Set.of(ACCESS_CORE, RENDERING)));
        assertTrue(MODULES.shippedWith(REPORT + "-adapter-resource-access").contains(RENDERING_API));
        assertTrue(MODULES.testedWith(RENDERING).contains(ACCESS_CORE));
        assertTrue(MODULES.testedWith(ACCESS_STORE_ADAPTER).contains(RENDERING));
        assertTrue(reportModules().contains(REPORT + "-core"), "found: " + reportModules());
    }

    private static Set<String> renderingAmong(final Set<String> modules) {
        return modules.stream().filter(RENDERING_MODULES::contains).collect(Collectors.toCollection(TreeSet::new));
    }

    private static List<String> reportModules() {
        final Path report = ReactorModules.directoryOf(REPORT);
        return ReactorModules.directories().entrySet().stream()
                .filter(module -> module.getValue().startsWith(report))
                .map(Map.Entry::getKey)
                .toList();
    }
}
