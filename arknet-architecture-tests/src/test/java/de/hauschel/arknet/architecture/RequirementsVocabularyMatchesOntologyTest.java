// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package de.hauschel.arknet.architecture;

import static de.hauschel.arknet.architecture.support.OntologyFixtures.parse;
import static org.junit.jupiter.api.Assertions.assertEquals;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.Arrays;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.stream.Collectors;

import org.eclipse.rdf4j.model.IRI;
import org.eclipse.rdf4j.model.Model;
import org.eclipse.rdf4j.model.Statement;
import org.eclipse.rdf4j.model.Value;
import org.junit.jupiter.api.Test;

import de.hauschel.arknet.persistence.ArkreqVocabulary;

/**
 * Holds {@link ArkreqVocabulary} against the shipped requirements ontology in both directions, the
 * seam {@code ArchitectureVocabularyMatchesOntologyTest} guards for its module.
 *
 * <p>{@link ArkreqVocabulary} is deliberately narrow (its Javadoc: only what a read path or a check
 * traverses), so the two directions are not symmetric and the asymmetry is written down, not
 * smoothed over. Every {@code arkreq:} constant must be declared by {@code arknet-requirements.ttl}
 * (a rename on either side turns this red); every constant from a foreign namespace
 * ({@code skos:}, {@code oslc_rm:}) must be named by the ontology or by
 * {@code requirements-shapes.ttl}, except the three glossary relations in {@link #FOREIGN_WITHOUT_MENTION}. Every {@code arkreq:} term the ontology declares and no constant
 * names is listed in {@link #DECLARED_WITHOUT_CONSTANT} with the reason; the list is compared for
 * equality, so a new ontology term or a new constant forces a decision here.</p>
 *
 * <p>The constants are enumerated by reflection on purpose: a hand-kept list would be the forgotten
 * line this test exists to catch, and the class is a closed holder of {@code public static final
 * String} constants.</p>
 */
class RequirementsVocabularyMatchesOntologyTest {

    private static final String ARKREQ_NAMESPACE = "https://w3id.org/arknet/requirements#";

    /**
     * {@code arkreq:} terms the ontology declares and {@link ArkreqVocabulary} does not name, with the
     * reason each one is left out. Reasons group by cause; no entry is an oversight.
     */
    private static final Map<String, String> DECLARED_WITHOUT_CONSTANT = declaredWithoutConstant();

    /**
     * Foreign constants no requirements file mentions: the glossary's own SKOS relations, which the
     * traceability read path follows from a glossary term and which the glossary ontology and shapes
     * (not the requirements ones) carry.
     */
    private static final Set<String> FOREIGN_WITHOUT_MENTION = Set.of(
            "http://www.w3.org/2004/02/skos/core#broader",
            "http://www.w3.org/2004/02/skos/core#related",
            "http://www.w3.org/2004/02/skos/core#definition");

    private final Model ontology =
            parse("/arknet-requirements.ttl", RequirementsVocabularyMatchesOntologyTest.class);
    private final Model shapes =
            parse("/requirements-shapes.ttl", RequirementsVocabularyMatchesOntologyTest.class);

    @Test
    void everyArkreqConstantIsDeclaredByTheOntology() {
        Set<String> declared = declaredArkreqTerms();
        Set<String> undeclared = constants().stream()
                .filter(value -> value.startsWith(ARKREQ_NAMESPACE))
                .filter(value -> !declared.contains(value))
                .collect(Collectors.toCollection(TreeSet::new));

        assertEquals(Set.of(), undeclared,
                "ArkreqVocabulary names arkreq: terms that arknet-requirements.ttl does not declare");
    }

    @Test
    void theForeignConstantsNamedByNeitherOntologyNorShapesAreExactlyTheListedOnes() {
        Set<String> named = namedIris(ontology);
        named.addAll(namedIris(shapes));
        Set<String> unnamed = constants().stream()
                .filter(value -> !value.startsWith(ARKREQ_NAMESPACE))
                .filter(value -> !named.contains(value))
                .collect(Collectors.toCollection(TreeSet::new));

        assertEquals(FOREIGN_WITHOUT_MENTION, unnamed,
                "ArkreqVocabulary names foreign terms that neither arknet-requirements.ttl nor "
                        + "requirements-shapes.ttl mention, beyond FOREIGN_WITHOUT_MENTION");
    }

    @Test
    void theArkreqTermsWithoutAConstantAreExactlyTheListedOnes() {
        Set<String> constants = Set.copyOf(constants());
        Set<String> withoutConstant = declaredArkreqTerms().stream()
                .filter(term -> !constants.contains(term))
                .collect(Collectors.toCollection(TreeSet::new));

        assertEquals(new TreeSet<>(DECLARED_WITHOUT_CONSTANT.keySet()), withoutConstant,
                "arknet-requirements.ttl declares arkreq: terms ArkreqVocabulary does not name that are not "
                        + "in DECLARED_WITHOUT_CONSTANT (add a constant or list the term with a reason), "
                        + "or the list names a term that now has a constant or no declaration");
    }

    private Set<String> declaredArkreqTerms() {
        return ontology.subjects().stream()
                .filter(IRI.class::isInstance)
                .map(Value::stringValue)
                .filter(value -> value.startsWith(ARKREQ_NAMESPACE) && value.length() > ARKREQ_NAMESPACE.length())
                .collect(Collectors.toCollection(TreeSet::new));
    }

    private static Set<String> namedIris(final Model model) {
        Set<String> named = new TreeSet<>();
        for (Statement statement : model) {
            named.add(statement.getSubject().stringValue());
            named.add(statement.getPredicate().stringValue());
            named.add(statement.getObject().stringValue());
        }
        return named;
    }

    private static Set<String> constants() {
        return Arrays.stream(ArkreqVocabulary.class.getDeclaredFields())
                .filter(field -> Modifier.isPublic(field.getModifiers()) && Modifier.isStatic(field.getModifiers())
                        && field.getType() == String.class)
                .map(RequirementsVocabularyMatchesOntologyTest::read)
                .collect(Collectors.toCollection(TreeSet::new));
    }

    private static String read(final Field field) {
        try {
            return (String) field.get(null);
        } catch (IllegalAccessException e) {
            throw new IllegalStateException("cannot read " + field, e);
        }
    }

    private static Map<String, String> declaredWithoutConstant() {
        Map<String, String> terms = new TreeMap<>();
        String owned = "written and read by the requirements context only; no other module names it";
        String individual = "status/priority value individual; no ArkreqVocabulary constant, the generic store "
                + "read path (StoreResource) does not name individuals";
        String statusProperty = "known open duplicate: StoreResource in arknet-persistence-support keeps its own "
                + "private copy of this IRI, so a rename would not turn that read path red";
        String unused = "declared only: no Java code writes or reads it";
        String planning = "milestone/release planning term; no Java code writes or reads it";
        for (String term : new String[] {"rationale", "qualityCategory"}) {
            terms.put(ARKREQ_NAMESPACE + term, owned);
        }
        for (String term : new String[] {"stepLabel", "stepOutcome"}) {
            terms.put(ARKREQ_NAMESPACE + term, unused);
        }
        for (String term : new String[] {"status", "priority"}) {
            terms.put(ARKREQ_NAMESPACE + term, statusProperty);
        }
        for (String term : new String[] {"Priority", "MustHave", "ShouldHave", "CouldHave", "WontHave",
                "RequirementStatus", "Proposed", "Accepted", "Implemented", "Verified", "Rejected",
                "Deprecated"}) {
            terms.put(ARKREQ_NAMESPACE + term, individual);
        }
        for (String term : new String[] {"Milestone", "milestoneTitle", "dueDate", "MilestoneState",
                "Open", "Closed", "milestoneState", "Release", "releaseVersion", "releaseDate", "plannedFor",
                "deliveredIn"}) {
            terms.put(ARKREQ_NAMESPACE + term, planning);
        }
        terms.put(ARKREQ_NAMESPACE + "realizedBy",
                "edge no read path traverses or tests (the traversal uses arkreq:stepRealises)");
        return terms;
    }
}
