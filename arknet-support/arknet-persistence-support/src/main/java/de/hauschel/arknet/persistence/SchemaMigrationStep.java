// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package de.hauschel.arknet.persistence;

import io.kogn.rdf.dataset.DatasetTx;
import io.kogn.rdf.terms.Graph;

/**
 * One step of the {@link SchemaMigration}: a change that brings the stored data of a project dataset
 * from the form an earlier ontology gave it to the form of a later one.
 *
 * <p>A step is identified by its {@link #id()}, which a dataset records once the step ran on it (the
 * dataset's schema state, {@link SchemaMigration#SCHEMA_GRAPH}). An id that once reached a release
 * is frozen: a correction is a new step, never a changed one. A step carries the vocabulary it reads
 * itself - an IRI it renames away is spelled out in the step, never taken from a live
 * {@code Ark*Vocabulary} constant, which already names the new IRI.</p>
 *
 * <p>A step works on {@link Work#content()}, an in-memory working copy of the dataset's content
 * graph. It may change any triple there, add resources and children; it must not remove a resource
 * as a whole. After the last step the migration compares the copy with the stored content graph and
 * publishes every resource whose slice changed. A step that reshapes the whole dataset - one that
 * reads graphs outside the content graph and clears them - gets the dataset's transaction through
 * {@link Work#tx()}. That transaction refuses a write to the content graph and every SPARQL update
 * with an {@link IllegalStateException}: the content graph changes only through the working copy,
 * and the migration publishes it.</p>
 *
 * <p>A step should do nothing on data already in its target form, so a dataset restored from a
 * backup or copied in can run it again without harm.</p>
 */
public interface SchemaMigrationStep {

    /**
     * The step's id: a four-digit sequence number, a hyphen, then lower-case letters, digits, dots
     * and hyphens ({@code 0120-actor-namespace}). Steps run in the lexical order of their ids, so the
     * number places the step among the steps of every module.
     *
     * @return the id
     */
    String id();

    /**
     * Applies the step to one dataset.
     *
     * @param work the working copy of the dataset and its transaction
     */
    void apply(Work work);

    /** What a step works on, for one dataset. */
    interface Work {

        /** @return the working copy of the dataset's content graph, changed in place */
        Graph content();

        /**
         * @return the dataset's open write transaction, for reading and clearing graphs outside the
         *         content graph; everything commits or rolls back together with the migration
         */
        DatasetTx tx();

        /**
         * @return the project's default language as the project registry in the system dataset
         *         records it, if it does - for a step that has to tag a literal; read once before the
         *         run, the project's own dataset never carries it
         */
        java.util.Optional<String> defaultLanguage();

        /**
         * Adds a line to the migration report of the dataset, for something the step changed in a
         * way the changed resources alone do not show, or left unchanged on purpose.
         *
         * @param line the line
         */
        void note(String line);
    }
}
