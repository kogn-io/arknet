// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package de.hauschel.arknet.architecture;

import static de.hauschel.arknet.architecture.support.OntologyFixtures.parse;
import static org.junit.jupiter.api.Assertions.assertEquals;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.Arrays;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Collectors;

import org.eclipse.rdf4j.model.IRI;
import org.eclipse.rdf4j.model.Model;
import org.eclipse.rdf4j.model.Value;
import org.junit.jupiter.api.Test;

import de.hauschel.arknet.modelanalysis.ArknetVocabulary;

/**
 * Every constant of {@link ArknetVocabulary} names a term {@code arknet-core.ttl} declares, so a
 * renamed core property turns a test red instead of silently dropping the field from every reader
 * that names it through the constant. One direction only: the core ontology declares terms no
 * Java code names (it is the utility vocabulary any module may use), so a term without a constant
 * is no drift.
 */
class CoreVocabularyMatchesOntologyTest {

    private final Model ontology = parse("/arknet-core.ttl", CoreVocabularyMatchesOntologyTest.class);

    @Test
    void everyCoreConstantIsDeclaredByTheOntology() {
        final Set<String> declared = ontology.subjects().stream()
                .filter(IRI.class::isInstance)
                .map(Value::stringValue)
                .collect(Collectors.toSet());
        final Set<String> undeclared = constants().stream()
                .filter(value -> !declared.contains(value))
                .collect(Collectors.toCollection(TreeSet::new));

        assertEquals(Set.of(), undeclared, "ArknetVocabulary names terms that arknet-core.ttl does not declare");
    }

    private static Set<String> constants() {
        return Arrays.stream(ArknetVocabulary.class.getDeclaredFields())
                .filter(field -> Modifier.isPublic(field.getModifiers()) && Modifier.isStatic(field.getModifiers())
                        && field.getType() == String.class)
                // the namespace is the prefix of every term, not a term of its own
                .filter(field -> !"NAMESPACE".equals(field.getName()))
                .map(CoreVocabularyMatchesOntologyTest::read)
                .collect(Collectors.toCollection(TreeSet::new));
    }

    private static String read(final Field field) {
        try {
            return (String) field.get(null);
        } catch (final IllegalAccessException e) {
            throw new IllegalStateException("cannot read " + field, e);
        }
    }
}
