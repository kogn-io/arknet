// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package de.hauschel.arknet.bc.adapter.kogniordf.migration;

/**
 * The IRIs the bounded contexts' schema migration steps read, frozen as release 0.12.0 stored them.
 * A step heals data written by that release, so it must not follow a later rename of a vocabulary
 * constant: none of these is taken from an {@code Ark*Vocabulary} class.
 */
final class V0_12_0Iris {

    private static final String DDD = "https://w3id.org/arknet/ddd#";

    static final String RDF_TYPE = "http://www.w3.org/1999/02/22-rdf-syntax-ns#type";
    static final String IDENTIFIER = "http://purl.org/dc/terms/identifier";

    static final String BOUNDED_CONTEXT = DDD + "BoundedContext";
    static final String NAME = "https://w3id.org/arknet/core#name";
    static final String DOMAIN_VISION = DDD + "domainVision";
    static final String PART_OF = DDD + "partOf";
    static final String SUBDOMAIN = DDD + "Subdomain";
    static final String SUBDOMAIN_TYPE = DDD + "subdomainType";
    static final String CORE_DOMAIN = DDD + "CoreDomain";
    static final String SUPPORTING_DOMAIN = DDD + "SupportingDomain";
    static final String GENERIC_DOMAIN = DDD + "GenericDomain";

    static final String CONTEXT_RELATIONSHIP = DDD + "ContextRelationship";
    static final String UPSTREAM = DDD + "upstream";
    static final String DOWNSTREAM = DDD + "downstream";
    static final String RELATIONSHIP_TYPE = DDD + "relationshipType";

    private V0_12_0Iris() {
    }
}
