// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package io.kogn.resourceengine.dataset.adapter.mcp;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicLong;
import java.util.stream.Collectors;

import org.springframework.ai.mcp.annotation.McpTool;
import org.springframework.ai.mcp.annotation.McpToolParam;
import org.springframework.ai.mcp.annotation.context.McpSyncRequestContext;

import io.modelcontextprotocol.common.McpTransportContext;

import io.kogn.resourceengine.dataset.application.port.in.ExportDataset;
import io.kogn.resourceengine.dataset.application.port.in.FindDataset;
import io.kogn.resourceengine.dataset.application.port.in.ListDatasets;
import io.kogn.resourceengine.dataset.domain.Dataset;
import io.kogn.resourceengine.kernel.DatasetKey;
import io.kogn.resourceengine.mcpsupport.DatasetResolver;
import io.kogn.resourceengine.mcpsupport.FileNameSanitizer;
import io.kogn.resourceengine.mcpsupport.ToolParameterDescriptions;

/**
 * The one backup tool exposed over MCP: {@code dataset_export} writes a complete TriG export
 * ({@link ExportDataset}) into a timestamped subdirectory of a configurable base directory, once
 * per call.
 *
 * <p><strong>Two scopes, one tool.</strong> By default the call addresses no single dataset - it
 * asks {@link ListDatasets} for every registered dataset and exports them all, because a backup
 * trigger is inherently cross-dataset. With {@code datasetOnly=true} it narrows to the one dataset
 * this call addresses through its anchor, resolved exactly like every other tool's
 * (the {@code datasetAnchor} argument if given, otherwise the transport's header, both handed to
 * {@link DatasetResolver}), and a missing or unregistered anchor is
 * an error rather than a silent fall-back to the full export. The anchor is simply not read in the
 * default scope; a call that addresses no dataset needs none. An explicit {@code datasetAnchor}
 * argument given without {@code datasetOnly=true} is rejected outright rather than silently
 * ignored, though - a silently ignored anchor argument would hand the caller the opposite of what
 * it asked for.</p>
 *
 * <p><strong>Resolved through {@link DatasetResolver}, unlike {@link DatasetMcpTools}.</strong>
 * The dataset tools answer the routing question and therefore cannot sit behind an answer to it.
 * This tool does not answer it; it addresses a dataset like every model tool does, so it resolves
 * the anchor the same way and the caller gets the same remedy for a missing or unknown anchor
 * (name {@code dataset_add}, {@code dataset_adopt}, {@code dataset_list}) as from any other
 * tool.</p>
 *
 * <p>There is deliberately no restore counterpart - restoring a {@code .trig} file back into a
 * dataset is left to manual or agent-assisted recovery for now.</p>
 *
 * <p>Each dataset's file is written to a sibling {@code .tmp} path first and only moved onto its
 * final name once {@link ExportDataset#export} returns - the export streams
 * straight into the target {@link OutputStream} rather than building the whole TriG text in
 * memory first, so a failure partway through the write must not leave a truncated, invalid
 * {@code .trig} file sitting under a name that looks like a completed export.</p>
 *
 * <p>Marked {@code readOnlyHint = true} even though it writes files, for the same reason
 * {@code store_overview} is: the hint describes mutation of the RDF store, and this tool never
 * writes to it, only to the filesystem.</p>
 */
public final class DatasetExportMcpTools {

    private static final DateTimeFormatter TIMESTAMP_FORMAT = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH-mm-ss");

    /**
     * Disambiguates {@link #timestampFolderName()} across calls that land in the same
     * wall-clock second - the timestamp alone used to be the whole subdirectory name, so two
     * {@code dataset_export} calls within one second silently shared it, and {@link
     * Files#move} then overwrote whichever dataset the first call had already exported
     * (issue #146). One shared, process-wide counter is enough: the disambiguator only has to
     * be unique within this daemon's lifetime, not across restarts.
     */
    private static final AtomicLong CALL_SEQUENCE = new AtomicLong();

    /**
     * Rejection for an explicit {@code datasetAnchor} argument given without
     * {@code datasetOnly=true}. Named after what the caller should do, the same style
     * {@code RegisteredAnchorDatasetResolver}'s remedy messages use, rather than a bare "invalid
     * argument". That resolver is named rather than linked because it is package-private in
     * the dataset starter ({@code resource-engine-dataset-starter}).
     */
    static final String ANCHOR_WITHOUT_DATASET_ONLY_MESSAGE =
            "datasetAnchor was given without datasetOnly=true. Pass datasetOnly=true if you meant "
                    + "to export only the dataset this anchor names, or omit datasetAnchor if you "
                    + "meant the full backup of every registered dataset - a full export addresses "
                    + "no single dataset, so an explicit anchor cannot be silently applied to it.";

    private final ListDatasets listDatasets;
    private final FindDataset findDataset;
    private final DatasetResolver datasets;
    private final ExportDataset exportDataset;
    private final Path fallbackExportDir;
    private final Path exportHostDir;

    /**
     * @param listDatasets      lists every registered dataset to export in the default, full scope
     * @param findDataset       looks up the dataset an anchor resolved to, for its label - the
     *                          {@code datasetOnly=true} scope needs the same {@link Dataset} the
     *                          full scope gets straight from {@link ListDatasets}
     * @param datasets          resolves this call's target dataset from its anchor, used only in
     *                          the {@code datasetOnly=true} scope
     * @param exportDataset     writes one dataset's complete TriG backup
     * @param fallbackExportDir the directory a timestamped subdirectory is created under for
     *                          every export call
     * @param exportHostDir     the host-reachable path {@code fallbackExportDir} is bind-mounted
     *                          from, or {@code null} when the process runs directly on the
     *                          machine it exports to and no translation is needed (analogous to
     *                          {@code store_overview}'s {@code arknet.report.host-dir})
     */
    public DatasetExportMcpTools(
            final ListDatasets listDatasets, final FindDataset findDataset, final DatasetResolver datasets,
            final ExportDataset exportDataset, final Path fallbackExportDir, final Path exportHostDir) {
        this.listDatasets = Objects.requireNonNull(listDatasets, "listDatasets");
        this.findDataset = Objects.requireNonNull(findDataset, "findDataset");
        this.datasets = Objects.requireNonNull(datasets, "datasets");
        this.exportDataset = Objects.requireNonNull(exportDataset, "exportDataset");
        this.fallbackExportDir = Objects.requireNonNull(fallbackExportDir, "fallbackExportDir");
        this.exportHostDir = exportHostDir;
    }

    @McpTool(name = "dataset_export",
            description = "Backup: export a complete RDF store as a .trig file (including provenance and"
                    + " dataset self-description) into a timestamped subdirectory of the server's export"
                    + " directory. Each dump ends with an export-metadata graph of its own naming the"
                    + " server version, its build time, the export time and the version of every shipped"
                    + " ontology module - output only, never stored, so dropping that one graph leaves"
                    + " exactly the dataset. By default this is NOT dataset-scoped - it exports ALL"
                    + " registered datasets in one call; pass datasetOnly=true to export only the dataset"
                    + " this call addresses. There is no matching import/restore tool yet.",
            annotations = @McpTool.McpAnnotations(readOnlyHint = true))
    public String export(
            final McpSyncRequestContext context,
            @McpToolParam(description = "Export only the dataset this call addresses through its anchor,"
                    + " instead of every registered dataset. Defaults to false, i.e. a full backup of all"
                    + " datasets.", required = false)
            final Boolean datasetOnly,
            @McpToolParam(description = ToolParameterDescriptions.DATASET_ANCHOR_DESCRIPTION
                    + " Requires datasetOnly=true - a full export addresses no single dataset, so this "
                    + "anchor is rejected rather than ignored if datasetOnly is not also true.", required = false)
            final String datasetAnchor) {
        if (datasetAnchor != null && !datasetAnchor.isBlank() && !Boolean.TRUE.equals(datasetOnly)) {
            throw new IllegalArgumentException(ANCHOR_WITHOUT_DATASET_ONLY_MESSAGE);
        }
        final String timestamp = timestampFolderName();
        if (Boolean.TRUE.equals(datasetOnly)) {
            return exportAddressedDataset(context, datasetAnchor, timestamp);
        }
        return exportAll(timestamp);
    }

    private String exportAll(final String timestamp) {
        final List<Dataset> datasetsToExport = listDatasets.list();
        if (datasetsToExport.isEmpty()) {
            return "(no datasets to export)";
        }
        return datasetsToExport.stream()
                .map(dataset -> exportOne(dataset, timestamp))
                .collect(Collectors.joining("\n")) + "\n";
    }

    /**
     * The {@code datasetOnly=true} scope. Resolution is {@link DatasetResolver}'s, unchanged, so a
     * missing or unregistered anchor throws
     * {@link io.kogn.resourceengine.mcpsupport.UnresolvedDatasetAnchorException} exactly as it does for
     * every read tool - narrowing the export to "this dataset" without knowing which dataset that
     * is has no defensible fall-back, least of all the full export the caller just opted out of.
     */
    private String exportAddressedDataset(
            final McpSyncRequestContext context, final String datasetAnchor, final String timestamp) {
        final String explicit = (datasetAnchor == null || datasetAnchor.isBlank()) ? null : datasetAnchor;
        final DatasetKey datasetKey = datasets.resolve(explicit != null ? explicit : contextAnchor(context)).id();
        final Optional<Dataset> dataset = findDataset.findById(datasetKey);
        if (dataset.isEmpty()) {
            // Reachable: dataset_delete can remove the dataset this anchor just resolved to
            // between the resolution above and this lookup. Reported in the same shape as every
            // other per-dataset failure line instead of letting dataset.get() below throw
            // NoSuchElementException.
            return "# Exported " + datasetKey.value() + ": FAILED to export (dataset is no longer registered)\n";
        }
        return exportOne(dataset.get(), timestamp) + "\n";
    }

    private String exportOne(final Dataset dataset, final String timestamp) {
        final Path targetDir = fallbackExportDir.resolve(timestamp);
        // The label alone can collide after sanitizing (e.g. "team/main" and "team main" both
        // become "team_main"). The id is unique, but plain sanitize() is not injective either
        // (issue #300) - two different raw ids can sanitize to the identical segment just like two
        // labels can - so the id part uses FileNameSanitizer#uniqueSegment, whose appended digest
        // is what actually rules out silently overwriting one dataset's export with another's.
        final String fileName = FileNameSanitizer.sanitize(dataset.label()) + "__"
                + FileNameSanitizer.uniqueSegment(dataset.id().value()) + ".trig";
        final Path target = targetDir.resolve(fileName);
        final Path tmp = targetDir.resolve(fileName + ".tmp");

        try {
            Files.createDirectories(targetDir);
        } catch (final IOException failure) {
            return writeFailureLine(dataset, targetDir, failure);
        }

        final OutputStream tmpStream;
        try {
            tmpStream = Files.newOutputStream(tmp);
        } catch (final IOException failure) {
            return writeFailureLine(dataset, targetDir, failure);
        }
        // Deliberately its own try/catch, not folded into the createDirectories/move steps above:
        // the export both reads (acquires the dataset) and writes (streams into tmpStream), so a
        // failure here may have nothing to do with the filesystem at all - e.g. a
        // DatasetLockConflictException from a concurrently open lease. "FAILED to write" would
        // misname exactly that case (issue #146).
        try (tmpStream) {
            exportDataset.export(dataset.id(), tmpStream);
        } catch (final IOException | RuntimeException failure) {
            deleteQuietly(tmp);
            return exportFailureLine(dataset, failure);
        }

        try {
            Files.move(tmp, target, StandardCopyOption.REPLACE_EXISTING);
        } catch (final IOException failure) {
            deleteQuietly(tmp);
            return writeFailureLine(dataset, targetDir, failure);
        }
        return "# Exported " + dataset.label() + ": " + displayPath(timestamp, fileName);
    }

    private static String writeFailureLine(final Dataset dataset, final Path targetDir, final Exception failure) {
        return "# Exported " + dataset.label() + ": FAILED to write to " + targetDir + " ("
                + failure.getClass().getSimpleName() + ": " + failure.getMessage() + ")";
    }

    private static String exportFailureLine(final Dataset dataset, final Exception failure) {
        return "# Exported " + dataset.label() + ": FAILED to export (" + failure.getClass().getSimpleName()
                + ": " + failure.getMessage() + ")";
    }

    private static void deleteQuietly(final Path path) {
        try {
            Files.deleteIfExists(path);
        } catch (final IOException ignored) {
            // best-effort cleanup of a partial write; the FAILED result already reports the real error
        }
    }

    private String displayPath(final String timestamp, final String fileName) {
        return exportHostDir != null
                ? exportHostDir.resolve(timestamp).resolve(fileName).toString()
                : fallbackExportDir.resolve(timestamp).resolve(fileName).toAbsolutePath().toString();
    }

    /**
     * One shared point in time per {@link #export} call - every dataset exported by that call lands
     * under the very same subdirectory, not one per dataset - disambiguated by an appended
     * process-wide call sequence number so two calls landing in the same wall-clock second still
     * get distinct subdirectories (issue #146). Package-private (rather than fully private) only
     * so the test can predict it; not a general clock seam (no {@code Clock} injection - YAGNI, no
     * other tool in this codebase needs one either).
     */
    static String timestampFolderName() {
        return TIMESTAMP_FORMAT.format(LocalDateTime.now()) + "-" + CALL_SEQUENCE.incrementAndGet();
    }

    /**
     * The anchor the transport carried for this call under {@link DatasetResolver#ANCHOR_KEY}, or
     * {@code null} when there is none - the same lookup every other MCP adapter does for itself.
     */
    private static String contextAnchor(final McpSyncRequestContext context) {
        if (context == null) {
            return null;
        }
        final McpTransportContext transport = context.transportContext();
        final Object anchor = transport == null ? null : transport.get(DatasetResolver.ANCHOR_KEY);
        return anchor == null ? null : anchor.toString();
    }
}
