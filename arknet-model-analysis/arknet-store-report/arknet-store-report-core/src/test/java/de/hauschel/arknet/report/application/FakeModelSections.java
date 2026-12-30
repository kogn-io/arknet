// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package de.hauschel.arknet.report.application;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;

import de.hauschel.arknet.report.application.port.out.ModelSections;
import de.hauschel.arknet.report.domain.Glossary;
import de.hauschel.arknet.report.domain.ModelCard;
import de.hauschel.arknet.report.domain.ModelSection;
import io.kogn.resourceengine.kernel.DatasetKey;

/**
 * A {@link ModelSections} of fixed answers: one card per filled section, an exception for a
 * section set to fail, and a record of the display languages and glossaries it was asked with.
 */
final class FakeModelSections implements ModelSections {

    private final Map<String, Supplier<ModelSection>> answers = new HashMap<>();
    private Supplier<List<Glossary.Entry>> terms = List::of;
    final List<String> requestedLanguages = new ArrayList<>();
    final List<Glossary> glossaries = new ArrayList<>();

    /** Gives {@code kind} one card with the code {@code code}. */
    FakeModelSections with(final String kind, final String code) {
        answers.put(kind, () -> new ModelSection(kind, kind, "subtitle",
                List.of(new ModelCard(code, "Title of " + code, "https://example.org/" + code, List.of(), List.of()))));
        return this;
    }

    /** Lets reading {@code kind} throw. */
    FakeModelSections failing(final String kind) {
        answers.put(kind, () -> {
            throw new IllegalStateException(kind + " is broken");
        });
        return this;
    }

    FakeModelSections terms(final List<Glossary.Entry> entries) {
        terms = () -> entries;
        return this;
    }

    FakeModelSections unreadableTerms() {
        terms = () -> {
            throw new IllegalStateException("glossary is broken");
        };
        return this;
    }

    @Override
    public List<Glossary.Entry> terms(final DatasetKey datasetKey, final String displayLocale) {
        requestedLanguages.add(String.valueOf(displayLocale));
        return terms.get();
    }

    @Override
    public ModelSection boundedContexts(final DatasetKey datasetKey, final String displayLocale, final Glossary glossary) {
        return answer("contexts", displayLocale, glossary);
    }

    @Override
    public ModelSection requirements(final DatasetKey datasetKey, final String displayLocale, final Glossary glossary) {
        return answer("requirements", displayLocale, glossary);
    }

    @Override
    public ModelSection constraints(final DatasetKey datasetKey, final String displayLocale, final Glossary glossary) {
        return answer("constraints", displayLocale, glossary);
    }

    @Override
    public ModelSection useCases(final DatasetKey datasetKey, final String displayLocale, final Glossary glossary) {
        return answer("use-cases", displayLocale, glossary);
    }

    @Override
    public ModelSection decisions(final DatasetKey datasetKey, final String displayLocale, final Glossary glossary) {
        return answer("decisions", displayLocale, glossary);
    }

    @Override
    public ModelSection actors(final DatasetKey datasetKey, final String displayLocale, final Glossary glossary) {
        return answer("actors", displayLocale, glossary);
    }

    @Override
    public ModelSection roles(final DatasetKey datasetKey, final String displayLocale, final Glossary glossary) {
        return answer("roles", displayLocale, glossary);
    }

    private ModelSection answer(final String kind, final String displayLocale, final Glossary glossary) {
        requestedLanguages.add(String.valueOf(displayLocale));
        glossaries.add(glossary);
        return answers.getOrDefault(kind, () -> new ModelSection(kind, kind, "subtitle", List.of())).get();
    }
}
