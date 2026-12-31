// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package io.kogn.resourceengine.starter.rendering;

import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.context.annotation.Bean;

import io.kogn.resourceengine.kernel.DisplayLocale;
import io.kogn.resourceengine.resource.application.port.in.ReadResourceTypes;
import io.kogn.resourceengine.resource.application.port.in.ReadStoredResources;
import io.kogn.resourceengine.resource.rendering.application.ReadService;
import io.kogn.resourceengine.resource.rendering.application.port.in.FindText;
import io.kogn.resourceengine.resource.rendering.application.port.in.ListResources;
import io.kogn.resourceengine.resource.rendering.application.port.in.ReadResources;
import io.kogn.resourceengine.resource.rendering.application.port.in.ResourceHistory;
import io.kogn.resourceengine.starter.ResourceStoreAutoConfiguration;

/**
 * Adds the rendering of resources (ADR-83) to the resource store that {@link ResourceStoreAutoConfiguration}
 * wires, as Spring Boot auto-configuration.
 *
 * <p><strong>What a consumer gets.</strong> The in-ports of the rendering as beans: {@link ReadResources},
 * {@link ResourceHistory}, {@link ListResources} and {@link FindText}. They return objects for display, in
 * one language and with the names of the resources a resource refers to.</p>
 *
 * <p><strong>What it stands on.</strong> The two in-ports of the base, {@link ReadStoredResources} and
 * {@link ReadResourceTypes}, and nothing else of it. An application that wants another rendering leaves this
 * module out, or puts its own beside it on the same two ports.</p>
 *
 * <p><strong>Outside every bounded context.</strong> Like the base it wires a component without a bounded
 * context, is not deployable and carries no application logic (ADR-73). It opens no store, brings no storage
 * backend and reads no setting; the display language is the {@link DisplayLocale} of the base.</p>
 */
@AutoConfiguration(after = ResourceStoreAutoConfiguration.class)
public class ResourceStoreRenderingAutoConfiguration {

    /**
     * The rendering: resources of every type by handle, their history, the listing of a type and the text
     * search. One bean serves all four in-ports. It writes nothing.
     */
    @Bean
    ReadService resourceReadService(final ReadStoredResources storedResources, final ReadResourceTypes resourceTypes,
            final DisplayLocale displayLocale) {
        return new ReadService(storedResources, resourceTypes, displayLocale);
    }
}
