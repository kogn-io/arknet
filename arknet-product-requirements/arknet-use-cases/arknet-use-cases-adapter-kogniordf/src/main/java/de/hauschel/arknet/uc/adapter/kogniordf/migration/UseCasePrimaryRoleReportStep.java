// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package de.hauschel.arknet.uc.adapter.kogniordf.migration;

import io.kogn.rdf.terms.BlankNodeOrIRI;
import io.kogn.rdf.terms.Graph;
import io.kogn.rdf.terms.IRI;
import io.kogn.rdf.terms.Literal;
import io.kogn.rdf.terms.RDF;
import io.kogn.rdf.terms.SimpleRdf;
import io.kogn.rdf.terms.Triple;
import io.kogn.rdf.terms.vocab.VocabRdf;

import de.hauschel.arknet.persistence.SchemaMigrationStep;

/**
 * Reports each use case that holds no primary role and changes nothing: the missing role is a
 * fact about the stored model that only its author can repair. Without a report line an untouched
 * use case would not show up in the migration report at all, because the engine checks only the
 * resources a step changed.
 */
public final class UseCasePrimaryRoleReportStep implements SchemaMigrationStep {

    static final String ID = "0410-use-case-primary-role-report";

    private final RDF rdf = new SimpleRdf();
    private final IRI useCase = rdf.createIRI(V0_12_0Iris.USE_CASE);
    private final IRI primaryRole = rdf.createIRI(V0_12_0Iris.PRIMARY_ROLE);
    private final IRI identifier = rdf.createIRI(V0_12_0Iris.IDENTIFIER);

    @Override
    public String id() {
        return ID;
    }

    @Override
    public void apply(final Work work) {
        final Graph content = work.content();
        content.stream(null, VocabRdf.TYPE, useCase)
                .map(Triple::getSubject)
                .distinct()
                .filter(subject -> content.stream(subject, primaryRole, null).findAny().isEmpty())
                .map(subject -> "left unchanged, the use case has no primary role: " + label(content, subject))
                .sorted()
                .forEach(work::note);
    }

    private String label(final Graph content, final BlankNodeOrIRI subject) {
        return content.stream(subject, identifier, null)
                .map(Triple::getObject)
                .filter(Literal.class::isInstance)
                .map(object -> ((Literal) object).getLexicalForm())
                .sorted()
                .findFirst()
                .orElseGet(subject::ntriplesString);
    }
}
