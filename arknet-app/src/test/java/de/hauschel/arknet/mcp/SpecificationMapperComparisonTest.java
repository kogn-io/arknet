// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package de.hauschel.arknet.mcp;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Path;
import java.time.LocalDate;
import java.util.ArrayList;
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
import de.hauschel.arknet.adr.application.port.in.UpdateAdr.AdrCorrection;
import de.hauschel.arknet.adr.domain.ConsequenceType;
import de.hauschel.arknet.adr.domain.NewConsequence;
import de.hauschel.arknet.adr.domain.NewConsideredOption;
import de.hauschel.arknet.adr.domain.OptionOutcome;
import de.hauschel.arknet.bc.application.BoundedContextService;
import de.hauschel.arknet.bc.application.port.in.AddBoundedContext.NewBoundedContext;
import de.hauschel.arknet.bc.domain.BoundedContext;
import de.hauschel.arknet.bc.domain.RelationshipType;
import de.hauschel.arknet.bc.domain.Subdomain;
import de.hauschel.arknet.bc.domain.TermRelation;
import de.hauschel.arknet.mcp.report.ActorCards;
import de.hauschel.arknet.mcp.report.AdrCards;
import de.hauschel.arknet.mcp.report.BoundedContextCards;
import de.hauschel.arknet.mcp.report.ConstraintCards;
import de.hauschel.arknet.mcp.report.CoreModelSections;
import de.hauschel.arknet.mcp.report.RequirementCards;
import de.hauschel.arknet.mcp.report.RoleCards;
import de.hauschel.arknet.mcp.report.UseCaseCards;
import de.hauschel.arknet.report.adapter.resourceaccess.ResourceAccessModelSections;
import de.hauschel.arknet.report.application.ModelViews;
import de.hauschel.arknet.report.domain.ModelCard;
import de.hauschel.arknet.report.domain.ModelSection;
import de.hauschel.arknet.report.domain.ReportSections;
import de.hauschel.arknet.req.application.ConstraintService;
import de.hauschel.arknet.req.application.RequirementService;
import de.hauschel.arknet.req.application.port.in.ResolveRequirements;
import de.hauschel.arknet.req.application.port.in.AddConstraint.NewConstraint;
import de.hauschel.arknet.req.application.port.in.AddRequirement.NewRequirement;
import de.hauschel.arknet.req.domain.Constraint;
import de.hauschel.arknet.req.domain.ConstraintType;
import de.hauschel.arknet.req.domain.Priority;
import de.hauschel.arknet.req.domain.Requirement;
import de.hauschel.arknet.req.domain.RequirementType;
import de.hauschel.arknet.resource.application.port.in.ListResources;
import de.hauschel.arknet.uc.application.UseCaseService;
import de.hauschel.arknet.uc.application.port.in.AddUseCase.NewStep;
import de.hauschel.arknet.uc.application.port.in.AddUseCase.NewUseCase;
import de.hauschel.arknet.ul.application.TermService;
import de.hauschel.arknet.ul.domain.Term;

/**
 * The cards of the specification report, built from the generic read path, equal the cards the
 * component cores build over the same store. Transitional: remove with the cores (kogn-io/arknet#747);
 * once they are gone the unit tests of the mapper alone pin the mapping.
 */
class SpecificationMapperComparisonTest {

    private static final String LANGUAGE = "en";
    private static final String SECOND_LANGUAGE = "de";

    /** Enough of one kind that codes reach two digits: ROLE-10 and ADR-10 sort after ROLE-2 and ADR-2. */
    private static final int MORE_OF_A_KIND = 8;

    @TempDir
    Path storageDir;

    @TempDir
    Path workspace;

    private final ApplicationContextRunner contextRunner = new ApplicationContextRunner()
            .withUserConfiguration(ArknetMcpConfiguration.class);

    @Test
    void theCardsOfAFilledStoreAreTheCardsTheCoresBuild() {
        onStore(store -> {
            fill(store);

            for (final String locale : Arrays.asList(LANGUAGE, SECOND_LANGUAGE, null)) {
                final ReportSections viaCores = new ModelViews(coreSections(store)).of(store.project(), locale);
                final ReportSections viaEngine = new ModelViews(
                        new ResourceAccessModelSections(store.bean(ListResources.class))).of(store.project(), locale);

                // the fixture reaches the cases it is there for: two-digit codes, a second language
                assertThat(viaCores.sections()).flatExtracting(ModelSection::cards).extracting(ModelCard::code)
                        .contains("ADR-10", "ROLE-10");
                assertThat(viaCores.sections()).flatExtracting(ModelSection::cards).extracting(ModelCard::title)
                        .contains(SECOND_LANGUAGE.equals(locale) ? "Kunde kann bestellen" : "Customer can order",
                                "Nur deutsch");
                assertThat(viaCores.failures()).as(locale).isEmpty();
                assertThat(viaEngine.failures()).as(locale).isEmpty();
                assertThat(viaEngine.sections()).as(locale).hasSameSizeAs(viaCores.sections());
                for (int i = 0; i < viaCores.sections().size(); i++) {
                    assertThat(viaEngine.sections().get(i)).as(locale + " " + viaCores.sections().get(i).title())
                            .isEqualTo(viaCores.sections().get(i));
                }
            }
        });
    }

    /** The model sections as the component cores read them, wired as the report was before. */
    private static CoreModelSections coreSections(final ResourceReadOnTypedStoreDataTest.Store store) {
        final ResolveRequirements resolveRequirements = store.bean(ResolveRequirements.class);
        final BoundedContextService boundedContexts = store.bean(BoundedContextService.class);
        final AdrService adrs = store.bean(AdrService.class);
        final RoleService roles = store.bean(RoleService.class);
        return new CoreModelSections(
                store.bean(TermService.class),
                new UseCaseCards(store.bean(UseCaseService.class), resolveRequirements, roles),
                new RequirementCards(store.bean(RequirementService.class)),
                new ConstraintCards(store.bean(ConstraintService.class)),
                new BoundedContextCards(boundedContexts),
                new AdrCards(adrs, resolveRequirements, boundedContexts, adrs),
                new ActorCards(store.bean(ActorService.class)),
                new RoleCards(roles));
    }

    private static void fill(final ResourceReadOnTypedStoreDataTest.Store store) {
        final Term order = store.addTerm("Order", "A customer's request to buy.");
        final Term customer = store.addTerm("Customer", "Someone who buys.");
        final Constraint constraint = store.addConstraint();
        final RequirementService requirements = store.bean(RequirementService.class);
        final Requirement fr = requirements.add(store.project(), new NewRequirement("Customer can order",
                "The system shall let a **customer** place an order.\n\n- one\n- two", "Orders are the revenue.",
                RequirementType.FUNCTIONAL, Priority.MUST_HAVE, null, List.of("An order is stored.", "First."), null),
                LANGUAGE);
        requirements.linkTerm(store.project(), fr.code(), order.code().value(), LANGUAGE);
        requirements.linkTerm(store.project(), fr.code(), customer.code().value(), LANGUAGE);
        requirements.linkTerm(store.project(), fr.code(), store.addTerm("Basket", "Holds items.").code().value(),
                LANGUAGE);
        requirements.linkConstraint(store.project(), fr.code(), constraint.code().value(), LANGUAGE);
        final Requirement fr2 = requirements.add(store.project(), new NewRequirement("Fast", "Answers in a second.", null,
                RequirementType.NON_FUNCTIONAL, null, "Performance", List.of("Under a second."), null), LANGUAGE);
        store.bean(ConstraintService.class).add(store.project(), new NewConstraint("Law", "Keep the law.",
                ConstraintType.REGULATORY, null), LANGUAGE);
        // a second language on one requirement, and one written in the second language only
        requirements.update(store.project(), fr.code(), "Kunde kann bestellen",
                "Das System soll einen **Kunden** bestellen lassen.", null, null, null, null, null, null,
                SECOND_LANGUAGE, LANGUAGE);
        requirements.add(store.project(), new NewRequirement("Nur deutsch", "Nur auf Deutsch beschrieben.", null,
                RequirementType.FUNCTIONAL, Priority.COULD_HAVE, null, List.of("Gibt es."), null), SECOND_LANGUAGE);

        final Term invoice = store.addTerm("Invoice", "A bill.");
        final Term shipment = store.addTerm("Shipment", "A parcel on its way.");
        final Actor clerk = store.addActor("Clerk", "Files the orders.");
        final Actor auditor = store.addActor("Auditor", "Checks the books.");
        store.bean(ActorService.class).add(store.project(), new NewActor(ActorType.SYSTEM, "Shop", null, null),
                LANGUAGE);
        final String reviewer = store.bean(RoleService.class).add(store.project(), new NewRole("Reviewer",
                "Reviews the orders.", List.of(clerk.code().value(), auditor.code().value()), null), LANGUAGE)
                .role().code().value();
        final String idle = store.bean(RoleService.class)
                .add(store.project(), new NewRole("Idle", null, List.of(), null), LANGUAGE).role().code().value();
        final String boss = store.addRole("Boss", "Decides.", clerk).role().code().value();
        String tenth = boss;
        for (int i = 0; i < MORE_OF_A_KIND; i++) {
            tenth = store.addRole("Helper " + i, null, auditor).role().code().value();
        }
        store.bean(UseCaseService.class).add(store.project(), new NewUseCase("Place order",
                "Buy an order for a customer.", "Shop", "A customer arrives.", reviewer, List.of(idle, boss, tenth),
                "The shop is open.", "The order exists.",
                List.of(new NewStep(1, "Open the form for the order.",
                        List.of(fr.code().value(), fr2.code().value())),
                        new NewStep(2, "Send the form.", List.of())),
                List.of("The form is invalid.", "The shop is closed."), LANGUAGE,
                List.of(customer.code().value(), invoice.code().value(), shipment.code().value())),
                LANGUAGE);

        final BoundedContextService contexts = store.bean(BoundedContextService.class);
        final BoundedContext sales = contexts.add(store.project(), new NewBoundedContext("Sales",
                "Takes the order of a customer.", Subdomain.CORE_DOMAIN, "Team A", null), LANGUAGE);
        final BoundedContext billing = store.addBoundedContext("Billing");
        contexts.linkTerm(store.project(), sales.code(), order.code().value(), TermRelation.USES);
        contexts.linkTerm(store.project(), sales.code(), customer.code().value(), TermRelation.USES);
        contexts.linkTerm(store.project(), sales.code(), store.addTerm("Receipt", "Proof.").code().value(),
                TermRelation.DELIMITS);
        contexts.linkContext(store.project(), sales.code(), billing.code(), RelationshipType.CUSTOMER_SUPPLIER);
        contexts.linkContext(store.project(), billing.code(), sales.code(), RelationshipType.PUBLISHED_LANGUAGE);
        contexts.linkContext(store.project(), billing.code(), store.addBoundedContext("Shipping").code(), RelationshipType.ANTICORRUPTION_LAYER);

        final AdrService adrs = store.bean(AdrService.class);
        final AdrDetail first = adrs.add(store.project(), new NewAdr("Use RDF identities",
                "Orders need identities.", "Every resource is an RDF resource.",
                List.of(new NewConsequence("Links are first-class.", ConsequenceType.POSITIVE),
                        new NewConsequence("Identities need minting.", ConsequenceType.NEGATIVE)),
                List.of(new NewConsideredOption("Opaque keys", "Keys carry no meaning.", OptionOutcome.CHOSEN),
                        new NewConsideredOption("Natural keys", "Names change.", OptionOutcome.REJECTED)),
                LANGUAGE, List.of(fr.code().value(), fr2.code().value()), List.of(sales.code().value(), billing.code().value()),
                List.of(order.code().value(), customer.code().value(), invoice.code().value()), List.of()), LANGUAGE);
        final AdrDetail second = store.addAdr("Use UUIDs");
        final AdrDetail third = adrs.add(store.project(), new NewAdr("Keep a ledger", "Needs history.", "Append.",
                List.of(), List.of(), LANGUAGE, List.of(), List.of(), List.of(),
                List.of(first.adr().code().value(), second.adr().code().value())), LANGUAGE);
        // relatedTo both ways, and the first record in a second language
        adrs.update(store.project(), first.adr().code(), new AdrCorrection("RDF-Identitaeten verwenden",
                "Bestellungen brauchen Identitaeten.", "Jede Ressource ist eine RDF-Ressource.", null, null, null,
                null, null, null, SECOND_LANGUAGE, null, null, null, List.of(third.adr().code().value())), LANGUAGE);
        final List<AdrDetail> more = new ArrayList<>();
        for (int i = 0; i < MORE_OF_A_KIND; i++) {
            more.add(store.addAdr("Decision " + i));
        }
        adrs.reject(store.project(), more.get(0).adr().code(), LocalDate.of(2026, 1, 4), LANGUAGE);
        adrs.accept(store.project(), more.get(1).adr().code(), LocalDate.of(2026, 1, 5), LANGUAGE);
        adrs.deprecate(store.project(), more.get(1).adr().code(), LANGUAGE);
        adrs.accept(store.project(), first.adr().code(), LocalDate.of(2026, 1, 2), LANGUAGE);
        adrs.accept(store.project(), second.adr().code(), LocalDate.of(2026, 1, 3), LANGUAGE);
        adrs.supersede(store.project(), second.adr().code(), first.adr().code(), LANGUAGE);
        assertThat(third).isNotNull();
    }

    private void onStore(final Consumer<ResourceReadOnTypedStoreDataTest.Store> body) {
        contextRunner
                .withPropertyValues("arknet.rdf.storage=" + storageDir,
                        "arknet.report.dir=" + workspace.resolve("reports"))
                .run(context -> {
                    assertThat(context).hasNotFailed();
                    body.accept(ResourceReadOnTypedStoreDataTest.Store.registered(context, workspace, "mapper"));
                });
    }
}
