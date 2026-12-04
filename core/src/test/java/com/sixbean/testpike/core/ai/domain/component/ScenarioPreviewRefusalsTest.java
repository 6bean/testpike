package com.sixbean.testpike.core.ai.domain.component;

import com.sixbean.testpike.common.exception.BizErrorCode;
import com.sixbean.testpike.common.exception.ServiceException;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Stable message-key contract for the scenario preview ledger: every refusal
 * must carry its dictionary key, the validating business code, a fallback
 * sentence that names the offending input or batch and the repair entry, and
 * the positional params the locale sentence interpolates.
 */
class ScenarioPreviewRefusalsTest {

    @Test
    void requirementBlankQuotesEntryAndExample() {
        ServiceException e = ScenarioPreviewRefusals.requirementBlank();
        assertEquals("ai.scenarioPreview.requirement_required", e.getMessageKey());
        assertEquals(Integer.valueOf(BizErrorCode.VALIDATION_ERROR), e.getCode());
        assertTrue(e.getMessage().contains("empty"), "blank cause named: " + e.getMessage());
        assertTrue(e.getMessage().contains(ScenarioPreviewRefusals.GENERATION_ENTRY),
                "repair entry quoted: " + e.getMessage());
        assertTrue(e.getMessage().contains("the checkout page applies the coupon"),
                "example shown: " + e.getMessage());
    }

    @Test
    void serializationFailedNamesStoreOutcome() {
        ServiceException e = ScenarioPreviewRefusals.serializationFailed();
        assertEquals("ai.scenarioPreview.serialize_failed", e.getMessageKey());
        assertEquals(Integer.valueOf(BizErrorCode.INTERNAL_ERROR), e.getCode());
        assertTrue(e.getMessage().contains("JSON"), "cause named: " + e.getMessage());
        assertTrue(e.getMessage().contains("no stored rows"),
                "store outcome stated: " + e.getMessage());
        assertTrue(e.getMessage().contains(ScenarioPreviewRefusals.GENERATION_ENTRY),
                "repair entry quoted: " + e.getMessage());
    }

    @Test
    void selectionUnreadableCarriesBatchId() {
        ServiceException e = ScenarioPreviewRefusals.selectionUnreadable(42L);
        assertEquals("ai.scenarioPreview.selection_unreadable", e.getMessageKey());
        assertEquals(Integer.valueOf(BizErrorCode.INTERNAL_ERROR), e.getCode());
        assertTrue(e.getMessage().contains("#42"), "offending batch named: " + e.getMessage());
        assertTrue(e.getMessage().contains(ScenarioPreviewRefusals.GENERATION_ENTRY),
                "repair entry quoted: " + e.getMessage());
        assertNotNull(e.getParams());
        assertEquals(1, e.getParams().length);
        assertEquals(42L, e.getParams()[0]);
    }

    @Test
    void disputesUnreadableCarriesBatchId() {
        ServiceException e = ScenarioPreviewRefusals.disputesUnreadable(7L);
        assertEquals("ai.scenarioPreview.disputes_unreadable", e.getMessageKey());
        assertEquals(Integer.valueOf(BizErrorCode.INTERNAL_ERROR), e.getCode());
        assertTrue(e.getMessage().contains("#7"), "offending batch named: " + e.getMessage());
        assertTrue(e.getMessage().contains("no scenario was selected"),
                "store outcome stated: " + e.getMessage());
        assertNotNull(e.getParams());
        assertEquals(1, e.getParams().length);
        assertEquals(7L, e.getParams()[0]);
    }
}
