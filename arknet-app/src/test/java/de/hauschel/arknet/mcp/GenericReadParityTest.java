// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package de.hauschel.arknet.mcp;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Path;
import java.util.List;
import java.util.function.Consumer;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

import de.hauschel.arknet.adr.adapter.mcp.AdrMcpTools;
import de.hauschel.arknet.adr.application.port.in.AdrDetail;
import de.hauschel.arknet.bc.adapter.mcp.BoundedContextMcpTools;
import de.hauschel.arknet.bc.domain.BoundedContext;
import de.hauschel.arknet.req.adapter.mcp.RequirementMcpTools;
import de.hauschel.arknet.req.application.RequirementService;
import de.hauschel.arknet.req.domain.Requirement;
import de.hauschel.arknet.ul.adapter.mcp.UbiquitousLanguageMcpTools;
import de.hauschel.arknet.ul.domain.Term;

/**
 * The acceptance of kogn-io/arknet#743: every fact a type-specific {@code *_get} or {@code *_list}
 * shows is reachable through the generic {@code resource_get} and {@code resource_list}. For each
 * type the typed answer and the generic answer are read over the same data; each fact is first
 * asserted on the typed answer, so the list of facts stays tied to what the typed tool shows, then
 * on the generic answer. The wording differs, the facts do not.
 */
class GenericReadParityTest {

    private static final String LANGUAGE = "en";

    @TempDir
    Path storageDir;

    @TempDir
    Path workspace;

    private final ApplicationContextRunner contextRunner = new ApplicationContextRunner()
            .withUserConfiguration(ArknetMcpConfiguration.class);

    @Test
    void aRequirementShowsTheSameFactsThroughResourceGetAndResourceList() {
        onStore(store -> {
            // given
            Term term = store.addTerm("Order", "A customer's request to buy.");
            Requirement fr = store.addRequirement();
            store.bean(RequirementService.class).linkTerm(store.project(), fr.code(), term.code().value(), LANGUAGE);
            String code = fr.code().value();

            // when
            String typed = store.bean(RequirementMcpTools.class).get(null, code, null, store.anchor());
            String generic = store.get(code);

            // then
            assertFacts(typed, generic, code, "Customer can order", "The system shall let a customer place an order.",
                    "First.", "Second.", term.code().value());
            assertThat(generic.indexOf("First.")).isLessThan(generic.indexOf("Second."));
            assertListed(store.bean(RequirementMcpTools.class).list(null, null, store.anchor()),
                    store.list("FunctionalRequirement", null, null, null), code, "Customer can order");
        });
    }

    @Test
    void aTermShowsTheSameFactsThroughResourceGetAndResourceList() {
        onStore(store -> {
            // given
            Term term = store.addTerm("Order", "A customer's request to buy.");
            String code = term.code().value();

            // when
            String typed = store.bean(UbiquitousLanguageMcpTools.class).get(null, code, null, store.anchor());
            String generic = store.get(code);

            // then
            assertFacts(typed, generic, code, "Order", "A customer's request to buy.");
            assertListed(store.bean(UbiquitousLanguageMcpTools.class).list(null, null, store.anchor()),
                    store.list("Concept", null, null, null), code, "Order");
        });
    }

    @Test
    void aBoundedContextShowsTheSameFactsThroughResourceGetAndResourceList() {
        onStore(store -> {
            // given
            BoundedContext context = store.addBoundedContext("Modelling");
            String code = context.code().value();

            // when
            String typed = store.bean(BoundedContextMcpTools.class).get(null, code, null, store.anchor());
            String generic = store.get(code);

            // then
            assertFacts(typed, generic, code, "Modelling", "Keeps the model consistent.");
            assertListed(store.bean(BoundedContextMcpTools.class).list(null, null, store.anchor()),
                    store.list("BoundedContext", null, null, null), code, "Modelling");
        });
    }

    @Test
    void aDecisionShowsTheSameFactsThroughResourceGetAndResourceList() {
        onStore(store -> {
            // given
            AdrDetail adr = store.addAdr("Use RDF identities");
            String code = adr.adr().code().value();

            // when
            String typed = store.bean(AdrMcpTools.class).get(null, code, null, store.anchor());
            String generic = store.get(code);

            // then
            assertFacts(typed, generic, code, "Use RDF identities", "Resources need identities.",
                    "Every resource is an RDF resource.", "Links are first-class.");
            assertListed(store.bean(AdrMcpTools.class).list(null, null, store.anchor()),
                    store.list("ArchitectureDecisionRecord", null, null, null), code, "Use RDF identities");
        });
    }

    private static void assertFacts(final String typed, final String generic, final String... facts) {
        for (final String fact : facts) {
            assertThat(typed).as("typed answer shows %s", fact).contains(fact);
            assertThat(generic).as("generic answer shows %s", fact).contains(fact);
        }
    }

    private static void assertListed(final String typed, final String generic, final String code,
            final String title) {
        assertThat(typed).contains(code).contains(title);
        assertThat(generic).contains(code).contains(title);
    }

    private void onStore(final Consumer<ResourceReadOnTypedStoreDataTest.Store> body) {
        contextRunner
                .withPropertyValues("arknet.rdf.storage=" + storageDir,
                        "arknet.report.dir=" + workspace.resolve("reports"))
                .run(context -> {
                    assertThat(context).hasNotFailed();
                    body.accept(ResourceReadOnTypedStoreDataTest.Store.registered(context, workspace, "parity"));
                });
    }
}
