// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package de.hauschel.arknet.mcp.report.rendered;

import java.util.List;

import de.hauschel.arknet.kernel.ResourceId;
import de.hauschel.arknet.mcp.report.Glossary;
import de.hauschel.arknet.mcp.report.TermCards;
import de.hauschel.arknet.report.domain.ModelSection;
import de.hauschel.arknet.resource.application.port.in.RenderedResource;

/**
 * Builds the {@link Glossary} of the report, and so the glossary section, from the rendered
 * {@code skos:Concept} resources.
 */
public final class GlossaryMapper {

    private GlossaryMapper() {
    }

    /**
     * @param term a rendered glossary term
     * @return what the report shows of it: identity, code, label and definition
     */
    public static Glossary.Entry entry(final RenderedResource term) {
        return new Glossary.Entry(ResourceId.of(term.iri()), term.handle(),
                Fields.requiredText(term, ModelFields.PREF_LABEL),
                Fields.requiredText(term, ModelFields.DEFINITION));
    }

    /**
     * @param terms         every rendered term of the project, in any order; a term without a label
     *                      or a definition is left out, as the glossary core does not read it
     * @param displayLocale the language the report's prose is shown in, or {@code null}
     * @return the glossary the other sections are marked up against
     */
    public static Glossary glossary(final List<RenderedResource> terms, final String displayLocale) {
        return Glossary.ofEntries(Fields.readable(terms, GlossaryMapper::entry), displayLocale);
    }

    /**
     * @param glossary the glossary of the project
     * @return its section, the same {@link TermCards} builds
     */
    public static ModelSection section(final Glossary glossary) {
        return TermCards.section(glossary);
    }
}
