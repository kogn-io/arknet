// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package de.hauschel.arknet.bc.domain;

/**
 * Strategic DDD classification of a {@link BoundedContext}'s subdomain.
 *
 * <p>Maps to the {@code arkddd:SubdomainType} individuals the ontology enumerates
 * ({@code arkddd:CoreDomain}/{@code arkddd:SupportingDomain}/{@code arkddd:GenericDomain}), one of
 * which the out-adapter writes as the flat field {@code arkddd:subdomainType} of the context - this
 * enum lists exactly those three values, the same three {@code shapes:BoundedContext-subdomainType}
 * admits. Optional on a bounded context: the shape places no {@code sh:minCount} on
 * {@code arkddd:subdomainType}, consistent with the store-first
 * lifecycle in which the strategic classification may be decided after the context
 * itself is minted.</p>
 */
public enum Subdomain {

    /** The differentiating heart of the business - worth the most modelling effort. */
    CORE_DOMAIN,

    /** Necessary but not differentiating - supports the core. */
    SUPPORTING_DOMAIN,

    /** A solved problem, often off-the-shelf software. */
    GENERIC_DOMAIN
}
