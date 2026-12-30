// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package de.hauschel.arknet.report.adapter.mcp;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Objects;
import java.util.function.Supplier;

import org.springframework.ai.mcp.annotation.McpTool;
import org.springframework.ai.mcp.annotation.McpToolParam;
import org.springframework.ai.mcp.annotation.context.McpSyncRequestContext;

import de.hauschel.arknet.report.application.port.in.RenderStoreReport;
import de.hauschel.arknet.report.application.port.in.StoreReport;
import io.kogn.resourceengine.kernel.DatasetKey;
import io.kogn.resourceengine.mcpsupport.DatasetResolver;
import io.kogn.resourceengine.mcpsupport.FileNameSanitizer;
import io.kogn.resourceengine.mcpsupport.ResolvedDataset;
import io.kogn.resourceengine.mcpsupport.ToolParameterDescriptions;

/**
 * The read-only store overview exposed over MCP: {@code store_overview}. It returns the
 * domain-agnostic text digest of the dataset and writes the HTML report and the specification next
 * to each other into a dataset-scoped directory, returning both paths. What the pages show is
 * {@link RenderStoreReport}'s business; this adapter resolves the dataset from the call's anchor,
 * writes the files and declares the {@code @McpTool} surface.
 *
 * <p>Reading single resources and their history ({@code resource_get}, {@code resource_history})
 * is generic resource access; the digest's drill-down handles name what those tools read.</p>
 */
public final class StoreReportTools {

    private static final String REPORT_FILE_NAME = "store-report.html";
    private static final String SPECIFICATION_FILE_NAME = "store-specification.html";
    private static final String REPORT_LINE_LABEL = "HTML report";
    private static final String SPECIFICATION_LINE_LABEL = "HTML specification";

    private final RenderStoreReport report;
    private final DatasetResolver datasets;
    private final Path fallbackReportDir;
    private final Path reportHostDir;

    /**
     * @param report            renders the digest, the HTML report and the specification of a
     *                          dataset; never fails for a model section that cannot be read
     * @param datasets          resolves each call's target dataset from its anchor
     * @param fallbackReportDir the directory a dataset-scoped subdirectory is created under for the
     *                          HTML report; the subdirectory keeps datasets that share this
     *                          directory from overwriting each other's report
     * @param reportHostDir     the host-reachable path that {@code fallbackReportDir} is bind-mounted
     *                          from, or {@code null} when the process runs directly on the machine it
     *                          reports to and no translation is needed. Set on a containerized daemon
     *                          whose {@code fallbackReportDir} is a container-internal
     *                          mount point the calling agent cannot reach.
     */
    public StoreReportTools(
            final RenderStoreReport report,
            final DatasetResolver datasets,
            final Path fallbackReportDir,
            final Path reportHostDir) {
        this.report = Objects.requireNonNull(report, "report");
        this.datasets = Objects.requireNonNull(datasets, "datasets");
        this.fallbackReportDir = Objects.requireNonNull(fallbackReportDir, "fallbackReportDir");
        this.reportHostDir = reportHostDir;
    }

    @McpTool(name = "store_overview",
            description = "Overview of everything in the dataset store: a compact, domain-agnostic text"
                    + " digest (resource/triple/type counts, prefix legend, one line per labeled or"
                    + " identified resource with a '-> resource_get(...)' drill-down, integrity hint) plus a"
                    + " self-contained HTML report for humans, written to disk (its path is returned)."
                    + " A resource with neither a label nor a business id (e.g. a use case's flow steps) is"
                    + " summed into one trailing count per type instead of listed - drill into its owning"
                    + " resource via resource_get to see it. The HTML groups the model by bounded context -"
                    + " use cases with their flow, requirements with their acceptance criteria, glossary,"
                    + " bounded contexts - and keeps a raw section for the rest. A second self-contained"
                    + " HTML file, the specification, reads the same model as a numbered requirements"
                    + " document for business readers and is written next to it (its path is returned too).",
            annotations = @McpTool.McpAnnotations(readOnlyHint = true))
    public String storeOverview(
            final McpSyncRequestContext context,
            @McpToolParam(description = ToolParameterDescriptions.DATASET_ANCHOR_DESCRIPTION, required = false)
            final String datasetAnchor) {
        final ResolvedDataset resolved = AnchorContext.resolveResolvedDataset(context, datasetAnchor, datasets);
        final StoreReport rendered = report.render(resolved.id(), resolved.defaultLanguage());
        return rendered.digest() + "\n"
                + writeReportLine(REPORT_LINE_LABEL, REPORT_FILE_NAME, rendered.datasetKey(), rendered::html) + "\n"
                + writeReportLine(SPECIFICATION_LINE_LABEL, SPECIFICATION_FILE_NAME, rendered.datasetKey(),
                        rendered.specification()) + "\n";
    }

    /**
     * The directory the HTML report is written into: always a dataset-scoped subdirectory of
     * {@link #fallbackReportDir}. The subdirectory matters because every dataset served by a
     * shared daemon uses the very same {@link #fallbackReportDir} - without it, the last dataset
     * to call {@code store_overview} would silently overwrite every other dataset's report under
     * the identical file name.
     *
     * <p><strong>The client's own directory is no longer a candidate</strong>, and that follows
     * from the anchor model rather than from a preference. The report used to be written into
     * whatever the client sent in its header, because that value <em>was</em> a working directory.
     * What arrives now is an anchor: opaque, possibly a URL or a UUID, and the server does not
     * interpret it at all. Passing it to {@code Path.of} would be exactly the
     * interpretation registered anchors remove, and it would fail outright for any client whose anchor is
     * not a path. The written path is returned in the digest either way, and on a containerized
     * daemon this was already the only reachable target: there, the client's
     * directory does not exist inside the container at all.</p>
     *
     * <p>{@link DatasetKey} is, by its own javadoc, "deliberately unconstrained beyond
     * non-blankness" - {@link FileNameSanitizer#uniqueSegment} keeps a value carrying {@code /},
     * {@code ..} or another filesystem-unsafe character from resolving outside this method's
     * subdirectory or reaching {@link Path#resolve} unfiltered (issue #146), AND keeps two
     * <em>different</em> dataset ids from sanitizing onto the identical segment and sharing one
     * directory - {@link FileNameSanitizer#sanitize} alone is not injective (e.g. {@code
     * "team/main"} and {@code "team_main"} both sanitize to {@code "team_main"}), which would
     * silently break exactly the per-dataset isolation this subdirectory exists for (issue
     * #147 review follow-up). The {@code normalize()}/containment check below is defense in depth
     * for a value that would otherwise resolve outside {@link #fallbackReportDir} - unreachable in
     * practice once every segment carries a hash suffix, but kept as the same belt-and-suspenders
     * combination {@code io.kogn.rdf}'s own {@code DatasetLifecycleRdf4j.resolveDir} applies to
     * the very same kind of value.</p>
     */
    private Path fallbackDirFor(final DatasetKey datasetKey) {
        final Path dir = fallbackReportDir.resolve(reportSegment(datasetKey)).normalize();
        if (!dir.startsWith(fallbackReportDir)) {
            // unreachable once every segment carries a hash suffix (see uniqueSegment); defends
            // the dataset-scoped-subdirectory invariant regardless of what a DatasetKey's
            // deliberately unconstrained form allows.
            throw new IllegalArgumentException("datasetKey maps outside the report directory: " + datasetKey.value());
        }
        return dir;
    }

    /**
     * Package-private (rather than fully private) only so the test can predict a dataset's report
     * subdirectory without duplicating {@link FileNameSanitizer#uniqueSegment}'s format, the same
     * reason {@code DatasetExportMcpTools#timestampFolderName} is package-private.
     */
    static String reportSegment(final DatasetKey datasetKey) {
        return FileNameSanitizer.uniqueSegment(datasetKey.value());
    }

    /**
     * Writes the HTML report and renders the digest's trailing "# HTML report: ..." line - never
     * by throwing. An unwritable target still returns the digest with a failure line rather than
     * losing the whole tool response to an opaque {@link java.nio.file.AccessDeniedException}
     * whose {@code getMessage()} is only a bare path fragment. When
     * {@link #reportHostDir} is set, the reported path is translated to the host-reachable
     * equivalent - the write itself is unaffected, only the path shown to the caller
     * changes.
     *
     * <p>There used to be a second attempt here, falling back from the client's own directory to
     * {@link #fallbackReportDir}. It went with the client directory itself: there is now
     * only ever one target (see {@link #fallbackDirFor}), so a retry would just repeat the write
     * that has already failed.</p>
     *
     * <p>Catches {@link RuntimeException} alongside {@link IOException}: {@link #fallbackDirFor}
     * resolves the target directory from an unconstrained {@link DatasetKey} and can itself throw
     * an unchecked exception (issue #146) - a {@code catch (IOException)} alone would have let
     * that escape and lose the whole tool response, the exact failure mode this method exists to
     * prevent.</p>
     */
    private String writeReportLine(
            final String lineLabel, final String fileName, final DatasetKey datasetKey,
            final Supplier<String> html) {
        final Path targetDir;
        try {
            targetDir = fallbackDirFor(datasetKey);
        } catch (final RuntimeException failure) {
            return reportFailureLine(lineLabel, fallbackReportDir, failure);
        }
        try {
            return "# " + lineLabel + ": "
                    + displayPath(writeReport(html.get(), targetDir, fileName), datasetKey, fileName);
        } catch (final RuntimeException | IOException failure) {
            return reportFailureLine(lineLabel, targetDir, failure);
        }
    }

    private String displayPath(final Path written, final DatasetKey datasetKey, final String fileName) {
        return reportHostDir != null
                ? reportHostDir.resolve(reportSegment(datasetKey)).resolve(fileName).toString()
                : written.toString();
    }

    private static String reportFailureLine(final String lineLabel, final Path targetDir, final Exception failure) {
        return "# " + lineLabel + ": FAILED to write to " + targetDir + " (" + failure.getClass().getSimpleName()
                + ": " + failure.getMessage() + ") - digest above is unaffected.";
    }

    /**
     * Writes {@code html} to {@code targetDir}, atomically from a reader's point of view: the
     * content lands in a fresh, uniquely named sibling file first, and only
     * {@link Files#move(Path, Path, java.nio.file.CopyOption...)} - a single filesystem rename -
     * ever touches {@link #REPORT_FILE_NAME} itself (issue #305 part 3, same
     * write-to-temp-then-rename shape {@code dataset_export} already uses, and for
     * the same reason: a client reading the report mid-write must never see a truncated or
     * interleaved file). {@link Files#createTempFile} - rather than a fixed {@code .tmp} name -
     * matters here specifically because, unlike {@code dataset_export}'s per-call timestamped
     * subdirectory, every {@code store_overview} call for the same dataset shares this exact
     * {@code targetDir}: two overlapping calls (an ordinary occurrence under the shared daemon -
     * several sessions of one dataset against it) would otherwise both write through the identical fixed
     * temp path at once, corrupting each other's content before either reached the rename.
     */
    private Path writeReport(final String html, final Path targetDir, final String fileName) throws IOException {
        Files.createDirectories(targetDir);
        final Path target = targetDir.resolve(fileName);
        final Path tmp = Files.createTempFile(targetDir, fileName, ".tmp");
        try {
            Files.writeString(tmp, html, StandardCharsets.UTF_8);
            Files.move(tmp, target, StandardCopyOption.REPLACE_EXISTING);
        } catch (final IOException failure) {
            deleteQuietly(tmp);
            throw failure;
        }
        return target.toAbsolutePath();
    }

    /** Best-effort cleanup of a temp file a failed write left behind; the original failure is what matters. */
    private static void deleteQuietly(final Path path) {
        try {
            Files.deleteIfExists(path);
        } catch (final IOException ignored) {
            // best-effort cleanup of a partial write; the original failure already reports the real error
        }
    }
}
