// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package de.hauschel.arknet.mcp.rendered;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.MatchResult;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import java.util.stream.Stream;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import io.kogn.rdf.dataset.hosting.DatasetHandle;
import io.kogn.rdf.dataset.hosting.DatasetId;
import io.kogn.rdf.dataset.hosting.DatasetLifecycle;
import io.kogn.resourceengine.dataset.application.DatasetService;
import io.kogn.resourceengine.dataset.domain.Anchor;
import io.kogn.resourceengine.dataset.domain.AnchorType;
import io.kogn.resourceengine.kernel.DatasetKey;
import io.modelcontextprotocol.client.McpClient;
import io.modelcontextprotocol.client.McpSyncClient;
import io.modelcontextprotocol.client.transport.HttpClientStreamableHttpTransport;
import io.modelcontextprotocol.spec.McpSchema.CallToolRequest;
import io.modelcontextprotocol.spec.McpSchema.CallToolResult;
import io.modelcontextprotocol.spec.McpSchema.Implementation;
import io.modelcontextprotocol.spec.McpSchema.TextContent;

/**
 * The complete answers of {@code resource_get}, {@code resource_list}, {@code resource_history} and
 * {@code text_search} and both report pages over fixed datasets, compared with the checked-in ones
 * (kogn-io/arknet#935). It asks the running daemon like a client does and names no type of the code behind
 * the answers, so that code can move while this test stays as it is.
 *
 * <p>The expected answers say what the daemon does, not what it should do. A wanted change of an answer is written with
 * {@code -Darknet.rendered-output.write=true} and read in the diff. {@code -Darknet.rendered-output.runs=n}
 * writes and reads every dataset n times in one run, to see whether its answers depend on chance.</p>
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class RenderedOutputStaysTheSameTest {

    private static final String RESOURCES = "/rendered-output/";

    private static final String PREFIXES = """
            @prefix id: <https://w3id.org/arknet/id/> .
            @prefix xsd: <http://www.w3.org/2001/XMLSchema#> .
            """;

    /** A line that starts a document: a title and, behind the last " by ", the code of the actor. */
    private static final Pattern DOCUMENT = Pattern.compile("(?m)^#### (.*?)(?: by (ACTOR-\\d+))?$");

    private static final String ID = "https://w3id.org/arknet/id/";

    private static final String GET = "resource_get";
    private static final String LIST = "resource_list";
    private static final String HISTORY = "resource_history";
    private static final String SEARCH = "text_search";
    private static final String ERRORS = "errors";

    private static final String RUNS = "de.hauschel.arknet.mcp.rendered.RenderedOutputStaysTheSameTest#runs";

    /** More than one answer of {@code resource_list} and of {@code text_search} shows. */
    private static final int MANY = 205;

    @TempDir
    static Path storage;

    @TempDir
    static Path directories;

    @LocalServerPort
    int port;

    @Autowired
    DatasetService datasets;

    @Autowired
    DatasetLifecycle stores;

    private final HttpClient http = HttpClient.newHttpClient();

    private McpSyncClient client;

    @DynamicPropertySource
    static void settings(final DynamicPropertyRegistry registry) {
        registry.add("arknet.rdf.storage", () -> storage.toString());
        registry.add("arknet.export.dir", () -> directories.resolve("export").toString());
        registry.add("arknet.report.dir", () -> directories.resolve("report").toString());
        // stands at the end of every error, so it must not be the version of the build
        registry.add("arknet.version", () -> "under-test");
    }

    @BeforeEach
    void connect() {
        client = McpClient.sync(HttpClientStreamableHttpTransport.builder("http://127.0.0.1:" + port)
                        .endpoint("/mcp").build())
                .clientInfo(new Implementation("comparison-client", "1.0"))
                .requestTimeout(Duration.ofSeconds(30))
                .build();
        client.initialize();
    }

    @AfterEach
    void disconnect() {
        client.close();
    }

    /** How often every dataset is written, read and compared. */
    static IntStream runs() {
        return IntStream.rangeClosed(1, Integer.getInteger("arknet.rendered-output.runs", 1));
    }

    @Nested
    class TheModelWrittenThroughSubmit {

        private Store store;

        @BeforeEach
        void write() {
            store = new Store("model");
            store.submitAll("model.ttl");
        }

        @ParameterizedTest(name = "run {0}")
        @MethodSource(RUNS)
        void readsAsBefore(final int run) {
            // when
            modelResources(store);
            modelLists(store);
            modelHistories(store);
            modelSearches(store);
            refusedCalls(store);
            store.pages();

            // calls without a language and both pages follow the language of the dataset
            store.speakGerman();
            store.get("FR-1, FR-3 NFR-1 TERM-1 TERM-2 TERM-4 UC1 ADR-1 ADR-2 BC-3 ACTOR-3");
            store.get("FR-1", "displayLocale", "en");
            store.list();
            store.list("type", "Akteur");
            store.list("type", "arkreq:Requirement", "full", true);
            store.history("FR-4");
            store.pages();

            // then
            store.check();
        }

        @AfterEach
        void delete() {
            store.delete();
        }
    }

    @Nested
    class DataSubmitDoesNotWrite {

        private Store store;

        @BeforeEach
        void write() {
            store = new Store("earlier-layouts");
            store.submitAll("earlier-layouts.ttl");
            store.update(read("earlier-layouts.ru"));
            store.submitAll("earlier-layouts-deleted.ttl");
        }

        @ParameterizedTest(name = "run {0}")
        @MethodSource(RUNS)
        void readsAsBefore(final int run) {
            // when
            earlierResources(store);
            earlierLists(store);
            earlierSearches(store);
            store.pages();

            // then
            store.check();
        }

        @AfterEach
        void delete() {
            store.delete();
        }
    }

    @Nested
    class MoreThanOneAnswerShows {

        private Store store;

        @BeforeEach
        void write() {
            store = new Store("many");
            store.update(manyTerms());
        }

        @ParameterizedTest(name = "run {0}")
        @MethodSource(RUNS)
        void readsAsBefore(final int run) {
            // when
            store.list();
            store.list("offset", 200);
            store.list("type", "skos:Concept", "offset", 150, "full", true);
            store.list("offset", MANY);
            store.search("filler");
            store.search("filler", "type", "skos:Concept");
            store.search("filler 7");

            // then
            store.check();
        }

        @AfterEach
        void delete() {
            store.delete();
        }
    }

    private static void modelResources(final Store store) {
        Stream.of("ACTOR-1", "ACTOR-2", "ACTOR-3", "ACTOR-4", "ROLE-1", "ROLE-2", "TERM-1", "TERM-2", "TERM-3",
                        "TERM-4",
                        "TCON-1", "BCON-1", "RCON-1", "FR-1", "FR-2", "FR-3", "NFR-1", "BC-1", "BC-2", "BC-3",
                        ID + "relationship-sales-shipping", ID + "relationship-billing-sales", "UC1", "UC2",
                        "ADR-1", "ADR-2", "ADR-3", "ADR-4")
                .forEach(handle -> {
                    store.get(handle);
                    store.get(handle, "displayLocale", "de");
                    store.get(handle, "allLanguages", true);
                });
        store.get("FR-1", "displayLocale", "de", "allLanguages", true);
        store.get("FR-1 FR-2 TERM-3", "displayLocale", "fr");
        store.get("TERM-1 TERM-3", "displayLocale", "de-AT");

        store.get(ID + "fr-order");
        store.get("<" + ID + "fr-order>");
        store.get(ID + "term-order, " + ID + "term-lager,<" + ID + "term-express> ROLE-2,FR-999,BC-3");

        store.get("FR-4");
        store.get(ID + "fr-fax", "displayLocale", "de");
        store.get("TERM-5 " + ID + "term-fax");
        store.get("FR-4", "allLanguages", true);
    }

    private static void modelLists(final Store store) {
        store.list();
        store.list("displayLocale", "de");
        Stream.of("arkact:HumanActor", "arkact:SystemActor", "arkact:LegalActor", "arkact:GroupActor", "arkact:Role",
                        "skos:Concept", "arkreq:TechnicalConstraint", "arkreq:BusinessConstraint",
                        "arkreq:RegulatoryConstraint", "arkreq:FunctionalRequirement",
                        "arkreq:NonFunctionalRequirement", "arkddd:BoundedContext", "arkddd:ContextRelationship",
                        "arkreq:UseCase", "arkarch:ADR")
                .forEach(type -> store.list("type", type));
        store.list("type", "arkreq:Requirement");
        store.list("type", "Requirement", "displayLocale", "de");
        store.list("type", "functional requirement");
        store.list("type", "Constraint");
        store.list("type", "Actor");
        store.list("type", "https://w3id.org/arknet/requirements#Requirement");

        store.list("type", "Requirement", "status", "Proposed");
        store.list("type", "Requirement", "status", "arkreq:Accepted");
        Stream.of("Proposed", "Accepted", "Rejected", "Superseded", "Deprecated")
                .forEach(status -> store.list("type", "arkarch:ADR", "status", status));

        store.list("full", true);
        store.list("type", "arkreq:UseCase", "full", true, "displayLocale", "de");
        store.list("type", "arkarch:ADR", "status", "Superseded", "full", true);
        store.list("offset", 5);
        store.list("type", "Requirement", "offset", 2, "full", true);
        store.list("offset", 1000);
    }

    private static void modelHistories(final Store store) {
        store.history("FR-1");
        store.history("FR-1", "displayLocale", "de");
        store.history(ID + "actor-clerk");
        store.history("ADR-1");
        store.history("FR-4");
        store.history("FR-4", "displayLocale", "de");
        store.history("TERM-5");
        store.history(ID + "term-fax");
        store.history(ID + "relationship-sales-shipping");
    }

    private static void modelSearches(final Store store) {
        store.search("zzzown");
        store.search("ZZZCHILD");
        store.search("zzzstep");
        store.search("zzzconsequence");
        store.search("sales");
        store.search("anfrage");
        store.search("stored in files");
        store.search("lager");
        store.search("zzzown", "type", "arkreq:Requirement");
        store.search("zzzown", "type", "arkreq:UseCase");
        store.search("zzzstep", "type", "Use Case");
        store.search("an order", "type", "skos:Concept");
        store.search("performance");
        store.search("FR-2");
        store.search("zzzdeleted");
        store.search("nothing matches this");
    }

    private static void refusedCalls(final Store store) {
        for (final String handle : List.of("FR-999", "foo:bar", "dcterms:title", "arkreq:Proposed",
                "arkreq:FunctionalRequirement", ID + "nothing-there", ID + "fr-order#AC-1", ID + "nothing-there#AC-1",
                "_:b1", "http://a b", "<http://x/{y}>", ID + "{y}", "<" + ID + "{y}>", "http://a b#c",
                "<" + ID + "x y>",
                ":", "FR-1#AC-1", "\"")) {
            store.refused(GET, "id", handle);
            store.refused(HISTORY, "id", handle);
        }
        store.refused(GET, "id", "");
        store.refused(GET, "id", " , ");
        store.refused(GET, "id", IntStream.rangeClosed(1, 51).mapToObj(number -> "X-" + number)
                .collect(Collectors.joining(" ")));
        store.refused(GET, "id", "FR-1", "displayLocale", "no language!");
        store.refused(HISTORY, "id", "");
        store.refused(HISTORY, "id", " ");
        store.refused(HISTORY, "id", "FR-1 FR-2");

        store.refused(LIST, "type", "Unknown");
        store.refused(LIST, "type", "arkreq:Unknown");
        store.refused(LIST, "type", "foo:Requirement");
        store.refused(LIST, "type", "http://a b");
        store.refused(LIST, "type", "arkreq:Step");
        store.refused(LIST, "type", "Requirement", "status", "Unknown");
        store.refused(LIST, "type", "Requirement", "status", "arkarch:Accepted");
        store.refused(LIST, "type", "Requirement", "status", "Rejected");
        store.refused(LIST, "type", "Requirement", "status", "http://a b");
        store.refused(LIST, "type", "skos:Concept", "status", "Proposed");
        store.refused(LIST, "status", "Proposed");
        store.refused(LIST, "offset", -1);

        store.refused(SEARCH, "query", "");
        store.refused(SEARCH, "query", "  ");
        store.refused(SEARCH, "query", "order", "type", "Unknown");
        store.refused(SEARCH, "query", "order", "type", "http://a b");
    }

    private static void earlierResources(final Store store) {
        Stream.of("FR-1", "FR-7", "https://w3id.org/arknet/model/requirement/no-code", "XX-1", "TERM-1", "TERM-30",
                        "dcterms:LooseRule", "FR-8", "FR-9", "TERM-31", "UC30", "UC31", "UC32", "FR-2",
                        ID + "step-a", ID + "orphan",
                        "FR-10", ID + "twin-one", "TERM-32", "TERM-33", "FR-11", "NFR-11", "FR-12", "THING-1", "FR-13",
                        "ADR-20", "ADR-21", "ADR-22", "TERM-34", "TERM-40",
                        "https://w3id.org/arknet/model/retained/TERM-40",
                        "req:FR-7")
                .forEach(store::get);
        store.get("TERM-30 FR-7 FR-12", "displayLocale", "de");
        store.get("FR-7", "allLanguages", true);

        Stream.of("FR-1", "FR-7", "FR-8", "TERM-34", "TERM-40").forEach(store::history);
        store.refused(HISTORY, "id", "FR-10");
        store.refused(GET, "id", ID + "fr-child-blank#AC-1");
    }

    private static void earlierLists(final Store store) {
        store.list();
        store.list("displayLocale", "de");
        store.list("type", "Requirement", "status", "Accepted");
        store.list("type", "Requirement", "status", "Proposed");
        store.list("type", "arkarch:ADR", "status", "Accepted");
        store.list("type", "arkact:Role");
        store.list("type", "Requirement", "full", true);
    }

    private static void earlierSearches(final Store store) {
        Stream.of("zzzdirect", "zzznested", "zzzbelowchild", "zzzpart", "zzzbelowpart", "zzzblankstep", "zzznodestep",
                        "zzzbelowstep", "zzzfragmentstep", "zzzbelowowned",
                        "zzzorphan", "zzzloose", "zzztwin", "zzztwostatus", "zzztwolabels", "zzzmixed", "kept as it is")
                .forEach(store::search);
        store.search("zzzdirect", "type", "Requirement");
        store.search("zzzbelowchild", "type", "Requirement");
        store.search("zzzbelowchild", "type", "skos:Concept");
        store.search("zzzblankstep", "type", "Use Case");
        store.search("zzzloose", "type", "skos:Concept");
    }

    /** Written past submit: one document would give its resources times that are sometimes the same. */
    private static String manyTerms() {
        return IntStream.rangeClosed(1, MANY)
                .mapToObj(number -> ("<%sterm-%d> a skos:Concept ; dcterms:identifier \"TERM-%d\" ;"
                        + " skos:prefLabel \"Term %d\"@en ; skos:definition \"The filler %d.\"@en .")
                        .formatted(ID, number, number, number, number))
                .collect(Collectors.joining("\n",
                        "PREFIX skos: <http://www.w3.org/2004/02/skos/core#>\n"
                                + "PREFIX dcterms: <http://purl.org/dc/terms/>\n"
                                + "INSERT DATA { GRAPH <https://w3id.org/arknet/model/content> {\n", "\n} }"));
    }

    private static String read(final String name) {
        try (InputStream in = RenderedOutputStaysTheSameTest.class.getResourceAsStream(RESOURCES + name)) {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** One registered dataset, written and read through the running daemon, and the answers it gave. */
    private final class Store {

        private final Transcript transcript = new Transcript();
        private final String label;
        private final String anchor;
        private final DatasetId dataset;

        /** Where the answers go below the directory of the dataset. */
        private String folder = "";

        Store(final String label) {
            this.label = label;
            this.anchor = "/rendered-output/" + label;
            this.dataset = new DatasetId(datasets.register(label, new Anchor(anchor, AnchorType.PATH),
                    "A fixed dataset.", "en", "en", null).id().value());
        }

        /** Makes German the language of the dataset; the answers from here on are files of their own. */
        void speakGerman() {
            datasets.update(new DatasetKey(dataset.value()), null, null, "de", null);
            folder = "german/";
        }

        void get(final String handles) {
            answered(GET, "id", handles);
        }

        void get(final String handles, final Object... more) {
            answered(GET, with("id", handles, more));
        }

        void list(final Object... arguments) {
            answered(LIST, arguments);
        }

        void history(final String handle, final Object... more) {
            answered(HISTORY, with("id", handle, more));
        }

        void search(final String query, final Object... more) {
            answered(SEARCH, with("query", query, more));
        }

        private void answered(final String tool, final Object... arguments) {
            record(tool + ".txt", tool, arguments);
        }

        /** A call that names nothing or something wrong; whether it fails or answers so is part of the text. */
        void refused(final String tool, final Object... arguments) {
            record(ERRORS + ".txt", tool, arguments);
        }

        private void record(final String file, final String tool, final Object... arguments) {
            final Map<String, Object> named = named(arguments);
            final CallToolResult result = call(tool, named);
            transcript.add(folder + file, tool + " " + named, (isError(result) ? "ERROR: " : "") + text(result));
        }

        /** Both pages as served, which are also the files {@code store_overview} writes. */
        void pages() {
            final String report = page("/report");
            final String specification = page("/specification");
            transcript.addPage(folder + "report.html", report);
            transcript.addPage(folder + "specification.html", specification);

            final String overview = succeeded(call("store_overview", Map.of()));
            assertThat(written(overview, "store-report.html")).isEqualTo(report);
            assertThat(written(overview, "store-specification.html")).isEqualTo(specification);
        }

        private String written(final String overview, final String name) {
            final Matcher path = Pattern.compile("(?m)^# .*?: (/.*/" + Pattern.quote(name) + ")$").matcher(overview);
            assertThat(path.find()).as("store_overview names %s:%n%s", name, overview).isTrue();
            try {
                return Files.readString(Path.of(path.group(1)), StandardCharsets.UTF_8);
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
        }

        private String page(final String endpoint) {
            try {
                final HttpResponse<String> response = http.send(HttpRequest.newBuilder(URI.create("http://127.0.0.1:"
                                + port + endpoint + "?datasetAnchor="
                                + URLEncoder.encode(anchor, StandardCharsets.UTF_8))).build(),
                        HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
                assertThat(response.statusCode()).as(response.body()).isEqualTo(200);
                return response.body();
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new IllegalStateException(e);
            }
        }

        /** Submits the documents of a file one after the other, each at a time of its own. */
        void submitAll(final String file) {
            final String content = read(file);
            final List<MatchResult> starts = DOCUMENT.matcher(content).results().toList();
            assertThat(starts).as(file).isNotEmpty();
            for (int index = 0; index < starts.size(); index++) {
                final int end = index + 1 < starts.size() ? starts.get(index + 1).start() : content.length();
                final Map<String, Object> arguments = new LinkedHashMap<>();
                arguments.put("document", PREFIXES + content.substring(starts.get(index).end(), end));
                if (starts.get(index).group(2) != null) {
                    arguments.put("actor", starts.get(index).group(2));
                }
                final CallToolResult result = call("submit", arguments);
                assertThat(isError(result)).as("%s, %s: %s", file, starts.get(index).group(1), text(result)).isFalse();
                awaitTheNextMillisecond();
            }
        }

        /** History times have milliseconds: two writes never share one, or their placeholders would depend on it. */
        private static void awaitTheNextMillisecond() {
            final Instant now = Instant.now().truncatedTo(ChronoUnit.MILLIS);
            while (!Instant.now().truncatedTo(ChronoUnit.MILLIS).isAfter(now)) {
                Thread.onSpinWait();
            }
        }

        /** Writes past every tool, straight into the graphs of the dataset. */
        void update(final String sparql) {
            try (DatasetHandle handle = stores.acquire(dataset)) {
                handle.sparqlUpdate().update(sparql);
            }
        }

        /** Compares every answer so far with the checked-in ones, which hold nothing else. */
        void check() {
            final Map<String, String> files = transcript.files();
            ExpectedOutput.check(label, files);
            assertThat(ExpectedOutput.names(label)).as("checked-in files of %s", label)
                    .containsExactlyInAnyOrderElementsOf(files.keySet());
        }

        void delete() {
            final CallToolResult result = client.callTool(new CallToolRequest("dataset_delete",
                    Map.of("dataset", label, "confirm", true)));
            assertThat(isError(result)).as(text(result)).isFalse();
        }

        private CallToolResult call(final String tool, final Map<String, Object> arguments) {
            final Map<String, Object> all = new LinkedHashMap<>(arguments);
            all.put("datasetAnchor", anchor);
            return client.callTool(new CallToolRequest(tool, all));
        }

        private static String succeeded(final CallToolResult result) {
            assertThat(isError(result)).as(text(result)).isFalse();
            return text(result);
        }

        private static boolean isError(final CallToolResult result) {
            return Boolean.TRUE.equals(result.isError());
        }

        private static String text(final CallToolResult result) {
            return result.content().stream().map(TextContent.class::cast).map(TextContent::text)
                    .collect(Collectors.joining("\n"));
        }

        private static Object[] with(final String name, final Object value, final Object... more) {
            return Stream.concat(Stream.of(name, value), Stream.of(more)).toArray();
        }

        private static Map<String, Object> named(final Object... arguments) {
            final Map<String, Object> named = new LinkedHashMap<>();
            for (int index = 0; index < arguments.length; index += 2) {
                named.put((String) arguments[index], arguments[index + 1]);
            }
            return named;
        }
    }
}
