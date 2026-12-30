// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package io.kogn.resourceengine.resource.application.port.in;

import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * A unique key of a resource type as {@link DescribeResourceType#describe} renders it: no two
 * resources of the type hold the same values in every field of the key. Every name is a prefixed name.
 *
 * @param fields        the fields of the key, sorted
 * @param unorderedPair the two fields of the key compared in either order and the condition under
 *                      which they are; empty for a key whose fields are all compared in their order
 */
public record UniqueKeyDescription(List<String> fields, Optional<UnorderedPair> unorderedPair) {

    /**
     * Checks the components and copies the list.
     *
     * @param fields        the fields of the key
     * @param unorderedPair the unordered pair of the key
     */
    public UniqueKeyDescription {
        fields = List.copyOf(Objects.requireNonNull(fields, "fields"));
        Objects.requireNonNull(unorderedPair, "unorderedPair");
    }

    /**
     * Two fields of a key compared in either order while another field of the key holds only listed
     * values: a resource holding the values of another with the two swapped holds the same key.
     *
     * @param pairFields the two fields, sorted
     * @param whenField  the field of the key whose values decide whether the pair is unordered
     * @param whenValues the values under which it is, sorted
     */
    public record UnorderedPair(List<String> pairFields, String whenField, List<String> whenValues) {

        /**
         * Checks the components and copies the lists.
         *
         * @param pairFields the two fields
         * @param whenField  the when field
         * @param whenValues the when values
         */
        public UnorderedPair {
            pairFields = List.copyOf(Objects.requireNonNull(pairFields, "pairFields"));
            Objects.requireNonNull(whenField, "whenField");
            whenValues = List.copyOf(Objects.requireNonNull(whenValues, "whenValues"));
        }
    }
}
