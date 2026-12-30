// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package io.kogn.resourceengine.resource.adapter.mcp;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import org.junit.jupiter.api.Test;
import org.springframework.ai.mcp.annotation.McpTool;
import org.springframework.ai.mcp.annotation.context.McpSyncRequestContext;

import io.modelcontextprotocol.common.McpTransportContext;
import io.modelcontextprotocol.spec.McpSchema;

import io.kogn.resourceengine.kernel.DatasetKey;
import io.kogn.resourceengine.mcpsupport.DatasetResolver;
import io.kogn.resourceengine.mcpsupport.ResolvedDataset;
import io.kogn.resourceengine.resource.application.port.in.ChangeExample;
import io.kogn.resourceengine.resource.application.port.in.DescribeResourceType;
import io.kogn.resourceengine.resource.application.port.in.FieldDescription;
import io.kogn.resourceengine.resource.application.port.in.FieldDescription.Kind;
import io.kogn.resourceengine.resource.application.port.in.FieldDescription.OwnedChildren;
import io.kogn.resourceengine.resource.application.port.in.FieldDescription.Presence;
import io.kogn.resourceengine.resource.application.port.in.ResourceCatalog;
import io.kogn.resourceengine.resource.application.port.in.ResourceCatalog.VocabularyTerm;
import io.kogn.resourceengine.resource.application.port.in.ResourceTypeDescription;
import io.kogn.resourceengine.resource.application.port.in.ResourceTypeSummary;
import io.kogn.resourceengine.resource.application.port.in.StatusRules;
import io.kogn.resourceengine.resource.application.port.in.SubmitResult;
import io.kogn.resourceengine.resource.application.port.in.SubmittedChange;
import io.kogn.resourceengine.resource.application.port.in.SubmittedChange.Child;
import io.kogn.resourceengine.resource.application.port.in.SubmittedChange.WrittenText;
import io.kogn.resourceengine.resource.application.port.in.Submitter;
import io.kogn.resourceengine.resource.application.port.in.UniqueKeyDescription;

class ResourceAccessMcpToolsTest {

    private static final DatasetKey DATASET = new DatasetKey("p");
    private static final ResourceTypeSummary TYPE = new ResourceTypeSummary("https://example.org/m#Thing",
            "m:Thing", "Thing", "A thing worth keeping.", Optional.of("T-"));
    private static final FieldDescription POSITION = new FieldDescription("https://example.org/m#position",
            "m:position", "position", "", Kind.VALUE, Presence.REQUIRED, Optional.of(1), Optional.of("xsd:integer"),
            List.of(), List.of(), false, false, false, List.of(), Optional.empty());
    private static final FieldDescription KIND = new FieldDescription("https://example.org/m#kind", "m:kind",
            "Kind", "", Kind.VALUE, Presence.OPTIONAL, Optional.of(1), Optional.of("xsd:string"), List.of(),
            List.of(), false, false, true, List.of(), Optional.empty());
    private static final StatusRules STATUS = new StatusRules("m:status", "m:Draft",
            List.of(new StatusRules.Transition("m:Draft", "m:Done",
                    List.of(new StatusRules.Condition("m:Done-checked", List.of("A done thing is checked."))),
                    List.of(new StatusRules.DefaultValue("m:doneOn", "arkres:today", true)))),
            List.of("m:Draft"), List.of(new StatusRules.FieldGroup(List.of("m:title"), List.of("m:Draft"))));
    private static final FieldDescription TITLE = new FieldDescription("https://example.org/m#title", "m:title",
            "Title", "What it is called.", Kind.TEXT, Presence.REQUIRED, Optional.empty(), Optional.empty(),
            List.of(), List.of(), true, false, false, List.of("A thing needs a title."), Optional.empty());
    private static final FieldDescription PARTS = new FieldDescription("https://example.org/m#part", "m:part",
            "Part", "", Kind.CHILDREN, Presence.OPTIONAL, Optional.empty(), Optional.empty(), List.of("m:Part"),
            List.of(), false, false, false, List.of(), Optional.of(new OwnedChildren("Part", "m:position",
                    List.of(POSITION))));

    private static final FieldDescription MATCH = new FieldDescription("https://example.org/m#match", "m:match",
            "Match", "", Kind.REFERENCE, Presence.OPTIONAL, Optional.empty(), Optional.empty(), List.of(), List.of(),
            false, false, false, List.of(), Optional.empty());
    private static final FieldDescription RELATED = new FieldDescription("https://example.org/m#related",
            "m:related", "Related", "", Kind.REFERENCE, Presence.OPTIONAL, Optional.empty(), Optional.empty(),
            List.of("m:Thing"), List.of(), false, false, false, List.of(), Optional.empty());

    private static final String BASE = "https://example.org/id/";

    private final List<String> requestedLocales = new ArrayList<>();
    private final List<String> resolvedAnchors = new ArrayList<>();
    private final List<String> submitted = new ArrayList<>();
    private final List<Submitter> submitters = new ArrayList<>();

    private final DescribeResourceType describer = new DescribeResourceType() {
        @Override
        public ResourceCatalog catalog(final String displayLocale) {
            requestedLocales.add(displayLocale);
            return new ResourceCatalog(List.of(TYPE), List.of(new VocabularyTerm("arkres:Create", "Create",
                    "Creates a new resource.")), "@prefix m: <https://example.org/m#> .\n", BASE);
        }

        @Override
        public ResourceTypeDescription describe(final String type, final String displayLocale) {
            requestedLocales.add(displayLocale);
            return new ResourceTypeDescription(TYPE, List.of(TITLE, KIND, PARTS, MATCH, RELATED), Optional.of(STATUS),
                    List.of("Spans two fields."), List.of(new UniqueKeyDescription(List.of("m:from", "m:to"),
                            Optional.empty()), new UniqueKeyDescription(List.of("m:from", "m:kind", "m:to"),
                            Optional.of(new UniqueKeyDescription.UnorderedPair(List.of("m:from", "m:to"), "m:kind",
                                    List.of("m:Strong", "m:Weak"))))),
                    "@prefix m: <https://example.org/m#> .\n[] a arkres:Create .\n",
                    List.of(new ChangeExample("arkres:Delete", "[] a arkres:Delete ; arkres:object <T-1> .\n")),
                    "@prefix m: <https://example.org/m#> .\n@prefix xsd: <http://www.w3.org/2001/XMLSchema#> .\n", BASE);
        }
    };

    private final DatasetResolver datasets = anchor -> {
        resolvedAnchors.add(anchor);
        return new ResolvedDataset(DATASET, "de");
    };

    private final ResourceAccessMcpTools tools = new ResourceAccessMcpTools(describer,
            (datasetKey, document, submitter) -> {
        submitted.add(datasetKey.value() + ":" + document);
        submitters.add(submitter);
        return new SubmitResult(List.of(new SubmittedChange(SubmittedChange.Kind.CREATED, "https://x/1", "T-1"),
                new SubmittedChange(SubmittedChange.Kind.UPDATED, "https://x/2", null)));
    }, datasets);

    @Test
    void describeWithoutATypeListsTypesActivitiesAndPrefixesInTheDatasetLanguage() {
        // when
        String answer = tools.describe(null, null, null, "/anchor");

        // then
        assertEquals(List.of("de"), requestedLocales);
        assertEquals(List.of("/anchor"), resolvedAnchors);
        assertTrue(answer.contains("- m:Thing (Thing), codes T-N - A thing worth keeping."), answer);
        assertTrue(answer.contains("- arkres:Create (Create) - Creates a new resource."), answer);
        assertTrue(answer.contains("@prefix m: <https://example.org/m#> ."), answer);
    }

    @Test
    void describeWithATypeRendersFieldsChildrenRulesAndTheExample() {
        // when
        String answer = tools.describe(null, "m:Thing", "en", null);

        // then
        assertEquals(List.of("en"), requestedLocales);
        assertTrue(resolvedAnchors.isEmpty(), "an explicit display language needs no dataset");
        assertTrue(answer.contains("Business codes start with T- and are assigned by submit."), answer);
        assertTrue(answer.contains("- m:title (Title): required, text with a language tag, one value per language"),
                answer);
        assertTrue(answer.contains("Rule: A thing needs a title."), answer);
        assertTrue(answer.contains("its position in m:position"), answer);
        assertTrue(answer.contains("    - m:position (position): required, literal of xsd:integer, at most one value"),
                answer);
        assertTrue(answer.contains("\nUnique key: no two resources of this type hold the same values in m:from, m:to;"),
                answer);
        assertTrue(answer.contains("in m:from, m:to; submit rejects a create, or a change of one of these fields, that"
                + " would write a second one, and names the resource that already holds them.\n"), answer);
        assertTrue(answer.contains("in m:from, m:kind, m:to; submit rejects a create, or a change of one of these"
                + " fields, that would write a second one, and names the resource that already holds them."
                + " While m:kind holds only values among m:Strong, m:Weak, m:from and m:to are compared in either"
                + " order: a resource holding the values of another with these two swapped holds the same key.\n"),
                answer);
        assertTrue(answer.contains("Rules across fields:\n- Spans two fields."), answer);
        assertTrue(answer.contains("[] a arkres:Create .\n"), answer);
        assertTrue(answer.contains("Then arkres:Delete (runs after the documents above, after replacing "
                + ChangeExample.PLACEHOLDER + " with <CODE> or <IRI>, in angle brackets, as the create returned it):\n"
                + "[] a arkres:Delete ; arkres:object <T-1> .\n"), answer);
        assertTrue(answer.endsWith("Prefixes behind every name above:\n@prefix m: <https://example.org/m#> .\n"
                + "@prefix xsd: <http://www.w3.org/2001/XMLSchema#> .\n"), answer);
    }

    @Test
    void describeWithATypeRendersItsStatusRulesAndImmutableFields() {
        // when
        String answer = tools.describe(null, "m:Thing", "en", null);

        // then
        assertTrue(answer.contains("- m:kind (Kind): optional, literal of xsd:string, at most one value,"
                + " keeps the values the create wrote\n"), answer);
        assertTrue(answer.contains("\nStatus field m:status: a created resource starts in m:Draft; a document changes"
                + " it only along these transitions (writing the current status again changes nothing):\n"
                + "- m:Draft -> m:Done\n"
                + "  Condition m:Done-checked: A done thing is checked.\n"
                + "  Default: m:doneOn = arkres:today (the day the document is applied),"
                + " unless the document names m:doneOn\n"
                + "Deletable only in: m:Draft\n"
                + "Frozen outside m:Draft: m:title - each keeps its values and takes values only in a language"
                + " none of these fields carries yet; an owned field keeps every child, takes new children after"
                + " the last, and a kept child takes text only in a language new to it\n"), answer);
    }

    @Test
    void describeNamesAnEdgeWithoutValueClassNeutrallyAndAnEdgeWithOneByItsClass() {
        // when
        String answer = tools.describe(null, "m:Thing", "en", null);

        // then
        assertTrue(answer.contains("- m:match (Match): optional, edge to an IRI, any number of values\n"), answer);
        assertTrue(answer.contains("- m:related (Related): optional, edge to m:Thing, any number of values\n"), answer);
        assertFalse(answer.contains("resource IRI"), answer);
    }

    @Test
    void describeOfATypeWithoutStatusRulesSaysNothingAboutAStatus() {
        // given
        ResourceAccessMcpTools plain = new ResourceAccessMcpTools(new DescribeResourceType() {
            @Override
            public ResourceCatalog catalog(final String displayLocale) {
                throw new UnsupportedOperationException();
            }

            @Override
            public ResourceTypeDescription describe(final String type, final String displayLocale) {
                return new ResourceTypeDescription(TYPE, List.of(TITLE), Optional.empty(), List.of(), List.of(), "", List.of(),
                        "", BASE);
            }
        }, (datasetKey, document, submitter) -> new SubmitResult(List.of()), datasets);

        // when
        String answer = plain.describe(null, "m:Thing", "en", null);

        // then
        assertFalse(answer.contains("Status field"), answer);
        assertFalse(answer.contains("Unique key"), answer);
    }

    @Test
    void submitAppliesTheDocumentToTheResolvedDatasetAndListsTheChanges() {
        // when
        String answer = tools.submit(null, "doc", "/anchor", null);

        // then
        assertEquals(List.of("p:doc"), submitted);
        assertEquals("Applied 2 change(s):\n- CREATED T-1 <https://x/1>\n- UPDATED <https://x/2>\n\ndataset: p", answer);
        assertEquals(List.of(Submitter.UNNAMED), submitters);
    }

    @Test
    void submitNamesTheDatasetAlsoWhenTheDocumentChangedNothing() {
        // given
        ResourceAccessMcpTools unchanging = new ResourceAccessMcpTools(describer,
                (datasetKey, document, submitter) -> new SubmitResult(List.of()), datasets);

        // when
        String answer = unchanging.submit(null, "doc", "/anchor", null);

        // then
        assertEquals("Applied; the document changed nothing.\n\ndataset: p", answer);
    }

    @Test
    void submitNamesTheDatasetOfTheExplicitAnchorNotOfTheHeader() {
        // given
        DatasetResolver byAnchor = anchor -> new ResolvedDataset(new DatasetKey(anchor), "en", List.of(),
                "name of " + anchor);
        ResourceAccessMcpTools routed = new ResourceAccessMcpTools(describer, (datasetKey, document, submitter) -> {
            submitted.add(datasetKey.value());
            return new SubmitResult(List.of());
        }, byAnchor);
        McpSyncRequestContext header = transportContext(Map.of(DatasetResolver.ANCHOR_KEY, "header"), null);

        // when
        String explicit = routed.submit(header, "doc", "explicit", null);
        String fromHeader = routed.submit(header, "doc", null, null);

        // then
        assertEquals(List.of("explicit", "header"), submitted);
        assertTrue(explicit.endsWith("\n\ndataset: name of explicit"), explicit);
        assertTrue(fromHeader.endsWith("\n\ndataset: name of header"), fromHeader);
    }

    @Test
    void submitNamesPossiblyStaleTranslationsBetweenTheChangesAndTheDataset() {
        // given
        WrittenText title = new WrittenText(Optional.empty(), "https://example.org/m#title", Set.of("de"),
                Set.of("de"), Set.of("de", "en"));
        WrittenText part = new WrittenText(Optional.of(new Child("https://example.org/m#part", 2)),
                "https://example.org/m/text", Set.of("de"), Set.of("de"), Set.of("de", "en"));
        ResourceAccessMcpTools updating = new ResourceAccessMcpTools(describer,
                (datasetKey, document, submitter) -> new SubmitResult(List.of(
                        new SubmittedChange(SubmittedChange.Kind.UPDATED, "https://x/1", "T-1", List.of(title, part)),
                        new SubmittedChange(SubmittedChange.Kind.UPDATED, "https://x/2", null, List.of(title)))),
                anchor -> new ResolvedDataset(DATASET, "de", List.of("de", "en"), "library"));

        // when
        String answer = updating.submit(null, "doc", "/anchor", null);

        // then
        assertEquals("Applied 2 change(s):\n- UPDATED T-1 <https://x/1>\n- UPDATED <https://x/2>"
                + "\n\nPossibly stale translations - this document changed the text of these fields but did not write"
                + " the maintained languages in brackets, which they also carry:"
                + "\n- T-1: title (en), part[2].text (en)"
                + "\n- <https://x/2>: title (en)"
                + "\nWhere the meaning changed, submit a document that sets these fields in those languages."
                + "\n\ndataset: library", answer);
    }

    @Test
    void theSubmitDescriptionAnnouncesTheHintAndTheDatasetLine() {
        // when
        String description = submitDescription();

        // then
        assertTrue(description.contains("without writing another maintained language the field also carries"), description);
        assertTrue(description.contains("ends with a line \"dataset: <name>\", also when nothing changed"),
                description);
    }

    @Test
    void describeTellsWhereAChosenIriStartsAndWhatARepeatedCreateDoes() {
        // when
        String catalog = tools.describe(null, null, "en", null);
        String type = tools.describe(null, "m:Thing", "en", null);

        // then
        assertTrue(catalog.contains("It starts with https://example.org/id/ and goes on after it"), catalog);
        assertTrue(catalog.contains("the same content succeeds as UNCHANGED and writes nothing, any difference"
                + " rejects the whole document"), catalog);
        assertTrue(type.contains("write a whole IRI starting with https://example.org/id/ instead of the blank node"),
                type);
    }

    @Test
    void submitAndDescribeTellWhenToChooseAnIri() {
        // given
        String advice = "Choose an IRI only if you already have a stable key of your own for the resource, so that"
                + " the create can be repeated safely; otherwise write a blank node and let the store assign the IRI."
                + " Do not invent a descriptive IRI, such as one ending in /login.";

        // when
        String catalog = tools.describe(null, null, "en", null);
        String type = tools.describe(null, "m:Thing", "en", null);
        String submit = submitDescription();

        // then
        assertTrue(catalog.contains(advice), catalog);
        assertTrue(type.contains(advice), type);
        assertTrue(submit.contains(advice), submit);
    }

    @Test
    void anUnchangedResourceIsNotCountedAsAChange() {
        // given
        SubmittedChange unchanged = new SubmittedChange(SubmittedChange.Kind.UNCHANGED, "https://x/1", "T-1");
        SubmittedChange created = new SubmittedChange(SubmittedChange.Kind.CREATED, "https://x/2", "T-2");

        // then
        assertEquals("Applied 1 change(s); 1 resource(s) existed already with the same content and stay UNCHANGED:\n"
                + "- CREATED T-2 <https://x/2>\n- UNCHANGED T-1 <https://x/1>",
                ResourceAccessMcpTools.render(new SubmitResult(List.of(created, unchanged))));
        assertEquals("Applied 0 change(s); 1 resource(s) existed already with the same content and stay UNCHANGED:\n"
                + "- UNCHANGED T-1 <https://x/1>",
                ResourceAccessMcpTools.render(new SubmitResult(List.of(unchanged))));
    }

    @Test
    void theActorHeaderAndTheClientInfoReachTheEngine() {
        // when
        tools.submit(context("ACTOR-2", new McpSchema.Implementation("claude-code", "2.1.0")), "doc", "/anchor", null);

        // then
        assertEquals(List.of(new Submitter(Optional.of("ACTOR-2"), Optional.of("claude-code 2.1.0"))), submitters);
    }

    @Test
    void theActorParameterOverridesTheHeader() {
        // when
        tools.submit(context("ACTOR-2", null), "doc", "/anchor", "ACTOR-5");

        // then
        assertEquals(List.of(new Submitter(Optional.of("ACTOR-5"), Optional.empty())), submitters);
    }

    @Test
    void theActorParameterWorksWithoutAHeader() {
        // when
        tools.submit(context(null, new McpSchema.Implementation("goose", "")), "doc", "/anchor", "ACTOR-5");

        // then
        assertEquals(List.of(new Submitter(Optional.of("ACTOR-5"), Optional.of("goose"))), submitters);
    }

    @Test
    void aBlankActorCountsAsNoneAndTheAnswerSaysNothingAboutIt() {
        // when
        String withoutActor = tools.submit(context("  ", null), "doc", "/anchor", " ");
        String withActor = tools.submit(context("ACTOR-2", null), "doc", "/anchor", null);

        // then
        assertEquals(Optional.empty(), submitters.get(0).actor());
        assertEquals(withActor, withoutActor);
    }

    @Test
    void theActorHeaderIsNamedNextToTheAnchorHeader() {
        assertEquals("X-Arknet-Actor", ResourceAccessMcpTools.ACTOR_HEADER);
        assertTrue(ResourceAccessMcpTools.ACTOR_DESCRIPTION.contains("never guess"),
                ResourceAccessMcpTools.ACTOR_DESCRIPTION);
    }

    private static String submitDescription() {
        List<String> descriptions = Arrays.stream(ResourceAccessMcpTools.class.getDeclaredMethods())
                .map(method -> method.getAnnotation(McpTool.class))
                .filter(tool -> tool != null && tool.name().equals("submit"))
                .map(McpTool::description)
                .toList();
        assertEquals(1, descriptions.size());
        return descriptions.getFirst();
    }

    private static McpSyncRequestContext context(final String actorHeader, final McpSchema.Implementation client) {
        return transportContext(actorHeader == null ? Map.of()
                : Map.of(ResourceAccessMcpTools.ACTOR_KEY, actorHeader), client);
    }

    /** A dynamic proxy: the interface has some thirty methods, and the tool reads only these two. */
    private static McpSyncRequestContext transportContext(final Map<String, Object> headers,
            final McpSchema.Implementation client) {
        McpTransportContext transport = McpTransportContext.create(headers);
        return (McpSyncRequestContext) Proxy.newProxyInstance(McpSyncRequestContext.class.getClassLoader(),
                new Class<?>[] {McpSyncRequestContext.class}, (proxy, method, args) -> switch (method.getName()) {
                    case "transportContext" -> transport;
                    case "clientInfo" -> client;
                    default -> throw new UnsupportedOperationException("submit must not call " + method.getName());
                });
    }
}
