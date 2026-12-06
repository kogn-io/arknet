// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package de.hauschel.arknet.report.adapter.resourceaccess;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.function.Function;

import de.hauschel.arknet.report.domain.BusinessCodes;
import de.hauschel.arknet.resource.application.port.in.RenderedField;
import de.hauschel.arknet.resource.application.port.in.RenderedResource;
import de.hauschel.arknet.resource.application.port.in.RenderedValue;

/**
 * Reads the values a card needs out of a rendered resource, by the IRI of the field. A field of that IRI
 * read backwards ({@link RenderedField#inverse()}) is read only through {@link #inverseReferences}.
 */
final class Fields {

    private static final String OPTION_PREFIX = "Option";

    private Fields() {
    }

    /** The first text of the field {@code iri}, or empty if it holds none. */
    static Optional<String> text(final List<RenderedField> fields, final String iri) {
        return values(fields, iri).stream()
                .filter(RenderedValue.Text.class::isInstance)
                .map(value -> ((RenderedValue.Text) value).text())
                .findFirst();
    }

    /**
     * The first non-blank text of the field {@code iri}; a card cannot be built without it.
     *
     * @throws UnreadableResource if the field holds none, which leaves this one resource out of
     *                            its section, as the component cores skip it
     */
    static String requiredText(final RenderedResource resource, final String iri) {
        return text(resource.fields(), iri).filter(value -> !value.isBlank())
                .orElseThrow(() -> new UnreadableResource(resource.handle(), "no non-blank " + localName(iri)));
    }

    /**
     * The cards of {@code resources} that can be built: a resource whose card throws
     * {@link UnreadableResource} is left out, the others keep their order.
     */
    static <T> List<T> readable(final List<RenderedResource> resources, final Function<RenderedResource, T> card) {
        return read(resources, card).cards();
    }

    /**
     * As {@link #readable}, and keeps each resource left out with the reason its card gave, in the
     * order of {@code resources}.
     */
    static <T> Read<T> read(final List<RenderedResource> resources, final Function<RenderedResource, T> card) {
        final List<T> cards = new ArrayList<>(resources.size());
        final List<UnreadableResource> skipped = new ArrayList<>();
        for (final RenderedResource resource : resources) {
            try {
                cards.add(card.apply(resource));
            } catch (final UnreadableResource unreadable) {
                skipped.add(unreadable);
            }
        }
        return new Read<>(List.copyOf(cards), List.copyOf(skipped));
    }

    /**
     * The cards a section could build and the resources it left out.
     *
     * @param cards   the cards, in the order of their resources
     * @param skipped the resources no card could be built of, each with its reason
     */
    record Read<T>(List<T> cards, List<UnreadableResource> skipped) {
    }

    /**
     * Whether {@code positions} run 1, 2, 3 ... without gap or duplicate - what the component cores
     * require of the children of a resource before they read it.
     */
    static boolean consecutive(final List<Integer> positions) {
        for (int index = 0; index < positions.size(); index++) {
            if (positions.get(index) != index + 1) {
                return false;
            }
        }
        return true;
    }

    /**
     * A resource the store holds but no card can be built of - a store-first anomaly the write gate
     * rejects today (a missing mandatory field, a gap in the positions of its children). The section
     * leaves out this one resource and keeps the others, as the component cores do.
     */
    static final class UnreadableResource extends RuntimeException {

        private static final long serialVersionUID = 1L;

        private final String code;
        private final String reason;

        /**
         * @param code   the business code of the resource
         * @param reason why no card can be built of it, in the words a reader of the report sees
         */
        UnreadableResource(final String code, final String reason) {
            super(code + ": " + reason);
            this.code = code;
            this.reason = reason;
        }

        String code() {
            return code;
        }

        String reason() {
            return reason;
        }
    }

    /** The first non-blank text of the field {@code iri}, or {@code null}. */
    static String optionalText(final List<RenderedField> fields, final String iri) {
        return text(fields, iri).filter(value -> !value.isBlank()).orElse(null);
    }

    /** The references the field {@code iri} holds, in the order they were rendered. */
    static List<RenderedValue.Reference> references(final List<RenderedField> fields, final String iri) {
        return values(fields, iri).stream()
                .filter(RenderedValue.Reference.class::isInstance)
                .map(RenderedValue.Reference.class::cast)
                .toList();
    }

    /**
     * The references of the inverse field of {@code iri}: the resources whose {@code iri} edge points at
     * the rendered one, in the order they were rendered.
     */
    static List<RenderedValue.Reference> inverseReferences(final List<RenderedField> fields, final String iri) {
        return fields.stream()
                .filter(field -> field.inverse() && field.iri().equals(iri))
                .flatMap(field -> field.values().stream())
                .filter(RenderedValue.Reference.class::isInstance)
                .map(RenderedValue.Reference.class::cast)
                .toList();
    }

    /** The references of {@code iri} ordered by the IRI of their target, as the model's edges are stored. */
    static List<RenderedValue.Reference> referencesByIri(final List<RenderedField> fields, final String iri) {
        return references(fields, iri).stream().sorted(Comparator.comparing(RenderedValue.Reference::iri)).toList();
    }

    /**
     * The references of {@code iri} ordered by the running number of their target's code. The cores read
     * such an edge in no defined order; the order of the codes is the one a reader expects.
     */
    static List<RenderedValue.Reference> referencesByCode(final List<RenderedField> fields, final String iri) {
        return references(fields, iri).stream()
                .sorted(Comparator.comparing(RenderedValue.Reference::handle, BusinessCodes.ORDER))
                .toList();
    }

    /** The first reference of the field {@code iri}. */
    static Optional<RenderedValue.Reference> reference(final List<RenderedField> fields, final String iri) {
        return references(fields, iri).stream().findFirst();
    }

    /** The children the field {@code iri} holds, in the order of their position. */
    static List<RenderedValue.Child> children(final List<RenderedField> fields, final String iri) {
        return values(fields, iri).stream()
                .filter(RenderedValue.Child.class::isInstance)
                .map(RenderedValue.Child.class::cast)
                .sorted(Comparator.comparingInt(child -> child.position().orElse(Integer.MAX_VALUE)))
                .toList();
    }

    /** The position of the child at {@code index}, or its place in the list if it records none. */
    static int position(final RenderedValue.Child child, final int index) {
        return child.position().orElse(index + 1);
    }

    /** The values of the forward field {@code iri}; an inverse field of the same property is not read. */
    private static List<RenderedValue> values(final List<RenderedField> fields, final String iri) {
        return fields.stream()
                .filter(field -> !field.inverse() && field.iri().equals(iri))
                .flatMap(field -> field.values().stream())
                .toList();
    }

    /** The name of an individual, after the last {@code #} or {@code /} of its IRI. */
    static String localName(final String iri) {
        final int cut = Math.max(iri.lastIndexOf('#'), iri.lastIndexOf('/'));
        return iri.substring(cut + 1);
    }

    /**
     * The words of an individual's name as a card shows them: {@code MustHave} reads "Must have",
     * the spelling the cores give the same value as {@code MUST_HAVE}.
     */
    static String humanise(final RenderedValue.Reference individual) {
        return humanise(localName(individual.iri()));
    }

    /** As {@link #humanise(RenderedValue.Reference)} for the outcome of a considered option, whose individual is
     * {@code OptionRejected} so as not to clash with the status {@code Rejected}. */
    static String humaniseOutcome(final RenderedValue.Reference outcome) {
        final String name = localName(outcome.iri());
        return humanise(name.startsWith(OPTION_PREFIX) && name.length() > OPTION_PREFIX.length()
                ? name.substring(OPTION_PREFIX.length()) : name);
    }

    static String humanise(final String camelCase) {
        final StringBuilder words = new StringBuilder();
        for (int index = 0; index < camelCase.length(); index++) {
            final char character = camelCase.charAt(index);
            if (index > 0 && Character.isUpperCase(character)) {
                words.append(' ');
            }
            words.append(Character.toLowerCase(character));
        }
        return words.isEmpty() ? "" : words.substring(0, 1).toUpperCase(Locale.ROOT) + words.substring(1);
    }

    /** The part of a business code before its running number, {@code FR} of {@code FR-12}. */
    static String codePrefix(final String code) {
        final int dash = code.indexOf('-');
        return dash < 0 ? code : code.substring(0, dash);
    }
}
