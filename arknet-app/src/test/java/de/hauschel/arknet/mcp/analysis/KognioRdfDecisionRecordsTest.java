// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package de.hauschel.arknet.mcp.analysis;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.slf4j.LoggerFactory;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import io.kogn.rdf.dataset.hosting.DatasetHandle;
import io.kogn.rdf.dataset.hosting.DatasetId;
import io.kogn.rdf.dataset.hosting.DatasetLifecycle;

import de.hauschel.arknet.analysis.adapter.kogniordf.KognioRdfDecisionRecords;
import de.hauschel.arknet.analysis.domain.DecisionCorpus;
import de.hauschel.arknet.analysis.domain.DecisionRecord;
import de.hauschel.arknet.kernel.DisplayLocale;
import de.hauschel.arknet.kernel.ProjectId;
import de.hauschel.arknet.mcp.DomainLabelPredicates;
import de.hauschel.arknet.persistence.LabelPredicates;
import de.hauschel.arknet.persistence.StoreReader;
import de.hauschel.arknet.resource.adapter.kogniordf.KognioRdfResourceRepositoryFactory;

/**
 * The out-adapter behind {@code adr_check} over a real dataset, asked directly rather than through
 * the rendered text: which peer edges it merges in both directions, and that every record it leaves
 * out is named in the log with its code and reason - the place the tool's skip note points to.
 */
class KognioRdfDecisionRecordsTest {

    private static final ProjectId PROJECT = new ProjectId("decision-records-adapter");
    private static final DisplayLocale LOCALE = new DisplayLocale(Locale.ENGLISH, Locale.ENGLISH);

    private static final String FIXTURE = """
            PREFIX arkarch: <https://w3id.org/arknet/architecture#>
            PREFIX arknet: <https://w3id.org/arknet/core#>
            PREFIX dct: <http://purl.org/dc/terms/>
            PREFIX id: <https://w3id.org/arknet/id/>
            INSERT DATA { GRAPH <https://w3id.org/arknet/model/content> {
              id:dr-1 a arkarch:ADR ; dct:identifier "ADR-1" ; arkarch:status arkarch:Accepted ;
                arknet:name "One"@en ; arkarch:context "c"@en ; arkarch:decision "d"@en ;
                arkarch:relatedTo id:dr-2 .
              id:dr-2 a arkarch:ADR ; dct:identifier "ADR-2" ; arkarch:status arkarch:Accepted ;
                arknet:name "Two"@en ; arkarch:context "Follows ADR-1"@en ; arkarch:decision "d"@en .
              id:dr-3 a arkarch:ADR ; dct:identifier "ADR-3" ; arkarch:status arkarch:Superseded ;
                arkarch:supersededBy id:dr-4 ;
                arknet:name "Three"@en ; arkarch:context "c"@en ; arkarch:decision "d"@en .
              id:dr-4 a arkarch:ADR ; dct:identifier "ADR-4" ; arkarch:status arkarch:Accepted ;
                arknet:name "Four"@en ; arkarch:context "Replaces ADR-3"@en ; arkarch:decision "d"@en .
              id:dr-5 a arkarch:ADR ; dct:identifier "ADR-5" ; arkarch:status arkarch:Unknown ;
                arknet:name "Five"@en ; arkarch:context "c"@en ; arkarch:decision "d"@en .
              id:dr-6 a arkarch:ADR ; dct:identifier "ADR-6" ; arkarch:status arkarch:Accepted ;
                arknet:name "Six"@en ; arkarch:context "c"@en ; arkarch:decision "d"@en ;
                arkarch:consequence id:dr-6-c1 , id:dr-6-c3 .
              id:dr-6-c1 arknet:position 1 ; arkarch:consequenceType arkarch:Positive ; arkarch:statement "a"@en .
              id:dr-6-c3 arknet:position 3 ; arkarch:consequenceType arkarch:Positive ; arkarch:statement "b"@en .
              id:dr-7 a arkarch:ADR ; dct:identifier "ADR-7" ; arkarch:status arkarch:Accepted ;
                arknet:name "Seven"@de ; arkarch:context "c"@de .
            } }
            """;

    @TempDir
    Path storageDir;

    private DatasetLifecycle lifecycle;
    private ListAppender<ILoggingEvent> logs;

    @BeforeEach
    void setUp() {
        lifecycle = KognioRdfResourceRepositoryFactory.persistentLifecycle(storageDir);
        try (DatasetHandle handle = lifecycle.acquire(new DatasetId(PROJECT.value()))) {
            handle.transactor().inTransaction(tx -> {
                tx.update(FIXTURE);
                return null;
            });
        }
        logs = new ListAppender<>();
        logs.start();
        logger().addAppender(logs);
    }

    @AfterEach
    void tearDown() {
        logger().detachAppender(logs);
        lifecycle.shutDown(new DatasetId(PROJECT.value()));
    }

    @Test
    void mergesARelatedToEdgeWrittenOnOneSideIntoBothRecords() {
        Map<String, DecisionRecord> records = read();

        assertThat(records.get("ADR-1").linkedDecisions()).containsExactly("ADR-2");
        assertThat(records.get("ADR-2").linkedDecisions()).containsExactly("ADR-1");
    }

    @Test
    void mergesASupersessionBetweenTwoReadableRecordsIntoBoth() {
        Map<String, DecisionRecord> records = read();

        assertThat(records.get("ADR-3").linkedDecisions()).containsExactly("ADR-4");
        assertThat(records.get("ADR-4").linkedDecisions()).containsExactly("ADR-3");
    }

    @Test
    void countsTheUnreadableRecordsAsSkipped() {
        DecisionCorpus corpus = new KognioRdfDecisionRecords(new StoreReader(lifecycle,
                    LabelPredicates.generic().with(DomainLabelPredicates.iris()))).read(PROJECT, LOCALE);

        assertThat(corpus.records()).extracting(DecisionRecord::code)
                .containsExactlyInAnyOrder("ADR-1", "ADR-2", "ADR-3", "ADR-4");
        assertThat(corpus.skippedCount()).isEqualTo(3);
    }

    @Test
    void namesEverySkippedRecordWithItsCodeAndReasonInTheLog() {
        read();

        List<String> warnings = logs.list.stream()
                .filter(event -> event.getLevel() == Level.WARN)
                .map(ILoggingEvent::getFormattedMessage)
                .toList();
        assertThat(warnings).hasSize(3);
        assertThat(warnings).anySatisfy(message -> assertThat(message).contains("ADR-5").contains("status"));
        assertThat(warnings).anySatisfy(message -> assertThat(message).contains("ADR-6").contains("position"));
        assertThat(warnings).anySatisfy(message -> assertThat(message).contains("ADR-7").contains("decision"));
        assertThat(warnings).allSatisfy(message -> assertThat(message).contains("skipping this decision"));
    }

    private Map<String, DecisionRecord> read() {
        return new KognioRdfDecisionRecords(new StoreReader(lifecycle,
                    LabelPredicates.generic().with(DomainLabelPredicates.iris()))).read(PROJECT, LOCALE).records().stream()
                .collect(Collectors.toMap(DecisionRecord::code, Function.identity()));
    }

    private static ch.qos.logback.classic.Logger logger() {
        return (ch.qos.logback.classic.Logger) LoggerFactory.getLogger(KognioRdfDecisionRecords.class);
    }
}
