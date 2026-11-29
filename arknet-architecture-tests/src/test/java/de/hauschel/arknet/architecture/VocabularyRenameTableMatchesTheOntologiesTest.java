// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package de.hauschel.arknet.architecture;

import static de.hauschel.arknet.architecture.support.OntologyFixtures.parse;
import static de.hauschel.arknet.architecture.support.OntologyFixtures.shippedOntologyResources;
import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.HashSet;
import java.util.Set;
import java.util.TreeSet;

import org.eclipse.rdf4j.model.IRI;
import org.eclipse.rdf4j.model.Model;
import org.eclipse.rdf4j.model.Statement;
import org.junit.jupiter.api.Test;

import de.hauschel.arknet.persistence.MappingTableStep;
import de.hauschel.arknet.persistence.SchemaMigrationSteps;

/**
 * The table of step {@value #STEP} (#745) against the live ontologies and shapes every ontology
 * module ships: the step renames away exactly what no live file names any more, onto IRIs a live
 * file names. A table row left behind by the rename, or a rename the table misses, fails here
 * before a store meets it.
 */
class VocabularyRenameTableMatchesTheOntologiesTest {

    private static final String STEP = "0900-vocabulary-renames";

    @Test
    void noIriIsRenamedAwayAndRenamedToInTheTable() {
        MappingTableStep table = table();

        Set<String> both = new TreeSet<>(table.renames().keySet());
        both.retainAll(table.renames().values());

        assertEquals(Set.of(), both, "IRIs the table both renames away and renames onto");
    }

    @Test
    void everyNewIriAndEveryClassKeepingTheOldValueIsNamedByALiveFile() {
        MappingTableStep table = table();
        Set<String> named = namedByLiveFiles();

        Set<String> required = new TreeSet<>(table.renames().values());
        table.oldWins().values().forEach(required::addAll);
        required.removeAll(named);

        assertEquals(Set.of(), required, "IRIs the table renames onto that no live ontology or shape names");
    }

    @Test
    void noOldIriIsNamedByALiveFile() {
        Set<String> left = new TreeSet<>(table().renames().keySet());
        left.retainAll(namedByLiveFiles());

        assertEquals(Set.of(), left, "IRIs the table renames away that a live ontology or shape still names");
    }

    private static MappingTableStep table() {
        return (MappingTableStep) SchemaMigrationSteps.fromClasspath(
                        VocabularyRenameTableMatchesTheOntologiesTest.class.getClassLoader())
                .steps().stream()
                .filter(step -> step.id().equals(STEP))
                .findFirst()
                .orElseThrow(() -> new AssertionError("step " + STEP + " is not on the classpath"));
    }

    private static Set<String> namedByLiveFiles() {
        Set<String> named = new HashSet<>();
        for (String resource : shippedOntologyResources()) {
            Model model = parse(resource, VocabularyRenameTableMatchesTheOntologiesTest.class);
            for (Statement statement : model) {
                if (statement.getSubject() instanceof IRI subject) {
                    named.add(subject.stringValue());
                }
                named.add(statement.getPredicate().stringValue());
                if (statement.getObject() instanceof IRI object) {
                    named.add(object.stringValue());
                }
            }
        }
        return named;
    }
}
