// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package de.hauschel.arknet.ul.adapter.kogniordf.migration;

import java.util.List;

/**
 * The IRIs the glossary's schema migration steps read and write, frozen as release 0.12.0 stored
 * them. A step heals data written by that release, so it must not follow a later rename of a
 * vocabulary constant: none of these is taken from an {@code Ark*Vocabulary} class.
 *
 * <p>The {@code process#} IRIs of the former actor facet of a term stand here as well, so this
 * module needs no dependency on the actor ontology.</p>
 */
final class V0_12_0Iris {

    private static final String SKOS = "http://www.w3.org/2004/02/skos/core#";
    private static final String PROCESS = "https://w3id.org/arknet/process#";
    private static final String DDD = "https://w3id.org/arknet/ddd#";

    static final String RDF_TYPE = "http://www.w3.org/1999/02/22-rdf-syntax-ns#type";
    static final String IDENTIFIER = "http://purl.org/dc/terms/identifier";

    static final String CONCEPT = SKOS + "Concept";
    static final String PREF_LABEL = SKOS + "prefLabel";
    static final String DEFINITION = SKOS + "definition";
    static final String XSD_STRING = "http://www.w3.org/2001/XMLSchema#string";
    static final String RELATED = SKOS + "related";
    static final String BROADER = SKOS + "broader";
    static final String IN_SCHEME = SKOS + "inScheme";

    static final String ACTOR = PROCESS + "Actor";
    static final String HUMAN_ACTOR = PROCESS + "HumanActor";
    static final String SYSTEM_ACTOR = PROCESS + "SystemActor";
    static final String LEGAL_ACTOR = PROCESS + "LegalActor";
    static final String GROUP_ACTOR = PROCESS + "GroupActor";
    static final String ACTOR_ROLE = PROCESS + "actorRole";

    static final String UBIQUITOUS_LANGUAGE_TERM = DDD + "ubiquitousLanguageTerm";
    static final String DELIMITS_TERM = DDD + "delimitsTerm";
    static final String REQUIREMENTS_USES_TERM = "https://w3id.org/arknet/requirements#usesTerm";
    static final String ARCHITECTURE_USES_TERM = "https://w3id.org/arknet/architecture#usesTerm";

    /** The actor types a glossary term could carry before actors became a resource of their own. */
    static final List<String> ACTOR_TYPES = List.of(ACTOR, HUMAN_ACTOR, SYSTEM_ACTOR, LEGAL_ACTOR, GROUP_ACTOR);

    /** The edges onto a term that make it a glossary term and say nothing about an actor. */
    static final List<String> GLOSSARY_EDGES = List.of(BROADER, RELATED, UBIQUITOUS_LANGUAGE_TERM, DELIMITS_TERM,
            REQUIREMENTS_USES_TERM, ARCHITECTURE_USES_TERM);

    private V0_12_0Iris() {
    }
}
