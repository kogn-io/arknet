// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package de.hauschel.arknet.mcp;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.util.Properties;

import io.kogn.resourceengine.dataset.adapter.kogniordf.RegistryIris;
import io.kogn.resourceengine.persistence.StoreIris;

/** The IRIs of the daemon's {@code application.properties}, for a test that starts no context. */
public final class ArknetIris {

    private static final Properties SETTINGS = settings();

    public static final StoreIris STORE = new StoreIris(SETTINGS.getProperty("arknet.iri.resource-base"),
            SETTINGS.getProperty("arknet.iri.graph-base"));

    public static final RegistryIris REGISTRY = new RegistryIris(SETTINGS.getProperty("arknet.iri.registry-base"),
            STORE.graphBase());

    private ArknetIris() {
    }

    /** @return every {@code arknet.iri.*} setting as {@code name=value}, for a context runner */
    static String[] properties() {
        return SETTINGS.stringPropertyNames().stream()
                .filter(name -> name.startsWith("arknet.iri."))
                .map(name -> name + "=" + SETTINGS.getProperty(name))
                .toArray(String[]::new);
    }

    private static Properties settings() {
        Properties settings = new Properties();
        try (InputStream in = ArknetIris.class.getResourceAsStream("/application.properties")) {
            settings.load(in);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        return settings;
    }
}
