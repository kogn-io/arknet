// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package io.kogn.resourceengine.resource.application.port.in;

import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

import io.kogn.rdf.terms.IRI;

import io.kogn.resourceengine.kernel.LocalizedLiteral;
import io.kogn.resourceengine.resource.domain.PrefixBindings;

/**
 * What a rendering has to know about the resource types to make the statements of
 * {@link ReadStoredResources} readable, read off the shapes and the ontology at run time (ADR-69, ADR-83).
 * It explains types, never a stored resource, and is the same for every dataset. For the rules a writer has
 * to keep see {@link DescribeResourceType}.
 *
 * <p>It picks no language: a text comes in every language it is written in, and the caller chooses. A
 * resource's business code is its {@code dcterms:identifier}, whatever its type.</p>
 *
 * <pre>{@code
 * ResourceFields fields = types.fieldsOf(typesOfTheResource);
 * fields.fields();                        // what to show, in order
 * fields.label().agreed();                // which field names the resource
 * types.labels(field.property());         // how to call a field
 * }</pre>
 */
public interface ReadResourceTypes {

    /**
     * The resource types.
     *
     * @return the classes, sorted by IRI
     */
    List<IRI> resourceTypes();

    /**
     * The resource types that are a class or below it - what {@link ReadStoredResources.Stored#typedWith}
     * takes to find every resource of the class.
     *
     * @param type a class: a resource type or one above it
     * @return the resource types, sorted by IRI; empty if no resource type is the class or below it
     */
    List<IRI> resourceTypesUnder(IRI type);

    /**
     * A class and every class above it.
     *
     * @param type a class
     * @return the class first, then those above it
     */
    List<IRI> superclasses(IRI type);

    /**
     * The fields of a resource, or of a child it owns.
     *
     * @param types every class the resource is typed with; a class the shapes do not know adds nothing
     * @return the fields of all these classes and of those above them
     */
    ResourceFields fieldsOf(Set<IRI> types);

    /**
     * How a property owns its values. That depends on the property alone, so it also answers for a
     * property a resource carries outside the fields of its types.
     *
     * @param property a property
     * @return how the children are kept, empty for a property that does not own its values
     */
    Optional<OwnedChildren> ownedChildren(IRI property);

    /**
     * The labels of a term of the ontology: a class, a property, a status.
     *
     * @param term the term
     * @return the labels in every language, empty for an unlabelled or unknown term
     */
    List<LocalizedLiteral> labels(IRI term);

    /**
     * The labels of a property read against its direction, as in "is refined by" for "refines".
     *
     * @param property a property
     * @return the labels in every language, empty if the property is only read in its direction
     */
    List<LocalizedLiteral> inverseLabels(IRI property);

    /**
     * Whether a property says the same in both directions.
     *
     * @param property a property
     * @return true if the ontology declares it symmetric
     */
    boolean symmetric(IRI property);

    /**
     * The property that says the same in the other direction.
     *
     * @param property a property
     * @return the inverse property, empty if the ontology declares none
     */
    Optional<IRI> inverse(IRI property);

    /**
     * The prefixes of the shipped files, the ones a handle may use.
     *
     * @return the bindings
     */
    PrefixBindings prefixes();

    /**
     * The fields of a resource.
     *
     * @param fields       the fields in the order {@link DescribeResourceType#describe} lists them; none
     *                     for a resource no shape knows
     * @param resourceType the resource type; of several types sharing one code prefix the first by IRI,
     *                     empty for a child
     * @param label        the field whose value names the resource
     * @param status       the field with the status of the resource
     */
    record ResourceFields(List<Field> fields, AtMostOne<IRI> resourceType, AtMostOne<IRI> label,
            AtMostOne<StatusField> status) {

        /** Checks the components and copies the list. */
        public ResourceFields {
            fields = List.copyOf(Objects.requireNonNull(fields, "fields"));
            Objects.requireNonNull(resourceType, "resourceType");
            Objects.requireNonNull(label, "label");
            Objects.requireNonNull(status, "status");
        }
    }

    /**
     * One field.
     *
     * @param property     the property
     * @param multilingual whether its values are one text in several languages, of which a reader shows
     *                     one, rather than several values
     */
    record Field(IRI property, boolean multilingual) {

        /** Checks the components. */
        public Field {
            Objects.requireNonNull(property, "property");
        }
    }

    /**
     * How a property owns its values: they are children, part of the resource and in an order.
     *
     * @param orderedBy  the property carrying a child's position, a number
     * @param childClass the class whose fields a child has, even if the child itself carries no type
     */
    record OwnedChildren(IRI orderedBy, IRI childClass) {

        /** Checks the components. */
        public OwnedChildren {
            Objects.requireNonNull(orderedBy, "orderedBy");
            Objects.requireNonNull(childClass, "childClass");
        }
    }

    /**
     * The field with the status of a resource.
     *
     * @param property the property
     * @param statuses the statuses its rules name, the one a new resource starts in first, the others by IRI
     */
    record StatusField(IRI property, List<IRI> statuses) {

        /** Checks the components and copies the list. */
        public StatusField {
            Objects.requireNonNull(property, "property");
            statuses = List.copyOf(Objects.requireNonNull(statuses, "statuses"));
        }
    }
}
