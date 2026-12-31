// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package io.kogn.resourceengine.resource.application;

import java.io.ByteArrayOutputStream;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

import io.kogn.rdf.dataset.GraphExport;
import io.kogn.rdf.terms.IRI;
import io.kogn.rdf.terms.ReadableGraph;

import io.kogn.resourceengine.kernel.DatasetKey;
import io.kogn.resourceengine.permission.User;
import io.kogn.resourceengine.resource.application.port.in.DocumentReading;
import io.kogn.resourceengine.resource.application.port.in.Handles;
import io.kogn.resourceengine.resource.application.port.in.ReadResourceDocument;
import io.kogn.resourceengine.resource.application.port.in.ReadStoredResources;
import io.kogn.resourceengine.resource.application.port.in.ResourceDocument;
import io.kogn.resourceengine.resource.domain.Deletion;
import io.kogn.resourceengine.resource.domain.PrefixBindings;

/**
 * Writes a resource as a document. It reads through {@link ReadStoredResources} like any other caller and
 * leaves the formats to the storage backend: which ones exist, and how each is written.
 */
public final class DocumentReadService implements ReadResourceDocument {

    private final ReadStoredResources resources;
    private final GraphExport export;
    private final PrefixBindings prefixes;
    private final Handles handles;

    /**
     * Creates the service.
     *
     * @param resources reads the stored statements
     * @param export    writes a graph in the formats of the storage backend
     * @param prefixes  the prefixes of the shipped files, declared by every document whose format has any
     */
    public DocumentReadService(final ReadStoredResources resources, final GraphExport export,
            final PrefixBindings prefixes) {
        this.resources = Objects.requireNonNull(resources, "resources");
        this.export = Objects.requireNonNull(export, "export");
        this.prefixes = Objects.requireNonNull(prefixes, "prefixes");
        this.handles = new Handles(prefixes, "its document holds the statements of its parts");
    }

    @Override
    public DocumentReading read(final DatasetKey datasetKey, final User user, final String handle,
            final String mediaType) {
        Objects.requireNonNull(handle, "handle");
        String format = offered(Objects.requireNonNull(mediaType, "mediaType"));
        // the document is written after the read: a read may run more than once
        return switch (resources.read(datasetKey, user, stored -> find(stored, handle))) {
            case Living living -> new DocumentReading.Found(handle, living.iri().getIRIString(),
                    document(living.statements(), format));
            case Gone gone -> deleted(handle, gone.deletion(), format);
            case Nothing nothing -> new DocumentReading.Unresolved(handle, nothing.reason());
        };
    }

    /** What the handle names, still as statements. */
    private sealed interface Finding permits Living, Gone, Nothing {
    }

    private record Living(IRI iri, ReadableGraph statements) implements Finding {
    }

    private record Gone(Deletion deletion) implements Finding {
    }

    private record Nothing(String reason) implements Finding {
    }

    private Finding find(final ReadStoredResources.Stored stored, final String handle) {
        Handles.Resolution resolution = handles.resolve(handle, stored);
        if (resolution.iri().isEmpty()) {
            return new Nothing(resolution.problem());
        }
        IRI iri = resolution.iri().get();
        ReadableGraph statements = stored.resource(iri);
        if (!statements.isEmpty()) {
            return new Living(iri, statements);
        }
        return stored.deletion(iri).<Finding>map(Gone::new)
                .orElseGet(() -> new Nothing("no resource " + iri.getIRIString()));
    }

    private DocumentReading deleted(final String handle, final Deletion deletion, final String format) {
        Optional<ResourceDocument> lastVersion = Optional.of(deletion.lastVersion())
                .filter(statements -> !statements.isEmpty())
                .map(statements -> document(statements, format));
        return new DocumentReading.Deleted(handle, deletion.resource().getIRIString(), deletion.deletedAt(),
                deletion.comment(), deletion.code(), lastVersion);
    }

    private ResourceDocument document(final ReadableGraph statements, final String format) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        export.write(out, statements, format, prefixes.byPrefix());
        return new ResourceDocument(format, out.toByteArray());
    }

    /** The media type as the backend names it; checked before anything is read. */
    private String offered(final String mediaType) {
        return export.mediaTypes().stream().filter(mediaType::equalsIgnoreCase).findFirst()
                .orElseThrow(() -> {
                    List<String> available = export.mediaTypes().stream().sorted().toList();
                    return new IllegalArgumentException("the format \"" + mediaType + "\" is not available; the"
                            + " available ones are " + String.join(", ", available));
                });
    }
}
