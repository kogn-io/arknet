// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package io.kogn.resourceengine.resource.adapter.mcp;

import org.springframework.ai.mcp.annotation.context.McpSyncRequestContext;

import io.modelcontextprotocol.common.McpTransportContext;

import io.kogn.resourceengine.permission.User;

/**
 * The user on whose behalf a reading tool is called (ADR-79). Only the transport of the application names
 * one, by an entry in the call's context: an identity the application has proven, not a request header the
 * client fills as it likes. It is therefore never taken from the actor of {@code submit}
 * ({@link ResourceAccessMcpTools#ACTOR_KEY}), which is self-reported.
 */
public final class CallingUser {

    /**
     * Key under which a transport puts the identifier of the user into the call's context, a string that
     * is not blank. A transport that knows no user leaves the entry out.
     */
    public static final String USER_KEY = "arknet.resource-access.user";

    private CallingUser() {
    }

    /**
     * The user of a call.
     *
     * @param context the request context, may be {@code null}
     * @return the user the transport named, {@link User#NOT_NAMED} without an entry
     * @throws IllegalArgumentException if the entry is blank or no string: a transport that lost its user
     *                                  must not pass for one that names none
     */
    static User of(final McpSyncRequestContext context) {
        McpTransportContext transport = context == null ? null : context.transportContext();
        Object user = transport == null ? null : transport.get(USER_KEY);
        if (user == null) {
            return User.NOT_NAMED;
        }
        if (user instanceof String id) {
            return User.of(id);
        }
        throw new IllegalArgumentException("the entry " + USER_KEY + " holds a " + user.getClass().getName()
                + "; it is the identifier of the user as a string, or absent");
    }
}
