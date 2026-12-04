package com.sixbean.testpike.core.common.domain.component;

import com.sixbean.testpike.common.exception.ServiceException;
import org.junit.jupiter.api.Test;

import static com.sixbean.testpike.core.common.domain.component.RefusalAssertions.assertKey;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Key-anchor contract for the batch export scope refusals: the two mutually
 * exclusive scopes and the per-request limit carry stable dictionary keys, and
 * the English fallback still names the literal entries.
 */
class ExportScopeRefusalsTest {

    @Test
    void emptyScopeCarriesItsKey() {
        ServiceException refusal = ExportScopeRefusals.scopeRequired();
        assertEquals("common.export.scope_required", refusal.getMessageKey());
        assertTrue(refusal.getMessage().contains("Export selected"),
                "fallback sentence must name the selection entry: " + refusal.getMessage());
    }

    @Test
    void bothScopesCarryTheirKeyAndCount() {
        ServiceException refusal = ExportScopeRefusals.scopeExclusive(3);
        assertKey(refusal, "common.export.scope_exclusive", "3");
        assertTrue(refusal.getMessage().contains("mutually exclusive"),
                "fallback sentence must name the conflict: " + refusal.getMessage());
    }

    @Test
    void overLimitCarriesLimitAndSubmitted() {
        ServiceException refusal = ExportScopeRefusals.idsOverLimit(5000, 5001);
        assertKey(refusal, "common.export.ids_over_limit", "5000", "5001");
        assertTrue(refusal.getMessage().contains("clear it"),
                "fallback sentence must name the repair action: " + refusal.getMessage());
    }
}
