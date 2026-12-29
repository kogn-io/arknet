// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package io.kogn.resourceengine.project.adapter.kogniordf;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Set;

import io.kogn.resourceengine.kernel.ProjectId;
import io.kogn.resourceengine.kernel.UuidResourceIdFactory;
import io.kogn.resourceengine.project.domain.Anchor;

/**
 * The IRIs the project registry writes, under the two bases the application names: the subjects of
 * projects and anchors, and the two graphs their records lie in. The local names are fixed here; there
 * is no default for either base.
 *
 * <p>The registry finds a project by the IRI these bases yield. Changing one over an existing store
 * makes its projects unfindable until the former value is set again.</p>
 *
 * @param registryBase the base of the IRIs of projects, anchors and exports, in the form of
 *                     {@link UuidResourceIdFactory#requireBase}
 * @param graphBase    the base of the names of the internal graphs, in the same form
 */
public record RegistryIris(String registryBase, String graphBase) {

    private static final HexFormat HEX = HexFormat.of();

    /**
     * @throws IllegalArgumentException if a base is not of the expected form
     */
    public RegistryIris {
        UuidResourceIdFactory.requireBase(registryBase);
        UuidResourceIdFactory.requireBase(graphBase);
    }

    /** @return the graph of the registry, inside the reserved system dataset */
    public String registryGraph() {
        return graphBase + "project-registry";
    }

    /**
     * The graph of a project's self-description, inside that project's own dataset. No model: the
     * generic read path leaves it out, see {@link ArkprjVocabulary}.
     *
     * @return the graph IRI
     */
    public String identityGraph() {
        return graphBase + "project-identity";
    }

    /**
     * The graphs this component keeps in a project dataset that are no model: a dataset holding
     * nothing else counts as empty.
     *
     * @return the graph IRIs
     */
    public Set<String> infrastructureGraphs() {
        return Set.of(identityGraph());
    }

    /** @return the base of the IRI minted for each export of a project */
    public String exportBase() {
        return registryBase + "export/";
    }

    /** Maps a project's opaque identity to the subject IRI both write paths persist it under. */
    String projectIri(ProjectId id) {
        return projectBase() + id.value();
    }

    /** Inverse of {@link #projectIri}: strips the base prefix to recover the opaque identity. */
    ProjectId projectIdOf(String iri) {
        if (!iri.startsWith(projectBase())) {
            throw new IllegalStateException("not a project IRI (missing prefix " + projectBase() + "): " + iri);
        }
        return new ProjectId(iri.substring(projectBase().length()));
    }

    /**
     * Maps an anchor's opaque value to its deterministic subject IRI - see {@link ProjectGraphs} for
     * why this is a hash rather than a minted identity.
     */
    String anchorIri(Anchor anchor) {
        return registryBase + "anchor/" + HEX.formatHex(sha256(anchor.value()));
    }

    private String projectBase() {
        return registryBase + "project/";
    }

    private static byte[] sha256(String value) {
        try {
            return MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8));
        } catch (NoSuchAlgorithmException e) {
            // SHA-256 is part of the algorithm set every JDK's default security providers are
            // required to offer (JCA baseline) - this can only fail if the runtime itself is
            // misconfigured, never as a function of the anchor value.
            throw new IllegalStateException("SHA-256 must be available on every JVM", e);
        }
    }
}
