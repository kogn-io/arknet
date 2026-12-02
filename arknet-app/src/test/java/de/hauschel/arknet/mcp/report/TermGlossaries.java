// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package de.hauschel.arknet.mcp.report;

import java.util.List;

import de.hauschel.arknet.report.domain.Glossary;
import de.hauschel.arknet.ul.domain.Term;

/** The report's glossary of the glossary core's terms, for the card builders of the cores. */
final class TermGlossaries {

    private TermGlossaries() {
    }

    static List<Glossary.Entry> entries(final List<Term> terms) {
        return terms.stream()
                .map(term -> new Glossary.Entry(term.id().value(), term.code().value(), term.prefLabel(),
                        term.definition()))
                .toList();
    }

    static Glossary of(final List<Term> terms) {
        return of(terms, null);
    }

    static Glossary of(final List<Term> terms, final String textLanguage) {
        return Glossary.ofEntries(entries(terms), textLanguage);
    }
}
