// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package de.hauschel.arknet.report.domain;

/**
 * The labels of the blocks the card builders put on their {@link ModelCard}s, kept in one place
 * because a renderer that picks blocks by purpose (e.g. the specification renderer) matches
 * on them. Builder and renderer share the constant, so renaming a label cannot silently drop a
 * block from a renderer that selects by it.
 */
public final class CardLabels {

    /** Free-text description of an actor, role or requirement. */
    public static final String DESCRIPTION = "Description";
    /** A requirement's reason. */
    public static final String RATIONALE = "Rationale";
    /** A requirement's quality category. */
    public static final String QUALITY_CATEGORY = "Quality category";
    /** A constraint's statement. */
    public static final String STATEMENT = "Statement";
    /** A glossary term's definition. */
    public static final String DEFINITION = "Definition";
    /** The actors filling a role; a role nobody fills carries {@link #UNFILLED}. */
    public static final String FILLED_BY = "Filled by";
    /** The text of {@link #FILLED_BY} for a role nobody fills. */
    public static final String UNFILLED = "(unfilled)";
    /** A use case's goal. */
    public static final String GOAL = "Goal";
    /** A use case's scope. */
    public static final String SCOPE = "Scope";
    /** A use case's trigger. */
    public static final String TRIGGER = "Trigger";
    /** A use case's primary role. */
    public static final String PRIMARY_ROLE = "Primary role";
    /** A use case's supporting roles. */
    public static final String SUPPORTING_ROLES = "Supporting roles";
    /** A use case's precondition. */
    public static final String PRECONDITION = "Precondition";
    /** A use case's postcondition. */
    public static final String POSTCONDITION = "Postcondition";
    /** A use case's ordered main flow. */
    public static final String MAIN_FLOW = "Main flow";
    /** A requirement's acceptance criteria, as a bullet list. */
    public static final String ACCEPTANCE_CRITERIA = "Acceptance criteria";
    /** A use case's extensions, as a bullet list. */
    public static final String EXTENSIONS = "Extensions";
    /** A decision's consequences, as a bullet list. */
    public static final String CONSEQUENCES = "Consequences";
    /** A decision's considered options, as a bullet list. */
    public static final String CONSIDERED_OPTIONS = "Considered options";

    private CardLabels() {
    }
}
