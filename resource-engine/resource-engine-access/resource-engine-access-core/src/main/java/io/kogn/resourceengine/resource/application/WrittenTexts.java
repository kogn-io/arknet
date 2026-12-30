// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package io.kogn.resourceengine.resource.application;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.Set;
import java.util.TreeMap;
import java.util.stream.Collectors;

import io.kogn.rdf.terms.BlankNode;
import io.kogn.rdf.terms.IRI;
import io.kogn.rdf.terms.Literal;
import io.kogn.rdf.terms.RDFTerm;
import io.kogn.rdf.terms.ReadableGraph;
import io.kogn.rdf.terms.Triple;
import io.kogn.rdf.terms.vocab.VocabRdf;

import io.kogn.resourceengine.resource.application.port.in.SubmittedChange.Child;
import io.kogn.resourceengine.resource.application.port.in.SubmittedChange.WrittenText;
import io.kogn.resourceengine.resource.application.port.out.ChildNames;
import io.kogn.resourceengine.resource.domain.ResourceSchema;
import io.kogn.resourceengine.resource.domain.ResourceSchema.OwnedField;
import io.kogn.resourceengine.resource.domain.SubmittedDocument;
import io.kogn.resourceengine.resource.domain.SubmittedDocument.Activity;
import io.kogn.resourceengine.resource.domain.SubmittedDocument.AddTo;
import io.kogn.resourceengine.resource.domain.SubmittedDocument.Update;
import io.kogn.resourceengine.resource.domain.SubmittedDocument.UpdateIn;

/**
 * Reads which languages of which multilingual fields the activities on one stored resource write,
 * set against the slice before and the slice after them. Both slices are those of the running write
 * transaction, so the answer describes the state the document is applied to.
 *
 * <p>Counted are the resource's own fields and the fields of a child an update-in changes in place,
 * each child on its own. A child the document adds or removes is no counterpart of a stored one, so
 * neither says anything about a language standing before the document.</p>
 */
final class WrittenTexts {

    private final ReadableGraph source;
    private final ResourceSchema schema;

    /**
     * @param source the triples of the document
     * @param schema tells the multilingual fields and the owned fields
     */
    WrittenTexts(final ReadableGraph source, final ResourceSchema schema) {
        this.source = source;
        this.schema = schema;
    }

    /**
     * The multilingual fields the activities write, the resource's own first, then those of its
     * children by list and position.
     *
     * @param subject    the stored resource
     * @param before     its slice before the document
     * @param after      its slice after the activities
     * @param names      the names of its children before the document
     * @param activities the activities on it
     * @return one entry per field
     */
    List<WrittenText> of(final IRI subject, final ReadableGraph before, final ReadableGraph after,
            final ChildNames names, final List<Activity> activities) {
        Map<IRI, Set<String>> own = new HashMap<>();
        List<WrittenText> ofChildren = new ArrayList<>();
        for (Activity activity : activities) {
            switch (activity) {
                case Update update -> collect(update.sets(), own);
                case AddTo addTo -> languageOf(addTo.value()).ifPresent(language -> own
                        .computeIfAbsent(addTo.field(), key -> new HashSet<>()).add(language));
                case UpdateIn updateIn -> ofChildren.addAll(ofChild(updateIn, before, after, names));
                default -> {
                }
            }
        }
        List<WrittenText> texts = new ArrayList<>(ofNode(subject, Optional.empty(), before, after, own));
        ofChildren.sort(Comparator.comparing((WrittenText text) -> text.child().orElseThrow().field())
                .thenComparingInt(text -> text.child().orElseThrow().position()));
        texts.addAll(ofChildren);
        return texts;
    }

    private List<WrittenText> ofChild(final UpdateIn updateIn, final ReadableGraph before, final ReadableGraph after,
            final ChildNames names) {
        OwnedField list = schema.ownedField(updateIn.field()).orElseThrow();
        IRI child = names.storedByPosition(list.property(), list.orderedBy()).get(updateIn.position());
        OptionalInt position = child == null ? OptionalInt.empty() : after.stream(child, list.orderedBy(), null)
                .map(Triple::getObject).map(SubmittedDocument::positionOf).filter(OptionalInt::isPresent)
                .findFirst().orElse(OptionalInt.empty());
        if (position.isEmpty()) {
            return List.of();
        }
        Map<IRI, Set<String>> written = new HashMap<>();
        collect(updateIn.sets(), written);
        return ofNode(child, Optional.of(new Child(list.property().getIRIString(), position.getAsInt())), before,
                after, written);
    }

    private List<WrittenText> ofNode(final IRI node, final Optional<Child> child, final ReadableGraph before,
            final ReadableGraph after, final Map<IRI, Set<String>> written) {
        Set<IRI> multilingual = schema.multilingualFields(before.stream(node, VocabRdf.TYPE, null)
                .map(Triple::getObject).filter(IRI.class::isInstance).map(IRI.class::cast)
                .collect(Collectors.toUnmodifiableSet()));
        return written.entrySet().stream()
                .filter(field -> multilingual.contains(field.getKey()))
                .sorted(Comparator.comparing(field -> field.getKey().getIRIString()))
                .map(field -> {
                    Map<String, Set<String>> was = textsByLanguage(before, node, field.getKey());
                    Map<String, Set<String>> now = textsByLanguage(after, node, field.getKey());
                    Set<String> changed = field.getValue().stream()
                            .filter(language -> !Objects.equals(was.get(language), now.get(language)))
                            .collect(Collectors.toUnmodifiableSet());
                    Set<String> kept = was.keySet().stream().filter(now::containsKey)
                            .collect(Collectors.toUnmodifiableSet());
                    return new WrittenText(child, field.getKey().getIRIString(), field.getValue(), changed, kept);
                })
                .toList();
    }

    private void collect(final Collection<BlankNode> sets, final Map<IRI, Set<String>> written) {
        sets.forEach(values -> source.stream(values, null, null)
                .forEach(triple -> languageOf(triple.getObject()).ifPresent(language -> written
                        .computeIfAbsent(triple.getPredicate(), key -> new HashSet<>()).add(language))));
    }

    private static Map<String, Set<String>> textsByLanguage(final ReadableGraph slice, final IRI node,
            final IRI field) {
        Map<String, Set<String>> texts = new TreeMap<>();
        slice.stream(node, field, null).map(Triple::getObject)
                .forEach(value -> languageOf(value).ifPresent(language -> texts
                        .computeIfAbsent(language, key -> new HashSet<>()).add(((Literal) value).getLexicalForm())));
        return texts;
    }

    private static Optional<String> languageOf(final RDFTerm term) {
        return term instanceof Literal literal
                ? literal.getLanguageTag().map(tag -> tag.toLowerCase(Locale.ROOT)) : Optional.empty();
    }
}
