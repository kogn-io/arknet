// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package de.hauschel.arknet.architecture;

import static com.tngtech.archunit.core.domain.JavaClass.Predicates.resideInAPackage;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.function.Predicate;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import org.junit.jupiter.api.Named;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.FieldSource;
import org.junit.jupiter.params.provider.MethodSource;

import com.tngtech.archunit.core.domain.Dependency;
import com.tngtech.archunit.core.domain.JavaClass;
import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;

import de.hauschel.arknet.architecture.support.ProductionCode;
import de.hauschel.arknet.architecture.support.ReactorModules;

/**
 * Every package and every fully qualified class name in the description of a rule of
 * {@link DependencyRulesTest} is there. ArchUnit fails a rule whose {@code that()} clause matches no
 * class, but it does not look at the rest: a renamed package in
 * {@code should().dependOnClassesThat()}, in an exception or as one of several in a list matches
 * nothing any more, and the rule stays green while it guards nothing.
 *
 * <p>The names are read off the description of the rule, where ArchUnit puts a package pattern and a
 * fully qualified class name in quotes. A new rule in a field is covered without an entry here as far as
 * its description quotes such names. Four things stay unseen, and are up to whoever writes the rule:</p>
 * <ul>
 *   <li>a predicate or condition of one's own that does not quote its names; those in
 *       {@link DependencyRulesTest} do;</li>
 *   <li>the method of {@code callMethod}, which ArchUnit does not quote; the one of rule 19 has a test
 *       of its own;</li>
 *   <li>a simple name, as in {@code haveSimpleName}: it has no dot and is not told from any other quoted
 *       word;</li>
 *   <li>a pattern with a wildcard or an alternative inside, as {@code "..adapter.*.internal.."},
 *       {@code "..(domain|application).."} or the regular expression of {@code haveNameMatching}: it is no
 *       plain name, so it is not read as one.</li>
 * </ul>
 *
 * <p>A name of arknet must match an analysed production class. A name of a library is matched against
 * what the production classes depend on as well.</p>
 */
class DependencyRulesNameRealCodeTest {

    /**
     * A name in quotes: dotted, without a space, so that an apostrophe in a reason is none, and without a
     * wildcard.
     */
    private static final Pattern QUOTED_NAME = Pattern.compile("'([\\w$]*\\.[\\w.$]*)'");

    private static final String SUBPACKAGES = "..";

    private static final JavaClasses CLASSES = ProductionCode.classes();

    private static final Set<JavaClass> DEPENDED_ON = CLASSES.stream()
            .flatMap(javaClass -> javaClass.getDirectDependenciesFromSelf().stream())
            .map(Dependency::getTargetClass)
            .collect(Collectors.toSet());

    @ParameterizedTest
    @MethodSource("rules")
    void everyPackageAndClassARuleNamesMatchesAClass(final ArchRule rule) {
        final Set<String> names = QUOTED_NAME.matcher(rule.getDescription()).results()
                .map(quoted -> quoted.group(1))
                .collect(Collectors.toCollection(TreeSet::new));
        assertFalse(names.isEmpty(), "no quoted package or class found in: " + rule.getDescription());

        final List<String> dead = names.stream().filter(name -> !matchesAClass(name)).toList();
        assertTrue(dead.isEmpty(), "matches no class, so the rule guards nothing there: " + dead);
    }

    /** A rule written as a method has no description to read, so its names would go unchecked. */
    @Test
    void everyRuleIsAFieldNotAMethod() {
        final List<String> ruleMethods = Arrays.stream(DependencyRulesTest.class.getDeclaredMethods())
                .filter(method -> method.isAnnotationPresent(ArchTest.class))
                .map(Method::getName)
                .toList();
        assertTrue(ruleMethods.isEmpty(), "write these rules as fields, their names are not checked: " + ruleMethods);
    }

    /** Rule 19 forbids a call; ArchUnit does not say when the called method does not exist. */
    @Test
    void theMethodRule19ForbidsExists() {
        assertTrue(CLASSES.contain(DependencyRulesTest.STORE_RESOURCE)
                        && CLASSES.get(DependencyRulesTest.STORE_RESOURCE).tryGetMethod(
                                DependencyRulesTest.LABEL_METHOD, DependencyRulesTest.DISPLAY_LOCALE).isPresent(),
                "no method " + DependencyRulesTest.STORE_RESOURCE + "#" + DependencyRulesTest.LABEL_METHOD
                        + "(" + DependencyRulesTest.DISPLAY_LOCALE + ")");
    }

    @ParameterizedTest
    @FieldSource("de.hauschel.arknet.architecture.support.ProductionCode#ROOTS")
    void everyRootHoldsAProductionClass(final String root) {
        assertTrue(CLASSES.stream().anyMatch(resideInAPackage(root + SUBPACKAGES)), "no class under " + root);
    }

    /**
     * A module outside every root, or one missing from the test classpath of this module, would be
     * invisible to every rule that names no package of it. One module is missing on purpose: the test
     * support of the core ships an example vocabulary with an index, which would enter every ontology
     * cross-check of this module.
     */
    @Test
    void theRulesSeeEveryProductionPackageOfTheBuildButThoseOfTheTestSupport() {
        final Map<Path, Set<String>> unseen = new TreeMap<>(ReactorModules.productionPackages());
        assertFalse(unseen.isEmpty(), "no production source found in the build");
        final Set<String> seen = CLASSES.stream().map(JavaClass::getPackageName).collect(Collectors.toSet());
        unseen.values().forEach(packages -> packages.removeAll(seen));
        unseen.values().removeIf(Set::isEmpty);

        assertEquals(Set.of(ReactorModules.directoryOf(ReactorModules.PERSISTENCE_TEST)), unseen.keySet(),
                "modules with a package no rule sees: " + unseen);
    }

    private static boolean matchesAClass(final String name) {
        final Predicate<JavaClass> named = name.contains(SUBPACKAGES)
                ? resideInAPackage(name)
                : javaClass -> javaClass.getName().equals(name) || javaClass.getPackageName().equals(name);
        if (CLASSES.stream().anyMatch(named)) {
            return true;
        }
        final boolean ofArknet = name.startsWith(SUBPACKAGES)
                || ProductionCode.ROOTS.stream().anyMatch(root -> name.startsWith(root + "."));
        return !ofArknet && DEPENDED_ON.stream().anyMatch(named);
    }

    private static Stream<Named<ArchRule>> rules() {
        return Arrays.stream(DependencyRulesTest.class.getDeclaredFields())
                .filter(field -> field.isAnnotationPresent(ArchTest.class))
                .map(field -> Named.of(field.getName(), ruleIn(field)));
    }

    private static ArchRule ruleIn(final Field field) {
        try {
            return (ArchRule) field.get(null);
        } catch (IllegalAccessException e) {
            throw new IllegalStateException("cannot read the rule " + field.getName(), e);
        }
    }
}
