// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package de.hauschel.arknet.mcp;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.file.Files;
import java.nio.file.Path;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

import io.kogn.rdf.dataset.hosting.DatasetHandle;
import io.kogn.rdf.dataset.hosting.DatasetId;
import io.kogn.rdf.dataset.hosting.DatasetLifecycle;

import io.kogn.resourceengine.kernel.DisplayLocale;
import io.kogn.resourceengine.kernel.ProjectId;
import io.kogn.resourceengine.mcpsupport.ProjectResolver;
import io.kogn.resourceengine.mcpsupport.UnresolvedProjectAnchorException;
import io.kogn.resourceengine.persistence.StorageBackend;
import io.kogn.resourceengine.persistence.StoreReader;
import io.kogn.resourceengine.resource.adapter.mcp.ResourceReadMcpTools;
import io.kogn.resourceengine.project.adapter.mcp.ProjectMcpTools;
import io.kogn.resourceengine.project.application.ProjectService;
import io.kogn.resourceengine.project.domain.Anchor;
import io.kogn.resourceengine.project.domain.AnchorType;
import io.kogn.resourceengine.project.domain.OwnProjectDeletionException;
import io.kogn.resourceengine.project.domain.Project;
import io.kogn.resourceengine.project.domain.UnconfirmedProjectDeletionException;

/**
 * Verifies the composition root wiring in isolation: {@link ComposedDaemon the daemon wiring}
 * must assemble the project registry, the resolver and the tool beans from just the
 * {@code arknet.rdf.storage} property.
 *
 * <p>Uses {@link ApplicationContextRunner} to load only this configuration - the full
 * Spring AI MCP server auto-configuration and its HTTP transport are out of scope here.</p>
 */
class ArknetMcpConfigurationTest {

    @TempDir
    Path storageDir;

    /**
     * Where a test keeps directories it registers as anchors - apart from {@link #storageDir},
     * whose subdirectories the store itself lists as datasets.
     */
    @TempDir
    Path workspace;

    private final ApplicationContextRunner contextRunner = ComposedDaemon.contextRunner();

    /**
     * The daemon opens its store itself, which must not get ahead of the check: neither the storage
     * lock nor the store may have touched the location when the start is refused.
     */
    @Test
    void refusesToStartWithoutAStorageBackendBeforeTouchingTheStorageLocation() {
        ComposedDaemon.withoutBackend()
                .withPropertyValues("arknet.rdf.storage=" + storageDir)
                .run(context -> {
                    assertThat(context).getFailure().hasMessageContaining("No complete storage backend");
                    assertThat(storageDir).isEmptyDirectory();
                });
    }

    /**
     * Every IRI setting is checked before the storage lock is taken, and so before the startup migration
     * can rewrite a dataset for a daemon that then does not start.
     */
    @ParameterizedTest
    @CsvSource({
            "arknet.iri.resource-base, ''", "arknet.iri.resource-base, urn:x",
            "arknet.iri.graph-base, ''", "arknet.iri.graph-base, urn:x",
            "arknet.iri.registry-base, ''", "arknet.iri.registry-base, urn:x",
            "arknet.iri.server-agent, ''", "arknet.iri.server-agent, urn:x"})
    void refusesToStartOnAMissingOrInvalidIriSettingBeforeTouchingTheStorageLocation(
            final String setting, final String value) {
        contextRunner
                .withPropertyValues("arknet.rdf.storage=" + storageDir, setting + "=" + value)
                .run(context -> {
                    assertThat(context).getFailure()
                            .hasStackTraceContaining(setting + (value.isEmpty() ? " is not set" : " is invalid"));
                    assertThat(storageDir).isEmptyDirectory();
                });
    }

    /** The second backend's bean is named like the parameter of the daemon's own store opening. */
    @Test
    void refusesToStartWithTwoStorageBackendsBeforeTouchingTheStorageLocation() {
        contextRunner
                .withPropertyValues("arknet.rdf.storage=" + storageDir)
                .withBean("storageBackend", StorageBackend.class, () -> OnRdf4j.STORAGE)
                .run(context -> {
                    assertThat(context).getFailure().hasMessageContaining("More than one storage backend");
                    assertThat(storageDir).isEmptyDirectory();
                });
    }

    /**
     * The project hexagon round-trips through the composition root: a registered
     * project is listed back by the service.
     *
     * <p>Split from a formerly bundled test (issue #118) that also re-asserted "the registered
     * anchor resolves back to its own project" - dropped here as redundant, since {@link
     * #resolvesProjectIdByLookingUpARegisteredAnchor()} already covers exactly that behaviour,
     * through the {@link ProjectResolver} bean every tool call actually routes on.</p>
     */
    @Test
    void wiresProjectHexagonAndListsARegisteredProject() {
        contextRunner
                .withPropertyValues(
                        "arknet.rdf.storage=" + storageDir)
                .run(context -> {
                    assertThat(context).hasNotFailed();
                    assertThat(context).hasSingleBean(ProjectMcpTools.class);

                    ProjectService service = context.getBean(ProjectService.class);
                    Anchor anchor = new Anchor("/home/somebody/DEV/arknet", AnchorType.PATH);
                    Project registered = service.register("arknet", anchor, null, null, null, null);

                    assertThat(service.list()).containsExactly(registered);
                });
    }

    /**
     * The registry write target of the project hexagon: a registered project's entry
     * lands in the reserved system dataset, not in a project dataset.
     */
    @Test
    void wiresProjectHexagonAndWritesTheRegistryToTheReservedSystemDataset() {
        contextRunner
                .withPropertyValues(
                        "arknet.rdf.storage=" + storageDir)
                .run(context -> {
                    assertThat(context).hasNotFailed();
                    assertThat(context).hasSingleBean(ProjectMcpTools.class);

                    ProjectService service = context.getBean(ProjectService.class);
                    Anchor anchor = new Anchor("/home/somebody/DEV/arknet", AnchorType.PATH);
                    service.register("arknet", anchor, null, null, null, null);

                    DatasetLifecycle lifecycle = context.getBean(DatasetLifecycle.class);
                    assertThat(graphSize(lifecycle, ProjectId.RESERVED_SYSTEM_DATASET,
                            ArknetIris.REGISTRY.registryGraph()))
                            .as("the registry belongs in the reserved system dataset")
                            .isPositive();
                });
    }

    /**
     * The self-description write target of the project hexagon: it lands in the
     * project's <em>own</em> dataset, going through the same shared {@link
     * io.kogn.rdf.dataset.hosting.DatasetLifecycle} bean as every other hexagon - so this also
     * pins that the reserved dataset coexists with the project datasets in one store rather than
     * needing a second one.
     */
    @Test
    void wiresProjectHexagonAndWritesTheSelfDescriptionToTheProjectsOwnDataset() {
        contextRunner
                .withPropertyValues(
                        "arknet.rdf.storage=" + storageDir)
                .run(context -> {
                    assertThat(context).hasNotFailed();
                    assertThat(context).hasSingleBean(ProjectMcpTools.class);

                    ProjectService service = context.getBean(ProjectService.class);
                    Anchor anchor = new Anchor("/home/somebody/DEV/arknet", AnchorType.PATH);
                    Project registered = service.register("arknet", anchor, null, null, null, null);

                    DatasetLifecycle lifecycle = context.getBean(DatasetLifecycle.class);
                    assertThat(graphSize(lifecycle, registered.id().value(),
                            ArknetIris.REGISTRY.identityGraph()))
                            .as("the self-description belongs in the project's own dataset, "
                                    + "so a restored backup carries its identity with it")
                            .isPositive();
                });
    }

    /** The registry must not be duplicated into the project's own dataset alongside the self-description. */
    @Test
    void wiresProjectHexagonAndDoesNotDuplicateTheRegistryIntoTheProjectsDataset() {
        contextRunner
                .withPropertyValues(
                        "arknet.rdf.storage=" + storageDir)
                .run(context -> {
                    assertThat(context).hasNotFailed();
                    assertThat(context).hasSingleBean(ProjectMcpTools.class);

                    ProjectService service = context.getBean(ProjectService.class);
                    Anchor anchor = new Anchor("/home/somebody/DEV/arknet", AnchorType.PATH);
                    Project registered = service.register("arknet", anchor, null, null, null, null);

                    DatasetLifecycle lifecycle = context.getBean(DatasetLifecycle.class);
                    assertThat(graphSize(lifecycle, registered.id().value(),
                            ArknetIris.REGISTRY.registryGraph()))
                            .as("the registry must not be duplicated into the project's dataset")
                            .isZero();
                });
    }

    /** Without the registered predicate an actor would lose its label in every type-agnostic read. */
    @Test
    void theStoreReadPathLabelsAResourceByItsArknetName() {
        contextRunner
                .withPropertyValues(
                        "arknet.rdf.storage=" + storageDir)
                .run(context -> {
                    ProjectId project = new ProjectId("label-test");
                    new SubmitSeed(context.getBean(DatasetLifecycle.class))
                            .create(project, "a arkact:HumanActor ; arknet:name \"Fred\"@en");

                    assertThat(context.getBean(StoreReader.class).readSnapshot(project).resources())
                            .singleElement()
                            .satisfies(actor -> assertThat(actor.label(DisplayLocale.DEFAULT)).contains("Fred"));
                });
    }

    /**
     * The migration path for data written before the registered-anchor model, end to end - and the reason adoption is a
     * tool rather than a startup routine.
     *
     * <p>The setup is the real situation: a dataset already sits under the id {@code arknet}, the
     * slug the old resolver derived from a directory basename, and holds this project's whole model.
     * Nothing points at it. The server cannot repair that by itself - the slug is not invertible, so
     * it cannot know which of possibly several {@code .../arknet} directories once produced it, and
     * guessing is precisely what registered anchors remove. The person at the keyboard supplies the missing
     * half by naming the dataset; the anchor arrives from their client as it always does.</p>
     *
     * <p>What must hold afterwards is that no data moved: the requirement written before adoption
     * reads back through the ordinary routing path, under the same business code, addressed only by
     * the anchor (pre-existing ids stay valid opaque values and simply gain the
     * anchors they were always reached by).</p>
     */
    @Test
    void adoptsAPreAdr016DatasetSoItsExistingDataStaysReachableByAnchor() {
        contextRunner
                .withPropertyValues("arknet.rdf.storage=" + storageDir)
                .run(context -> {
                    assertThat(context).hasNotFailed();
                    ProjectId legacy = new ProjectId("arknet");
                    String before = new SubmitSeed(context.getBean(DatasetLifecycle.class)).create(legacy,
                            "a arkreq:FunctionalRequirement ;"
                                    + " dcterms:title \"Written before the registered-anchor model\"@en ;"
                                    + " dcterms:description"
                                    + " \"The system shall keep data written under a derived id reachable.\"@en ;"
                                    + " arkreq:acceptanceCriterion [ arknet:position 1 ;"
                                    + " arkreq:criterionText \"The requirement survives adoption\"@en ]");

                    ProjectService projects = context.getBean(ProjectService.class);
                    ProjectResolver resolver = context.getBean(ProjectResolver.class);

                    assertThat(projects.adoptable())
                            .as("a dataset nothing points at is offered for adoption")
                            .contains(legacy);
                    assertThatThrownBy(() -> resolver.resolve("/home/a/DEV/arknet"))
                            .as("and is unreachable until somebody claims it")
                            .isInstanceOf(UnresolvedProjectAnchorException.class);

                    Project adopted = projects.adopt(
                            legacy, "arknet", new Anchor("/home/a/DEV/arknet", AnchorType.PATH));

                    assertThat(adopted.id()).as("the dataset keeps its identity").isEqualTo(legacy);
                    assertThat(projects.adoptable()).doesNotContain(legacy);

                    assertThat(context.getBean(ResourceReadMcpTools.class)
                            .resourceGet(null, before, null, null, "/home/a/DEV/arknet"))
                            .as("the data written before adoption reads back through the routing path")
                            .contains(before, "Written before the registered-anchor model");
                });
    }

    /**
     * {@code project_delete} end to end over the real store (kogn-io/arknet#576): a project whose
     * anchor directory no longer exists on disk, holding one requirement, is refused without
     * confirmation and deleted with it from a session working in another project, which itself is
     * refused as a target - afterwards {@code project_list} shows neither the project
     * nor its dataset as unregistered, and a call with its anchor fails as not registered.
     */
    @Test
    void projectDeleteRemovesAProjectWhoseAnchorIsGoneFromDiskTogetherWithItsDataset() {
        contextRunner
                .withPropertyValues("arknet.rdf.storage=" + storageDir)
                .run(context -> {
                    assertThat(context).hasNotFailed();
                    ProjectService projects = context.getBean(ProjectService.class);
                    ProjectMcpTools tools = context.getBean(ProjectMcpTools.class);
                    ProjectResolver resolver = context.getBean(ProjectResolver.class);
                    DatasetLifecycle lifecycle = context.getBean(DatasetLifecycle.class);
                    Path checkout = Files.createDirectories(workspace.resolve("arknet-plugin"));
                    Project doomed = projects.register("arknet-plugin",
                            new Anchor(checkout.toString(), AnchorType.PATH), null, null, null, null);
                    Project kept = projects.register("arknet",
                            new Anchor("/home/a/DEV/arknet", AnchorType.PATH), null, null, null, null);
                    new SubmitSeed(lifecycle).create(doomed.id(), "a arkreq:FunctionalRequirement ;"
                            + " dcterms:title \"Doomed\"@en ;"
                            + " dcterms:description \"This requirement goes with its project.\"@en ;"
                            + " arkreq:acceptanceCriterion [ arknet:position 1 ;"
                            + " arkreq:criterionText \"It is gone afterwards\"@en ]");
                    Files.delete(checkout);

                    assertThatThrownBy(() -> tools.delete(null, "arknet-plugin", null, null))
                            .as("a project holding model resources needs an explicit confirmation")
                            .isInstanceOf(UnconfirmedProjectDeletionException.class)
                            .hasMessageContaining("1 arkreq:");
                    assertThat(projects.findById(doomed.id())).isPresent();

                    assertThatThrownBy(() -> tools.delete(null, "arknet", true, "/home/a/DEV/arknet"))
                            .as("the project the call itself works in is never deleted, confirmed or not")
                            .isInstanceOf(OwnProjectDeletionException.class);
                    assertThat(projects.findById(kept.id())).isPresent();

                    String answer = tools.delete(null, "arknet-plugin", true, "/home/a/DEV/arknet");

                    assertThat(answer).contains("Deleted project arknet-plugin", doomed.id().value());
                    assertThat(projects.list()).containsExactly(kept);
                    assertThat(tools.list())
                            .doesNotContain("arknet-plugin")
                            .doesNotContain(doomed.id().value());
                    assertThat(lifecycle.list()).doesNotContain(new DatasetId(doomed.id().value()));
                    assertThatThrownBy(() -> resolver.resolve(checkout.toString()))
                            .as("the deleted project's anchor is no longer registered")
                            .isInstanceOf(UnresolvedProjectAnchorException.class);
                });
    }

    /** Counts the statements of one named graph in one dataset, straight from the store. */
    private static long graphSize(DatasetLifecycle lifecycle, String datasetId, String graphIri) {
        try (DatasetHandle handle = lifecycle.acquire(new DatasetId(datasetId))) {
            return handle.sparqlQuery()
                    .select("SELECT ?s ?p ?o WHERE { GRAPH <" + graphIri + "> { ?s ?p ?o } }")
                    .count();
        }
    }

    /**
     * The switch-over itself, wired end to end: the {@link ProjectResolver} bean every model
     * hexagon routes on answers by looking the anchor up in the registry.
     *
     * <p>Three assertions, one per property the anchor model turns on. A registered anchor resolves to
     * <em>its own</em> project, so a call lands where its data is. An unregistered anchor fails
     * instead of resolving, so a typo or a copied client config cannot silently open a second
     * store. And no anchor at all fails too, rather than falling back to the daemon's working
     * directory - which is what the deleted property used to configure.</p>
     *
     * <p>The second assertion is the one that closes the anchor-collision problem at this level: the two anchors
     * differ only in their parent directory and share a basename. Under the old resolver both
     * slugged to {@code arknet} and hit the same dataset; here the unregistered one has no answer
     * at all.</p>
     */
    @Test
    void resolvesProjectIdByLookingUpARegisteredAnchor() {
        contextRunner
                .withPropertyValues("arknet.rdf.storage=" + storageDir)
                .run(context -> {
                    assertThat(context).hasNotFailed();
                    ProjectService projects = context.getBean(ProjectService.class);
                    Project registered = projects.register(
                            "arknet", new Anchor("/home/a/DEV/arknet", AnchorType.PATH), null, null, null, null);

                    ProjectResolver resolver = context.getBean(ProjectResolver.class);

                    assertThat(resolver.resolve("/home/a/DEV/arknet").id())
                            .as("a registered anchor resolves to its own project")
                            .isEqualTo(registered.id());
                    assertThatThrownBy(() -> resolver.resolve("/home/b/other/arknet"))
                            .as("an identically named directory elsewhere is unknown, not the same "
                                    + "project - the same-basename collision this design closes")
                            .isInstanceOf(UnresolvedProjectAnchorException.class)
                            .hasMessageContaining("/home/b/other/arknet");
                    assertThatThrownBy(() -> resolver.resolve(null))
                            .as("no anchor is an error, never the server's own working directory")
                            .isInstanceOf(UnresolvedProjectAnchorException.class);
                });
    }
}
