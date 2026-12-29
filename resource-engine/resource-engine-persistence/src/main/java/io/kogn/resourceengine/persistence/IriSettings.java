// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package io.kogn.resourceengine.persistence;

import io.kogn.resourceengine.kernel.ResourceId;
import io.kogn.resourceengine.kernel.UuidResourceIdFactory;

/**
 * Checks the settings an application names its IRIs with. All of them are mandatory and have no
 * default (ADR-76); the message of a missing or invalid one names the setting and the expected form,
 * so that the mistake shows at the first start and not in stored data.
 */
public final class IriSettings {

    private static final String NO_DEFAULT = " There is no default, so that no application writes into the namespace"
            + " of another one.";

    private IriSettings() {
    }

    /**
     * Checks a setting that is a base local names are appended to.
     *
     * @param setting the name of the setting
     * @param value   its value, {@code null} when it is not set
     * @return the value
     * @throws IllegalStateException if it is missing, blank or no such base
     */
    public static String requireBase(String setting, String value) {
        requireSet(setting, value, UuidResourceIdFactory.BASE_FORM);
        try {
            return UuidResourceIdFactory.requireBase(value);
        } catch (IllegalArgumentException e) {
            throw invalid(setting, value, UuidResourceIdFactory.BASE_FORM, e);
        }
    }

    /**
     * Checks a setting that is one complete IRI.
     *
     * @param setting the name of the setting
     * @param value   its value, {@code null} when it is not set
     * @return the value
     * @throws IllegalStateException if it is missing, blank or no absolute https IRI
     */
    public static String requireIri(String setting, String value) {
        String form = "an absolute https IRI, for example https://example.org/agent/my-application";
        requireSet(setting, value, form);
        try {
            return ResourceId.of(value).value();
        } catch (IllegalArgumentException e) {
            throw invalid(setting, value, form, e);
        }
    }

    private static void requireSet(String setting, String value, String form) {
        if (value == null || value.isBlank()) {
            throw new IllegalStateException(setting + " is not set. Set it to " + form + "." + NO_DEFAULT);
        }
    }

    private static IllegalStateException invalid(String setting, String value, String form, RuntimeException cause) {
        return new IllegalStateException(setting + " is invalid: \"" + value + "\". Set it to " + form + ".", cause);
    }
}
