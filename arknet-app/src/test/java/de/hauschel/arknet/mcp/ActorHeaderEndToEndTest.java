// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package de.hauschel.arknet.mcp;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import de.hauschel.arknet.mcp.version.ServerVersion;
import de.hauschel.arknet.mcp.version.ToolErrorVersionStamp;
import io.kogn.resourceengine.project.application.ProjectService;
import io.kogn.resourceengine.project.domain.Anchor;
import io.kogn.resourceengine.project.domain.AnchorType;
import io.kogn.resourceengine.resource.adapter.mcp.ResourceAccessMcpTools;

/**
 * The actor of a write, end to end through the running daemon (kogn-io/arknet#73): an MCP client
 * sends {@value ResourceAccessMcpTools#ACTOR_HEADER} beside the anchor header over Streamable HTTP,
 * {@code submit} applies a document, and {@code resource_history} shows the named actor as the
 * creator of the entry together with the client's self-reported name and version from the
 * handshake. Without the header the entry carries no creator.
 *
 * <p>The one test of this module that starts the whole application on a port: the header travels
 * through the transport configuration ({@link AnchorHttpTransportConfiguration}) and the Spring AI
 * MCP server, which the {@code ApplicationContextRunner} tests leave out. For the same reason it
 * pins what only the running server shows: the version the handshake reports and the
 * {@link ToolErrorVersionStamp} suffix on a failing call, both taken from the {@link ServerVersion}
 * bean.</p>
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class ActorHeaderEndToEndTest {

    private static final String CLIENT_NAME = "e2e-client";

    private static final String CLIENT_VERSION = "1.2.3";

    private static final String PREFIXES = "@prefix arkres: <https://w3id.org/arknet/resource#> .\n"
            + "@prefix arknet: <https://w3id.org/arknet/core#> .\n"
            + "@prefix arkact: <https://w3id.org/arknet/actor#> .\n"
            + "@prefix skos: <http://www.w3.org/2004/02/skos/core#> .\n";

    private static final Pattern SESSION_HEADER = Pattern.compile("(?i)mcp-session-id");

    private static final Duration REQUEST_TIMEOUT = Duration.ofSeconds(30);

    private static final String ORDER = "[] a arkres:Create ; arkres:object _:t .\n"
            + "_:t a skos:Concept ; skos:prefLabel \"Order\"@en ; skos:definition \"A request.\"@en .\n";

    private static final String LIST_TERMS = "{\"type\":\"skos:Concept\"}";

    @TempDir
    static Path storage;

    @TempDir
    static Path exportDir;

    @TempDir
    Path workspace;

    @LocalServerPort
    int port;

    @Autowired
    ProjectService projects;

    @Autowired
    ServerVersion serverVersion;

    private final HttpClient http = HttpClient.newHttpClient();

    private String anchor;

    @DynamicPropertySource
    static void storage(final DynamicPropertyRegistry registry) {
        registry.add("arknet.rdf.storage", () -> storage.toString());
        registry.add("arknet.export.dir", () -> exportDir.toString());
    }

    @BeforeEach
    void registerProject() throws IOException {
        Path checkout = Files.createDirectories(workspace.resolve("checkout"));
        anchor = checkout.toString();
        projects.register("e2e-" + checkout.getFileName() + System.nanoTime(),
                new Anchor(anchor, AnchorType.PATH), null, null, "en", null);
    }

    @Test
    void theActorHeaderBecomesTheCreatorOfTheHistoryEntryBesideTheClientSoftware() throws Exception {
        // given: an actor written without an actor header
        McpSession withoutActor = open(null);
        String actor = code(withoutActor.submit("[] a arkres:Create ; arkres:object _:a .\n"
                + "_:a a arkact:HumanActor ; arknet:name \"Fred\"@en .\n"), "ACTOR");

        // when: a client naming that actor in the header writes a term
        McpSession withActor = open(actor);
        String term = code(withActor.submit("[] a arkres:Create ; arkres:object _:t .\n"
                + "_:t a skos:Concept ; skos:prefLabel \"Order\"@en ; skos:definition \"A request to buy.\"@en .\n"),
                "TERM");

        // then
        String termHistory = withActor.call("resource_history", "{\"id\":\"" + term + "\"}");
        assertThat(termHistory).contains("by " + actor).contains("client: " + CLIENT_NAME + " " + CLIENT_VERSION);
        String actorHistory = withoutActor.call("resource_history", "{\"id\":\"" + actor + "\"}");
        assertThat(actorHistory).contains("actor not given").contains("client: " + CLIENT_NAME + " " + CLIENT_VERSION);
    }

    @Test
    void aCodeNamingNoActorOfTheProjectRefusesTheWrite() throws Exception {
        // given
        McpSession unknownActor = open("ACTOR-99");

        // when
        String answer = unknownActor.submit(ORDER);

        // then: the write is refused and leaves nothing behind - the same document, written
        // without the header afterwards, receives the first code and is the one term listed
        assertThat(answer).contains("\"isError\":true").contains("ACTOR-99");
        assertThat(answer).as("the error text ends with the version stamp")
                .contains(serverVersion.errorStamp() + "\"");
        McpSession withoutActor = open(null);
        String before = withoutActor.call("resource_list", LIST_TERMS);
        assertThat(before).doesNotContain("\"isError\":true").doesNotContain("TERM-");
        assertThat(code(withoutActor.submit(ORDER), "TERM")).isEqualTo("TERM-1");
        assertThat(withoutActor.call("resource_list", LIST_TERMS)).contains("TERM-1").doesNotContain("TERM-2");
    }

    @Test
    void theHandshakeReportsTheVersionTheErrorStampNames() throws Exception {
        // when
        String handshake = initialize(null).body();

        // then
        assertThat(handshake).containsPattern("\"serverInfo\":\\{[^}]*\"version\":\""
                + Pattern.quote(serverVersion.version()) + "\"");
    }

    private McpSession open(final String actor) throws IOException, InterruptedException {
        HttpResponse<String> initialized = initialize(actor);
        assertThat(initialized.statusCode()).isEqualTo(200);
        String session = initialized.headers().map().entrySet().stream()
                .filter(header -> SESSION_HEADER.matcher(header.getKey()).matches())
                .map(header -> header.getValue().getFirst())
                .findFirst()
                .orElseThrow();
        post(session, actor, "{\"jsonrpc\":\"2.0\",\"method\":\"notifications/initialized\"}");
        return new McpSession(session, actor);
    }

    private HttpResponse<String> initialize(final String actor) throws IOException, InterruptedException {
        return post(null, actor, "{\"jsonrpc\":\"2.0\",\"id\":1,\"method\":\"initialize\","
                + "\"params\":{\"protocolVersion\":\"2025-06-18\",\"capabilities\":{},"
                + "\"clientInfo\":{\"name\":\"" + CLIENT_NAME + "\",\"version\":\"" + CLIENT_VERSION + "\"}}}");
    }

    private HttpResponse<String> post(final String session, final String actor, final String body)
            throws IOException, InterruptedException {
        HttpRequest.Builder request = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/mcp"))
                .header("Content-Type", "application/json")
                .header("Accept", "application/json, text/event-stream")
                .header("X-Arknet-Project-Anchor", anchor)
                .timeout(REQUEST_TIMEOUT)
                .POST(HttpRequest.BodyPublishers.ofString(body));
        if (session != null) {
            request.header("Mcp-Session-Id", session);
        }
        if (actor != null) {
            request.header(ResourceAccessMcpTools.ACTOR_HEADER, actor);
        }
        return http.send(request.build(), HttpResponse.BodyHandlers.ofString());
    }

    private static String code(final String answer, final String prefix) {
        Matcher matcher = Pattern.compile("\\b" + prefix + "-\\d+\\b").matcher(answer);
        assertThat(matcher.find()).as("answer names a %s code:%n%s", prefix, answer).isTrue();
        return matcher.group();
    }

    private static String json(final String text) {
        return "\"" + text.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", "\\n") + "\"";
    }

    /** One MCP session of one client, with or without an actor header on every request. */
    private final class McpSession {

        private final String id;

        private final String actor;

        private int requests = 1;

        McpSession(final String id, final String actor) {
            this.id = id;
            this.actor = actor;
        }

        String submit(final String document) throws IOException, InterruptedException {
            return call("submit", "{\"document\":" + json(PREFIXES + document) + "}");
        }

        String call(final String tool, final String arguments) throws IOException, InterruptedException {
            requests++;
            HttpResponse<String> response = post(id, actor, "{\"jsonrpc\":\"2.0\",\"id\":" + requests
                    + ",\"method\":\"tools/call\",\"params\":{\"name\":\"" + tool + "\",\"arguments\":" + arguments
                    + "}}");
            assertThat(response.statusCode()).as(response.body()).isEqualTo(200);
            return response.body();
        }
    }
}
