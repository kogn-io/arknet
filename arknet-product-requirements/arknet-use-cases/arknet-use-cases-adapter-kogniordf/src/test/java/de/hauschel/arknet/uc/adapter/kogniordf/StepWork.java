// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package de.hauschel.arknet.uc.adapter.kogniordf;

import java.util.List;
import java.util.Optional;

import io.kogn.rdf.dataset.DatasetTx;
import io.kogn.rdf.terms.Graph;

import de.hauschel.arknet.persistence.SchemaMigrationStep;

/** A {@link SchemaMigrationStep.Work} over one content graph that collects the report lines. */
final class StepWork implements SchemaMigrationStep.Work {

    private final Graph content;
    private final List<String> notes;

    StepWork(final Graph content, final List<String> notes) {
        this.content = content;
        this.notes = notes;
    }

    @Override
    public Graph content() {
        return content;
    }

    @Override
    public DatasetTx tx() {
        throw new UnsupportedOperationException("the step reads no graph outside the content graph");
    }

    @Override
    public Optional<String> defaultLanguage() {
        return Optional.empty();
    }

    @Override
    public void note(final String line) {
        notes.add(line);
    }
}
