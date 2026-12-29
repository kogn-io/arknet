// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package de.hauschel.arknet.report.adapter.mcp;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.ai.mcp.annotation.context.McpSyncRequestContext;

import io.modelcontextprotocol.common.McpTransportContext;

import de.hauschel.arknet.report.application.port.in.RenderStoreReport;
import de.hauschel.arknet.report.application.port.in.StoreReport;
import io.kogn.resourceengine.kernel.ProjectId;
import io.kogn.resourceengine.mcpsupport.FileNameSanitizer;
import io.kogn.resourceengine.mcpsupport.ProjectResolver;
import io.kogn.resourceengine.mcpsupport.ResolvedProject;
import io.kogn.resourceengine.mcpsupport.UnresolvedProjectAnchorException;

/**
 * Pins {@code store_overview} as a driving adapter: the project is resolved from the call's anchor,
 * the digest comes back, and the HTML report and the specification land next to each other in a
 * project-scoped subdirectory of the report directory - resilient against an unwritable directory,
 * a filesystem-unsafe project id and concurrent callers. What the pages show is the business of
 * {@link RenderStoreReport} and is pinned in the core.
 */
class StoreReportToolsTest {

    private static final ProjectId PROJECT = new ProjectId("sample-project");
    private static final String ANCHOR = "/home/dev/projects/sample-project";
    private static final ProjectId OTHER_PROJECT = new ProjectId("other-project");
    private static final String OTHER_ANCHOR = "/elsewhere/other-project";

    @TempDir
    Path reportDir;

    /** The languages the fake was asked to render in, one per call. */
    private final List<String> requestedLanguages = new CopyOnWriteArrayList<>();

    /** Renders pages that name their project, so a test can tell two projects' files apart. */
    private final RenderStoreReport report = (projectId, projectLanguage) -> {
        requestedLanguages.add(String.valueOf(projectLanguage));
        return new StoreReport(projectId, "# Project " + projectId.value() + " -- digest",
                "<!doctype html>\n<html>report of " + projectId.value() + "</html>\n",
                () -> "<!doctype html>\n<html>specification of " + projectId.value() + "</html>\n");
    };

    /**
     * Stands in for the project registry: two registered anchors, and a hard failure for anything
     * else. Rejecting the unknown case rather than defaulting is the point - a stub that answered
     * every anchor would let a test pass that a real deployment fails.
     */
    private static ResolvedProject resolveTestAnchor(final String anchor) {
        if (ANCHOR.equals(anchor)) {
            return new ResolvedProject(PROJECT, null);
        }
        if (OTHER_ANCHOR.equals(anchor)) {
            return new ResolvedProject(OTHER_PROJECT, null);
        }
        throw new UnresolvedProjectAnchorException(anchor, "no project registered for '" + anchor + "'");
    }

    private StoreReportTools tools(final ProjectResolver projects, final Path dir, final Path hostDir) {
        return new StoreReportTools(report, projects, dir, hostDir);
    }

    private StoreReportTools tools() {
        return tools(StoreReportToolsTest::resolveTestAnchor, reportDir, null);
    }

    @Test
    void storeOverviewReturnsTheDigestAndWritesTheReportAndTheSpecificationNextToEachOther() throws Exception {
        final String result = tools().storeOverview(null, ANCHOR);

        final Path segmentDir = reportDir.resolve(StoreReportTools.reportSegment(PROJECT));
        final Path html = segmentDir.resolve("store-report.html");
        final Path specification = segmentDir.resolve("store-specification.html");
        assertThat(result).startsWith("# Project sample-project -- digest\n")
                .contains("# HTML report: " + html.toAbsolutePath())
                .contains("# HTML specification: " + specification.toAbsolutePath());
        assertThat(Files.readString(html)).isEqualTo("<!doctype html>\n<html>report of sample-project</html>\n");
        assertThat(Files.readString(specification))
                .isEqualTo("<!doctype html>\n<html>specification of sample-project</html>\n");
    }

    /**
     * The project's own default language is what the report is rendered in, not the daemon's
     * (issue #276): the anchor resolution carries it, and the tool hands it on unchanged.
     */
    @Test
    void storeOverviewRendersInTheResolvedProjectsOwnDefaultLanguage() {
        final ProjectResolver germanDefault = anchor ->
                ANCHOR.equals(anchor) ? new ResolvedProject(PROJECT, "de") : resolveTestAnchor(anchor);

        tools(germanDefault, reportDir, null).storeOverview(null, ANCHOR);

        assertThat(requestedLanguages).containsExactly("de");
    }

    /**
     * The report is written to the server's own report directory and never to anything the client
     * sent, so a daemon that shares no filesystem with its caller cannot fail the tool call over
     * it. The anchor here is a path that exists but cannot hold a directory: it is a lookup key
     * that happens to look like one. Passing it through the transport context (rather than as a
     * parameter) is what makes this the header path specifically.
     */
    @Test
    void storeOverviewWritesToTheServerReportDirEvenWhenTheAnchorLooksLikeAnUnwritablePath(
            @TempDir final Path root) throws Exception {
        final Path anchorThatIsAFile = root.resolve("not-a-directory");
        Files.writeString(anchorThatIsAFile, "a plain file blocking directory creation");

        final String result = tools().storeOverview(contextCarrying(ANCHOR), null);

        assertThat(result).contains("# Project sample-project").doesNotContain("FAILED");
        final Path serverHtml = reportDir.resolve(StoreReportTools.reportSegment(PROJECT)).resolve("store-report.html");
        assertThat(serverHtml).exists();
        assertThat(result).contains("# HTML report: " + serverHtml.toAbsolutePath());
        assertThat(anchorThatIsAFile).isRegularFile();
    }

    /**
     * The header path end to end: an anchor arriving in the transport context routes the call,
     * with no explicit parameter involved. Its counterpart - an anchor nobody registered - fails
     * rather than falling back.
     */
    @Test
    void storeOverviewRoutesByTheTransportAnchorAndRejectsAnUnregisteredOne() {
        assertThat(tools().storeOverview(contextCarrying(ANCHOR), null)).contains("# Project sample-project");

        assertThatThrownBy(() -> tools().storeOverview(contextCarrying("/somewhere/else/sample-project"), null))
                .as("an identically named directory elsewhere is a different, unregistered anchor")
                .isInstanceOf(UnresolvedProjectAnchorException.class);
    }

    /** An explicit anchor nobody registered is rejected, never quietly resolved. */
    @Test
    void storeOverviewRejectsAnUnregisteredExplicitAnchor() {
        assertThatThrownBy(() -> tools().storeOverview(null, "/never/registered"))
                .isInstanceOf(UnresolvedProjectAnchorException.class)
                .hasMessageContaining("/never/registered");
    }

    /**
     * When the report directory is unwritable, {@code store_overview} still returns the digest -
     * a client must not lose the digest over a file it could not get.
     */
    @Test
    void storeOverviewReturnsDigestWithFailureLineWhenNoReportDirIsWritable(@TempDir final Path root)
            throws Exception {
        final Path blockedFallbackDir = root.resolve("not-a-directory");
        Files.writeString(blockedFallbackDir, "a plain file blocking directory creation");

        final String result = tools(StoreReportToolsTest::resolveTestAnchor, blockedFallbackDir, null)
                .storeOverview(null, ANCHOR);

        assertThat(result).contains("# Project sample-project -- digest");
        assertThat(result).contains("# HTML report: FAILED to write to "
                + blockedFallbackDir.resolve(StoreReportTools.reportSegment(PROJECT)));
        assertThat(result).contains("FileSystemException");
    }

    /**
     * A specification that cannot be rendered costs its own line, not the digest or the report.
     */
    @Test
    void aFailingSpecificationBecomesAFailureLine() {
        final RenderStoreReport failingSpecification = (projectId, projectLanguage) -> new StoreReport(projectId,
                "# Project " + projectId.value(), "<!doctype html>\n</html>\n", () -> {
                    throw new IllegalStateException("broken card");
                });

        final String result = new StoreReportTools(failingSpecification, StoreReportToolsTest::resolveTestAnchor,
                reportDir, null).storeOverview(null, ANCHOR);

        assertThat(result).contains("# HTML report: " + reportDir.resolve(StoreReportTools.reportSegment(PROJECT))
                .resolve("store-report.html").toAbsolutePath())
                .contains("# HTML specification: FAILED to write to")
                .contains("IllegalStateException: broken card");
    }

    /**
     * Regression test for issue #146: {@code ProjectId} is "deliberately unconstrained beyond
     * non-blankness" - a value carrying a filesystem-unsafe character must not reach
     * {@link Path#resolve} unfiltered. The report still lands under a project-scoped subdirectory,
     * just a sanitized one, and the call must not throw.
     */
    @Test
    void storeOverviewSanitizesAProjectIdWithFilesystemUnsafeCharactersIntoTheReportSubdirectory()
            throws Exception {
        final ProjectId unsafeProject = new ProjectId("team/main");
        final String unsafeAnchor = "/wherever/team-main";
        final ProjectResolver projects = anchor ->
                unsafeAnchor.equals(anchor) ? new ResolvedProject(unsafeProject, null) : resolveTestAnchor(anchor);

        final String result = tools(projects, reportDir, null).storeOverview(null, unsafeAnchor);

        assertThat(result).doesNotContain("FAILED");
        final Path html = reportDir.resolve(StoreReportTools.reportSegment(unsafeProject)).resolve("store-report.html");
        assertThat(html).exists();
        assertThat(result).contains("# HTML report: " + html.toAbsolutePath());
    }

    /**
     * Regression test for issue #146 and the #147 review follow-up: a project id that would have
     * sanitized to exactly {@code ".."} under {@link FileNameSanitizer#sanitize} alone cannot do so
     * now that {@link StoreReportTools#reportSegment} appends {@link FileNameSanitizer#uniqueSegment}'s
     * hash suffix, so the report stays inside the report directory.
     */
    @Test
    void storeOverviewNeverEscapesTheReportDirectoryForAProjectIdThatWouldSanitizeToDotDot() {
        final ProjectId escapingProject = new ProjectId("..");
        final String escapingAnchor = "/wherever/escaping";
        final ProjectResolver projects = anchor ->
                escapingAnchor.equals(anchor) ? new ResolvedProject(escapingProject, null) : resolveTestAnchor(anchor);

        final String result = tools(projects, reportDir, null).storeOverview(null, escapingAnchor);

        assertThat(result).doesNotContain("FAILED");
        final Path html = reportDir.resolve(StoreReportTools.reportSegment(escapingProject))
                .resolve("store-report.html");
        assertThat(html).exists();
        assertThat(html.startsWith(reportDir)).isTrue();
    }

    /**
     * Regression test for the #147 review follow-up (P1): {@link FileNameSanitizer#sanitize} alone
     * is not injective - {@code "team/main"} and {@code "team_main"} both collapse onto
     * {@code "team_main"}. The two projects still land under two different subdirectories.
     */
    @Test
    void storeOverviewWritesDistinctReportsForProjectIdsThatCollideAfterPlainSanitizing() throws Exception {
        final ProjectId slashProject = new ProjectId("team/main");
        final ProjectId underscoreProject = new ProjectId("team_main");
        final String slashAnchor = "/wherever/team-slash-main";
        final String underscoreAnchor = "/wherever/team-underscore-main";
        final ProjectResolver projects = anchor -> {
            if (slashAnchor.equals(anchor)) {
                return new ResolvedProject(slashProject, null);
            }
            if (underscoreAnchor.equals(anchor)) {
                return new ResolvedProject(underscoreProject, null);
            }
            return resolveTestAnchor(anchor);
        };
        final StoreReportTools tools = tools(projects, reportDir, null);

        tools.storeOverview(null, slashAnchor);
        tools.storeOverview(null, underscoreAnchor);

        final String slashSegment = StoreReportTools.reportSegment(slashProject);
        final String underscoreSegment = StoreReportTools.reportSegment(underscoreProject);
        assertThat(slashSegment).isNotEqualTo(underscoreSegment);
        assertThat(Files.readString(reportDir.resolve(slashSegment).resolve("store-report.html")))
                .contains("report of team/main");
        assertThat(Files.readString(reportDir.resolve(underscoreSegment).resolve("store-report.html")))
                .contains("report of team_main");
    }

    /**
     * A containerized daemon's report directory is a mount point the calling agent cannot reach.
     * When {@code reportHostDir} names that mount's host-side path, the digest reports the host
     * path instead of the path the file was actually written to.
     */
    @Test
    void storeOverviewReportsTheHostMountPathInsteadOfTheContainerInternalWriteTarget(@TempDir final Path hostDir) {
        final String result = tools(StoreReportToolsTest::resolveTestAnchor, reportDir, hostDir)
                .storeOverview(null, ANCHOR);

        final String segment = StoreReportTools.reportSegment(PROJECT);
        assertThat(reportDir.resolve(segment).resolve("store-report.html")).exists();
        assertThat(result)
                .contains("# HTML report: " + hostDir.resolve(segment).resolve("store-report.html"))
                .doesNotContain(reportDir.toString());
    }

    /**
     * Regression test for issue #305 part 3: overlapping calls for the same project each write
     * through their own uniquely named temp file, and only the final move touches the report's
     * real name - every writer leaves a whole document behind and no temp file lingers.
     */
    @Test
    void storeOverviewNeverLeavesATruncatedReportUnderConcurrentCalls() throws Exception {
        final int callers = 8;
        final StoreReportTools tools = tools();
        final ExecutorService pool = Executors.newFixedThreadPool(callers);
        try {
            final CountDownLatch ready = new CountDownLatch(callers);
            final CountDownLatch go = new CountDownLatch(1);
            final List<Future<String>> futures = new ArrayList<>();
            for (int i = 0; i < callers; i++) {
                futures.add(pool.submit(() -> {
                    ready.countDown();
                    go.await();
                    return tools.storeOverview(null, ANCHOR);
                }));
            }
            ready.await();
            go.countDown();
            for (final Future<String> future : futures) {
                assertThat(future.get()).doesNotContain("FAILED");
            }
        } finally {
            pool.shutdown();
        }

        final Path targetDir = reportDir.resolve(StoreReportTools.reportSegment(PROJECT));
        assertThat(Files.readString(targetDir.resolve("store-report.html")))
                .startsWith("<!doctype html>").endsWith("</html>\n");
        try (Stream<Path> files = Files.list(targetDir)) {
            assertThat(files.map(Path::getFileName).map(Path::toString))
                    .as("no leftover temp file once every concurrent writer finished")
                    .noneMatch(name -> name.endsWith(".tmp"));
        }
    }

    /**
     * Every project served by a shared daemon writes into the very same report directory. Without
     * a project-scoped subdirectory, the second project's report would silently overwrite the
     * first's under the identical file name.
     */
    @Test
    void storeOverviewWritesEachProjectToItsOwnSubdirectoryOfTheFallbackDir() throws Exception {
        tools().storeOverview(null, ANCHOR);
        tools().storeOverview(null, OTHER_ANCHOR);

        assertThat(Files.readString(reportDir.resolve(StoreReportTools.reportSegment(PROJECT))
                .resolve("store-report.html"))).contains("report of sample-project");
        assertThat(Files.readString(reportDir.resolve(StoreReportTools.reportSegment(OTHER_PROJECT))
                .resolve("store-report.html"))).contains("report of other-project");
    }

    private static McpSyncRequestContext contextCarrying(final String anchor) {
        final McpSyncRequestContext context = mock(McpSyncRequestContext.class);
        when(context.transportContext()).thenReturn(McpTransportContext.create(Map.of(ProjectResolver.ANCHOR_KEY, anchor)));
        return context;
    }
}
