// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package io.kogn.resourceengine.resource.adapter.mcp;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.junit.jupiter.api.Test;
import org.springframework.ai.mcp.annotation.context.McpSyncRequestContext;

import io.modelcontextprotocol.common.McpTransportContext;

import io.kogn.resourceengine.kernel.DatasetKey;
import io.kogn.resourceengine.mcpsupport.DatasetResolver;
import io.kogn.resourceengine.mcpsupport.ResolvedDataset;
import io.kogn.resourceengine.permission.User;
import io.kogn.resourceengine.resource.rendering.application.port.in.HistoryReading;
import io.kogn.resourceengine.resource.rendering.application.port.in.ResourceListing;
import io.kogn.resourceengine.resource.rendering.application.port.in.TextSearchResult;

/** The user a transport names reaches every reading in-port. */
class CallingUserTest {

    private final List<User> users = new ArrayList<>();
    private final DatasetResolver datasets = anchor -> new ResolvedDataset(new DatasetKey("p"), "en");
    private final ResourceReadMcpTools reading = new ResourceReadMcpTools(
            (datasetKey, user, handles, displayLocale, allLanguages) -> {
                users.add(user);
                return List.of();
            }, (datasetKey, user, handle, displayLocale) -> {
                users.add(user);
                return new HistoryReading(handle, "https://example.org/id/1", "NEVER_PUBLISHED", List.of(),
                        Optional.empty());
            }, datasets);
    private final ResourceListMcpTools listing = new ResourceListMcpTools(
            (datasetKey, user, type, status, displayLocale, full, offset) -> {
                users.add(user);
                return new ResourceListing(0, 0, 200, List.of(), List.of());
            }, datasets);
    private final TextSearchMcpTools searching = new TextSearchMcpTools((datasetKey, user, query, type) -> {
        users.add(user);
        return new TextSearchResult(query, 0, 200, List.of());
    }, datasets);

    @Test
    void theUserOfTheTransportReachesEveryReadingInPort() {
        callEveryTool(context(Map.of(CallingUser.USER_KEY, "kim")));

        assertEquals(List.of(User.of("kim"), User.of("kim"), User.of("kim"), User.of("kim")), users);
    }

    /** The actor is what a client says about itself; it never becomes the user. */
    @Test
    void withoutAnEntryTheUserIsNotNamedWhateverTheActorSays() {
        callEveryTool(context(Map.of(ResourceAccessMcpTools.ACTOR_KEY, "ACTOR-1")));
        callEveryTool(null);

        assertEquals(8, users.size());
        assertEquals(List.of(User.NOT_NAMED), users.stream().distinct().toList());
    }

    @Test
    void aBlankEntryIsAnErrorAndNotAUserWhoIsNotNamed() {
        McpSyncRequestContext blank = context(Map.of(CallingUser.USER_KEY, " "));

        assertThrows(IllegalArgumentException.class, () -> reading.resourceGet(blank, "T-1", null, null, null));
        assertThrows(IllegalArgumentException.class, () -> reading.resourceHistory(blank, "T-1", null, null));
        assertThrows(IllegalArgumentException.class,
                () -> listing.resourceList(blank, null, null, null, null, null, null));
        assertThrows(IllegalArgumentException.class, () -> searching.textSearch(blank, "q", null, null));
        assertEquals(List.of(), users);
    }

    /** An empty optional would otherwise pass for a user of that name. */
    @Test
    void anEntryThatIsNoStringIsAnError() {
        McpSyncRequestContext optional = context(Map.of(CallingUser.USER_KEY, Optional.empty()));

        assertThrows(IllegalArgumentException.class, () -> reading.resourceGet(optional, "T-1", null, null, null));
        assertEquals(List.of(), users);
    }

    private void callEveryTool(final McpSyncRequestContext context) {
        reading.resourceGet(context, "T-1", null, null, null);
        reading.resourceHistory(context, "T-1", null, null);
        listing.resourceList(context, null, null, null, null, null, null);
        searching.textSearch(context, "q", null, null);
    }

    private static McpSyncRequestContext context(final Map<String, Object> entries) {
        McpTransportContext transport = McpTransportContext.create(entries);
        return (McpSyncRequestContext) Proxy.newProxyInstance(CallingUserTest.class.getClassLoader(),
                new Class<?>[] {McpSyncRequestContext.class}, (proxy, method, arguments) ->
                        "transportContext".equals(method.getName()) ? transport : null);
    }
}
