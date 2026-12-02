// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package de.hauschel.arknet.report.adapter.resourceaccess;

import java.util.List;

import de.hauschel.arknet.kernel.ResourceId;
import de.hauschel.arknet.report.domain.Glossary;
import de.hauschel.arknet.resource.application.port.in.RenderedResource;

/**
 * Reads the entries of the report's {@link Glossary}, and so of the glossary section, from the
 * rendered {@code skos:Concept} resources.
 */
final class GlossaryMapper {

    private GlossaryMapper() {
    }

    /**
     * @param term a rendered glossary term
     * @return what the report shows of it: identity, code, label and definition
     */
    static Glossary.Entry entry(final RenderedResource term) {
        return new Glossary.Entry(ResourceId.of(term.iri()), term.handle(),
                Fields.requiredText(term, ModelFields.PREF_LABEL),
                Fields.requiredText(term, ModelFields.DEFINITION));
    }

    /**
     * @param terms every rendered term of the project, in any order; a term without a label or a
     *              definition is left out, as the glossary core does not read it
     * @return what the report shows of the readable ones
     */
    static List<Glossary.Entry> entries(final List<RenderedResource> terms) {
        return Fields.readable(terms, GlossaryMapper::entry);
    }
}
