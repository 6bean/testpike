package com.sixbean.testpike.core.mcp.api.controller;

import com.sixbean.testpike.common.exception.ServiceException;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * Token usage attribution needs an operator identity. Without one the door
 * refuses with a stable key so the client can render the sentence in the
 * reader's language; the backend sentence stays the fallback.
 */
class McpTokenUsageRefusalKeysTest {

    private final McpTokenUsageInternalController door = new McpTokenUsageInternalController(null);

    @Test
    void missingOperatorCarriesStableKey() {
        ServiceException refusal = assertThrows(ServiceException.class, () -> door.usage(9L));

        assertEquals("mcp.token.operator_required", refusal.getMessageKey());
        assertEquals(0, refusal.getParams().length);
    }
}
