// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package de.hauschel.arknet.mcp;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.function.Consumer;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

import de.hauschel.arknet.actor.application.ActorService;
import de.hauschel.arknet.actor.application.RoleService;
import de.hauschel.arknet.actor.application.port.in.AddActor.NewActor;
import de.hauschel.arknet.actor.application.port.in.AddRole.NewRole;
import de.hauschel.arknet.actor.domain.Actor;
import de.hauschel.arknet.actor.domain.ActorType;
import de.hauschel.arknet.adr.application.AdrService;
import de.hauschel.arknet.adr.application.port.in.AddAdr.NewAdr;
import de.hauschel.arknet.adr.application.port.in.AdrDetail;
import de.hauschel.arknet.adr.domain.ConsequenceType;
import de.hauschel.arknet.adr.domain.NewConsequence;
import de.hauschel.arknet.adr.domain.NewConsideredOption;
import de.hauschel.arknet.adr.domain.OptionOutcome;
import de.hauschel.arknet.bc.domain.BoundedContext;
import de.hauschel.arknet.req.application.ConstraintService;
import de.hauschel.arknet.req.application.RequirementService;
import de.hauschel.arknet.req.application.port.in.AddConstraint.NewConstraint;
import de.hauschel.arknet.req.application.port.in.AddRequirement.NewRequirement;
import de.hauschel.arknet.req.domain.Constraint;
import de.hauschel.arknet.req.domain.ConstraintType;
import de.hauschel.arknet.req.domain.Priority;
import de.hauschel.arknet.req.domain.Requirement;
import de.hauschel.arknet.req.domain.RequirementType;
import de.hauschel.arknet.ul.domain.Term;
import de.hauschel.arknet.uc.application.UseCaseService;
import de.hauschel.arknet.uc.application.port.in.AddUseCase.NewStep;
import de.hauschel.arknet.uc.application.port.in.AddUseCase.NewUseCase;
import de.hauschel.arknet.uc.domain.UseCase;

/**
 * What a type-specific {@code *_get} or {@code *_list} showed is reachable through the generic
 * {@code resource_get} and {@code resource_list} (the acceptance of kogn-io/arknet#743, measured
 * against the typed tools before they were removed). Covered are the eight former typed read
 * families: requirement, constraint, glossary term, bounded context, decision, use case, actor and
 * role. For each, the data is written through the typed services and the fixed set of facts the typed
 * tool showed is asserted on the generic answer. A fact is a field value, a status or priority, a
 * child with its position, or an edge to another resource by code.
 *
 * <p>What the typed list showed beyond code and title is asserted against {@code resource_list} with
 * {@code full=true}, which renders each resource as {@code resource_get} does; the compact listing
 * is asserted for code, title and status only. Facts not in the set are not covered.</p>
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
    void aRequirementShowsStatusPriorityRationaleCriteriaInOrderAndEdges() {
        onStore(store -> {
            // given
            Term term = store.addTerm("Order", "A customer's request to buy.");
            Constraint constraint = store.addConstraint();
            Requirement fr = store.bean(RequirementService.class).add(store.project(),
                    new NewRequirement("Customer can order", "The system shall let a customer place an order.",
                            "Orders are the revenue.", RequirementType.FUNCTIONAL, Priority.MUST_HAVE, null,
                            List.of("First.", "Second."), null), LANGUAGE);
            store.bean(RequirementService.class).linkTerm(store.project(), fr.code(), term.code().value(), LANGUAGE);
            store.bean(RequirementService.class).linkConstraint(store.project(), fr.code(),
                    constraint.code().value(), LANGUAGE);
            String code = fr.code().value();

            // when
            String generic = store.get(code);

            // then
            Fact[] facts = {Fact.same(code), Fact.same("Customer can order"),
                    Fact.same("The system shall let a customer place an order."), Fact.same("Orders are the revenue."),
                    new Fact("FUNCTIONAL", "Functional Requirement"), new Fact("PROPOSED", "arkreq:Proposed"),
                    new Fact("MUST_HAVE", "arkreq:MustHave"), Fact.same("First."), Fact.same("Second."),
                    Fact.same(term.code().value()), Fact.same(constraint.code().value())};
            assertFacts(generic, facts);
            assertInOrder(generic, "First.", "Second.");
            assertListed(store.list("FunctionalRequirement", null, true, null), store.list("FunctionalRequirement", null,
                            null, null), code, "Customer can order", "Proposed",
                    Arrays.stream(facts).filter(fact -> !fact.typed().equals(term.code().value()))
                            .toArray(Fact[]::new));
        });
    }

    @Test
    void aConstraintShowsTypeStatementAndTheRequirementConstrainedByIt() {
        onStore(store -> {
            // given
            Constraint constraint = store.addConstraint();
            Requirement fr = store.addRequirement();
            store.bean(RequirementService.class).linkConstraint(store.project(), fr.code(),
                    constraint.code().value(), LANGUAGE);
            String code = constraint.code().value();

            // when
            String generic = store.get(code);

            // then
            Fact[] facts = {Fact.same(code), Fact.same("Use Java"), Fact.same("The system runs on Java."),
                    new Fact("TECHNICAL", "Technical Constraint")};
            assertFacts(generic, facts);
            assertThat(generic).contains("Incoming").contains(fr.code().value());
            assertListed(store.list("TechnicalConstraint", null, true, null), store.list("TechnicalConstraint", null,
                            null, null), code, "Use Java", null, facts);
        });
    }

    @Test
    void aTermShowsTheSameFactsThroughResourceGetAndResourceList() {
        onStore(store -> {
            // given
            Term term = store.addTerm("Order", "A customer's request to buy.");
            String code = term.code().value();

            // when
            String generic = store.get(code);

            // then
            Fact[] facts = {Fact.same(code), Fact.same("Order"), Fact.same("A customer's request to buy.")};
            assertFacts(generic, facts);
            assertListed(store.list("Concept", null, true, null), store.list("Concept", null, null, null), code, "Order",
                    null, facts);
        });
    }

    @Test
    void aBoundedContextShowsTheSameFactsThroughResourceGetAndResourceList() {
        onStore(store -> {
            // given
            BoundedContext context = store.addBoundedContext("Modelling");
            String code = context.code().value();

            // when
            String generic = store.get(code);

            // then
            Fact[] facts = {Fact.same(code), Fact.same("Modelling"), Fact.same("Keeps the model consistent.")};
            assertFacts(generic, facts);
            assertListed(store.list("BoundedContext", null, true, null), store.list("BoundedContext", null, null, null),
                    code, "Modelling", null, facts);
        });
    }

    @Test
    void aDecisionShowsStatusConsequencesAndConsideredOptionsInOrder() {
        onStore(store -> {
            // given
            AdrDetail adr = store.bean(AdrService.class).add(store.project(), new NewAdr("Use RDF identities",
                    "Resources need identities.", "Every resource is an RDF resource.",
                    List.of(new NewConsequence("Links are first-class.", ConsequenceType.POSITIVE),
                            new NewConsequence("Identities need minting.", ConsequenceType.NEGATIVE)),
                    List.of(new NewConsideredOption("Opaque keys", "Keys carry no meaning.", OptionOutcome.CHOSEN),
                            new NewConsideredOption("Natural keys", "Names change.", OptionOutcome.REJECTED)),
                    null, List.of(), List.of(), List.of(), List.of()), LANGUAGE);
            String code = adr.adr().code().value();

            // when
            String generic = store.get(code);

            // then
            Fact[] facts = {Fact.same(code), Fact.same("Use RDF identities"), Fact.same("Resources need identities."),
                    Fact.same("Every resource is an RDF resource."), new Fact("PROPOSED", "arkarch:Proposed"),
                    Fact.same("Links are first-class."), new Fact("POSITIVE", "arkarch:Positive"),
                    Fact.same("Identities need minting."), new Fact("NEGATIVE", "arkarch:Negative"),
                    Fact.same("Opaque keys"), Fact.same("Keys carry no meaning."), new Fact("CHOSEN", "arkarch:Chosen"),
                    Fact.same("Natural keys"), Fact.same("Names change."), new Fact("REJECTED", "Rejected")};
            assertFacts(generic, facts);
            assertInOrder(generic, "Links are first-class.", "Identities need minting.");
            assertInOrder(generic, "Opaque keys", "Natural keys");
            // the typed list showed code, status and name only; the generic one shows them compact and full
            assertListed(store.list("ADR", null, true, null),
                    store.list("ADR", null, null, null), code, "Use RDF identities",
                    "Proposed", new Fact[] {Fact.same(code), Fact.same("Use RDF identities"),
                            new Fact("PROPOSED", "arkarch:Proposed")});
        });
    }

    @Test
    void aUseCaseShowsStepsInOrderTheirRequirementEdgeExtensionsAndRole() {
        onStore(store -> {
            // given
            Actor actor = store.addActor("Clerk", "Files the orders.");
            String roleCode = store.addRole("Reviewer", "Reviews the orders.", actor).role().code().value();
            Requirement fr = store.addRequirement();
            UseCase useCase = store.bean(UseCaseService.class).add(store.project(), new NewUseCase("Place order",
                    "Buy a thing.", "Shop", "A customer arrives.", roleCode, List.of(), "The shop is open.",
                    "The order exists.",
                    List.of(new NewStep(1, "Open the form.", List.of(fr.code().value())),
                            new NewStep(2, "Send the form.", List.of())),
                    List.of("The form is invalid."), LANGUAGE), LANGUAGE);
            String code = useCase.code().value();

            // when
            String generic = store.get(code);

            // then
            Fact[] facts = {Fact.same(code), Fact.same("Place order"), Fact.same("Buy a thing."),
                    Fact.same("Shop"), Fact.same("A customer arrives."), Fact.same("The shop is open."),
                    Fact.same("The order exists."), Fact.same("Open the form."), Fact.same("Send the form."),
                    Fact.same("The form is invalid."), Fact.same(fr.code().value()), Fact.same(roleCode)};
            assertFacts(generic, facts);
            assertInOrder(generic, "Open the form.", "Send the form.");
            // the step's edge sits under the step that holds it, not after the second one
            assertInOrder(generic, "Open the form.", fr.code().value() + " \"Customer can order\"",
                    "Send the form.");
            assertListed(store.list("UseCase", null, true, null), store.list("UseCase", null, null, null), code,
                    "Place order", null, new Fact[] {Fact.same(code), Fact.same("Place order"),
                            Fact.same("Buy a thing."), Fact.same("Open the form."), Fact.same("Send the form."),
                            Fact.same("The form is invalid.")});
        });
    }

    @Test
    void anActorShowsTypeDescriptionAndTheRoleItFills() {
        onStore(store -> {
            // given
            Actor actor = store.addActor("Clerk", "Files the orders.");
            String roleCode = store.addRole("Reviewer", "Reviews the orders.", actor).role().code().value();
            String code = actor.code().value();

            // when
            String generic = store.get(code);

            // then
            Fact[] facts = {Fact.same(code), Fact.same("Clerk"), Fact.same("Files the orders."),
                    new Fact("HUMAN", "Human Actor")};
            assertFacts(generic, facts);
            assertThat(generic).contains("Incoming").contains(roleCode);
            assertListed(store.list("HumanActor", null, true, null), store.list("HumanActor", null, null, null), code,
                    "Clerk", null, facts);
        });
    }

    @Test
    void aRoleShowsDescriptionTheActorFillingItAndTheUseCaseNamingIt() {
        onStore(store -> {
            // given
            Actor actor = store.addActor("Clerk", "Files the orders.");
            String code = store.addRole("Reviewer", "Reviews the orders.", actor).role().code().value();
            UseCase useCase = store.bean(UseCaseService.class).add(store.project(), new NewUseCase("Place order",
                    "Buy a thing.", null, null, code, List.of(), null, null,
                    List.of(new NewStep(1, "Open the form.", List.of())), List.of(), LANGUAGE), LANGUAGE);

            // when
            String generic = store.get(code);

            // then
            Fact[] facts = {Fact.same(code), Fact.same("Reviewer"), Fact.same("Reviews the orders."),
                    Fact.same(actor.code().value())};
            assertFacts(generic, facts);
            assertThat(generic).contains("Incoming").contains(useCase.code().value());
            assertListed(store.list("Role", null, true, null), store.list("Role", null, null, null), code, "Reviewer",
                    null, facts);
        });
    }

    /**
     * One fact, spelled once as the removed type-specific tool showed it and once as the generic one
     * shows it; only the generic spelling is asserted, the typed one records where the fact came from.
     */
    private record Fact(String typed, String generic) {

        static Fact same(final String text) {
            return new Fact(text, text);
        }
    }

    private static void assertFacts(final String generic, final Fact... facts) {
        for (final Fact fact : facts) {
            assertThat(generic).as("generic answer shows %s", fact.generic()).contains(fact.generic());
        }
    }

    private static void assertInOrder(final String answer, final String... parts) {
        int from = 0;
        for (final String part : parts) {
            int at = answer.indexOf(part, from);
            assertThat(at).as("%s after position %d in:%n%s", part, from, answer).isNotNegative();
            from = at + part.length();
        }
    }

    /**
     * The full generic listing shows the facts; the compact generic listing shows code, title and,
     * where the type has one, the status.
     */
    private static void assertListed(final String fullList, final String compactList,
            final String code, final String title, final String status, final Fact[] listFacts) {
        for (final Fact fact : listFacts) {
            assertThat(fullList).as("full listing shows %s", fact.generic()).contains(fact.generic());
        }
        assertThat(compactList).contains(code).contains(title);
        if (status != null) {
            assertThat(compactList).contains(status);
        }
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
