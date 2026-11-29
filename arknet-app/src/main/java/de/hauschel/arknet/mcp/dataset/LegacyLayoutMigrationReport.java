// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package de.hauschel.arknet.mcp.dataset;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Collectors;

/**
 * What step 0 of the schema migration, {@link LegacyLayoutMigration}, did with one project dataset.
 * Whether the run succeeded, and which resource the current SHACL gate rejects, the schema
 * migration's own report says; this one names what the step reshaped or did not carry over, and
 * {@link #lines()} hands that to the schema migration's report as notes.
 *
 * @param resourcesByType   the moved resources per resource type
 * @param droppedEdges      every edge not carried over, with its value: a blank node on any
 *                          property, a literal on a property whose shape requires another
 *                          resource, or an edge on a property the current model no longer has
 * @param droppedSubjects   every subject of the old component graphs that is neither a resource of a
 *                          known type nor a child of one, with the number of its triples dropped
 * @param retainedCodes     the codes of resources deleted under the earlier layout, kept out of
 *                          circulation
 * @param convertedCriteria every requirement whose acceptance criteria were stored as literals and
 *                          became criterion resources, as
 *                          {@code <code> (<iri>): <n> literal acceptance criteria became criterion
 *                          resources: 1. <text>, 2. <text>} with each text in N-Triples form
 */
public record LegacyLayoutMigrationReport(Map<String, Integer> resourcesByType, List<DroppedEdge> droppedEdges,
        List<String> droppedSubjects, List<String> retainedCodes, List<String> convertedCriteria) {

    /** Why an edge was dropped. */
    public enum DropReason {
        /** Its object is a blank node, which the versioned write path cannot name. */
        BLANK_NODE,
        /** Its object is a literal on a property whose shape requires another resource. */
        LITERAL,
        /**
         * Its property is one the current model no longer has and no tool reads or writes: the
         * {@code arkreq:primaryActor}/{@code arkreq:supportingActor} of a use case written before
         * v0.8.0, which named actors where the model now names roles.
         */
        RETIRED_PROPERTY
    }

    /**
     * One edge the migration did not carry over.
     *
     * @param subject  the IRI of the edge's subject
     * @param code     the subject's business code, {@code null} for a child resource
     * @param property the property IRI
     * @param reason   why the edge was dropped
     * @param value    the dropped object as written: a blank-node label, a literal's text with its
     *                 language tag or datatype in Turtle form, or an IRI in angle brackets followed by
     *                 the business code of the resource it names, where it has one
     */
    public record DroppedEdge(String subject, String code, String property, DropReason reason, String value) {

        /**
         * Requires every component but {@code code}.
         */
        public DroppedEdge {
            Objects.requireNonNull(subject, "subject");
            Objects.requireNonNull(property, "property");
            Objects.requireNonNull(reason, "reason");
            Objects.requireNonNull(value, "value");
        }

        /**
         * The report line of this edge.
         *
         * @return {@code [<code> ]<subject> <property> <value> (<reason>)}
         */
        public String line() {
            return (code == null ? "" : code + " ") + "<" + subject + "> <" + property + "> " + value + " ("
                    + reason.name().toLowerCase(java.util.Locale.ROOT).replace('_', ' ') + ")";
        }
    }

    /**
     * Copies the collections, so a report cannot change after it is built.
     */
    public LegacyLayoutMigrationReport {
        resourcesByType = Map.copyOf(resourcesByType);
        droppedEdges = List.copyOf(droppedEdges);
        droppedSubjects = List.copyOf(droppedSubjects);
        retainedCodes = List.copyOf(retainedCodes);
        convertedCriteria = List.copyOf(convertedCriteria);
    }

    /** @return the report of a dataset that holds no graph of the earlier layout */
    static LegacyLayoutMigrationReport nothingToMove() {
        return new LegacyLayoutMigrationReport(Map.of(), List.of(), List.of(), List.of(), List.of());
    }

    /**
     * The lines the step adds to the schema migration's report: none for a dataset in the current
     * layout, otherwise one summary line, then one line per dropped edge, reshaped requirement,
     * dropped subject and retained code.
     *
     * @return the lines
     */
    public List<String> lines() {
        if (resourcesByType.isEmpty() && droppedEdges.isEmpty() && droppedSubjects.isEmpty()
                && retainedCodes.isEmpty()) {
            return List.of();
        }
        List<String> lines = new ArrayList<>();
        lines.add(summary());
        droppedEdges.forEach(edge -> lines.add("dropped edge " + edge.line()));
        lines.addAll(convertedCriteria);
        droppedSubjects.forEach(subject -> lines.add("dropped unattached subject " + subject));
        retainedCodes.forEach(code -> lines.add("retained code of deleted resource " + code));
        return lines;
    }

    /**
     * The one-line summary of the move.
     *
     * @return the summary
     */
    public String summary() {
        String counts = resourcesByType.entrySet().stream()
                .sorted(Map.Entry.comparingByKey())
                .map(entry -> entry.getKey() + "=" + entry.getValue())
                .collect(Collectors.joining(", "));
        return "moved the storage layout up to v0.12.0 to the content graph [" + counts + "]; dropped edges: "
                + droppedEdges.size() + "; dropped unattached subjects: " + droppedSubjects.size()
                + "; retained codes of deleted resources: " + retainedCodes.size()
                + "; requirements whose literal acceptance criteria became criterion resources: "
                + convertedCriteria.size();
    }
}
