// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package de.hauschel.arknet.mcp;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import io.kogn.rdf.dataset.RdfFormat;
import io.kogn.rdf.dataset.hosting.DatasetHandle;
import io.kogn.rdf.dataset.hosting.DatasetId;
import io.kogn.rdf.dataset.hosting.DatasetLifecycle;

import io.kogn.resourceengine.dataset.application.DatasetService;
import io.kogn.resourceengine.dataset.domain.Anchor;
import io.kogn.resourceengine.dataset.domain.AnchorType;
import io.kogn.resourceengine.kernel.DatasetKey;
import io.kogn.resourceengine.permission.User;
import io.kogn.resourceengine.resource.rendering.application.port.in.ReadResources;
import io.kogn.resourceengine.resource.rendering.application.port.in.ResourceReading;

/**
 * Starts the daemon on a store as v0.15.2 left it and reads it back. The store comes from the two updates
 * under {@code existing-store}, never from the code under test, which would write and read a changed name alike.
 */
class ExistingStoreStaysReadableTest {

    private static final String REGISTRY = "urn:arknet:system";

    private static final String EXISTING = "92ddcf29-9408-4e6a-ae49-7a8de33ec0f0";

    @TempDir
    Path storageDir;

    @BeforeEach
    void layDownTheExistingStore() {
        final DatasetLifecycle store = OnRdf4j.STORAGE.open(storageDir);
        try {
            write(store, REGISTRY, "/existing-store/registry.ru");
            write(store, EXISTING, "/existing-store/data.ru");
        } finally {
            store.shutDownAll();
        }
    }

    @Test
    void everyAnchorStillResolvesToTheDatasetWithAllItsAttributes() {
        ComposedDaemon.contextRunner().withPropertyValues("arknet.rdf.storage=" + storageDir).run(context -> {
            assertThat(context).hasNotFailed();
            final DatasetService datasets = context.getBean(DatasetService.class);

            assertThat(datasets.adoptable()).isEmpty();
            assertThat(datasets.list()).singleElement().satisfies(dataset -> {
                assertThat(dataset.id().value()).isEqualTo(EXISTING);
                assertThat(dataset.label()).isEqualTo("existing");
                assertThat(dataset.description()).isEqualTo("An existing store.");
                assertThat(dataset.defaultLanguage()).isEqualTo("en");
                assertThat(dataset.maintainedLanguages()).containsExactlyInAnyOrder("en", "de");
            });
            for (final String anchor : List.of("/home/test/existing", "/home/test/worktree")) {
                assertThat(datasets.resolve(new Anchor(anchor, AnchorType.PATH)).id().value()).as(anchor)
                        .isEqualTo(EXISTING);
            }
        });
    }

    @Test
    void theModelIsStillReadUnderItsCode() {
        ComposedDaemon.contextRunner().withPropertyValues("arknet.rdf.storage=" + storageDir).run(context -> {
            assertThat(context).hasNotFailed();

            final List<ResourceReading> read = context.getBean(ReadResources.class)
                    .read(new DatasetKey(EXISTING), User.NOT_NAMED, List.of("TERM-1"), "en", false);

            assertThat(read).singleElement().isInstanceOf(ResourceReading.Found.class);
            assertThat(read.toString()).contains("Order", "A request to buy.");
        });
    }

    @Test
    void startingTheDaemonChangesNothingInTheStore() {
        final Map<String, String> before = dumps();

        ComposedDaemon.contextRunner().withPropertyValues("arknet.rdf.storage=" + storageDir)
                .run(context -> assertThat(context).hasNotFailed());

        assertThat(dumps()).isEqualTo(before);
        assertThat(storageDir.resolve(".arknet-backups")).doesNotExist();
    }

    /** @return every statement of both datasets with its graph, sorted; the store holds no blank nodes */
    private Map<String, String> dumps() {
        final DatasetLifecycle store = OnRdf4j.STORAGE.open(storageDir);
        try {
            return Map.of(REGISTRY, dump(store, REGISTRY), EXISTING, dump(store, EXISTING));
        } finally {
            store.shutDownAll();
        }
    }

    private static String dump(final DatasetLifecycle store, final String dataset) {
        final ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (DatasetHandle handle = store.acquire(new DatasetId(dataset))) {
            handle.datasetExport().export(out, RdfFormat.NQUADS);
        }
        return out.toString(StandardCharsets.UTF_8).lines().sorted().collect(Collectors.joining("\n"));
    }

    private static void write(final DatasetLifecycle store, final String dataset, final String update) {
        try (InputStream in = ExistingStoreStaysReadableTest.class.getResourceAsStream(update);
                DatasetHandle handle = store.acquire(new DatasetId(dataset))) {
            handle.sparqlUpdate().update(new String(in.readAllBytes(), StandardCharsets.UTF_8));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
