// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package io.kogn.resourceengine.starter.dataset;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import org.junit.jupiter.api.Test;

import io.kogn.resourceengine.dataset.application.port.in.ResolveDataset;
import io.kogn.resourceengine.dataset.domain.Anchor;
import io.kogn.resourceengine.dataset.domain.AnchorType;
import io.kogn.resourceengine.dataset.domain.Dataset;
import io.kogn.resourceengine.dataset.domain.UnknownAnchorException;
import io.kogn.resourceengine.kernel.DatasetKey;
import io.kogn.resourceengine.mcpsupport.UnresolvedDatasetAnchorException;

/**
 * The switch-over itself, unit-tested: routing is a registry lookup on the whole anchor,
 * and everything it cannot answer is an error rather than a default.
 *
 * <p>The first test is the regression stated at its smallest. Two datasets live in
 * identically named directories at different places. The old resolver reduced each anchor to
 * {@code slug(basename(git-common-dir))} - both became {@code arknet}, both addressed one dataset,
 * and the requirements of two models ended up interleaved with nothing at either call site to
 * notice. Here the two anchors are simply two different keys.</p>
 */
class RegisteredAnchorDatasetResolverTest {

    private static final DatasetKey ARKNET = new DatasetKey(UUID.randomUUID().toString());
    private static final DatasetKey OTHER_ARKNET = new DatasetKey(UUID.randomUUID().toString());

    /** Stands in for the registry: the two anchors below are registered, nothing else is. */
    private final ResolveDataset registry = new FakeRegistry(Map.of(
            "/home/a/DEV/arknet", ARKNET,
            "/home/b/work/arknet", OTHER_ARKNET));

    private final RegisteredAnchorDatasetResolver resolver = new RegisteredAnchorDatasetResolver(registry);

    @Test
    void identicallyNamedDirectoriesInDifferentPlacesResolveToDifferentDatasets() {
        assertThat(resolver.resolve("/home/a/DEV/arknet").id()).isEqualTo(ARKNET);
        assertThat(resolver.resolve("/home/b/work/arknet").id()).isEqualTo(OTHER_ARKNET);
        assertThat(ARKNET).isNotEqualTo(OTHER_ARKNET);
    }

    @Test
    void anUnregisteredAnchorFailsAndTheMessageNamesItAndTheWayOut() {
        assertThatThrownBy(() -> resolver.resolve("/home/c/arknet"))
                .isInstanceOf(UnresolvedDatasetAnchorException.class)
                .hasMessageContaining("/home/c/arknet")
                .hasMessageContaining("dataset_add")
                .hasMessageContaining("dataset_adopt")
                .hasNoCause()
                .satisfies(e -> assertThat(e.getSuppressed()).hasAtLeastOneElementOfType(UnknownAnchorException.class))
                .satisfies(e -> assertThat(((UnresolvedDatasetAnchorException) e).anchor()).isEqualTo("/home/c/arknet"));
    }

    @Test
    void aMissingAnchorFailsRatherThanRoutingAnywhere() {
        assertThatThrownBy(() -> resolver.resolve(null))
                .isInstanceOf(UnresolvedDatasetAnchorException.class)
                .hasMessageContaining(ResourceStoreDatasetAutoConfiguration.ANCHOR_HEADER)
                .hasMessageContaining("datasetAnchor")
                .satisfies(e -> assertThat(((UnresolvedDatasetAnchorException) e).anchor()).isNull());
        assertThatThrownBy(() -> resolver.resolve("   "))
                .isInstanceOf(UnresolvedDatasetAnchorException.class);
    }

    /**
     * A missing anchor and an unknown one get different remedies on purpose: telling a caller that
     * already sent one to send one would send it hunting for a transport fault instead of
     * registering the dataset it is actually missing.
     */
    @Test
    void theTwoFailuresGiveDifferentAdvice() {
        final String missing = failureMessage(() -> resolver.resolve(null));
        final String unknown = failureMessage(() -> resolver.resolve("/home/c/arknet"));

        assertThat(missing).isNotEqualTo(unknown);
        assertThat(unknown).doesNotContain(ResourceStoreDatasetAutoConfiguration.ANCHOR_HEADER);
    }

    /**
     * An anchor's identity is its value alone - the type is descriptive metadata, never a second
     * identity axis (see {@code Anchor#equals}). A resolver that has only ever seen a raw string
     * therefore cannot get the lookup wrong by picking the wrong type for it.
     */
    @Test
    void resolvesAUrlShapedAnchorRegisteredUnderADifferentType() {
        final ResolveDataset urlRegistry = new FakeRegistry(
                Map.of("https://example.invalid/team/arknet", ARKNET), AnchorType.URL);

        assertThat(new RegisteredAnchorDatasetResolver(urlRegistry)
                .resolve("https://example.invalid/team/arknet").id())
                .isEqualTo(ARKNET);
    }

    /**
     * The resolved dataset's configured default language (issue #228) travels through {@link
     * RegisteredAnchorDatasetResolver} unchanged - the bounded contexts that need it (e.g.
     * ubiquitous-language) get it "for free" from the very same anchor resolution every tool call
     * already performs, without a second lookup.
     */
    @Test
    void resolvedDatasetCarriesTheDefaultLanguageOfTheUnderlyingDataset() {
        final ResolveDataset registryWithDefaultLanguage = anchor -> new Dataset(ARKNET, "arknet",
                List.of(new Anchor(anchor.value(), AnchorType.PATH)), null, "de");

        assertThat(new RegisteredAnchorDatasetResolver(registryWithDefaultLanguage)
                .resolve("/home/a/DEV/arknet").defaultLanguage())
                .isEqualTo("de");
    }

    private static String failureMessage(final Runnable call) {
        try {
            call.run();
            throw new AssertionError("expected the call to fail");
        } catch (final UnresolvedDatasetAnchorException e) {
            return e.getMessage();
        }
    }

    /** Minimal stand-in for the dataset component: a fixed anchor-to-dataset map. */
    private record FakeRegistry(Map<String, DatasetKey> registered, AnchorType storedType)
            implements ResolveDataset {

        FakeRegistry(Map<String, DatasetKey> registered) {
            this(registered, AnchorType.PATH);
        }

        @Override
        public Dataset resolve(final Anchor anchor) {
            return Optional.ofNullable(registered.get(anchor.value()))
                    .map(id -> new Dataset(id, id.value(), List.of(new Anchor(anchor.value(), storedType))))
                    .orElseThrow(() -> new UnknownAnchorException(anchor));
        }
    }
}
