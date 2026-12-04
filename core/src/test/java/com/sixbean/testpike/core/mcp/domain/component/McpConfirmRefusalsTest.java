package com.sixbean.testpike.core.mcp.domain.component;

import com.sixbean.testpike.common.exception.BizErrorCode;
import com.sixbean.testpike.common.exception.ServiceException;
import org.junit.jupiter.api.Test;

import static com.sixbean.testpike.core.common.domain.component.RefusalAssertions.assertKey;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Key-anchor contract for the MCP write-confirmation refusals: each branch
 * carries a stable dictionary key, the values its sentence names, and an English
 * fallback that still quotes the repairing entry.
 */
class McpConfirmRefusalsTest {

    @Test
    void storeUnavailableCarriesItsKey() {
        ServiceException refusal = McpConfirmRefusals.storeUnavailable();
        assertKey(refusal, "mcp.confirm.store_unavailable");
        assertEquals(BizErrorCode.VALIDATION_ERROR, refusal.getCode());
        assertTrue(refusal.getMessage().contains("System Settings"),
                "repair entry must appear literally");
    }

    @Test
    void unreadableCarriesItsKey() {
        ServiceException refusal = McpConfirmRefusals.unreadable();
        assertKey(refusal, "mcp.confirm.unreadable");
        assertEquals(BizErrorCode.VALIDATION_ERROR, refusal.getCode());
        assertTrue(refusal.getMessage().contains("System Settings"),
                "repair entry must appear literally");
    }

    @Test
    void corruptCarriesTheOffendingReference() {
        ServiceException refusal = McpConfirmRefusals.corrupt("abc123");
        assertKey(refusal, "mcp.confirm.corrupt", "abc123");
        assertEquals(BizErrorCode.VALIDATION_ERROR, refusal.getCode());
        assertTrue(refusal.getMessage().contains("AI Chat"),
                "repair entry must appear literally");
    }
}
