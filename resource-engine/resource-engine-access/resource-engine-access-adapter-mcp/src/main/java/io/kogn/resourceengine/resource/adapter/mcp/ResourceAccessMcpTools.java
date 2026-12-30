// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package io.kogn.resourceengine.resource.adapter.mcp;

import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.stream.Collectors;

import org.springframework.ai.mcp.annotation.McpTool;
import org.springframework.ai.mcp.annotation.McpToolParam;
import org.springframework.ai.mcp.annotation.context.McpSyncRequestContext;

import io.modelcontextprotocol.common.McpTransportContext;
import io.modelcontextprotocol.spec.McpSchema;

import io.kogn.resourceengine.mcpsupport.DatasetResolver;
import io.kogn.resourceengine.mcpsupport.ResolvedDataset;
import io.kogn.resourceengine.mcpsupport.StaleTranslationHint;
import io.kogn.resourceengine.mcpsupport.StaleTranslationHint.WrittenField;
import io.kogn.resourceengine.mcpsupport.ToolParameterDescriptions;
import io.kogn.resourceengine.mcpsupport.WriteResponse;
import io.kogn.resourceengine.resource.application.port.in.ChangeExample;
import io.kogn.resourceengine.resource.application.port.in.DescribeResourceType;
import io.kogn.resourceengine.resource.application.port.in.FieldDescription;
import io.kogn.resourceengine.resource.application.port.in.ResourceCatalog;
import io.kogn.resourceengine.resource.application.port.in.ResourceTypeDescription;
import io.kogn.resourceengine.resource.application.port.in.ResourceTypeSummary;
import io.kogn.resourceengine.resource.application.port.in.StatusRules;
import io.kogn.resourceengine.resource.application.port.in.SubmitDocument;
import io.kogn.resourceengine.resource.application.port.in.SubmitResult;
import io.kogn.resourceengine.resource.application.port.in.SubmittedChange;
import io.kogn.resourceengine.resource.application.port.in.Submitter;

/**
 * The MCP tools of generic resource access: {@code describe} and {@code submit} (ADR-59).
 *
 * <p>Both render what the in-ports return and add nothing a resource type would have to name: the
 * fields, edges, rules and examples come from the shapes and the ontology through
 * {@link DescribeResourceType}. A rejected document surfaces as the tool error; its text already
 * declares the namespaces behind its prefixes and points back to {@code describe}.</p>
 *
 * <p><strong>Who writes.</strong> {@code submit} takes the actor a write comes from from its
 * {@code actor} parameter, else from the {@value #ACTOR_HEADER} request header, which the transport
 * puts into the context under {@link #ACTOR_KEY}; blank counts as none. The client's self-reported
 * name and version ({@code clientInfo} of the MCP handshake) travel alongside. Both are
 * self-reported and verified by nobody; the engine records them on the history entries the write
 * adds.</p>
 *
 * <p><strong>What a successful {@code submit} answers.</strong> The list of changes, then the possibly
 * stale translations if there are any ({@link StaleTranslationHint}), and last the dataset the document
 * was written to ({@link WriteResponse#withDataset}).</p>
 */
public final class ResourceAccessMcpTools {

    /** The request header a client names the actor of its writes in, next to the anchor header. */
    public static final String ACTOR_HEADER = "X-Arknet-Actor";

    /** Key under which the transport puts the {@value #ACTOR_HEADER} header into the call's context. */
    public static final String ACTOR_KEY = "arknet.resource-access.actor";

    static final String ACTOR_DESCRIPTION = "Optional: business code of the actor (a prov:Agent resource of this"
            + " dataset) this write comes from, recorded as the creator of its history entries;"
            + " overrides the " + ACTOR_HEADER + " request header. Omit unless you know your own actor's code in"
            + " this dataset: never guess one and never create an actor for this. A code counts only in the"
            + " dataset that assigned it, so do not set it where it would apply to several datasets. A code that"
            + " names no actor of the dataset rejects the document; without an actor the write is applied"
            + " without a creator.";

    private static final String INDENT = "  ";

    private final DescribeResourceType describer;
    private final SubmitDocument submitter;
    private final DatasetResolver datasets;

    /**
     * Creates the tools.
     *
     * @param describer the describing in-port
     * @param submitter the submitting in-port
     * @param datasets  resolves each call's target dataset from its anchor
     */
    public ResourceAccessMcpTools(final DescribeResourceType describer, final SubmitDocument submitter,
            final DatasetResolver datasets) {
        this.describer = Objects.requireNonNull(describer, "describer");
        this.submitter = Objects.requireNonNull(submitter, "submitter");
        this.datasets = Objects.requireNonNull(datasets, "datasets");
    }

    /**
     * Lists the resource types or describes one.
     *
     * @param context       the request context carrying the anchor
     * @param type          the type, blank to list every type
     * @param displayLocale the display language, blank for the dataset's default
     * @param datasetAnchor an explicit anchor overriding the context's
     * @return the rendered catalog or description
     */
    @McpTool(name = "describe",
            description = "Describe what a Turtle document for submit may write. Without a type: every resource"
                    + " type, the activities a document consists of (Create, Update, AddTo, RemoveFrom, UpdateIn,"
                    + " Delete) with their properties, when and how a create names its own IRI, and the prefix"
                    + " declarations behind every name. With a type (prefixed name as listed, or full IRI): its"
                    + " fields with presence, cardinality and value"
                    + " kind, the edges to other resources, the children it owns, the rules of its shapes in"
                    + " plain sentences, its status rules (initial status, the transitions a document may make"
                    + " with their conditions and default values, the statuses a resource may be deleted in,"
                    + " the fields frozen by status), an example document that creates one resource of the type and"
                    + " runs as it stands, and documents that update, add to, change a child of, remove from"
                    + " and delete that resource after it, once their placeholder is replaced by <CODE> or <IRI> the create"
                    + " returned. Call it before writing a document for a type you have not written"
                    + " yet.",
            annotations = @McpTool.McpAnnotations(readOnlyHint = true))
    public String describe(
            final McpSyncRequestContext context,
            @McpToolParam(description = "Resource type as prefixed name (as the listing names it) or full IRI;"
                    + " omit to list every type and the activity vocabulary", required = false)
            final String type,
            @McpToolParam(description = ToolParameterDescriptions.DISPLAY_LOCALE_DESCRIPTION, required = false)
            final String displayLocale,
            @McpToolParam(description = ToolParameterDescriptions.DATASET_ANCHOR_DESCRIPTION, required = false)
            final String datasetAnchor) {
        String locale = displayLocale != null && !displayLocale.isBlank() ? displayLocale
                : resolveDataset(context, datasetAnchor).defaultLanguage();
        if (type == null || type.isBlank()) {
            return render(describer.catalog(locale));
        }
        return render(describer.describe(type, locale));
    }

    /**
     * Applies a document of activities.
     *
     * @param context       the request context carrying the anchor
     * @param document      the Turtle document
     * @param datasetAnchor an explicit anchor overriding the context's
     * @param actor         an explicit actor code overriding the context's
     * @return the rendered changes, the possibly stale translations and the dataset line
     */
    @McpTool(name = "submit",
            description = "Apply one Turtle document of activities completely or not at all, in one"
                    + " transaction. Each activity is a node typed with an activity class (describe without a"
                    + " type lists them) whose arkres:object is the resource it acts on: a new resource as a"
                    + " blank node, or under a whole IRI you choose, with its type and fields, an existing one"
                    + " by its IRI or by its business code as a relative IRI such as <ITEM-12>. "
                    + SubmitDocument.IRI_ADVICE + ". A chosen IRI"
                    + " starts with the base describe names; creating it again with the same content succeeds"
                    + " as UNCHANGED and writes nothing, so a create can be repeated after an interruption, and"
                    + " any difference rejects the document. The prefixes describe lists need no declaration; declare any other prefix the document uses. A document writes only the"
                    + " fields describe lists for a type; a stored value outside them can still be cleared."
                    + " Text in a multilingual field carries a language tag. UpdateIn changes a child of a"
                    + " list in place, named by its position; the child keeps its IRI and position. A"
                    + " delete is rejected while a resource the document leaves in place still points at the"
                    + " deleted one. The document is validated against the shapes of every resource it"
                    + " touches; a rejection names what failed, declares the namespaces it mentions and"
                    + " changes nothing. The answer lists every created, unchanged, updated and deleted resource"
                    + " with its IRI and business code. If the dataset maintains several languages, it then names"
                    + " the fields whose text the document changed in one language without writing another"
                    + " maintained language the field also carries; a new translation and a child added to or"
                    + " removed from a list are not reported. It ends with a line"
                    + " \"dataset: <name>\", also when nothing changed: compare it with the dataset you meant"
                    + " to write to.")
    public String submit(
            final McpSyncRequestContext context,
            @McpToolParam(description = "The Turtle document of activities; known prefixes need no declaration")
            final String document,
            @McpToolParam(description = ToolParameterDescriptions.DATASET_ANCHOR_DESCRIPTION, required = false)
            final String datasetAnchor,
            @McpToolParam(description = ACTOR_DESCRIPTION, required = false)
            final String actor) {
        ResolvedDataset dataset = resolveDataset(context, datasetAnchor);
        SubmitResult result = submitter.submit(dataset.id(), document, submitter(context, actor));
        return WriteResponse.withDataset(render(result) + StaleTranslationHint.forDocument(writtenFields(result),
                dataset.maintainedLanguages()), dataset);
    }

    static Submitter submitter(final McpSyncRequestContext context, final String actor) {
        Optional<String> explicit = Optional.ofNullable(actor).filter(value -> !value.isBlank());
        return new Submitter(explicit.or(() -> contextActor(context)), client(context));
    }

    private static Optional<String> contextActor(final McpSyncRequestContext context) {
        McpTransportContext transport = context == null ? null : context.transportContext();
        return Optional.ofNullable(transport == null ? null : transport.get(ACTOR_KEY)).map(Object::toString);
    }

    private static Optional<String> client(final McpSyncRequestContext context) {
        McpSchema.Implementation info = context == null ? null : context.clientInfo();
        if (info == null || info.name() == null || info.name().isBlank()) {
            return Optional.empty();
        }
        return Optional.of(info.version() == null || info.version().isBlank() ? info.name()
                : info.name() + " " + info.version());
    }

    private ResolvedDataset resolveDataset(final McpSyncRequestContext context, final String datasetAnchor) {
        return DatasetAnchors.resolve(datasets, context, datasetAnchor);
    }

    static String render(final ResourceCatalog catalog) {
        StringBuilder out = new StringBuilder("Resource types (describe one for its fields and an example):\n");
        catalog.types().forEach(type -> out.append("- ").append(summaryLine(type)).append('\n'));
        out.append("\nActivity vocabulary of a submit document:\n");
        catalog.activityVocabulary().forEach(term -> out.append("- ").append(term.name()).append(" (")
                .append(term.label()).append(')').append(sentence(term.comment())).append('\n'));
        out.append("\nIRI of a new resource:\nWrite the new resource as a blank node and submit assigns its IRI. ")
                .append(SubmitDocument.IRI_ADVICE).append(". To choose the IRI yourself, write the whole IRI")
                .append(" instead of the blank node, as the arkres:object of the create and as the subject of the")
                .append(" fields. It starts with ").append(catalog.resourceBase())
                .append(" and goes on after it, without a '#'")
                .append(" and without a path segment \".\" or \"..\"; the business code and the IRIs of children stay")
                .append(" assigned. If the dataset already holds a resource of that IRI, submit compares it as it is")
                .append(" now, status included, with what the create would write: the same content succeeds as")
                .append(" UNCHANGED and writes nothing, any difference rejects the whole document. The IRI of a")
                .append(" deleted resource is free again. Only a document that does nothing but create resources")
                .append(" under chosen IRIs is safe to repeat.\n");
        out.append("\nPrefixes:\n").append(catalog.prefixDeclarations());
        return out.toString();
    }

    static String render(final ResourceTypeDescription description) {
        ResourceTypeSummary type = description.summary();
        StringBuilder out = new StringBuilder(summaryLine(type)).append('\n');
        type.codePrefix().ifPresent(prefix -> out.append("Business codes start with ").append(prefix)
                .append(" and are assigned by submit.\n"));
        out.append("The IRI is assigned by submit for a resource written as a blank node, as in the example below; to")
                .append(" choose it yourself, write a whole IRI starting with ").append(description.resourceBase())
                .append(" instead of the blank node (describe without a type says what then holds). ")
                .append(SubmitDocument.IRI_ADVICE).append(".\n");
        out.append("\nFields:\n");
        description.fields().forEach(field -> field(out, field, ""));
        description.status().ifPresent(status -> status(out, status));
        description.uniqueKeys().forEach(key -> {
            out.append("\nUnique key: no two resources of this type hold the same values in ")
                    .append(String.join(", ", key.fields()))
                    .append("; submit rejects a create, or a change of one of these fields, that would write a second")
                    .append(" one, and names the resource that already holds them.");
            key.unorderedPair().ifPresent(pair -> out.append(" While ").append(pair.whenField())
                    .append(" holds only values among ").append(String.join(", ", pair.whenValues())).append(", ")
                    .append(String.join(" and ", pair.pairFields()))
                    .append(" are compared in either order: a resource holding the values of another with these two")
                    .append(" swapped holds the same key."));
            out.append('\n');
        });
        if (!description.rules().isEmpty()) {
            out.append("\nRules across fields:\n");
            description.rules().forEach(rule -> out.append("- ").append(rule).append('\n'));
        }
        out.append("\nExample document (creates one resource; runs as it stands):\n")
                .append(description.example());
        description.changeExamples().forEach(change -> out.append("\nThen ").append(change.activity())
                .append(" (runs after the documents above, after replacing ").append(ChangeExample.PLACEHOLDER)
                .append(" with <CODE> or <IRI>, in angle brackets, as the create returned it):\n")
                .append(change.document()));
        out.append("\nPrefixes behind every name above:\n").append(description.prefixDeclarations());
        return out.toString();
    }

    static String render(final SubmitResult result) {
        if (result.changes().isEmpty()) {
            return "Applied; the document changed nothing.";
        }
        long unchanged = result.changes().stream().filter(change -> change.kind() == SubmittedChange.Kind.UNCHANGED)
                .count();
        String kept = unchanged == 0 ? "" : "; " + unchanged + " resource(s) existed already with the same content"
                + " and stay UNCHANGED";
        return "Applied " + (result.changes().size() - unchanged) + " change(s)" + kept + ":\n"
                + result.changes().stream()
                .map(ResourceAccessMcpTools::changeLine)
                .collect(Collectors.joining("\n"));
    }

    private static String changeLine(final SubmittedChange change) {
        return "- " + change.kind() + (change.code() == null ? "" : " " + change.code()) + " <" + change.iri()
                + ">";
    }

    private static List<WrittenField> writtenFields(final SubmitResult result) {
        return result.changes().stream()
                .flatMap(change -> change.texts().stream().map(text -> new WrittenField(
                        change.code() == null ? "<" + change.iri() + ">" : change.code(), fieldName(text),
                        text.written(), text.changed(), text.kept())))
                .toList();
    }

    /** The local name of a field, for a child's behind its list and position: {@code step[2].text}. */
    private static String fieldName(final SubmittedChange.WrittenText text) {
        return text.child().map(child -> localName(child.field()) + "[" + child.position() + "].").orElse("")
                + localName(text.field());
    }

    private static String localName(final String iri) {
        return iri.substring(Math.max(iri.lastIndexOf('#'), iri.lastIndexOf('/')) + 1);
    }

    private static String summaryLine(final ResourceTypeSummary type) {
        return type.name() + " (" + type.label() + ")"
                + type.codePrefix().map(prefix -> ", codes " + prefix + "N").orElse("")
                + sentence(type.comment());
    }

    private static void field(final StringBuilder out, final FieldDescription field, final String indent) {
        out.append(indent).append("- ").append(field.name()).append(" (").append(field.label()).append("): ")
                .append(shape(field)).append('\n');
        if (!field.comment().isBlank()) {
            out.append(indent).append(INDENT).append(field.comment()).append('\n');
        }
        field.rules().forEach(rule -> out.append(indent).append(INDENT).append("Rule: ").append(rule).append('\n'));
        field.children().ifPresent(children -> {
            out.append(indent).append(INDENT).append("Each child is written in place as a blank node with its")
                    .append(" position in ").append(children.orderedBy()).append("; its fields:\n");
            children.fields().forEach(child -> field(out, child, indent + INDENT + INDENT));
        });
    }

    private static void status(final StringBuilder out, final StatusRules status) {
        out.append("\nStatus field ").append(status.field()).append(": a created resource starts in ")
                .append(status.initialStatus()).append("; a document changes it only along these transitions")
                .append(" (writing the current status again changes nothing):\n");
        status.transitions().forEach(transition -> {
            out.append("- ").append(transition.from()).append(" -> ").append(transition.to()).append('\n');
            transition.conditions().forEach(condition -> out.append(INDENT).append("Condition ")
                    .append(condition.shape()).append(": ").append(String.join(" ", condition.messages()))
                    .append('\n'));
            transition.defaults().forEach(value -> out.append(INDENT).append("Default: ").append(value.field())
                    .append(" = ").append(value.value())
                    .append(value.today() ? " (the day the document is applied)" : "")
                    .append(", unless the document names ").append(value.field()).append('\n'));
        });
        out.append(status.deletableIn().isEmpty() ? "Deletable in every status\n"
                : "Deletable only in: " + String.join(", ", status.deletableIn()) + "\n");
        status.frozenGroups().forEach(group -> out.append("Frozen outside ")
                .append(String.join(", ", group.editableIn())).append(": ").append(String.join(", ", group.fields()))
                .append(" - each keeps its values and takes values only in a language none of these fields")
                .append(" carries yet; an owned field keeps every child, takes new children after the last, and a")
                .append(" kept child takes text only in a language new to it\n"));
    }

    private static String shape(final FieldDescription field) {
        if (field.assigned()) {
            return "assigned by submit, never written by a document";
        }
        String presence = switch (field.presence()) {
            case REQUIRED -> "required";
            case RECOMMENDED -> "recommended (a warning without it)";
            case OPTIONAL -> "optional";
        };
        String values = switch (field.kind()) {
            case TEXT -> "text with a language tag";
            case VALUE -> "literal" + field.datatype().map(datatype -> " of " + datatype).orElse("");
            case CHOICE -> "one of " + String.join(", ", field.allowedValues());
            case REFERENCE -> "edge to " + (field.valueTypes().isEmpty() ? "an IRI"
                    : String.join(" or ", field.valueTypes()));
            case CHILDREN -> "owned children of " + String.join(", ", field.valueTypes());
        };
        String count = field.maxCount().map(max -> max == 1 ? "at most one value" : "at most " + max + " values")
                .orElse(field.onePerLanguage() ? "one value per language" : "any number of values");
        return presence + ", " + values + ", " + count + (field.immutable() ? ", keeps the values the create wrote"
                : "");
    }

    private static String sentence(final String text) {
        return text == null || text.isBlank() ? "" : " - " + text;
    }
}
