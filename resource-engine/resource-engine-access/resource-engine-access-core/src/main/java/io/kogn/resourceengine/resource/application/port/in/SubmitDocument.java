// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package io.kogn.resourceengine.resource.application.port.in;

import io.kogn.resourceengine.kernel.DatasetKey;
import io.kogn.resourceengine.resource.domain.ResourceIriBase;

/**
 * Applies a submitted Turtle document of activities ({@code arkres:Create}, {@code arkres:Update},
 * {@code arkres:AddTo}, {@code arkres:RemoveFrom}, {@code arkres:UpdateIn}, {@code arkres:Delete}) to the
 * resources of one dataset: all of it in one transaction, or nothing (ADR-59). Every resource the
 * document changes gets one revision (ADR-66). A create may name the whole IRI of its new resource;
 * a resource that already exists under it with the same content stays unchanged and gets none
 * (ADR-77).
 *
 * <p>The port carries strings and kernel types only: the driving adapter that calls it knows no
 * RDF technology.</p>
 */
public interface SubmitDocument {

    /** When a create names its IRI itself: {@value}. Advice for the caller, checked by nothing. */
    String IRI_ADVICE = ResourceIriBase.ADVICE;

    /**
     * Applies the document.
     *
     * @param datasetKey the dataset whose resources the document changes
     * @param document  the Turtle document, with its own prefix declarations
     * @param submitter who the document says it comes from; see {@link Submitter}
     * @return what the store now holds differently
     * @throws io.kogn.resourceengine.resource.domain.SubmitRejectedException if the document is not
     *         valid Turtle, states an activity the store cannot apply, or leaves a resource that
     *         violates its shapes, or if the submitter names an actor code
     *         that resolves to no actor of the dataset; the store is unchanged
     */
    SubmitResult submit(DatasetKey datasetKey, String document, Submitter submitter);

    /**
     * Applies the document from a submitter that names neither actor nor software.
     *
     * @param datasetKey the dataset whose resources the document changes
     * @param document  the Turtle document, with its own prefix declarations
     * @return what the store now holds differently
     */
    default SubmitResult submit(final DatasetKey datasetKey, final String document) {
        return submit(datasetKey, document, Submitter.UNNAMED);
    }
}
