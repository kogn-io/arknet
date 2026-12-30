// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package io.kogn.resourceengine.resource.application;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import io.kogn.rdf.terms.BlankNode;
import io.kogn.rdf.terms.BlankNodeOrIRI;
import io.kogn.rdf.terms.IRI;
import io.kogn.rdf.terms.Literal;
import io.kogn.rdf.terms.RDF;
import io.kogn.rdf.terms.RDFTerm;
import io.kogn.rdf.terms.ReadableGraph;
import io.kogn.rdf.terms.SimpleRdf;
import io.kogn.rdf.terms.Triple;
import io.kogn.rdf.terms.vocab.VocabDct;
import io.kogn.rdf.terms.vocab.VocabRdf;
import io.kogn.rdf.terms.vocab.VocabRdfs;
import io.kogn.rdf.terms.vocab.VocabXsd;

import io.kogn.resourceengine.kernel.DatasetKey;
import io.kogn.resourceengine.kernel.DisplayLocale;
import io.kogn.resourceengine.kernel.LocalizedLiteral;
import io.kogn.resourceengine.resource.application.port.in.FieldDescription;
import io.kogn.resourceengine.resource.application.port.in.FindText;
import io.kogn.resourceengine.resource.application.port.in.HistoryReading;
import io.kogn.resourceengine.resource.application.port.in.ListResources;
import io.kogn.resourceengine.resource.application.port.in.ListedResource;
import io.kogn.resourceengine.resource.application.port.in.ReadResources;
import io.kogn.resourceengine.resource.application.port.in.RenderedField;
import io.kogn.resourceengine.resource.application.port.in.RenderedResource;
import io.kogn.resourceengine.resource.application.port.in.RenderedValue;
import io.kogn.resourceengine.resource.application.port.in.ResourceHistory;
import io.kogn.resourceengine.resource.application.port.in.ResourceListing;
import io.kogn.resourceengine.resource.application.port.in.ResourceReading;
import io.kogn.resourceengine.resource.application.port.in.TextHit;
import io.kogn.resourceengine.resource.application.port.in.TextSearchResult;
import io.kogn.resourceengine.resource.application.port.out.ResourceReader;
import io.kogn.resourceengine.resource.domain.ArkresVocabulary;
import io.kogn.resourceengine.resource.domain.PrefixBindings;
import io.kogn.resourceengine.resource.domain.ResourceSchema;
import io.kogn.resourceengine.resource.domain.ResourceSchema.OwnedField;
import io.kogn.resourceengine.resource.domain.SubmitRejectedException;

/**
 * Reads resources of any type and renders them from shapes and ontology alone (ADR-69): no type,
 * field or namespace of a bounded context is named here.
 *
 * <ul>
 * <li>The fields of a resource are those {@code describe} lists for its types, in the same order
 * ({@link DescribeService#FIELD_ORDER}); a field without a value is left out.</li>
 * <li>An owned field ({@code arkres:childKind}) renders its children in place, ordered by their
 * {@code arkres:orderedBy} value.</li>
 * <li>An IRI value renders as handle and label: a resource by its business code and the value of its
 * label field ({@code arkres:labelField}) - a type without one, or a node whose types reach two,
 * falls back to type label and handle - an ontology term by its {@code rdfs:label}.</li>
 * <li>A multilingual field ({@code sh:uniqueLang}) shows its value in the display language, marked
 * when it fell back to another, or every language on request.</li>
 * <li>An edge pointing at the resource whose property carries an inverse label
 * ({@code arkres:inverseLabel}) is shown as a field of its own, named by the inverse path
 * ({@code ^} and the prefixed name) and labelled by the inverse label, directly after the place of the
 * property's own field in describe order. Otherwise an edge whose property the ontology declares
 * {@code owl:SymmetricProperty}, or {@code owl:inverseOf} another, is merged into the resource's own
 * field; every other one is listed as incoming, from the resource owning its subject.</li>
 * <li>Any other node of the resource's slice - a fragment or blank node an edge of the resource
 * reaches without an owned field - renders in place under that edge, without a position.</li>
 * <li>Statements outside the shapes are kept as further statements, so a record from before a shape
 * change stays readable.</li>
 * </ul>
 *
 * <p>The same service lists resources of a type or of all, one line each or in full, in the order of
 * their codes; the schema it is built over is built once and shared by the three ports.</p>
 *
 * <p>Every read of one call runs in one read transaction of {@link ResourceReader}.</p>
 */
public final class ReadService implements ReadResources, ResourceHistory, ListResources, FindText {

    private static final RDF RDF_FACTORY = new SimpleRdf();
    private static final String OWL = "http://www.w3.org/2002/07/owl#";
    private static final IRI INVERSE_OF = RDF_FACTORY.createIRI(OWL + "inverseOf");
    private static final IRI SYMMETRIC_PROPERTY = RDF_FACTORY.createIRI(OWL + "SymmetricProperty");
    private static final IRI INVERSE_LABEL = RDF_FACTORY.createIRI(ArkresVocabulary.INVERSE_LABEL);
    private static final String INVERSE_PATH = "^";
    private static final String LANG_STRING = "http://www.w3.org/1999/02/22-rdf-syntax-ns#langString";
    private static final char FRAGMENT = '#';
    private static final Pattern CODE_NUMBER = Pattern.compile("^(.*?)(\\d+)$");
    private static final String BLANK_NODE_PREFIX = "_:";

    private final ResourceReader reader;
    private final ResourceSchema schema;
    private final ReadableGraph ontology;
    private final PrefixBindings prefixes;
    private final DescribeService describer;
    private final DisplayLocale defaultLocale;
    private final Set<IRI> symmetric;
    private final Map<IRI, IRI> inverse;
    private final Set<IRI> inverseLabelled;
    private final Map<String, List<FieldDescription>> fieldsByTypeAndLanguage = new ConcurrentHashMap<>();

    /**
     * Creates the service.
     *
     * @param reader        the store
     * @param schema        the rule data of the shapes: resource types, label, status and owned fields
     * @param ontology      the model ontologies: labels, inverse labels, class hierarchy, inverse and
     *                      symmetric properties
     * @param prefixes      the prefixes of the shipped files, for handles and prefixed names
     * @param describer     the description of the types, whose fields and order a reading shares
     * @param defaultLocale the display language when a call names none
     */
    public ReadService(final ResourceReader reader, final ResourceSchema schema, final ReadableGraph ontology,
            final PrefixBindings prefixes, final DescribeService describer, final DisplayLocale defaultLocale) {
        this.reader = Objects.requireNonNull(reader, "reader");
        this.schema = Objects.requireNonNull(schema, "schema");
        this.ontology = Objects.requireNonNull(ontology, "ontology");
        this.prefixes = Objects.requireNonNull(prefixes, "prefixes");
        this.describer = Objects.requireNonNull(describer, "describer");
        this.defaultLocale = Objects.requireNonNull(defaultLocale, "defaultLocale");
        this.symmetric = ontology.stream(null, VocabRdf.TYPE, SYMMETRIC_PROPERTY)
                .map(Triple::getSubject)
                .filter(IRI.class::isInstance)
                .map(IRI.class::cast)
                .collect(Collectors.toUnmodifiableSet());
        Map<IRI, IRI> inverses = new HashMap<>();
        ontology.stream(null, INVERSE_OF, null).forEach(triple -> {
            if (triple.getSubject() instanceof IRI one && triple.getObject() instanceof IRI other) {
                inverses.putIfAbsent(one, other);
                inverses.putIfAbsent(other, one);
            }
        });
        this.inverse = Map.copyOf(inverses);
        this.inverseLabelled = ontology.stream(null, INVERSE_LABEL, null)
                .map(Triple::getSubject)
                .filter(IRI.class::isInstance)
                .map(IRI.class::cast)
                .collect(Collectors.toUnmodifiableSet());
    }

    @Override
    public List<ResourceReading> read(final DatasetKey datasetKey, final List<String> handles,
            final String displayLocale, final boolean allLanguages) {
        Objects.requireNonNull(datasetKey, "datasetKey");
        List<String> requested = List.copyOf(Objects.requireNonNull(handles, "handles"));
        DisplayLocale locale = defaultLocale.withRequestedOverride(displayLocale);
        return reader.read(datasetKey, snapshot -> {
            Rendering rendering = new Rendering(snapshot, locale, allLanguages);
            return requested.stream().map(rendering::read).toList();
        });
    }

    @Override
    public ResourceListing list(final DatasetKey datasetKey, final String type, final String status,
            final String displayLocale, final boolean full, final int offset) {
        Objects.requireNonNull(datasetKey, "datasetKey");
        if (offset < 0) {
            throw new IllegalArgumentException("The offset is " + offset + "; it is 0 or more");
        }
        Set<IRI> types = listedTypes(type);
        Optional<IRI> wantedStatus = listedStatus(status, types);
        int limit = full ? FULL_LIMIT : COMPACT_LIMIT;
        DisplayLocale locale = defaultLocale.withRequestedOverride(displayLocale);
        return reader.read(datasetKey, snapshot -> {
            Rendering rendering = new Rendering(snapshot, locale, false);
            List<ListedResource> rows = snapshot.typedWith(types).stream()
                    .map(rendering::row)
                    .filter(row -> wantedStatus.isEmpty() || row.status()
                            .map(RenderedValue.Reference::iri)
                            .filter(wantedStatus.get().getIRIString()::equals)
                            .isPresent())
                    .sorted(ROW_ORDER)
                    .toList();
            int from = Math.min(offset, rows.size());
            List<ListedResource> window = rows.subList(from, Math.min(from + limit, rows.size()));
            List<ResourceReading> readings = full
                    ? window.stream().map(row -> rendering.read(row.handle(), RDF_FACTORY.createIRI(row.iri())))
                            .toList()
                    : List.of();
            return new ResourceListing(rows.size(), offset, limit, window, readings);
        });
    }

    @Override
    public HistoryReading history(final DatasetKey datasetKey, final String handle, final String displayLocale) {
        Objects.requireNonNull(datasetKey, "datasetKey");
        Objects.requireNonNull(handle, "handle");
        DisplayLocale locale = defaultLocale.withRequestedOverride(displayLocale);
        return reader.read(datasetKey, snapshot -> {
            Rendering rendering = new Rendering(snapshot, locale, false);
            Resolution resolution = rendering.resolve(handle);
            IRI iri = resolution.iri().orElseThrow(() -> new IllegalArgumentException(resolution.problem()));
            List<HistoryReading.Entry> entries = snapshot.history(iri).stream()
                    .map(entry -> new HistoryReading.Entry(entry.sequence(), entry.tombstone(), entry.created(),
                            entry.version(), entry.comment(), entry.creator().map(rendering::reference)))
                    .toList();
            boolean living = !snapshot.slice(iri).isEmpty();
            Optional<ResourceReader.Deletion> deletion = living ? Optional.empty() : snapshot.deletion(iri);
            if (!living && deletion.isEmpty() && entries.isEmpty()) {
                throw new IllegalArgumentException("no resource " + iri.getIRIString());
            }
            Optional<ResourceReading.Deleted> deleted = deletion.map(found -> rendering.deleted(handle, found));
            return new HistoryReading(handle, iri.getIRIString(), snapshot.publishState(iri), entries, deleted);
        });
    }

    @Override
    public TextSearchResult find(final DatasetKey datasetKey, final String query, final String type) {
        Objects.requireNonNull(datasetKey, "datasetKey");
        if (query == null || query.isBlank()) {
            throw new IllegalArgumentException(
                    "query must not be blank - pass a non-empty substring to search for, e.g. \"login\"");
        }
        Optional<Set<IRI>> wanted = type == null || type.isBlank() ? Optional.empty() : Optional.of(listedTypes(type));
        return reader.read(datasetKey, snapshot -> {
            TextFinder finder = new TextFinder(snapshot, schema, this::handleOf, this::iriHandle);
            List<Triple> matches = TextFinder.matches(snapshot, query);
            // a type filter has to know every owner before it can count; without one only the shown
            // window is resolved
            List<Triple> kept = wanted.isPresent() ? matches.stream()
                    .filter(match -> finder.typesOf(finder.locate(match).owner()).stream()
                            .anyMatch(wanted.get()::contains))
                    .toList() : matches;
            List<TextHit> hits = kept.stream().limit(LIMIT)
                    .map(match -> finder.hit(match, finder.locate(match), query)).toList();
            return new TextSearchResult(query, kept.size(), LIMIT, hits);
        });
    }

    /** The resource types a listing of {@code type} covers: the type itself and the types below it. */
    private Set<IRI> listedTypes(final String type) {
        Set<IRI> resourceTypes = schema.resourceTypes().stream().sorted().map(RDF_FACTORY::createIRI)
                .collect(Collectors.toCollection(LinkedHashSet::new));
        if (type == null || type.isBlank()) {
            return resourceTypes;
        }
        String wanted = type.strip();
        Set<IRI> classes = resourceTypes.stream().flatMap(resourceType -> schema.superclasses(resourceType).stream())
                .collect(Collectors.toCollection(LinkedHashSet::new));
        List<IRI> named = wanted.indexOf(':') >= 0
                ? prefixes.expand(wanted).map(RDF_FACTORY::createIRI).filter(classes::contains).stream().toList()
                : named(classes, wanted);
        if (named.isEmpty()) {
            throw new IllegalArgumentException("No resource class is named \"" + wanted + "\"; name a resource"
                    + " type or a class above one by prefixed name or label: " + described(resourceTypes)
                    + ". describe lists them");
        }
        if (named.size() > 1) {
            throw new IllegalArgumentException("\"" + wanted + "\" names several classes: " + described(named)
                    + "; pass the prefixed name of the one you mean");
        }
        return resourceTypes.stream().filter(resourceType -> schema.superclasses(resourceType).contains(named.get(0)))
                .collect(Collectors.toCollection(LinkedHashSet::new));
    }

    /** The status a listing keeps, empty for any; rejected unless every listed type has that status. */
    private Optional<IRI> listedStatus(final String status, final Set<IRI> types) {
        if (status == null || status.isBlank()) {
            return Optional.empty();
        }
        String wanted = status.strip();
        List<IRI> withoutStatus = types.stream().filter(listed -> schema.statusField(Set.of(listed)).isEmpty())
                .toList();
        if (!withoutStatus.isEmpty()) {
            throw new IllegalArgumentException("A status filter needs a type that has a status field; no status"
                    + " rules on " + described(withoutStatus) + ". Pass a type, and see describe for the type's"
                    + " status rules");
        }
        Set<IRI> known = types.stream().flatMap(listed -> schema.statusField(Set.of(listed)).stream())
                .flatMap(field -> Stream.concat(Stream.of(field.initial()), Stream.concat(
                        field.transitions().stream().flatMap(transition -> Stream.of(transition.from(),
                                transition.to())),
                        field.deletable().stream())))
                .filter(IRI.class::isInstance)
                .map(IRI.class::cast)
                .collect(Collectors.toCollection(LinkedHashSet::new));
        List<IRI> named = wanted.indexOf(':') >= 0
                ? prefixes.expand(wanted).map(RDF_FACTORY::createIRI).filter(known::contains).stream().toList()
                : named(known, wanted);
        if (named.size() != 1) {
            throw new IllegalArgumentException((named.isEmpty() ? "No status is named \"" + wanted + "\""
                    : "\"" + wanted + "\" names several statuses") + "; the statuses of " + described(types)
                    + " are " + described(known) + ". describe shows the rules");
        }
        return Optional.of(named.get(0));
    }

    /** The terms a name means: those with that label, and only without one those with that local name. */
    private List<IRI> named(final Collection<IRI> candidates, final String name) {
        List<IRI> byLabel = candidates.stream().filter(term -> ontology.stream(term, VocabRdfs.LABEL, null)
                .map(Triple::getObject)
                .filter(Literal.class::isInstance)
                .map(literal -> ((Literal) literal).getLexicalForm())
                .anyMatch(name::equalsIgnoreCase)).toList();
        return byLabel.isEmpty()
                ? candidates.stream().filter(term -> localName(term).equalsIgnoreCase(name)).toList()
                : byLabel;
    }

    private String described(final Collection<IRI> terms) {
        return terms.stream().map(term -> iriHandle(term) + text(ontology, term, VocabRdfs.LABEL, defaultLocale)
                .map(label -> " \"" + label + "\"").orElse("")).toList().toString();
    }

    private static final Comparator<ListedResource> ROW_ORDER = Comparator.comparing(ReadService::codePrefix)
            .thenComparingLong(ReadService::codeNumber)
            .thenComparing(ListedResource::handle)
            .thenComparing(ListedResource::iri);

    private static String codePrefix(final ListedResource row) {
        Matcher code = CODE_NUMBER.matcher(row.handle());
        return code.matches() ? code.group(1) : row.handle();
    }

    private static long codeNumber(final ListedResource row) {
        Matcher code = CODE_NUMBER.matcher(row.handle());
        return code.matches() && code.group(2).length() < 18 ? Long.parseLong(code.group(2)) : -1;
    }

    /** A handle resolved to an IRI, or why it resolves to none. */
    private record Resolution(Optional<IRI> iri, String problem) {

        static Resolution of(final IRI iri) {
            return new Resolution(Optional.of(iri), "");
        }

        static Resolution failed(final String problem) {
            return new Resolution(Optional.empty(), problem);
        }
    }

    /** The reads and caches of one call. */
    private final class Rendering {

        private final ResourceReader.Snapshot snapshot;
        private final DisplayLocale locale;
        private final boolean allLanguages;
        private final Map<IRI, RenderedValue.Reference> references = new HashMap<>();
        private final Set<BlankNodeOrIRI> inProgress = new HashSet<>();
        private final Map<ReadableGraph, Set<RDFTerm>> ownedNodesByGraph = new IdentityHashMap<>();

        private Rendering(final ResourceReader.Snapshot snapshot, final DisplayLocale locale,
                final boolean allLanguages) {
            this.snapshot = snapshot;
            this.locale = locale;
            this.allLanguages = allLanguages;
        }

        ResourceReading read(final String handle) {
            Resolution resolution = resolve(handle);
            if (resolution.iri().isEmpty()) {
                return new ResourceReading.Unresolved(handle, resolution.problem());
            }
            return read(handle, resolution.iri().get());
        }

        ResourceReading read(final String handle, final IRI iri) {
            ReadableGraph slice = snapshot.slice(iri);
            if (!slice.isEmpty()) {
                return new ResourceReading.Found(handle, resource(iri, slice));
            }
            return snapshot.deletion(iri).<ResourceReading>map(deletion -> deleted(handle, deletion))
                    .orElseGet(() -> new ResourceReading.Unresolved(handle, "no resource " + iri.getIRIString()));
        }

        /** One line of a listing; every part falls back like a reference does, nothing here fails the list. */
        ListedResource row(final IRI iri) {
            ReadableGraph slice = snapshot.slice(iri);
            Set<IRI> types = typesOf(iri, slice);
            Set<IRI> multilingual = schema.multilingualFields(types);
            Optional<RenderedValue.Text> label = labelField(types).flatMap(field -> {
                List<Literal> literals = slice.stream(iri, field, null).map(Triple::getObject)
                        .filter(Literal.class::isInstance).map(Literal.class::cast).toList();
                if (literals.isEmpty()) {
                    return Optional.empty();
                }
                return multilingual.contains(field) ? Optional.of(selected(literals))
                        : literals.stream().min(Comparator.comparing(Literal::getLexicalForm))
                                .map(literal -> text(literal, false));
            });
            Optional<RenderedValue.Reference> status = statusField(types).flatMap(field -> slice
                    .stream(iri, field, null).map(Triple::getObject)
                    .filter(IRI.class::isInstance).map(IRI.class::cast)
                    .map(this::reference)
                    .min(Comparator.comparing(RenderedValue.Reference::handle)));
            return new ListedResource(iri.getIRIString(), handleOf(iri, slice), typeLabel(types), label, status);
        }

        Resolution resolve(final String written) {
            String handle = written.strip();
            if (handle.isEmpty()) {
                return Resolution.failed("an empty handle names no resource; pass a business code such as"
                        + " ITEM-1, a full IRI or a prefixed name");
            }
            if (handle.startsWith(BLANK_NODE_PREFIX)) {
                return Resolution.failed("a blank node \"" + handle + "\" has no handle that stays the same"
                        + " between two reads; pass the business code or IRI of the resource holding it");
            }
            if (handle.indexOf(':') < 0) {
                return byCode(handle);
            }
            Optional<String> expanded = prefixes.expand(handle);
            if (expanded.isEmpty()) {
                return Resolution.failed("the prefix of \"" + handle + "\" is not bound; the prefixes are "
                        + prefixes.byPrefix().keySet().stream().sorted().toList()
                        + ". Pass a full IRI or a business code instead");
            }
            String iri = expanded.get();
            int fragment = iri.indexOf(FRAGMENT);
            if (fragment >= 0 && !snapshot.slice(RDF_FACTORY.createIRI(iri.substring(0, fragment))).isEmpty()) {
                return Resolution.failed("<" + iri + "> is part of <" + iri.substring(0, fragment)
                        + ">; read that resource, it renders the nodes of its slice in place");
            }
            if (fragment >= 0) {
                return Resolution.failed("<" + iri + "> names no resource, the IRI of a resource carries no '#';"
                        + " it is a term of the ontology, which describe explains, or part of a resource that"
                        + " does not exist");
            }
            return Resolution.of(RDF_FACTORY.createIRI(iri));
        }

        private Resolution byCode(final String code) {
            List<IRI> living = snapshot.withCode(code);
            if (living.size() > 1) {
                return Resolution.failed("the code " + code + " names several resources: "
                        + living.stream().map(IRI::getIRIString).sorted().toList()
                        + "; pass the IRI of the one you mean");
            }
            if (living.size() == 1) {
                return Resolution.of(living.get(0));
            }
            return snapshot.deletedWithCode(code).map(Resolution::of)
                    .orElseGet(() -> Resolution.failed("no resource carries the code " + code));
        }

        private RenderedResource resource(final IRI iri, final ReadableGraph slice) {
            Set<IRI> types = typesOf(iri, slice);
            String handle = handleOf(iri, slice);
            Map<IRI, Set<RDFTerm>> merged = new LinkedHashMap<>();
            Map<IRI, Set<RDFTerm>> inverted = new LinkedHashMap<>();
            Map<IRI, Set<RDFTerm>> incoming = new LinkedHashMap<>();
            snapshot.pointingAt(iri).stream().forEach(triple -> {
                RDFTerm from = owner(triple.getSubject(), snapshot);
                if (from.equals(iri)) {
                    return;
                }
                IRI property = triple.getPredicate();
                if (inverseLabelled.contains(property)) {
                    inverted.computeIfAbsent(property, any -> new LinkedHashSet<>()).add(from);
                } else if (symmetric.contains(property)) {
                    merged.computeIfAbsent(property, any -> new LinkedHashSet<>()).add(from);
                } else if (inverse.containsKey(property)) {
                    merged.computeIfAbsent(inverse.get(property), any -> new LinkedHashSet<>()).add(from);
                } else {
                    incoming.computeIfAbsent(property, any -> new LinkedHashSet<>()).add(from);
                }
            });
            Fields fields = fields(iri, slice, types, merged, inverted, Set.of());
            Optional<RenderedValue.Text> label = labelField(types)
                    .flatMap(field -> fields.valuesOf(field).stream()
                            .filter(RenderedValue.Text.class::isInstance)
                            .map(RenderedValue.Text.class::cast)
                            .findFirst());
            Optional<RenderedValue.Reference> status = statusField(types)
                    .flatMap(field -> fields.valuesOf(field).stream()
                            .filter(RenderedValue.Reference.class::isInstance)
                            .map(RenderedValue.Reference.class::cast)
                            .findFirst());
            List<ResourceReader.HistoryEntry> history = snapshot.history(iri);
            Optional<String> created = history.stream().findFirst().map(ResourceReader.HistoryEntry::created);
            Optional<String> lastChanged = history.isEmpty() ? Optional.empty()
                    : Optional.of(history.get(history.size() - 1).created());
            List<RenderedField> incomingFields = incoming.entrySet().stream()
                    .map(entry -> field(entry.getKey(), label(entry.getKey()), entry.getValue().stream()
                            .map(this::value).sorted(VALUE_ORDER).toList()))
                    .sorted(Comparator.comparing(RenderedField::name))
                    .toList();
            return new RenderedResource(iri.getIRIString(), handle, typeLabel(types),
                    types.stream().map(this::reference).sorted(Comparator.comparing(RenderedValue.Reference::handle))
                            .toList(),
                    label, status, created, lastChanged, fields.shaped(), incomingFields, fields.others());
        }

        ResourceReading.Deleted deleted(final String handle, final ResourceReader.Deletion deletion) {
            ReadableGraph last = deletion.lastVersion();
            Fields fields = fields(deletion.resource(), last, typesOf(deletion.resource(), last), Map.of(),
                    Map.of(), Set.of());
            return new ResourceReading.Deleted(handle, deletion.resource().getIRIString(), deletion.deletedAt(),
                    deletion.comment(), deletion.code(),
                    Stream.concat(fields.shaped().stream(), fields.others().stream()).toList());
        }

        /**
         * The fields of {@code subject} in {@code graph}: those of its shapes in describe order, each
         * followed by its inverse field if {@code inverted} holds edges of that property pointing at the
         * subject, and the further statements.
         */
        private Fields fields(final BlankNodeOrIRI subject, final ReadableGraph graph, final Set<IRI> types,
                final Map<IRI, Set<RDFTerm>> merged, final Map<IRI, Set<RDFTerm>> inverted,
                final Set<IRI> skipped) {
            inProgress.add(subject);
            try {
                return fieldsOf(subject, graph, types, merged, inverted, skipped);
            } finally {
                inProgress.remove(subject);
            }
        }

        private Fields fieldsOf(final BlankNodeOrIRI subject, final ReadableGraph graph, final Set<IRI> types,
                final Map<IRI, Set<RDFTerm>> merged, final Map<IRI, Set<RDFTerm>> inverted,
                final Set<IRI> skipped) {
            Map<IRI, Set<RDFTerm>> values = new LinkedHashMap<>();
            graph.stream(subject, null, null)
                    .filter(triple -> !VocabRdf.TYPE.equals(triple.getPredicate()))
                    .filter(triple -> !skipped.contains(triple.getPredicate()))
                    .forEach(triple -> values.computeIfAbsent(triple.getPredicate(), any -> new LinkedHashSet<>())
                            .add(triple.getObject()));
            merged.forEach((property, from) -> values.computeIfAbsent(property, any -> new LinkedHashSet<>())
                    .addAll(from));
            Set<IRI> multilingual = schema.multilingualFields(types);
            Map<IRI, Set<RDFTerm>> inverseLeft = new LinkedHashMap<>(inverted);
            List<RenderedField> shaped = new ArrayList<>();
            for (FieldDescription description : descriptions(types)) {
                IRI property = RDF_FACTORY.createIRI(description.iri());
                Set<RDFTerm> held = values.remove(property);
                if (held != null && !held.isEmpty()) {
                    shaped.add(field(property, description.label(),
                            values(property, held, graph, multilingual.contains(property))));
                }
                Set<RDFTerm> from = inverseLeft.remove(property);
                if (from != null) {
                    shaped.add(inverseField(property, from));
                }
            }
            inverseLeft.entrySet().stream()
                    .map(entry -> inverseField(entry.getKey(), entry.getValue()))
                    .sorted(Comparator.comparing(RenderedField::name))
                    .forEach(shaped::add);
            List<RenderedField> others = values.entrySet().stream()
                    .map(entry -> field(entry.getKey(), label(entry.getKey()),
                            values(entry.getKey(), entry.getValue(), graph, false)))
                    .sorted(Comparator.comparing(RenderedField::name))
                    .toList();
            return new Fields(shaped, others);
        }

        private List<RenderedValue> values(final IRI property, final Set<RDFTerm> held, final ReadableGraph graph,
                final boolean multilingual) {
            Optional<OwnedField> owned = schema.ownedField(property);
            if (owned.isPresent()) {
                Stream<RenderedValue> children = held.stream()
                        .filter(BlankNodeOrIRI.class::isInstance)
                        .filter(child -> !inProgress.contains(child))
                        .<RenderedValue>map(child -> child((BlankNodeOrIRI) child, graph, owned.get()))
                        .sorted(CHILD_ORDER);
                Stream<RenderedValue> backEdges = held.stream()
                        .filter(BlankNodeOrIRI.class::isInstance)
                        .filter(inProgress::contains)
                        .map(this::value);
                return Stream.concat(children, backEdges).toList();
            }
            List<RenderedValue> rendered = new ArrayList<>();
            List<Literal> literals = held.stream().filter(Literal.class::isInstance).map(Literal.class::cast)
                    .toList();
            if (multilingual && !allLanguages && !literals.isEmpty()) {
                rendered.add(selected(literals));
            } else {
                literals.stream().map(literal -> text(literal, false)).forEach(rendered::add);
            }
            held.stream().filter(term -> !(term instanceof Literal))
                    .map(term -> inSlice(term, graph) ? inPlace((BlankNodeOrIRI) term, graph) : value(term))
                    .forEach(rendered::add);
            return rendered.stream().sorted(VALUE_ORDER).toList();
        }

        /**
         * Whether {@code term} is a further node of the graph being rendered - a fragment or blank node of
         * the resource's slice that no owned field reaches - and not already being rendered higher up.
         */
        private boolean inSlice(final RDFTerm term, final ReadableGraph graph) {
            return term instanceof BlankNodeOrIRI node && !inProgress.contains(node)
                    && !ownedNodes(graph).contains(node)
                    && graph.stream(node, null, null).findAny().isPresent();
        }

        /**
         * The nodes of {@code graph} an owned field holds, at any depth: they render in order under that
         * field, so an edge reaching one of them otherwise renders it as a reference, not a second time.
         */
        private Set<RDFTerm> ownedNodes(final ReadableGraph graph) {
            return ownedNodesByGraph.computeIfAbsent(graph, any -> graph.stream()
                    .filter(triple -> schema.ownedField(triple.getPredicate()).isPresent())
                    .map(Triple::getObject)
                    .collect(Collectors.toUnmodifiableSet()));
        }

        /** A node of the slice no owned field reaches, rendered in place under the edge pointing at it. */
        private RenderedValue.Child inPlace(final BlankNodeOrIRI node, final ReadableGraph graph) {
            Fields fields = fields(node, graph, typesOf(node, graph), Map.of(), Map.of(), Set.of());
            return new RenderedValue.Child(term(node), Optional.empty(), fields.shaped(), fields.others());
        }

        private RenderedValue.Child child(final BlankNodeOrIRI child, final ReadableGraph graph,
                final OwnedField owned) {
            Set<IRI> types = new LinkedHashSet<>(typesOf(child, graph));
            types.add(owned.childClass());
            Optional<Integer> position = graph.stream(child, owned.orderedBy(), null)
                    .map(Triple::getObject)
                    .filter(Literal.class::isInstance)
                    .map(term -> parsePosition(((Literal) term).getLexicalForm()))
                    .flatMap(Optional::stream)
                    .findFirst();
            Fields fields = fields(child, graph, types, Map.of(), Map.of(), Set.of(owned.orderedBy()));
            return new RenderedValue.Child(term(child), position, fields.shaped(), fields.others());
        }

        private RenderedValue.Text selected(final List<Literal> literals) {
            List<LocalizedLiteral> candidates = literals.stream()
                    .map(literal -> literal.getLanguageTag()
                            .map(tag -> LocalizedLiteral.tagged(literal.getLexicalForm(), tag))
                            .orElseGet(() -> LocalizedLiteral.untagged(literal.getLexicalForm())))
                    .toList();
            LocalizedLiteral chosen = locale.select(candidates).orElseThrow();
            Literal literal = literals.stream()
                    .filter(candidate -> candidate.getLexicalForm().equals(chosen.value())
                            && Objects.equals(candidate.getLanguageTag().orElse(null), chosen.languageTag()))
                    .findFirst()
                    .orElseThrow();
            return text(literal, !inRequestedLanguage(chosen.languageTag()));
        }

        private boolean inRequestedLanguage(final String tag) {
            return tag != null && Locale.forLanguageTag(tag).getLanguage()
                    .equalsIgnoreCase(locale.requested().getLanguage());
        }

        private RenderedValue.Text text(final Literal literal, final boolean fallback) {
            String datatype = literal.getDatatype() == null ? null : literal.getDatatype().getIRIString();
            Optional<String> shown = literal.getLanguageTag().isPresent() || datatype == null
                    || VocabXsd.STRING.getIRIString().equals(datatype) || LANG_STRING.equals(datatype)
                    ? Optional.empty() : Optional.of(prefixes.abbreviate(datatype));
            return new RenderedValue.Text(literal.getLexicalForm(), literal.getLanguageTag(), shown, fallback);
        }

        private RenderedValue value(final RDFTerm term) {
            if (term instanceof IRI iri) {
                return reference(iri);
            }
            if (term instanceof Literal literal) {
                return text(literal, false);
            }
            String blank = term(term);
            return new RenderedValue.Reference(blank, blank, blank);
        }

        private RenderedValue.Reference reference(final IRI iri) {
            RenderedValue.Reference known = references.get(iri);
            if (known != null) {
                return known;
            }
            RenderedValue.Reference created = newReference(iri);
            references.put(iri, created);
            return created;
        }

        private RenderedValue.Reference newReference(final IRI iri) {
            Optional<String> termLabel = text(ontology, iri, VocabRdfs.LABEL);
            if (termLabel.isPresent()) {
                return new RenderedValue.Reference(iri.getIRIString(), iriHandle(iri), termLabel.get());
            }
            if (iri.getIRIString().indexOf(FRAGMENT) >= 0) {
                return new RenderedValue.Reference(iri.getIRIString(), iriHandle(iri), iriHandle(iri));
            }
            ReadableGraph slice = snapshot.slice(iri);
            if (slice.isEmpty()) {
                return new RenderedValue.Reference(iri.getIRIString(), iriHandle(iri), iriHandle(iri));
            }
            Set<IRI> types = typesOf(iri, slice);
            String handle = handleOf(iri, slice);
            Set<IRI> multilingual = schema.multilingualFields(types);
            String label = labelField(types)
                    .flatMap(field -> {
                        List<Literal> literals = slice.stream(iri, field, null).map(Triple::getObject)
                                .filter(Literal.class::isInstance).map(Literal.class::cast).toList();
                        if (literals.isEmpty()) {
                            return Optional.<String>empty();
                        }
                        return Optional.of(multilingual.contains(field) ? selected(literals).text()
                                : literals.stream().map(Literal::getLexicalForm).sorted().findFirst().orElseThrow());
                    })
                    .orElseGet(() -> typeLabel(types) + " " + handle);
            return new RenderedValue.Reference(iri.getIRIString(), handle, label);
        }

        /**
         * The label field of a node, empty for a type without one - and for a node whose types reach
         * two, which falls back like a type without one instead of failing the whole read.
         */
        private Optional<IRI> labelField(final Set<IRI> types) {
            try {
                return schema.labelField(types);
            } catch (IllegalArgumentException twoLabelFields) {
                return Optional.empty();
            }
        }

        /** The status field of a node, empty for a type without one or a node whose types reach two. */
        private Optional<IRI> statusField(final Set<IRI> types) {
            try {
                return schema.statusField(types).map(ResourceSchema.StatusField::property);
            } catch (SubmitRejectedException twoStatusFields) {
                return Optional.empty();
            }
        }

        private String typeLabel(final Set<IRI> types) {
            Optional<IRI> resourceType;
            try {
                resourceType = schema.resourceTypeOf(types).map(ResourceSchema.ResourceType::type);
            } catch (SubmitRejectedException twoResourceTypes) {
                resourceType = Optional.empty();
            }
            return resourceType.or(() -> types.stream().min(Comparator.comparing(IRI::getIRIString)))
                    .map(this::label)
                    .orElse("Resource");
        }

        private List<FieldDescription> descriptions(final Set<IRI> types) {
            Map<String, FieldDescription> byIri = new LinkedHashMap<>();
            types.stream().sorted(Comparator.comparing(IRI::getIRIString))
                    .flatMap(type -> fieldsOf(type).stream())
                    .forEach(description -> byIri.putIfAbsent(description.iri(), description));
            return byIri.values().stream().sorted(DescribeService.FIELD_ORDER).toList();
        }

        private List<FieldDescription> fieldsOf(final IRI type) {
            return fieldsByTypeAndLanguage.computeIfAbsent(type.getIRIString() + " " + locale.requested()
                    .toLanguageTag(), any -> describer.fields(type, locale));
        }

        private Optional<String> text(final ReadableGraph graph, final BlankNodeOrIRI subject, final IRI property) {
            return ReadService.text(graph, subject, property, locale);
        }

        private String label(final IRI property) {
            return text(ontology, property, VocabRdfs.LABEL).orElseGet(() -> localName(property));
        }

        /** The resources edges of {@code property} come from, read on the resource they point at. */
        private RenderedField inverseField(final IRI property, final Set<RDFTerm> from) {
            return new RenderedField(property.getIRIString(),
                    INVERSE_PATH + prefixes.abbreviate(property.getIRIString()),
                    text(ontology, property, INVERSE_LABEL).orElseGet(() -> INVERSE_PATH + localName(property)),
                    from.stream().map(this::value).sorted(VALUE_ORDER).toList(), true);
        }
    }

    /** The fields of one subject: those its shapes give it, and the further statements. */
    private record Fields(List<RenderedField> shaped, List<RenderedField> others) {

        List<RenderedValue> valuesOf(final IRI property) {
            return shaped.stream().filter(field -> !field.inverse() && field.iri().equals(property.getIRIString()))
                    .flatMap(field -> field.values().stream())
                    .toList();
        }
    }

    private static final Comparator<RenderedValue> VALUE_ORDER = Comparator.comparing(ReadService::sortKey);

    private static final Comparator<RenderedValue> CHILD_ORDER = Comparator.comparing(
            (RenderedValue value) -> ((RenderedValue.Child) value).position().orElse(Integer.MAX_VALUE))
            .thenComparing(value -> ((RenderedValue.Child) value).iri());

    private static String sortKey(final RenderedValue value) {
        return switch (value) {
            case RenderedValue.Text text -> "0 " + text.language().orElse("") + " " + text.text();
            case RenderedValue.Reference reference -> "1 " + reference.handle();
            case RenderedValue.Child child -> "2 " + child.iri();
        };
    }

    private RenderedField field(final IRI property, final String label, final List<RenderedValue> values) {
        return new RenderedField(property.getIRIString(), prefixes.abbreviate(property.getIRIString()), label,
                values);
    }

    private static Optional<String> text(final ReadableGraph graph, final BlankNodeOrIRI subject,
            final IRI property, final DisplayLocale locale) {
        List<LocalizedLiteral> candidates = graph.stream(subject, property, null)
                .map(Triple::getObject)
                .filter(Literal.class::isInstance)
                .map(Literal.class::cast)
                .map(literal -> literal.getLanguageTag()
                        .map(tag -> LocalizedLiteral.tagged(literal.getLexicalForm(), tag))
                        .orElseGet(() -> LocalizedLiteral.untagged(literal.getLexicalForm())))
                .toList();
        return locale.select(candidates).map(LocalizedLiteral::value);
    }

    static Set<IRI> typesOf(final BlankNodeOrIRI subject, final ReadableGraph graph) {
        return graph.stream(subject, VocabRdf.TYPE, null)
                .map(Triple::getObject)
                .filter(IRI.class::isInstance)
                .map(IRI.class::cast)
                .collect(Collectors.toCollection(LinkedHashSet::new));
    }

    private String handleOf(final IRI iri, final ReadableGraph slice) {
        return slice.stream(iri, VocabDct.IDENTIFIER, null)
                .map(Triple::getObject)
                .filter(Literal.class::isInstance)
                .map(term -> ((Literal) term).getLexicalForm())
                .sorted()
                .findFirst()
                .orElseGet(() -> iriHandle(iri));
    }

    /** An IRI's handle without a code: its prefixed name if a shipped prefix covers it, else the IRI. */
    private String iriHandle(final IRI iri) {
        String abbreviated = prefixes.abbreviate(iri.getIRIString());
        return abbreviated.startsWith("<") ? iri.getIRIString() : abbreviated;
    }

    /**
     * The resource an edge comes from: the subject itself, the resource owning a child fragment, or the
     * resource whose slice holds a blank node.
     */
    private static RDFTerm owner(final BlankNodeOrIRI subject, final ResourceReader.Snapshot snapshot) {
        if (subject instanceof BlankNode blankNode) {
            return snapshot.holding(blankNode).<RDFTerm>map(ReadService::withoutFragment).orElse(blankNode);
        }
        return withoutFragment((IRI) subject);
    }

    private static IRI withoutFragment(final IRI iri) {
        int fragment = iri.getIRIString().indexOf(FRAGMENT);
        return fragment < 0 ? iri : RDF_FACTORY.createIRI(iri.getIRIString().substring(0, fragment));
    }

    private static String term(final RDFTerm term) {
        if (term instanceof IRI iri) {
            return iri.getIRIString();
        }
        if (term instanceof BlankNode blankNode) {
            return BLANK_NODE_PREFIX + blankNode.uniqueReference();
        }
        return term.toString();
    }

    private static Optional<Integer> parsePosition(final String lexical) {
        try {
            return Optional.of(Integer.valueOf(lexical.strip()));
        } catch (NumberFormatException notANumber) {
            return Optional.empty();
        }
    }

    private static String localName(final IRI term) {
        String iri = term.getIRIString();
        int cut = Math.max(iri.lastIndexOf('#'), Math.max(iri.lastIndexOf('/'), iri.lastIndexOf(':')));
        return iri.substring(cut + 1);
    }
}
