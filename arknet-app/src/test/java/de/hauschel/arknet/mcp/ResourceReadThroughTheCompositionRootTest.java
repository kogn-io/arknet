// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package de.hauschel.arknet.mcp;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.function.Consumer;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.boot.test.context.assertj.AssertableApplicationContext;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

import io.kogn.rdf.dataset.hosting.DatasetHandle;
import io.kogn.rdf.dataset.hosting.DatasetId;
import io.kogn.rdf.dataset.hosting.DatasetLifecycle;
import io.kogn.rdf.terms.BlankNode;
import io.kogn.rdf.terms.Graph;
import io.kogn.rdf.terms.RDF;
import io.kogn.rdf.terms.SimpleRdf;

import de.hauschel.arknet.kernel.ProjectId;
import de.hauschel.arknet.mcpsupport.ProjectResolver;
import de.hauschel.arknet.mcpsupport.UnresolvedProjectAnchorException;
import de.hauschel.arknet.persistence.ContentGraph;
import de.hauschel.arknet.prj.application.ProjectService;
import de.hauschel.arknet.prj.domain.Anchor;
import de.hauschel.arknet.prj.domain.AnchorType;
import de.hauschel.arknet.resource.adapter.mcp.ResourceListMcpTools;
import de.hauschel.arknet.resource.adapter.mcp.ResourceReadMcpTools;
import de.hauschel.arknet.resource.adapter.mcp.TextSearchMcpTools;
import de.hauschel.arknet.resource.application.port.in.SubmitResult;
import de.hauschel.arknet.resource.application.port.in.SubmittedChange;

/**
 * {@code resource_get}, {@code resource_history}, {@code resource_list} and {@code text_search} over
 * data written through {@code submit} and over data written past it, through the beans of {@link ArknetMcpConfiguration}:
 * what {@code store_overview}'s drill-down, an agent
 * checking context relationships and an earlier store layout rely on.
 *
 * <p>Takes over the {@code resource_get}/{@code resource_history} cases of
 * {@code StoreReportToolsTest} from the time both tools lived in the composition root.</p>
 */
class ResourceReadThroughTheCompositionRootTest {

    private static final String LANGUAGE = "en";
    private static final String DCTERMS = "http://purl.org/dc/terms/";
    private static final String ARKREQ = "https://w3id.org/arknet/requirements#";
    private static final String ARKARCH = "https://w3id.org/arknet/architecture#";
    private static final String SKOS = "http://www.w3.org/2004/02/skos/core#";
    private static final String RDF_TYPE = "http://www.w3.org/1999/02/22-rdf-syntax-ns#type";
    /** A requirement of an earlier layout: an IRI under the instance namespace, an untagged title. */
    private static final String LEGACY_FR = "https://w3id.org/arknet/model/requirement/FR-7";
    /** A requirement of an earlier layout without a business code, label or any other field. */
    private static final String LEGACY_NO_CODE = "https://w3id.org/arknet/model/requirement/no-code";

    @TempDir
    Path storageDir;

    @TempDir
    Path workspace;

    private final ApplicationContextRunner contextRunner = new ApplicationContextRunner()
            .withUserConfiguration(ArknetMcpConfiguration.class);

    @Test
    void aTypedRequirementReadsWithStatusCriteriaInOrderTermLabelAndTimes() {
        onStore(store -> {
            // given
            Created term = store.addTerm("Order", "A customer's request to buy.");
            Created fr = store.addRequirement();
            store.link(fr, "arkreq:usesTerm", term);

            // when
            String byCode = store.get(fr.code());
            String byIri = store.get(fr.iri());

            // then
            assertThat(byCode).startsWith("# FR-1 [").contains("\"Customer can order\"@en")
                    .contains("IRI: <" + fr.iri() + ">")
                    .contains("Status: arkreq:Proposed")
                    .contains("Created: ").contains("Last changed: ")
                    .contains(term.code() + " \"Order\"");
            assertThat(byCode.indexOf("\"First.\"@en")).isPositive().isLessThan(byCode.indexOf("\"Second.\"@en"));
            assertThat(byIri).isEqualTo(byCode);
            assertThat(byCode).doesNotContain(" NOT FOUND");
        });
    }

    @Test
    void severalHandlesReadInOneCallAndAnUnknownOneDoesNotFailTheOthers() {
        onStore(store -> {
            // given
            Created term = store.addTerm("Order", "A customer's request to buy.");
            Created fr = store.addRequirement();

            // when
            String answer = store.get(fr.code() + ", FR-999 " + term.code());

            // then
            assertThat(answer.indexOf("# FR-1 [")).isZero();
            assertThat(answer).contains("\n# FR-999 NOT FOUND\n- no resource carries the code FR-999\n");
            assertThat(answer.indexOf("# FR-999 NOT FOUND")).isLessThan(answer.indexOf("# " + term.code()));
        });
    }

    /**
     * An agent checks a context relationship by reading the bounded context: the relationship
     * resource points at it, carries no code and no label field, and appears in the incoming
     * section under its IRI and type label; read by that IRI, it shows the relationship type.
     */
    @Test
    void aBoundedContextListsTheRelationshipPointingAtItAndTheRelationshipReadsByItsIri() {
        onStore(store -> {
            // given
            Created upstream = store.addBoundedContext("Modelling");
            Created downstream = store.addBoundedContext("Reporting");
            String relationshipIri = store.create("a arkddd:ContextRelationship ;"
                    + " arkddd:relationshipType arkddd:Conformist ; arkddd:upstream <" + upstream.iri() + "> ;"
                    + " arkddd:downstream <" + downstream.iri() + ">").iri();

            // when
            String context = store.get(downstream.code());
            String edge = store.get(relationshipIri);

            // then
            String incoming = context.substring(context.indexOf("## Incoming (what points here)"));
            assertThat(incoming).contains(relationshipIri);
            assertThat(edge).startsWith("# " + relationshipIri + " [")
                    .contains(upstream.code() + " \"Modelling\"")
                    .contains(downstream.code() + " \"Reporting\"")
                    .containsIgnoringCase("conformist");
        });
    }

    /**
     * Data of an earlier layout, never migrated to the target vocabulary: an IRI under the
     * instance namespace, an untagged title, a property outside every shape. It reads by its
     * code and its IRI; the instance prefix of that layout is not expanded and says so.
     */
    @Test
    void aResourceOfAnEarlierLayoutReadsByCodeAndIriAndItsInstancePrefixIsRefused() {
        onStore(store -> {
            // given
            store.seed(graph -> {
                graph.add(store.iri(LEGACY_FR), store.iri(RDF_TYPE), store.iri(ARKREQ + "FunctionalRequirement"));
                graph.add(store.iri(LEGACY_FR), store.iri(DCTERMS + "identifier"), store.rdf.createLiteral("FR-7"));
                graph.add(store.iri(LEGACY_FR), store.iri(DCTERMS + "title"), store.rdf.createLiteral("Old login"));
                graph.add(store.iri(LEGACY_FR), store.iri(ARKREQ + "refinesTerm"),
                        store.rdf.createLiteral("kept as it is"));
            });

            // when
            String byCode = store.get("FR-7");
            String byIri = store.get(LEGACY_FR);
            String byInstancePrefix = store.get("req:FR-7");

            // then
            assertThat(byCode).startsWith("# FR-7 [").contains("\"Old login\"")
                    .contains("## Other statements (outside the shapes)").contains("\"kept as it is\"")
                    .doesNotContain("Created: ");
            assertThat(byIri).isEqualTo(byCode);
            assertThat(byInstancePrefix).startsWith("# req:FR-7 NOT FOUND\n").contains("is not bound");
            assertThat(store.history("FR-7")).contains("## History (0)").contains("never published");
        });
    }

    /**
     * {@code resource_list} over a store holding typed data and data of an earlier layout: the older
     * resources get a line each, with the type label and the handle standing in for what they lack.
     */
    @Test
    void resourceListShowsTypedAndEarlierLayoutResourcesWithoutFailingOnTheLatter() {
        onStore(store -> {
            // given
            store.addRequirement();
            store.addTerm("Order", "A customer's request to buy.");
            store.seed(graph -> {
                graph.add(store.iri(LEGACY_FR), store.iri(RDF_TYPE), store.iri(ARKREQ + "FunctionalRequirement"));
                graph.add(store.iri(LEGACY_FR), store.iri(DCTERMS + "identifier"), store.rdf.createLiteral("FR-7"));
                graph.add(store.iri(LEGACY_FR), store.iri(DCTERMS + "title"), store.rdf.createLiteral("Old login"));
                graph.add(store.iri(LEGACY_NO_CODE), store.iri(RDF_TYPE),
                        store.iri(ARKREQ + "FunctionalRequirement"));
            });

            // when
            String requirements = store.list("Requirement", null, null, null);
            String proposed = store.list("arkreq:Requirement", "Proposed", null, null);
            String everyType = store.list(null, null, null, null);
            String full = store.list("Requirement", null, true, null);

            // then
            assertThat(requirements).startsWith("# Resources 1-3 of 3, in code order\n")
                    .contains("- FR-1 [Functional Requirement] \"Customer can order\"@en - Status: arkreq:Proposed"
                            + " \"Proposed\"\n")
                    .contains("- FR-7 [Functional Requirement] \"Old login\" [fallback: untagged]\n")
                    .contains("- " + LEGACY_NO_CODE + " [Functional Requirement]\n")
                    .doesNotContain("NOT SHOWN");
            assertThat(proposed).startsWith("# Resources 1-1 of 1").contains("FR-1").doesNotContain("FR-7");
            assertThat(everyType).contains("- FR-1 [", "- TERM-1 [").contains("of 4,");
            assertThat(full).contains("# FR-1 [", "# FR-7 [", "## Fields").doesNotContain(" NOT FOUND");
            assertThatThrownBy(() -> store.list(null, "Proposed", null, null))
                    .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("describe");
        });
    }

    /**
     * A succession is stored once, as {@code supersededBy} on the older decision; the newer one shows it
     * under the inverse label of that property, as a field of its own and not as an incoming edge. A flat
     * consequence literal of an earlier version stays readable outside the shapes.
     */
    @Test
    void aSuccessorShowsTheDecisionItSupersedesAndTheFlatLiteralOfAnEarlierFormStaysReadable() {
        onStore(store -> {
            // given
            Created older = store.addAdr("Store resources as RDF");
            Created newer = store.addAdr("Store resources as RDF-star");
            store.seeded().submit(store.project(), """
                    [] a arkres:Update ; arkres:object <%s> ; arkres:set [ arkarch:status arkarch:Accepted ] .
                    [] a arkres:Update ; arkres:object <%s> ; arkres:set [ arkarch:status arkarch:Accepted ] .
                    """.formatted(older.iri(), newer.iri()));
            store.seeded().submit(store.project(), """
                    [] a arkres:Update ; arkres:object <%s> ;
                        arkres:set [ arkarch:status arkarch:Superseded ; arkarch:supersededBy <%s> ] .
                    """.formatted(older.iri(), newer.iri()));
            store.seed(graph -> graph.add(store.iri(newer.iri()), store.iri(ARKARCH + "adrConsequences"),
                    store.rdf.createLiteral("Flat consequence text.")));

            // when
            String olderReading = store.get(older.code());
            String newerReading = store.get(newer.code());

            // then
            assertThat(olderReading).contains("- superseded by (arkarch:supersededBy): " + newer.code()
                    + " \"Store resources as RDF-star\"");
            assertThat(newerReading).contains("- supersedes (^arkarch:supersededBy): " + older.code()
                    + " \"Store resources as RDF\"")
                    .doesNotContain("## Incoming")
                    .contains("\"Flat consequence text.\"");
        });
    }

    /**
     * A blank node has no handle that stays the same between two reads: {@code resource_get}
     * refuses it with the reason and still reads the other handles of the call, and
     * {@code store_overview} prints no drill-down for a blank-node subject.
     */
    @Test
    void aBlankNodeHandleIsRefusedWithItsReasonAndTheDigestPromisesNoDrillDownForIt() {
        onStore(store -> {
            // given
            Created fr = store.addRequirement();
            store.seed(graph -> {
                BlankNode loose = store.rdf.createBlankNode();
                graph.add(loose, store.iri(RDF_TYPE), store.iri(SKOS + "Concept"));
                graph.add(loose, store.iri(SKOS + "prefLabel"), store.rdf.createLiteral("Loose concept"));
            });
            String overview = store.bean(de.hauschel.arknet.report.adapter.mcp.StoreReportTools.class)
                    .storeOverview(null, store.anchor);
            String blankLine = overview.lines().filter(line -> line.contains("\"Loose concept\"")).findFirst()
                    .orElseThrow();
            String blankHandle = blankLine.substring(0, blankLine.indexOf(' '));

            // when
            String answer = store.get(blankHandle + " " + fr.code());

            // then
            assertThat(blankHandle).startsWith("_:");
            assertThat(blankLine).doesNotContain("resource_get(");
            assertThat(answer).startsWith("# " + blankHandle + " NOT FOUND\n").contains("blank node")
                    .contains("\n# FR-1 [");
        });
    }

    @Test
    void aDeletedTermAnswersWithWhatItWasByCodeAndIriAndItsHistoryEndsWithTheTombstone() {
        onStore(store -> {
            // given
            Created term = store.addTerm("Order", "A customer's request to buy.");
            store.seeded().submit(store.project, "[] a arkres:Delete ; arkres:object <" + term.iri() + "> .\n");

            // when
            String byCode = store.get(term.code());
            String byIri = store.get(term.iri());
            String history = store.history(term.code());

            // then
            for (String answer : List.of(byCode, byIri)) {
                assertThat(answer).contains(" DELETED\n").contains("- deleted at ")
                        .contains(term.code() + " stays taken").contains("## Last version")
                        .contains("\"Order\"@en").doesNotContain("NOT FOUND");
            }
            assertThat(history).contains("Publish state: DELETED").contains("## DELETED").contains("## History (2)");
            assertThat(history.lines().filter(line -> line.contains("  tombstone")).count()).isEqualTo(1);
        });
    }

    @Test
    void theHistoryOfATypedRequirementListsEveryPublishWithCreatedAndLastChanged() {
        onStore(store -> {
            // given
            Created term = store.addTerm("Order", "A customer's request to buy.");
            Created fr = store.addRequirement();
            store.link(fr, "arkreq:usesTerm", term);

            // when
            String history = store.history(fr.code());

            // then
            assertThat(history).startsWith("# FR-1\nIRI: <" + fr.iri() + ">\n")
                    .contains("Publish state: PUBLISHED_UNCHANGED").contains("Created: ").contains("Last changed: ")
                    .contains("## History (2)");
            assertThat(history.lines().filter(line -> line.contains("  publish  ")).count()).isEqualTo(2);
        });
    }

    @Test
    void theHistoryOfAHandleNamingNothingIsRejected() {
        onStore(store -> assertThatThrownBy(() -> store.history("FR-999"))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("FR-999"));
    }

    @Test
    void eachCallReadsTheProjectOfItsAnchorAndAnUnregisteredAnchorIsRejected() {
        onStore(store -> {
            // given
            store.addRequirement();
            Store other = store.secondProject("other");
            other.create("a arkreq:FunctionalRequirement ; dcterms:title \"Other login\"@en ;"
                    + " dcterms:description \"The system shall let a user log in elsewhere.\"@en ;"
                    + " arkreq:acceptanceCriterion [ arknet:position 1 ; arkreq:criterionText \"Logged in.\"@en ]");

            // when / then
            assertThat(store.get("FR-1")).contains("\"Customer can order\"").doesNotContain("Other login");
            assertThat(other.get("FR-1")).contains("\"Other login\"").doesNotContain("Customer can order");
            ResourceReadMcpTools tools = store.bean(ResourceReadMcpTools.class);
            assertThatThrownBy(() -> tools.resourceGet(null, "FR-1", null, null, "/never/registered"))
                    .isInstanceOf(UnresolvedProjectAnchorException.class);
            assertThatThrownBy(() -> tools.resourceHistory(null, "FR-1", null, "/never/registered"))
                    .isInstanceOf(UnresolvedProjectAnchorException.class);
        });
    }

    private void onStore(final Consumer<Store> body) {
        contextRunner
                .withPropertyValues("arknet.rdf.storage=" + storageDir,
                        "arknet.report.dir=" + workspace.resolve("reports"))
                .run(context -> {
                    assertThat(context).hasNotFailed();
                    body.accept(Store.registered(context, workspace, "resource-read"));
                });
    }

    /** A resource the store holds: its business code and its IRI. */
    record Created(String code, String iri) {
    }

    /** One registered project of a Spring context, the project service and its read tools. */
    static final class Store {

        private final AssertableApplicationContext context;
        private final Path workspace;
        private final String anchor;
        private final ProjectId project;
        private final RDF rdf = new SimpleRdf();

        private Store(final AssertableApplicationContext context, final Path workspace, final String anchor) {
            this.context = context;
            this.workspace = workspace;
            this.anchor = anchor;
            this.project = context.getBean(ProjectResolver.class).resolve(anchor).id();
        }

        static Store registered(final AssertableApplicationContext context, final Path workspace,
                final String label) {
            try {
                Path checkout = Files.createDirectories(workspace.resolve(label));
                context.getBean(ProjectService.class).register(label, new Anchor(checkout.toString(), AnchorType.PATH),
                        null, null, LANGUAGE, null);
                return new Store(context, workspace, checkout.toString());
            } catch (java.io.IOException failure) {
                throw new java.io.UncheckedIOException(failure);
            }
        }

        Store secondProject(final String label) {
            return registered(context, workspace, label);
        }

        <T> T bean(final Class<T> type) {
            return context.getBean(type);
        }

        String get(final String handles) {
            return bean(ResourceReadMcpTools.class).resourceGet(null, handles, null, null, anchor);
        }

        String list(final String type, final String status, final Boolean full, final Integer offset) {
            return bean(ResourceListMcpTools.class).resourceList(null, type, status, full, offset, null, anchor);
        }

        String search(final String query, final String type) {
            return bean(TextSearchMcpTools.class).textSearch(null, query, type, anchor);
        }

        String history(final String handle) {
            return bean(ResourceReadMcpTools.class).resourceHistory(null, handle, null, anchor);
        }

        io.kogn.rdf.terms.IRI iri(final String value) {
            return rdf.createIRI(value);
        }

        io.kogn.rdf.terms.Literal literal(final String value) {
            return rdf.createLiteral(value);
        }

        BlankNode blank() {
            return rdf.createBlankNode();
        }

        ProjectId project() {
            return project;
        }

        String anchor() {
            return anchor;
        }

        /** Writes triples straight into the content graph, past every repository and the versioning. */
        void seed(final Consumer<Graph> triples) {
            Graph graph = rdf.createGraph();
            triples.accept(graph);
            try (DatasetHandle handle = bean(DatasetLifecycle.class).acquire(new DatasetId(project.value()))) {
                handle.transactor().inTransaction(tx -> {
                    tx.add(rdf.createIRI(ContentGraph.GRAPH_IRI), graph);
                    return null;
                });
            }
        }

        SubmitSeed seeded() {
            return new SubmitSeed(bean(DatasetLifecycle.class));
        }

        /** Creates one resource through submit; {@code properties} is its predicate-object list. */
        Created create(final String properties) {
            SubmitResult result = seeded().submit(project, "[] a arkres:Create ; arkres:object _:seeded .\n"
                    + "_:seeded " + properties + " .\n");
            List<SubmittedChange> created = result.changes().stream()
                    .filter(change -> change.kind() == SubmittedChange.Kind.CREATED).toList();
            SubmittedChange top = created.stream().filter(change -> change.code() != null).findFirst()
                    .orElse(created.getFirst());
            return new Created(top.code(), top.iri());
        }

        /** Adds {@code value} to the multi-valued edge {@code field} of {@code from}. */
        void link(final Created from, final String field, final Created value) {
            seeded().submit(project, "[] a arkres:AddTo ; arkres:object <" + from.iri() + "> ; arkres:field " + field
                    + " ; arkres:value <" + value.iri() + "> .\n");
        }

        Created addTerm(final String label, final String definition) {
            return create("a skos:Concept ; skos:prefLabel \"" + label + "\"@en ; skos:definition \"" + definition
                    + "\"@en");
        }

        Created addRequirement() {
            return create("a arkreq:FunctionalRequirement ; dcterms:title \"Customer can order\"@en ;"
                    + " dcterms:description \"The system shall let a customer place an order.\"@en ;"
                    + " arkreq:acceptanceCriterion [ arknet:position 1 ; arkreq:criterionText \"First.\"@en ] ,"
                    + " [ arknet:position 2 ; arkreq:criterionText \"Second.\"@en ]");
        }

        Created addBoundedContext(final String name) {
            return create("a arkddd:BoundedContext ; arknet:name \"" + name + "\"@en ;"
                    + " arkddd:domainVision \"Keeps the model consistent.\"@en");
        }

        Created addAdr(final String name) {
            return create("a arkarch:ADR ; arknet:name \"" + name + "\"@en ;"
                    + " arkarch:context \"Resources need identities.\"@en ;"
                    + " arkarch:decision \"Every resource is an RDF resource.\"@en ;"
                    + " arkarch:consequence [ arknet:position 1 ; arkarch:statement \"Links are first-class.\"@en ;"
                    + " arkarch:consequenceType arkarch:Positive ]");
        }
    }
}
