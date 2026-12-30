// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package de.hauschel.arknet.mcp;

import java.util.List;

import de.hauschel.arknet.modelanalysis.ArkactVocabulary;
import de.hauschel.arknet.modelanalysis.ArkarchVocabulary;
import de.hauschel.arknet.modelanalysis.ArkdddVocabulary;
import de.hauschel.arknet.modelanalysis.ArkreqVocabulary;
import de.hauschel.arknet.modelanalysis.ArknetVocabulary;
import io.kogn.resourceengine.dataset.adapter.kogniordf.ArkprjVocabulary;
import io.kogn.resourceengine.persistence.Prefixes;
import io.kogn.resourceengine.persistence.Prefixes.Prefix;

/**
 * The namespace bindings of arknet's own ontology modules and instance namespaces, registered on
 * top of {@link Prefixes#generic()} when the application is composed.
 *
 * <p>The persistence support knows only the generic prefixes; which domain prefixes exist is a
 * composition decision and lives here, in the one module that sees all bounded contexts.</p>
 *
 * <p>Deliberately not bound: the library versioning's vocabulary, because {@code StoreReader} reads
 * the content graph alone, so none of its terms ever reaches a renderer or the prefix legend - a
 * binding for something unreachable is a promise the read path does not keep. The same holds for
 * {@code arkres}, {@code arkprov} and {@code prov}: {@code arkres} is the language of submit
 * documents and of the resource-type declarations shipped with the ontologies, {@code arkprov} is
 * a parked vocabulary no write puts into a dataset, and an actor is a {@code prov:Agent} only through its
 * class's superclass in the ontology, never by a stored type.</p>
 */
public final class DomainPrefixes {

    /** Base of the legacy instance namespaces; no resource is minted under it any more. */
    private static final String LEGACY_INSTANCE_BASE = "https://w3id.org/arknet/model/";

    private DomainPrefixes() {
    }

    /**
     * @return the arknet core and bounded-context vocabulary bindings, plus the legacy instance
     *         namespaces that stored data and typed
     *         handles ({@code req:FR-1}) still use
     */
    public static List<Prefix> bindings() {
        return List.of(
                new Prefix("req", LEGACY_INSTANCE_BASE + "requirement/"),
                new Prefix("term", LEGACY_INSTANCE_BASE + "term/"),
                new Prefix("act", LEGACY_INSTANCE_BASE + "actor/"),
                new Prefix("arknet", ArknetVocabulary.NAMESPACE),
                new Prefix("arkreq", ArkreqVocabulary.NAMESPACE),
                new Prefix("arkact", ArkactVocabulary.NAMESPACE),
                new Prefix("arkarch", ArkarchVocabulary.NAMESPACE),
                new Prefix("arkddd", ArkdddVocabulary.NAMESPACE),
                new Prefix("arkprj", ArkprjVocabulary.NAMESPACE));
    }
}
