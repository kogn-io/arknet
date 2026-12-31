// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package io.kogn.resourceengine.resource.application;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

import io.kogn.rdf.dataset.GraphImport;
import io.kogn.rdf.terms.Graph;
import io.kogn.rdf.terms.IRI;
import io.kogn.rdf.terms.SimpleRdf;
import io.kogn.rdf.terms.Triple;
import io.kogn.rdf.terms.vocab.VocabRdf;

import io.kogn.resourceengine.kernel.DatasetKey;
import io.kogn.resourceengine.kernel.ResourceIdFactory;
import io.kogn.resourceengine.resource.application.port.in.SubmitDocument;
import io.kogn.resourceengine.resource.application.port.in.SubmitResult;
import io.kogn.resourceengine.resource.application.port.in.SubmittedChange;
import io.kogn.resourceengine.resource.application.port.in.Submitter;
import io.kogn.resourceengine.resource.application.port.out.Authorship;
import io.kogn.resourceengine.resource.application.port.out.HandleLookup;
import io.kogn.resourceengine.resource.application.port.out.ResourceBatch;
import io.kogn.resourceengine.resource.application.port.out.ResourceRepository;
import io.kogn.resourceengine.resource.domain.ArkresVocabulary;
import io.kogn.resourceengine.resource.domain.HandleReferences;
import io.kogn.resourceengine.resource.domain.IriAdvice;
import io.kogn.resourceengine.resource.domain.PrefixBindings;
import io.kogn.resourceengine.resource.domain.ResourceIriBase;
import io.kogn.resourceengine.resource.domain.ResourceSchema;
import io.kogn.resourceengine.resource.domain.SubmitConflictException;
import io.kogn.resourceengine.resource.domain.SubmitRejectedException;
import io.kogn.resourceengine.resource.domain.SubmittedDocument;

/**
 * The submit engine: parses a document, checks its activities, and applies all of it in one
 * transaction or none of it.
 *
 * <p><strong>No expected state.</strong> An update names no revision it expects: a document applies
 * to the state its transaction reads. A concurrent write that changes what the transaction read
 * makes the commit fail; the engine then runs the whole document again against the new state, a
 * bounded number of times - which also lets a create whose code a concurrent writer took first mint
 * the next free one.</p>
 *
 * <p><strong>Known prefixes and handles.</strong> A document may write every prefix the shipped files
 * bind without declaring it; a declaration of its own wins. It may name an existing resource by its
 * handle, a relative IRI such as {@code <REQ-12>}: the engine resolves every handle of the document
 * before it reads the activities, outside the write transaction, and rejects the document if one
 * names no resource or more than one. A resource deleted between that lookup and the write is
 * caught by the write itself, which finds no type for the reference.</p>
 *
 * <p><strong>Given IRIs.</strong> A create may name the whole IRI of its new resource, under the base
 * of the application. If the dataset already holds a resource of that IRI, the create
 * succeeds without a change when its current content is the same, and rejects the document
 * otherwise - also after a lost race, since the second run compares with what the winner wrote. A
 * handle names an existing resource and never a new one, so a create naming one is rejected before
 * the handles are resolved.</p>
 *
 * <p><strong>Creator.</strong> A submitter may name an actor by its business code. The engine resolves
 * the code like a handle and, inside the write transaction, checks that the resource it names is an
 * instance of {@code prov:Agent} by the ontology - a W3C class, not one of a bounded context, so the
 * engine still names no class of the model (ADR-69). The actor becomes the creator of every history
 * entry the document adds; a code that names no such resource of the dataset rejects the document.
 * The client software the submitter names is the comment of the same entries. Neither is
 * verified.</p>
 *
 * <p>Every rejection names the full IRI of the field or resource it concerns, declares the full
 * namespace behind every prefix its text uses, and points to {@code describe}, which tells what a
 * valid resource of a type holds (ADR-59, consequence 5). A document that is no valid Turtle gets
 * every known prefix declared, since a missing declaration is its most likely cause.</p>
 */
public final class SubmitService implements SubmitDocument {

    /** How often a document runs before a lost race is reported. */
    static final int MAX_ATTEMPTS = 5;

    /**
     * The class every resource a creator names must be an instance of: the provenance agent of the W3C
     * PROV-O vocabulary, which the creator slot of a history entry stands for.
     */
    static final String PROV_AGENT = "http://www.w3.org/ns/prov#Agent";

    /** Starts the comment that records the client software on a history entry. */
    static final String CLIENT_COMMENT_PREFIX = "client: ";

    private static final SimpleRdf RDF_FACTORY = new SimpleRdf();
    private static final IRI CREATE = RDF_FACTORY.createIRI(ArkresVocabulary.CREATE);
    private static final IRI OBJECT = RDF_FACTORY.createIRI(ArkresVocabulary.OBJECT);
    private static final IRI AGENT = RDF_FACTORY.createIRI(PROV_AGENT);

    private final ResourceSchema schema;
    private final ResourceRepository repository;
    private final GraphImport parser;
    private final ResourceIdFactory ids;
    private final ResourceIriBase base;
    private final PrefixBindings prefixes;
    private final HandleLookup handles;
    private final Clock clock;

    /**
     * Creates the engine.
     *
     * @param schema     the resource types and owned fields, read from the shapes
     * @param repository the store
     * @param parser     reads Turtle
     * @param ids        mints the IRIs of created resources a document names none for
     * @param base       the base an IRI a document names for a created resource lies under
     * @param prefixes   the prefixes the shipped files bind, known to every document and declared in rejections
     * @param handles    finds the resource a handle names
     * @param clock      supplies the day a default value {@code arkres:today} stands for, in its zone
     */
    public SubmitService(final ResourceSchema schema, final ResourceRepository repository, final GraphImport parser,
            final ResourceIdFactory ids, final ResourceIriBase base, final PrefixBindings prefixes,
            final HandleLookup handles, final Clock clock) {
        this.schema = Objects.requireNonNull(schema, "schema");
        this.repository = Objects.requireNonNull(repository, "repository");
        this.parser = Objects.requireNonNull(parser, "parser");
        this.ids = Objects.requireNonNull(ids, "ids");
        this.base = Objects.requireNonNull(base, "base");
        this.prefixes = Objects.requireNonNull(prefixes, "prefixes");
        this.handles = Objects.requireNonNull(handles, "handles");
        this.clock = Objects.requireNonNull(clock, "clock");
    }

    @Override
    public SubmitResult submit(final DatasetKey datasetKey, final String document, final Submitter submitter) {
        Objects.requireNonNull(datasetKey, "datasetKey");
        Objects.requireNonNull(document, "document");
        Objects.requireNonNull(submitter, "submitter");
        Graph graph = parse(document);
        try {
            Optional<Creator> creator = submitter.actor().map(code -> creator(datasetKey, code));
            Authorship authorship = new Authorship(creator.map(Creator::iri),
                    submitter.client().map(client -> CLIENT_COMMENT_PREFIX + client));
            rejectHandlesOfNewResources(graph);
            return apply(datasetKey, SubmittedDocument.of(resolveHandles(datasetKey, graph), schema, base), creator,
                    authorship);
        } catch (SubmitRejectedException e) {
            throw explained(e.getMessage(), prefixes.usedIn(e.getMessage()));
        }
    }

    private SubmitResult apply(final DatasetKey datasetKey, final SubmittedDocument parsed,
            final Optional<Creator> creator, final Authorship authorship) {
        SubmitConflictException lost = null;
        for (int attempt = 0; attempt < MAX_ATTEMPTS; attempt++) {
            try {
                List<SubmittedChange> changes = new ArrayList<>();
                LocalDate today = LocalDate.now(clock);
                repository.writeAll(datasetKey, authorship, batch -> {
                    creator.ifPresent(actor -> requireAgent(datasetKey, actor, batch));
                    changes.addAll(new DocumentApplication(parsed, schema, batch, ids, today).apply());
                });
                return new SubmitResult(changes);
            } catch (SubmitConflictException e) {
                lost = e;
            }
        }
        throw new SubmitRejectedException("concurrent writes changed the resources this document reads "
                + MAX_ATTEMPTS + " times in a row; nothing was written, submit it again: " + lost.getMessage());
    }

    /** An actor code and the resource it resolved to, before the write checks the resource's type. */
    private record Creator(String code, IRI iri) {
    }

    private Creator creator(final DatasetKey datasetKey, final String code) {
        try {
            return new Creator(code, RDF_FACTORY.createIRI(handles.resolve(datasetKey, code)));
        } catch (IllegalArgumentException e) {
            throw new SubmitRejectedException(noActor(datasetKey, code, "it names no single resource"));
        }
    }

    /**
     * Checks in the write transaction that the creator still is an agent: a resource deleted or
     * retyped since the lookup does not get to stand in the history.
     */
    private void requireAgent(final DatasetKey datasetKey, final Creator creator,
            final ResourceBatch batch) {
        Set<IRI> types = batch.slice(creator.iri()).stream(creator.iri(), VocabRdf.TYPE, null)
                .map(Triple::getObject).filter(IRI.class::isInstance).map(IRI.class::cast)
                .collect(Collectors.toSet());
        if (types.stream().anyMatch(type -> schema.superclasses(type).contains(AGENT))) {
            return;
        }
        String found = types.isEmpty() ? "no living resource"
                : "<" + creator.iri().getIRIString() + ">, typed " + types.stream()
                        .map(type -> "<" + type.getIRIString() + ">").sorted().collect(Collectors.joining(", "));
        throw new SubmitRejectedException(noActor(datasetKey, creator.code(), "it names " + found
                + ", which is no instance of <" + PROV_AGENT + ">"));
    }

    private String noActor(final DatasetKey datasetKey, final String code, final String reason) {
        return "the actor " + code + " this call names as its creator is no actor of dataset " + datasetKey.value()
                + ": " + reason + ". A code counts only in the dataset that assigned it; resource_list with type "
                + actorListing() + " lists the actors of this dataset. Name one of them, or name no actor to"
                + " write without a creator - do not guess a code and do not create an actor just for this";
    }

    /**
     * The class to list the actors of a dataset by: the most specific class every agent resource type
     * shares below {@code prov:Agent}, or the agent types themselves if they share none.
     */
    private String actorListing() {
        List<IRI> agentTypes = schema.resourceTypes().stream().map(RDF_FACTORY::createIRI)
                .filter(type -> schema.superclasses(type).contains(AGENT)).toList();
        Set<IRI> shared = new HashSet<>(
                agentTypes.isEmpty() ? Set.of() : schema.superclasses(agentTypes.get(0)));
        agentTypes.forEach(type -> shared.retainAll(schema.superclasses(type)));
        shared.removeAll(schema.superclasses(AGENT));
        List<IRI> named = shared.isEmpty() ? agentTypes : shared.stream()
                .filter(candidate -> shared.stream().noneMatch(other -> !other.equals(candidate)
                        && schema.superclasses(other).contains(candidate)))
                .toList();
        return named.stream().map(type -> "<" + type.getIRIString() + ">").sorted()
                .collect(Collectors.joining(" or "));
    }

    /** Resolved, a handle would look like an IRI the create gives its new resource. */
    private void rejectHandlesOfNewResources(final Graph graph) {
        List<String> named = graph.stream(null, VocabRdf.TYPE, CREATE)
                .flatMap(create -> graph.stream(create.getSubject(), OBJECT, null))
                .map(Triple::getObject).filter(IRI.class::isInstance).map(IRI.class::cast)
                .map(IRI::getIRIString).filter(iri -> iri.startsWith(HandleReferences.BASE))
                .map(iri -> "<" + iri.substring(HandleReferences.BASE.length()) + ">").sorted().toList();
        if (!named.isEmpty()) {
            throw new SubmitRejectedException("a create names its new resource by the relative IRI "
                    + String.join(", ", named) + ", which stands for the business code of an existing resource. Name"
                    + " the whole IRI, starting with <" + base.value() + ">, or write the new resource as a blank"
                    + " node to have its IRI assigned; its code is always assigned. " + IriAdvice.TEXT);
        }
    }

    private Graph resolveHandles(final DatasetKey datasetKey, final Graph graph) {
        Map<String, String> iriByHandle = new LinkedHashMap<>();
        List<String> unresolved = new ArrayList<>();
        HandleReferences.in(graph).forEach(handle -> {
            try {
                iriByHandle.put(handle, handles.resolve(datasetKey, handle));
            } catch (IllegalArgumentException e) {
                unresolved.add("<" + handle + "> " + e.getMessage());
            }
        });
        if (!unresolved.isEmpty()) {
            throw new SubmitRejectedException("a handle in the document names no single resource: "
                    + String.join("; ", unresolved));
        }
        return iriByHandle.isEmpty() ? graph : HandleReferences.replaced(graph, iriByHandle);
    }

    /**
     * Parses a document against the handle base, with every known prefix declared on its first line:
     * a declaration of the document's own comes later and wins, and the line a parse error names is
     * still the line of the document.
     */
    private Graph parse(final String document) {
        String known = prefixes.declarations().replace('\n', ' ');
        try {
            return parser.readTurtle(new ByteArrayInputStream((known + document).getBytes(StandardCharsets.UTF_8)),
                    RDF_FACTORY.createIRI(HandleReferences.BASE));
        } catch (RuntimeException e) {
            throw explained("the document is not valid Turtle; the prefixes below need no declaration, any other"
                    + " prefix does: " + e.getMessage(), prefixes);
        }
    }

    private static SubmitRejectedException explained(final String reason, final PrefixBindings used) {
        StringBuilder message = new StringBuilder(reason).append("\nNothing was written.");
        if (!used.isEmpty()) {
            message.append("\nThe prefixes for the namespaces this text names:\n").append(used.declarations());
        } else {
            message.append('\n');
        }
        message.append("Call describe without a type for every resource type and the activities a document"
                + " consists of, and describe with a type for its fields, edges, rules and a runnable example.");
        return new SubmitRejectedException(message.toString());
    }
}
