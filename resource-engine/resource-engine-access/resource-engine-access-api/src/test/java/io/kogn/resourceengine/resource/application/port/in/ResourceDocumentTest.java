// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package io.kogn.resourceengine.resource.application.port.in;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;

import org.junit.jupiter.api.Test;

class ResourceDocumentTest {

    @Test
    void nobodyChangesTheBytesFromOutside() {
        byte[] bytes = {1, 2};
        ResourceDocument document = new ResourceDocument("application/x-example", bytes);

        bytes[0] = 9;
        document.bytes()[1] = 9;

        assertArrayEquals(new byte[] {1, 2}, document.bytes());
    }

    @Test
    void equalsByFormatAndContent() {
        ResourceDocument document = new ResourceDocument("application/x-example", new byte[] {1, 2});

        assertEquals(new ResourceDocument("application/x-example", new byte[] {1, 2}), document);
        assertEquals(new ResourceDocument("application/x-example", new byte[] {1, 2}).hashCode(), document.hashCode());
        assertNotEquals(new ResourceDocument("application/x-example", new byte[] {1, 3}), document);
        assertNotEquals(new ResourceDocument("application/x-other", new byte[] {1, 2}), document);
    }
}
