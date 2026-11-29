// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package de.hauschel.arknet.mcp.dataset;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.io.InputStream;
import java.io.StringWriter;
import java.io.UncheckedIOException;
import java.nio.file.Path;
import java.time.Clock;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.eclipse.rdf4j.model.Literal;
import org.eclipse.rdf4j.model.Model;
import org.eclipse.rdf4j.model.Statement;
import org.eclipse.rdf4j.model.Value;
import org.eclipse.rdf4j.model.ValueFactory;
import org.eclipse.rdf4j.model.impl.LinkedHashModel;
import org.eclipse.rdf4j.model.impl.SimpleValueFactory;
import org.eclipse.rdf4j.rio.RDFFormat;
import org.eclipse.rdf4j.rio.Rio;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import de.hauschel.arknet.kernel.DisplayLocale;
import de.hauschel.arknet.kernel.ProjectId;
import de.hauschel.arknet.persistence.ArkprjVocabulary;
import de.hauschel.arknet.persistence.ContentGraph;
import de.hauschel.arknet.persistence.SchemaMigration;
import de.hauschel.arknet.persistence.SchemaMigrationReport;
import de.hauschel.arknet.persistence.SchemaMigrationSteps;
import de.hauschel.arknet.persistence.ShaclWriteGate;
import de.hauschel.arknet.persistence.StorageFolderBackup;
import de.hauschel.arknet.persistence.VersionedWriteFunnel;
import de.hauschel.arknet.req.adapter.kogniordf.KognioRdfRequirementRepositoryFactory;
import de.hauschel.arknet.resource.adapter.kogniordf.KognioRdfResourceRepositoryFactory;
import io.kogn.rdf.dataset.hosting.DatasetHandle;
import io.kogn.rdf.dataset.hosting.DatasetId;
import io.kogn.rdf.dataset.hosting.DatasetLifecycle;

/**
 * The language-tag steps {@code 0210} to {@code 0270} on the released v0.12.0 dump with its English
 * texts untagged, as older releases wrote them, in a project whose default language the registry
 * records. A daemon whose migration looked for the default language in the project's own dataset ran
 * those steps blind: every text stayed untagged, reported as "the project has no default language",
 * and the steps were recorded as done. The rerun steps {@code 0281} to {@code 0286} heal such a dataset
 * on the next start; on a dataset that sees all steps in one run they stay silent.
 */
class LanguageTagsRerunAfterBlindRunTest {

    private static final String DUMP = "legacy-layout-v0.12.0.trig";
    private static final DatasetId DATASET = new DatasetId("legacy-v0-12-0");
    private static final DatasetId SYSTEM = new DatasetId(ProjectId.RESERVED_SYSTEM_DATASET);
    /** The subject of the project's self-description in the dump. */
    private static final String PROJECT = "https://w3id.org/arknet/project/4b9f893b-8f34-4a34-8bd9-ee9d5a8e1eae";
    private static final String EN = "en";
    private static final String RERUN_PREFIX = "028";
    private static final String VOCABULARY_RENAMES = "0900-vocabulary-renames";
    private static final String LEFT_UNTAGGED = "left untagged, the project has no default language";
    private static final Pattern TAGGED = Pattern.compile("^(\\d{4})-[a-z-]+: tagged (\\d+) (?:literal|label)\\(s\\) with @en$");
    private static final ValueFactory VALUES = SimpleValueFactory.getInstance();

    @TempDir
    Path storageDir;

    @Test
    void theRerunStepsTagWhatTheBlindRunLeftUntaggedAndAThirdRunHasNothingToDo() {
        // given - the dump with untagged English texts, migrated by every step but the reruns while the
        // migration saw no default language: the form a dataset migrated by the blind daemon has
        loadDumpWithUntaggedEnglishTexts();
        SchemaMigrationReport blind = migrate(stepsWithoutTheReruns());
        long leftUntagged = blind.notes().stream().filter(note -> note.contains(LEFT_UNTAGGED)).count();
        assertThat(blind.outcome()).isEqualTo(SchemaMigrationReport.Outcome.MIGRATED);
        assertThat(leftUntagged).isPositive();
        register(EN);

        // when
        SchemaMigrationReport rerun = migrate(allSteps());

        // then
        assertThat(rerun.outcome()).isEqualTo(SchemaMigrationReport.Outcome.MIGRATED);
        assertThat(rerun.steps()).filteredOn(id -> id.startsWith(RERUN_PREFIX)).hasSize(6);
        assertThat(rerun.steps()).filteredOn(id -> !id.startsWith(RERUN_PREFIX)).containsExactly(VOCABULARY_RENAMES);
        assertThat(rerun.violations()).isEmpty();
        assertThat(rerun.notes()).noneMatch(note -> note.contains(LEFT_UNTAGGED));
        assertThat(taggedCount(rerun.notes())).isEqualTo(leftUntagged);
        assertThat(untaggedEnglishTexts()).isZero();
        assertThat(migrate(allSteps()).outcome()).isEqualTo(SchemaMigrationReport.Outcome.NOT_NEEDED);
    }

    @Test
    void onADatasetThatSeesEveryStepInOneRunTheRerunStepsStaySilent() {
        // given
        loadDumpWithUntaggedEnglishTexts();
        register(EN);

        // when
        SchemaMigrationReport report = migrate(allSteps());

        // then
        assertThat(report.outcome()).isEqualTo(SchemaMigrationReport.Outcome.MIGRATED);
        assertThat(report.violations()).isEmpty();
        assertThat(report.notes()).noneMatch(note -> note.startsWith(RERUN_PREFIX));
        assertThat(report.notes()).noneMatch(note -> note.contains(LEFT_UNTAGGED));
        assertThat(untaggedEnglishTexts()).isZero();
    }

    // --- fixture ------------------------------------------------------------------------------

    private static SchemaMigrationSteps allSteps() {
        return SchemaMigrationSteps.fromClasspath(LanguageTagsRerunAfterBlindRunTest.class.getClassLoader());
    }

    /**
     * The steps of the blind daemon: every step but the reruns and the vocabulary renames, which
     * reached {@code main} only after the reruns did - so the reruns meet the data in the old
     * vocabulary, and step 0900 runs after them in the same start.
     */
    private static SchemaMigrationSteps stepsWithoutTheReruns() {
        SchemaMigrationSteps all = allSteps();
        return SchemaMigrationSteps.of(all.steps().stream().filter(step -> !step.id().startsWith(RERUN_PREFIX))
                .filter(step -> !step.id().equals(VOCABULARY_RENAMES))
                .toList(), all.retired());
    }

    private SchemaMigrationReport migrate(SchemaMigrationSteps steps) {
        DatasetLifecycle raw = KognioRdfRequirementRepositoryFactory.persistentLifecycle(storageDir);
        try {
            ShaclWriteGate gate = KognioRdfResourceRepositoryFactory
                    .gate(new DisplayLocale(Locale.ENGLISH, Locale.ENGLISH));
            return new SchemaMigration(steps,
                    new VersionedWriteFunnel(raw, gate, ContentGraph.GRAPH_IRI,
                            VersionedWriteFunnel.DEFAULT_WRITE_CONFLICT),
                    gate, new StorageFolderBackup(storageDir, "test"), Clock.systemUTC()).migrate(raw, DATASET);
        } finally {
            raw.shutDownAll();
        }
    }

    private static long taggedCount(List<String> notes) {
        return notes.stream().map(TAGGED::matcher).filter(Matcher::matches)
                .mapToLong(matcher -> Long.parseLong(matcher.group(2))).sum();
    }

    /** The legacy graphs and the self-description of the dump, every {@code @en} literal stripped of its tag. */
    private void loadDumpWithUntaggedEnglishTexts() {
        Model loaded = new LinkedHashModel();
        for (Statement statement : parseDump()) {
            if (statement.getContext() == null) {
                continue;
            }
            String graph = statement.getContext().stringValue();
            if (ArkprjVocabulary.IDENTITY_GRAPH.equals(graph)) {
                loaded.add(statement);
            } else if (LegacyLayoutVocabulary.GRAPHS.contains(graph)) {
                loaded.add(statement.getSubject(), statement.getPredicate(), untagged(statement.getObject()),
                        statement.getContext());
            }
        }
        StringBuilder insert = new StringBuilder("INSERT DATA {\n");
        loaded.contexts().forEach(graph -> {
            Model triples = new LinkedHashModel();
            loaded.filter(null, null, null, graph).forEach(statement -> triples.add(statement.getSubject(),
                    statement.getPredicate(), statement.getObject()));
            StringWriter ntriples = new StringWriter();
            Rio.write(triples, ntriples, RDFFormat.NTRIPLES);
            insert.append("GRAPH <").append(graph.stringValue()).append("> {\n").append(ntriples).append("}\n");
        });
        insert.append('}');
        update(DATASET, insert.toString());
    }

    private static Value untagged(Value object) {
        if (object instanceof Literal literal && literal.getLanguage().filter(EN::equals).isPresent()) {
            return VALUES.createLiteral(literal.getLabel());
        }
        return object;
    }

    /** The project's record in the registry of the system dataset, the one place its default language is kept. */
    private void register(String defaultLanguage) {
        update(SYSTEM, "INSERT DATA { GRAPH <" + ArkprjVocabulary.REGISTRY_GRAPH + "> { <" + PROJECT + "> a <"
                + ArkprjVocabulary.PROJECT_TYPE + "> ; <" + ArkprjVocabulary.DEFAULT_LANGUAGE + "> \""
                + defaultLanguage + "\" . } }");
    }

    private void update(DatasetId dataset, String sparql) {
        DatasetLifecycle raw = KognioRdfRequirementRepositoryFactory.persistentLifecycle(storageDir);
        try (DatasetHandle handle = raw.acquire(dataset)) {
            handle.transactor().inTransaction(tx -> {
                tx.update(sparql);
                return null;
            });
        } finally {
            raw.shutDownAll();
        }
    }

    /** Plain string literals in the content graph whose text an {@code @en} literal of the dump carried. */
    private long untaggedEnglishTexts() {
        List<String> english = parseDump().stream().map(Statement::getObject)
                .filter(object -> object instanceof Literal literal
                        && literal.getLanguage().filter(EN::equals).isPresent())
                .map(Value::stringValue).distinct().toList();
        DatasetLifecycle raw = KognioRdfRequirementRepositoryFactory.persistentLifecycle(storageDir);
        try (DatasetHandle handle = raw.acquire(DATASET)) {
            return handle.sparqlQuery().select("SELECT ?o WHERE { GRAPH <" + ContentGraph.GRAPH_IRI
                    + "> { ?s ?p ?o FILTER(isLiteral(?o) && lang(?o) = \"\") } }")
                    .map(row -> row.getValue("o").orElseThrow())
                    .filter(io.kogn.rdf.terms.Literal.class::isInstance)
                    .map(object -> ((io.kogn.rdf.terms.Literal) object).getLexicalForm())
                    .filter(english::contains)
                    .count();
        } finally {
            raw.shutDownAll();
        }
    }

    private static Model parseDump() {
        try (InputStream in = LanguageTagsRerunAfterBlindRunTest.class.getResourceAsStream(DUMP)) {
            assertThat(in).as(DUMP).isNotNull();
            return Rio.parse(in, RDFFormat.TRIG);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
