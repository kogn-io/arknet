// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package de.hauschel.arknet.mcp;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.boot.test.context.assertj.AssertableApplicationContext;

import io.kogn.rdf.dataset.hosting.DatasetHandle;
import io.kogn.rdf.dataset.hosting.DatasetId;
import io.kogn.rdf.dataset.hosting.DatasetLifecycle;

import io.kogn.resourceengine.dataset.adapter.kogniordf.RegistryIris;
import io.kogn.resourceengine.dataset.application.DatasetService;
import io.kogn.resourceengine.dataset.application.port.out.DatasetContents;
import io.kogn.resourceengine.dataset.domain.Anchor;
import io.kogn.resourceengine.dataset.domain.AnchorType;
import io.kogn.resourceengine.kernel.DatasetKey;
import io.kogn.resourceengine.persistence.ExportIris;
import io.kogn.resourceengine.persistence.StoreIris;
import io.kogn.resourceengine.resource.application.port.in.SubmitDocument;

/**
 * Pins every IRI the daemon writes under the settings of its {@code application.properties} against
 * the value existing stores hold. A changed one would hide stored data: datasets would no longer be
 * found, model graphs no longer read.
 *
 * <p>Every expected value is spelled out on purpose. Deriving one from a setting or a constant of the
 * production code would let it change together with what it guards.</p>
 */
class ArknetIrisStayTheSameTest {

    private static final String PREFIXES = "@prefix arkres: <https://w3id.org/arknet/resource#> .\n"
            + "@prefix skos: <http://www.w3.org/2004/02/skos/core#> .\n";

    private static final String TERM = PREFIXES
            + "[] a arkres:Create ; arkres:object _:t .\n"
            + "_:t a skos:Concept ; skos:prefLabel \"Order\"@en ; skos:definition \"A request to buy.\"@en .\n";

    @TempDir
    Path storageDir;

    @Test
    void theConfiguredNamesAreTheOnesExistingStoresHold() {
        ComposedDaemon.contextRunner().withPropertyValues("arknet.rdf.storage=" + storageDir).run(context -> {
            assertThat(context).hasNotFailed();
            StoreIris store = context.getBean(StoreIris.class);
            assertThat(List.of(store.resourceBase(), store.contentGraph(), store.schemaGraph(),
                    store.schemaStep("0910-x"), store.retainedCodesGraph()))
                    .containsExactly(
                            "https://w3id.org/arknet/id/",
                            "https://w3id.org/arknet/model/content",
                            "https://w3id.org/arknet/model/schema",
                            "https://w3id.org/arknet/model/schema/step/0910-x",
                            "https://w3id.org/arknet/model/retained-codes");
            RegistryIris registry = context.getBean(RegistryIris.class);
            assertThat(List.of(registry.registryGraph(), registry.identityGraph()))
                    .containsExactly(
                            "https://w3id.org/arknet/model/project-registry",
                            "https://w3id.org/arknet/model/project-identity");
            assertThat(context.getBean(ExportIris.class)).isEqualTo(new ExportIris(
                    "https://w3id.org/arknet/model/export-metadata",
                    "https://w3id.org/arknet/export/",
                    "https://w3id.org/arknet/agent/arknet"));
        });
    }

    /** The anchor IRI was read off the code that still had the base built in. */
    @Test
    void whatTheDaemonWritesCarriesTheseNames() {
        ComposedDaemon.contextRunner().withPropertyValues("arknet.rdf.storage=" + storageDir).run(context -> {
            // given
            assertThat(context).hasNotFailed();
            DatasetKey dataset = context.getBean(DatasetService.class).register("pinned",
                    new Anchor("/home/test/project", AnchorType.PATH), null, null, "en", null).id();
            SubmitDocument submit = context.getBean(SubmitDocument.class);
            String iri = submit.submit(dataset, TERM).changes().getFirst().iri();
            assertThat(iri).matches("https://w3id\\.org/arknet/id/[0-9a-f-]{36}");

            // when
            submit.submit(dataset, PREFIXES + "[] a arkres:Delete ; arkres:object <" + iri + "> .\n");
            submit.submit(dataset, TERM);

            // then
            String datasetIri = "<https://w3id.org/arknet/project/" + dataset.value() + ">";
            String anchorIri =
                    "<https://w3id.org/arknet/anchor/aaf5a165cf1a324660a2eadef9c6d95138459b8bf70cfcc6109129c89bf96433>";
            assertThat(ask(context, DatasetKey.RESERVED_REGISTRY_DATASET,
                    "GRAPH <https://w3id.org/arknet/model/project-registry> { " + datasetIri
                            + " <https://w3id.org/arknet/project#anchor> " + anchorIri + " }")).isTrue();
            assertThat(ask(context, dataset.value(),
                    "GRAPH <https://w3id.org/arknet/model/project-identity> { " + datasetIri
                            + " <https://w3id.org/arknet/project#anchor> " + anchorIri + " }")).isTrue();
            for (String graph : List.of("content", "schema", "retained-codes")) {
                assertThat(ask(context, dataset.value(),
                        "GRAPH <https://w3id.org/arknet/model/" + graph + "> { ?s ?p ?o }")).as(graph).isTrue();
            }
            assertThat(export(context, dataset)).contains(
                    "<https://w3id.org/arknet/model/export-metadata> {",
                    "<https://w3id.org/arknet/export/",
                    "<https://w3id.org/arknet/agent/arknet>");
        });
    }

    private static boolean ask(final AssertableApplicationContext context, final String dataset,
            final String pattern) {
        try (DatasetHandle handle = context.getBean(DatasetLifecycle.class).acquire(new DatasetId(dataset))) {
            return handle.sparqlQuery().ask("ASK { " + pattern + " }");
        }
    }

    private static String export(final AssertableApplicationContext context, final DatasetKey dataset) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        context.getBean(DatasetContents.class).export(dataset, out);
        return out.toString(StandardCharsets.UTF_8);
    }
}
