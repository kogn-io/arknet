// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package de.hauschel.arknet.architecture.support;

import java.util.Collection;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Collectors;

import com.tngtech.archunit.core.domain.JavaClass;
import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.core.importer.Location;
import com.tngtech.archunit.core.importer.Locations;
import com.tngtech.archunit.junit.LocationProvider;

/**
 * The packages of the production code, and the classes in them: the one place of this module that
 * writes down a package of arknet for a rule or a scan, so a renamed package is one line. The names
 * of the Maven modules are in {@link ReactorModules}.
 *
 * <p>The generic core has a root of its own, {@link #CORE}. As a {@link LocationProvider} this class
 * hands both roots to the rules, as the classpath has them, and beside them the classes of the test
 * support of the core. That module ships an example vocabulary with an ontology index; on the
 * classpath the index would enter every ontology cross-check of this module, so its classes are read
 * from its build directory instead.</p>
 */
public final class ProductionCode implements LocationProvider {

    /** The root of the application and of model analysis. */
    public static final String ARKNET = "de.hauschel.arknet";

    /** The root of the generic core: the modules an application other than arknet can build on. */
    public static final String CORE = "io.kogn.resourceengine";

    public static final String KERNEL = CORE + ".kernel";
    public static final String PERMISSION = CORE + ".permission";
    public static final String PERSISTENCE = CORE + ".persistence";
    public static final String MCP_SUPPORT = CORE + ".mcpsupport";
    public static final String RESOURCE_ACCESS = CORE + ".resource";
    public static final String DATASET_REGISTRY = CORE + ".dataset";

    /** The rendering, a layer of generic resource access an application can leave out (ADR-83). */
    public static final String RENDERING = RESOURCE_ACCESS + ".rendering";
    public static final String RENDERING_PORTS = RENDERING + ".application.port.in";

    /** The storage backends, one package each. */
    public static final String STORAGE_BACKENDS = CORE + ".storebackend";
    public static final String RDF4J_BACKEND = STORAGE_BACKENDS + ".rdf4j";

    /** The resource store starters: the base, and below it the rendering starter and the dataset starter. */
    public static final String STARTERS = CORE + ".starter";
    public static final String RENDERING_STARTER = STARTERS + ".rendering";
    public static final String DATASET_STARTER = STARTERS + ".dataset";

    public static final String COMPOSITION_ROOT = ARKNET + ".mcp";
    public static final String MODEL_ANALYSIS_VOCABULARY = ARKNET + ".modelanalysis";
    public static final String MODEL_EVALUATION = ARKNET + ".analysis";
    public static final String STORE_REPORT = ARKNET + ".report";

    /** Every root the rules analyse. */
    public static final List<String> ROOTS = List.of(ARKNET, CORE);

    @Override
    public Set<Location> get(final Class<?> testClass) {
        final Set<Location> locations = ROOTS.stream()
                .map(Locations::ofPackage)
                .flatMap(Collection::stream)
                .collect(Collectors.toSet());
        locations.add(Location.of(ReactorModules.classesOf(ReactorModules.PERSISTENCE_TEST)));
        return locations;
    }

    /**
     * Every production class the rules see.
     *
     * @return the classes below every root
     */
    public static JavaClasses classes() {
        return Imported.CLASSES;
    }

    /** Imported once, on first use: a scan asks for the classes of one package after the other. */
    private static final class Imported {

        private static final JavaClasses CLASSES = new ClassFileImporter()
                .withImportOption(ImportOption.Predefined.DO_NOT_INCLUDE_TESTS)
                .importLocations(new ProductionCode().get(ProductionCode.class));
    }

    /**
     * The packages directly below {@link #CORE}, as the analysed classes show them: a new one is there
     * without an entry anywhere.
     *
     * @return their names, at least one
     */
    public static Set<String> corePackages() {
        return classesIn(CORE).stream()
                .map(javaClass -> javaClass.getPackageName().substring(CORE.length() + 1))
                .map(below -> CORE + "." + below.split("\\.", 2)[0])
                .collect(Collectors.toCollection(TreeSet::new));
    }

    /**
     * The production classes in a package and below it.
     *
     * @param packageName the package
     * @return its classes, at least one
     * @throws IllegalStateException if there is none, for a scan of no class proves nothing
     */
    public static JavaClasses classesIn(final String packageName) {
        final JavaClasses classes = classes().that(JavaClass.Predicates.resideInAPackage(packageName + ".."));
        if (classes.isEmpty()) {
            throw new IllegalStateException("no production class seen under " + packageName);
        }
        return classes;
    }
}
