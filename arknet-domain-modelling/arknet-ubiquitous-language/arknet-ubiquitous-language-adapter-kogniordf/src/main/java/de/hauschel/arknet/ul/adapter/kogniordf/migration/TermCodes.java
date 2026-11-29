// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package de.hauschel.arknet.ul.adapter.kogniordf.migration;

import java.util.Comparator;
import java.util.Optional;

import io.kogn.rdf.terms.IRI;
import io.kogn.rdf.terms.Literal;
import io.kogn.rdf.terms.ReadableGraph;
import io.kogn.rdf.terms.SimpleRdf;

/** How a step names a term in its report and orders two terms: by the code the term carries. */
final class TermCodes {

    private static final IRI IDENTIFIER = new SimpleRdf().createIRI(V0_12_0Iris.IDENTIFIER);

    private TermCodes() {
    }

    /**
     * @return the term's code ({@code TERM-3}), or its IRI if it carries none
     */
    static String name(ReadableGraph content, IRI term) {
        return code(content, term).orElse(term.getIRIString());
    }

    /**
     * Orders terms by the running number of their code; a term without a readable number comes
     * after every numbered one, and the IRI breaks a tie, so the order is total and repeatable.
     */
    static Comparator<IRI> byRunningNumber(ReadableGraph content) {
        return Comparator.<IRI>comparingLong(term -> runningNumber(content, term))
                .thenComparing(IRI::getIRIString);
    }

    private static long runningNumber(ReadableGraph content, IRI term) {
        String code = code(content, term).orElse("");
        String digits = code.substring(code.lastIndexOf('-') + 1);
        if (digits.isEmpty() || !digits.chars().allMatch(Character::isDigit)) {
            return Long.MAX_VALUE;
        }
        try {
            return Long.parseLong(digits);
        } catch (NumberFormatException tooLong) {
            return Long.MAX_VALUE;
        }
    }

    private static Optional<String> code(ReadableGraph content, IRI term) {
        return content.stream(term, IDENTIFIER, null)
                .map(triple -> triple.getObject())
                .filter(Literal.class::isInstance)
                .map(object -> ((Literal) object).getLexicalForm())
                .sorted()
                .findFirst();
    }
}
