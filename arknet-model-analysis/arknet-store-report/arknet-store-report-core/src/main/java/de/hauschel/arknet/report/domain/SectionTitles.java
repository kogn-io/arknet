// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package de.hauschel.arknet.report.domain;

/**
 * The headings of the {@link ModelSection}s, kept in one place because the renderers pick a
 * section by its heading. Whoever builds a section and the renderer that selects it share the
 * constant, so renaming a heading cannot silently drop a section from a renderer that selects by
 * it - the same contract {@link CardLabels} holds for the blocks of a card.
 */
public final class SectionTitles {

    /** The use cases. */
    public static final String USE_CASES = "Use Cases";
    /** The requirements. */
    public static final String REQUIREMENTS = "Requirements";
    /** The constraints. */
    public static final String CONSTRAINTS = "Constraints";
    /** The glossary terms. */
    public static final String GLOSSARY = "Glossary";
    /** The bounded contexts. */
    public static final String BOUNDED_CONTEXTS = "Bounded Contexts";
    /** The architecture decisions. */
    public static final String ARCHITECTURE_DECISIONS = "Architecture Decisions";
    /** The actors. */
    public static final String ACTORS = "Actors";
    /** The roles. */
    public static final String ROLES = "Roles";

    private SectionTitles() {
    }
}
