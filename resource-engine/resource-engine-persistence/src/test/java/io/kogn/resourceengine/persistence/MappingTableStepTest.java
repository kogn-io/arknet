// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package io.kogn.resourceengine.persistence;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import org.junit.jupiter.api.Test;

import io.kogn.rdf.dataset.DatasetTx;
import io.kogn.rdf.terms.Graph;
import io.kogn.rdf.terms.IRI;
import io.kogn.rdf.terms.RDF;
import io.kogn.rdf.terms.RDFTerm;
import io.kogn.rdf.terms.SimpleRdf;
import io.kogn.rdf.terms.Triple;
import io.kogn.rdf.terms.vocab.VocabRdf;

/**
 * The table step as a transformation: a graph in the old vocabulary in, the graph in the new one and
 * the report lines out. The table is a two-part fixture from the test resources, read as the index
 * line of a daemon reads it; the IRIs are spelled out here, as a step spells out what it renames.
 */
class MappingTableStepTest {

    private static final String ID = "0900-fixture-vocabulary-renames";
    private static final List<String> PARTS = List.of("migration-fixture/renames-part-old.tsv",
            "migration-fixture/renames-part-merge.tsv");
    private static final String OLD = "https://example.org/fixture-old#";
    private static final String NEW = "https://example.org/fixture#";
    private static final String SHARED_POSITION = "https://example.org/shared#position";
    private static final String DATA = "https://example.org/data/";

    private final RDF rdf = new SimpleRdf();
    private final List<String> notes = new ArrayList<>();

    @Test
    void thePartsAreReadAsOneTableWithTheClassesThatKeepTheOldValue() {
        MappingTableStep step = step();

        assertThat(step.renames()).containsExactlyInAnyOrderEntriesOf(Map.of(
                OLD + "Thing", NEW + "Thing",
                OLD + "Step", NEW + "Step",
                OLD + "thingTitle", NEW + "title",
                OLD + "position", SHARED_POSITION));
        assertThat(step.oldWins()).isEqualTo(Map.of(OLD + "position", Set.of(OLD + "Step")));
    }

    @Test
    void aMissingPartFailsInsteadOfLeavingItsRenamesOut() {
        ClassLoader loader = getClass().getClassLoader();

        assertThatThrownBy(() -> MappingTableStep.read(ID, loader,
                List.of(PARTS.get(0), "migration-fixture/no-such-part.tsv")))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("no-such-part.tsv");
    }

    @Test
    void anOldIriRenamedInTwoPartsIsRejected() {
        ClassLoader loader = getClass().getClassLoader();

        assertThatThrownBy(() -> MappingTableStep.read(ID, loader, List.of(PARTS.get(0), PARTS.get(0))))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("renamed twice");
    }

    @Test
    void aClassListForAPropertyTheTableDoesNotRenameIsRejected() {
        assertThatThrownBy(() -> new MappingTableStep(ID, Map.of(OLD + "p", NEW + "p"),
                Map.of(OLD + "q", Set.of(OLD + "Step"))))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void everyTripleMovesToTheNewVocabularyAndNoOldIriIsLeft() {
        // given
        Graph content = rdf.createGraph();
        IRI thing = data("thing");
        content.add(thing, VocabRdf.TYPE, iri(OLD + "Thing"));
        content.add(thing, iri(OLD + "thingTitle"), rdf.createLiteral("Title", "en"));
        content.add(thing, iri(OLD + "position"), rdf.createLiteral("1"));

        // when
        step().apply(work(content));

        // then
        assertThat(lines(content)).containsExactlyInAnyOrder(
                line(thing, VocabRdf.TYPE, iri(NEW + "Thing")),
                line(thing, iri(NEW + "title"), rdf.createLiteral("Title", "en")),
                line(thing, iri(SHARED_POSITION), rdf.createLiteral("1")));
        assertThat(oldIris(content)).isEmpty();
        assertThat(notes).isEmpty();
    }

    @Test
    void aSecondRunChangesNothing() {
        // given
        Graph content = rdf.createGraph();
        IRI thing = data("thing");
        content.add(thing, VocabRdf.TYPE, iri(OLD + "Thing"));
        content.add(thing, iri(OLD + "thingTitle"), rdf.createLiteral("Title", "en"));
        step().apply(work(content));
        Set<String> migrated = lines(content);

        // when
        step().apply(work(content));

        // then
        assertThat(lines(content)).isEqualTo(migrated);
    }

    @Test
    void equalValuesUnderTheOldAndTheNewPropertyCollapseIntoOne() {
        // given
        Graph content = rdf.createGraph();
        IRI option = data("adr#option-1");
        content.add(option, iri(OLD + "position"), rdf.createLiteral("2"));
        content.add(option, iri(SHARED_POSITION), rdf.createLiteral("2"));

        // when
        step().apply(work(content));

        // then
        assertThat(lines(content)).containsExactly(line(option, iri(SHARED_POSITION), rdf.createLiteral("2")));
        assertThat(notes).isEmpty();
    }

    @Test
    void differingValuesKeepTheNewPropertysValueOnAClassTheLineDoesNotName() {
        // given - an option has carried the shared property all along
        Graph content = rdf.createGraph();
        IRI option = data("adr#option-1");
        content.add(option, iri(OLD + "position"), rdf.createLiteral("3"));
        content.add(option, iri(SHARED_POSITION), rdf.createLiteral("1"));

        // when
        step().apply(work(content));

        // then
        assertThat(lines(content)).containsExactly(line(option, iri(SHARED_POSITION), rdf.createLiteral("1")));
        assertThat(notes).singleElement().asString()
                .contains(option.ntriplesString(), "kept " + rdf.createLiteral("1").ntriplesString(),
                        "from <" + SHARED_POSITION + ">", "dropped " + rdf.createLiteral("3").ntriplesString());
    }

    @Test
    void differingValuesKeepTheOldPropertysValueOnAClassTheLineNames() {
        // given - a step has carried the old property all along
        Graph content = rdf.createGraph();
        IRI stepNode = data("uc#step-1");
        content.add(stepNode, VocabRdf.TYPE, iri(OLD + "Step"));
        content.add(stepNode, iri(OLD + "position"), rdf.createLiteral("1"));
        content.add(stepNode, iri(SHARED_POSITION), rdf.createLiteral("4"));

        // when
        step().apply(work(content));

        // then
        assertThat(lines(content)).containsExactlyInAnyOrder(
                line(stepNode, VocabRdf.TYPE, iri(NEW + "Step")),
                line(stepNode, iri(SHARED_POSITION), rdf.createLiteral("1")));
        assertThat(oldIris(content)).isEmpty();
        assertThat(notes).first().asString()
                .contains("kept " + rdf.createLiteral("1").ntriplesString(), "from <" + OLD + "position>",
                        "dropped " + rdf.createLiteral("4").ntriplesString());
    }

    @Test
    void aClassTheLineNamesMatchesInItsRenamedFormToo() {
        // given - the step's type is already in the new vocabulary
        Graph content = rdf.createGraph();
        IRI stepNode = data("uc#step-1");
        content.add(stepNode, VocabRdf.TYPE, iri(NEW + "Step"));
        content.add(stepNode, iri(OLD + "position"), rdf.createLiteral("1"));
        content.add(stepNode, iri(SHARED_POSITION), rdf.createLiteral("4"));

        // when
        step().apply(work(content));

        // then
        assertThat(content.stream(stepNode, iri(SHARED_POSITION), null).map(Triple::getObject).toList())
                .containsExactly(rdf.createLiteral("1"));
    }

    private MappingTableStep step() {
        return MappingTableStep.read(ID, getClass().getClassLoader(), PARTS);
    }

    private IRI iri(String value) {
        return rdf.createIRI(value);
    }

    private IRI data(String path) {
        return rdf.createIRI(DATA + path);
    }

    private static String line(IRI subject, IRI predicate, RDFTerm object) {
        return subject.ntriplesString() + " " + predicate.ntriplesString() + " " + object.ntriplesString();
    }

    private static Set<String> lines(Graph content) {
        return content.stream()
                .map(triple -> triple.getSubject().ntriplesString() + " " + triple.getPredicate().ntriplesString()
                        + " " + triple.getObject().ntriplesString())
                .collect(java.util.stream.Collectors.toSet());
    }

    private static List<Triple> oldIris(Graph content) {
        return content.stream()
                .filter(triple -> triple.getPredicate().getIRIString().startsWith(OLD)
                        || triple.getObject() instanceof IRI object && object.getIRIString().startsWith(OLD))
                .toList();
    }

    private SchemaMigrationStep.Work work(Graph content) {
        return new SchemaMigrationStep.Work() {
            @Override
            public Graph content() {
                return content;
            }

            @Override
            public DatasetTx tx() {
                throw new UnsupportedOperationException();
            }

            @Override
            public Optional<String> defaultLanguage() {
                return Optional.empty();
            }

            @Override
            public void note(String line) {
                notes.add(line);
            }
        };
    }
}
