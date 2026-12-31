// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package de.hauschel.arknet.mcp;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.file.Path;
import java.util.List;
import java.util.function.Consumer;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.ApplicationContext;

import io.kogn.rdf.dataset.hosting.DatasetLifecycle;

import io.kogn.resourceengine.kernel.DatasetKey;
import io.kogn.resourceengine.permission.User;
import io.kogn.resourceengine.resource.application.SubmitService;
import io.kogn.resourceengine.resource.domain.SubmitRejectedException;
import io.kogn.resourceengine.resource.rendering.application.ReadService;
import io.kogn.resourceengine.resource.rendering.application.port.in.RenderedField;
import io.kogn.resourceengine.resource.rendering.application.port.in.RenderedResource;
import io.kogn.resourceengine.resource.rendering.application.port.in.RenderedValue;
import io.kogn.resourceengine.resource.rendering.application.port.in.ResourceReading;

/**
 * The regression proof: the model contexts (requirements, glossary, use cases, actors and roles)
 * wired by {@link ComposedDaemon the daemon wiring} must share the <em>single</em> {@link DatasetLifecycle}
 * bean, so a use case can strictly resolve its requirement/role references against the very
 * resources an earlier document wrote, and the context's own read side sees them (ADR-37/
 * kogn-io/arknet#405 Part C - a use case's role reference used to be an actor reference resolved
 * by name; the proof now names the role by its {@code ROLE-N} code).
 *
 * <p>Every earlier adapter test ran each context on its own in-memory lifecycle, which is
 * exactly what hid the store-lock/isolation bug: cross-context lookup was never exercised over
 * a shared store. Here the documents are submitted over the context's lifecycle bean, one
 * document per resource type, and read back through the context's own {@link ReadService}.</p>
 */
class CrossBoundedContextStoreWiringTest {

    /** The dataset all documents write into here. */
    private static final DatasetKey DATASET = new DatasetKey("cross-bc");

    private static final String REQ = "https://w3id.org/arknet/requirements#";

    private static final String REQUIREMENT = "a arkreq:FunctionalRequirement ;"
            + " dcterms:title \"Customer can order\"@en ;"
            + " dcterms:description \"The system shall let a customer place an order.\"@en ;"
            + " arkreq:acceptanceCriterion [ arknet:position 1 ;"
            + " arkreq:criterionText \"An order is placed and confirmed\"@en ]";

    @TempDir
    Path storageDir;

    private final ApplicationContextRunner contextRunner = ComposedDaemon.contextRunner();

    @Test
    void wiresASingleSharedDatasetLifecycleAndTheResourceAccess() {
        contextRunner
                .withPropertyValues(
                        "arknet.rdf.storage=" + storageDir)
                .run(context -> {
                    assertThat(context).hasNotFailed();
                    // One shared lifecycle, and the write and read side of the resource access wired.
                    assertThat(context).hasSingleBean(DatasetLifecycle.class);
                    assertThat(context).hasSingleBean(SubmitService.class);
                    assertThat(context).hasSingleBean(ReadService.class);
                });
    }

    /**
     * Shared setup for the domain-resolution assertions below: a requirement and a role, each in
     * its own document, into the same shared dataset store, then a use case naming that FR and that
     * role by their codes - the engine resolves both to opaque identities before the use case is
     * written. The context's read side reads the resolved cross-context edges back (looked up by
     * code), so the resolved identity, not a label, is what the reference carries.
     *
     * <p>Split from a formerly bundled test (issue #118) that mixed this domain-resolution proof
     * with the wiring assertions now in {@link #wiresASingleSharedDatasetLifecycleAndTheResourceAccess()}.</p>
     */
    private void assertOnResolvedUseCaseRoundTrip(final Consumer<ResolvedUseCaseRoundTrip> assertion) {
        contextRunner
                .withPropertyValues(
                        "arknet.rdf.storage=" + storageDir)
                .run(context -> {
                    assertThat(context).hasNotFailed();
                    SubmitSeed seed = new SubmitSeed(context.getBean(DatasetLifecycle.class));

                    String fr = seed.create(DATASET, REQUIREMENT);
                    String role = seed.create(DATASET, "a arkact:Role ; arknet:name \"Customer\"@en");
                    String useCase = seed.create(DATASET, "a arkreq:UseCase ; dcterms:title \"Place order\"@en ;"
                            + " arkreq:goal \"Customer places an order\"@en ; arkreq:primaryRole <" + role + "> ;"
                            + " oslc_rm:satisfies <" + fr + "> ; arkreq:mainStep [ arknet:position 1 ;"
                            + " arkreq:stepText \"Customer selects items and confirms\"@en ; arkreq:realises <" + fr
                            + "> ]");

                    assertion.accept(new ResolvedUseCaseRoundTrip(read(context, useCase), read(context, role).iri(),
                            read(context, fr).iri()));
                });
    }

    /** The use case as the context reads it back, plus the opaque identities of its role and FR. */
    private record ResolvedUseCaseRoundTrip(RenderedResource useCase, String roleIri, String requirementIri) { }

    @Test
    void useCaseResolvesTheRoleWrittenByTheOtherContextOverTheSharedStore() {
        assertOnResolvedUseCaseRoundTrip(roundTrip ->
                assertThat(references(roundTrip.useCase().fields(), REQ + "primaryRole"))
                        .containsExactly(roundTrip.roleIri()));
    }

    @Test
    void useCaseResolvesTheRequirementWrittenByTheOtherContextOverTheSharedStore() {
        assertOnResolvedUseCaseRoundTrip(roundTrip ->
                assertThat(children(roundTrip.useCase().fields(), REQ + "mainStep")).singleElement()
                        .satisfies(step -> assertThat(references(step.fields(), REQ + "realises"))
                                .containsExactly(roundTrip.requirementIri())));
    }

    @Test
    void useCaseWithUnknownReferencesIsRejectedWithDidacticMessageAndNothingPersisted() {
        contextRunner
                .withPropertyValues(
                        "arknet.rdf.storage=" + storageDir)
                .run(context -> {
                    assertThat(context).hasNotFailed();
                    SubmitSeed seed = new SubmitSeed(context.getBean(DatasetLifecycle.class));

                    // The role exists, but the referenced requirement FR-1 was never created:
                    // strict resolution of the step's realises edge must abort on the unknown FR.
                    String role = seed.create(DATASET, "a arkact:Role ; arknet:name \"Customer\"@en");

                    assertThatThrownBy(() -> seed.create(DATASET, "a arkreq:UseCase ; dcterms:title \"Broken\"@en ;"
                            + " arkreq:goal \"Unresolvable requirement\"@en ; arkreq:primaryRole <" + role + "> ;"
                            + " oslc_rm:satisfies <FR-1> ; arkreq:mainStep [ arknet:position 1 ;"
                            + " arkreq:stepText \"does something\"@en ; arkreq:realises <FR-1> ]"))
                            .isInstanceOf(SubmitRejectedException.class)
                            .hasMessageContaining("FR-1");

                    assertThat(context.getBean(ReadService.class)
                            .list(DATASET, User.NOT_NAMED, "UseCase", null, null, false, 0).resources()).isEmpty();
                });
    }

    /**
     * The same proof for the requirement -&gt; glossary-term edge: a term written in one document,
     * a later document adds the requirement's {@code usesTerm} edge to it by code over the shared
     * store, and the context's read side reads the edge back.
     */
    @Test
    void requirementLinksATermWrittenByTheOtherContextOverTheSharedStore() {
        contextRunner
                .withPropertyValues(
                        "arknet.rdf.storage=" + storageDir)
                .run(context -> {
                    assertThat(context).hasNotFailed();
                    SubmitSeed seed = new SubmitSeed(context.getBean(DatasetLifecycle.class));

                    String fr = seed.create(DATASET, REQUIREMENT);
                    String order = seed.create(DATASET, "a skos:Concept ; skos:prefLabel \"Order\"@en ;"
                            + " skos:definition \"A customer's request to buy.\"@en");

                    seed.submit(DATASET, "[] a arkres:AddTo ; arkres:object <" + fr + "> ;"
                            + " arkres:field arkreq:usesTerm ; arkres:value <" + order + "> .\n");

                    assertThat(references(read(context, fr).fields(), REQ + "usesTerm"))
                            .containsExactly(read(context, order).iri());
                });
    }

    /**
     * A term code that no concept carries must abort the link with a message naming it and
     * persist nothing - the store never holds a dangling {@code arkreq:usesTerm}.
     */
    @Test
    void linkingAnUnknownTermIsRejectedWithDidacticMessageAndNothingPersisted() {
        contextRunner
                .withPropertyValues(
                        "arknet.rdf.storage=" + storageDir)
                .run(context -> {
                    assertThat(context).hasNotFailed();
                    SubmitSeed seed = new SubmitSeed(context.getBean(DatasetLifecycle.class));

                    String fr = seed.create(DATASET, REQUIREMENT);

                    assertThatThrownBy(() -> seed.submit(DATASET, "[] a arkres:AddTo ; arkres:object <" + fr + "> ;"
                            + " arkres:field arkreq:usesTerm ; arkres:value <TERM-99> .\n"))
                            .isInstanceOf(SubmitRejectedException.class)
                            .hasMessageContaining("TERM-99");

                    assertThat(references(read(context, fr).fields(), REQ + "usesTerm")).isEmpty();
                });
    }

    /** Reads one resource by its code through the context's own read side. */
    private static RenderedResource read(final ApplicationContext context, final String code) {
        List<ResourceReading> readings = context.getBean(ReadService.class).read(DATASET, User.NOT_NAMED,
                List.of(code), null, false);
        assertThat(readings).singleElement().isInstanceOf(ResourceReading.Found.class);
        return ((ResourceReading.Found) readings.getFirst()).resource();
    }

    /** The IRIs a field of the given predicate references. */
    private static List<String> references(final List<RenderedField> fields, final String predicate) {
        return values(fields, predicate).stream().filter(RenderedValue.Reference.class::isInstance)
                .map(value -> ((RenderedValue.Reference) value).iri()).toList();
    }

    /** The child resources a field of the given predicate holds. */
    private static List<RenderedValue.Child> children(final List<RenderedField> fields, final String predicate) {
        return values(fields, predicate).stream().filter(RenderedValue.Child.class::isInstance)
                .map(RenderedValue.Child.class::cast).toList();
    }

    private static List<RenderedValue> values(final List<RenderedField> fields, final String predicate) {
        return fields.stream().filter(field -> field.iri().equals(predicate))
                .flatMap(field -> field.values().stream()).toList();
    }
}
