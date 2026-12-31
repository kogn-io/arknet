// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package de.hauschel.arknet.report.adapter.resourceaccess;

import java.util.List;
import java.util.Optional;

import de.hauschel.arknet.modelanalysis.ArkdddVocabulary;
import de.hauschel.arknet.modelanalysis.ArkreqVocabulary;
import io.kogn.resourceengine.resource.rendering.application.port.in.RenderedField;
import io.kogn.resourceengine.resource.rendering.application.port.in.RenderedResource;
import io.kogn.resourceengine.resource.rendering.application.port.in.RenderedValue;

/**
 * Builds the rendered resources the mapper tests feed in, spelled the way the generic read path
 * delivers them.
 */
final class Rendered {

    static final String ID = "https://w3id.org/arknet/id/";
    /** The namespaces of the individuals no vocabulary constant names, derived, never re-typed. */
    static final String REQ = namespaceOf(ArkreqVocabulary.REQUIREMENT_TYPE);
    static final String DDD = namespaceOf(ArkdddVocabulary.BOUNDED_CONTEXT_TYPE);

    private Rendered() {
    }

    private static String namespaceOf(final String iri) {
        return iri.substring(0, iri.indexOf('#') + 1);
    }

    static String iri(final String handle) {
        return ID + handle.toLowerCase(java.util.Locale.ROOT);
    }

    static RenderedResource resource(final String handle, final String typeIri, final RenderedField... fields) {
        return resource(handle, typeIri, null, List.of(), List.of(), fields);
    }

    static RenderedResource withStatus(final String handle, final String typeIri, final String statusIri,
            final RenderedField... fields) {
        return resource(handle, typeIri, statusIri, List.of(), List.of(), fields);
    }

    static RenderedResource resource(final String handle, final String typeIri, final String statusIri,
            final List<RenderedField> incoming, final List<RenderedField> otherStatements,
            final RenderedField... fields) {
        return new RenderedResource(iri(handle), handle, "Type", List.of(individual(typeIri)), Optional.empty(),
                Optional.ofNullable(statusIri).map(Rendered::individual), Optional.empty(), Optional.empty(),
                List.of(fields), incoming, otherStatements);
    }

    static RenderedField field(final String iri, final RenderedValue... values) {
        return new RenderedField(iri, "prefixed:" + iri.substring(iri.lastIndexOf('#') + 1), "label",
                List.of(values));
    }

    static RenderedField text(final String iri, final String text) {
        return field(iri, new RenderedValue.Text(text, Optional.of("en"), Optional.empty(), false));
    }

    static RenderedField refs(final String iri, final RenderedValue.Reference... references) {
        return field(iri, references);
    }

    /** The inverse field of {@code iri}: the resources whose {@code iri} edge points at the rendered one. */
    static RenderedField inverseRefs(final String iri, final RenderedValue.Reference... references) {
        return new RenderedField(iri, "^prefixed:" + iri.substring(iri.lastIndexOf('#') + 1), "inverse label",
                List.of(references), true);
    }

    static RenderedValue.Reference ref(final String handle, final String label) {
        return new RenderedValue.Reference(iri(handle), handle, label);
    }

    static RenderedValue.Reference individual(final String iri) {
        final String name = iri.substring(Math.max(iri.lastIndexOf('#'), iri.lastIndexOf('/')) + 1);
        return new RenderedValue.Reference(iri, "prefixed:" + name, name);
    }

    static RenderedField individuals(final String iri, final String... individualIris) {
        return field(iri, java.util.Arrays.stream(individualIris).map(Rendered::individual)
                .toArray(RenderedValue[]::new));
    }

    static RenderedValue.Child child(final int position, final RenderedField... fields) {
        return new RenderedValue.Child(ID + "child-" + position, Optional.of(position), List.of(fields), List.of());
    }

    static RenderedField children(final String iri, final RenderedValue.Child... children) {
        return field(iri, children);
    }
}
