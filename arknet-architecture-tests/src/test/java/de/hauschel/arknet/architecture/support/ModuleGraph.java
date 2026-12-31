// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package de.hauschel.arknet.architecture.support;

import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.stream.Collectors;

import javax.xml.parsers.DocumentBuilderFactory;

import org.w3c.dom.Element;
import org.w3c.dom.Node;

/**
 * The dependencies between the modules of the build, as their POMs declare them.
 *
 * <p>It reads more than Maven resolves where the two differ: an optional dependency, one of scope
 * {@code provided} and one an {@code exclusion} takes out all count. A guard built on it can therefore turn red
 * for no reason, but not stay green without one. A scope or a dependency a parent POM of the build hands down
 * would be missed; {@link #ofTheBuild} refuses both.</p>
 */
public final class ModuleGraph {

    private static final String TEST = "test";

    private final Map<String, List<Dependency>> declared;

    private record Dependency(String artifact, boolean test) {
    }

    private ModuleGraph(final Map<String, List<Dependency>> declared) {
        this.declared = declared;
    }

    /**
     * Reads the POM of every module.
     *
     * @return the graph
     * @throws IllegalStateException if a POM hands a dependency or a scope down to other modules
     */
    public static ModuleGraph ofTheBuild() {
        final Map<String, List<Dependency>> declared = new TreeMap<>();
        ReactorModules.directories().forEach((module, directory) -> {
            final Element project = parse(directory.resolve("pom.xml"));
            final List<Dependency> own = dependenciesIn(project);
            if ("pom".equals(text(project, "packaging")) && !own.isEmpty()) {
                throw new IllegalStateException(module + " hands dependencies down, which this graph does not follow");
            }
            children(project, "dependencyManagement").stream()
                    .flatMap(managed -> dependenciesIn(managed).stream())
                    .filter(managed -> managed.test() && ReactorModules.directories().containsKey(managed.artifact()))
                    .findAny().ifPresent(managed -> {
                        throw new IllegalStateException(module + " manages the scope of " + managed.artifact());
                    });
            declared.put(module, own);
        });
        return new ModuleGraph(declared);
    }

    /**
     * The modules that reach whoever includes a module.
     *
     * @param module the module
     * @return the modules it depends on outside its tests, transitively
     */
    public Set<String> shippedWith(final String module) {
        return reachable(own(module, false));
    }

    /**
     * The modules on the classpath of the tests of a module.
     *
     * @param module the module
     * @return the modules it depends on at any scope, and what each of them brings along
     */
    public Set<String> testedWith(final String module) {
        final List<String> start = new ArrayList<>(own(module, false));
        start.addAll(own(module, true));
        return reachable(start);
    }

    /**
     * What a module itself depends on outside its tests, artifacts from elsewhere included.
     *
     * @param module the module
     * @return the artifact ids
     */
    public Set<String> declaredIn(final String module) {
        return new TreeSet<>(own(module, false));
    }

    private Set<String> reachable(final List<String> start) {
        final Set<String> found = new TreeSet<>();
        final Deque<String> open = new ArrayDeque<>(start);
        while (!open.isEmpty()) {
            final String next = open.pop();
            if (declared.containsKey(next) && found.add(next)) {
                open.addAll(own(next, false));
            }
        }
        return found;
    }

    private List<String> own(final String module, final boolean test) {
        if (!declared.containsKey(module)) {
            throw new IllegalStateException("the build has no module " + module);
        }
        return declared.get(module).stream().filter(dependency -> dependency.test() == test)
                .map(Dependency::artifact).collect(Collectors.toList());
    }

    private static List<Dependency> dependenciesIn(final Element parent) {
        return children(parent, "dependencies").stream()
                .flatMap(list -> children(list, "dependency").stream())
                .map(dependency -> new Dependency(text(dependency, "artifactId"),
                        TEST.equals(text(dependency, "scope"))))
                .toList();
    }

    private static Element parse(final Path pom) {
        try {
            return DocumentBuilderFactory.newDefaultInstance().newDocumentBuilder().parse(pom.toFile())
                    .getDocumentElement();
        } catch (Exception e) {
            throw new IllegalStateException("failed to parse " + pom, e);
        }
    }

    private static List<Element> children(final Element element, final String name) {
        final List<Element> found = new ArrayList<>();
        for (Node node = element.getFirstChild(); node != null; node = node.getNextSibling()) {
            if (node instanceof Element candidate && candidate.getTagName().equals(name)) {
                found.add(candidate);
            }
        }
        return found;
    }

    private static String text(final Element element, final String name) {
        return children(element, name).stream().findFirst().map(child -> child.getTextContent().strip()).orElse("");
    }
}
