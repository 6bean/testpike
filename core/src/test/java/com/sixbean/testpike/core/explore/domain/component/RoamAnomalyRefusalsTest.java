package com.sixbean.testpike.core.explore.domain.component;

import com.sixbean.testpike.common.exception.BizErrorCode;
import com.sixbean.testpike.common.exception.ServiceException;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Stable message-key contract for the roam anomaly ledger: every refusal must
 * carry its dictionary key, the validating business code, a fallback sentence
 * that names the offending input and the repair entry, and the positional
 * params the locale sentence interpolates.
 */
class RoamAnomalyRefusalsTest {

    @Test
    void channelNotAllowedCarriesKindAndListsChannels() {
        ServiceException e = RoamAnomalyRefusals.channelNotAllowed("bogus");
        assertEquals("explore.roamAnomaly.channel_not_allowed", e.getMessageKey());
        assertEquals(Integer.valueOf(BizErrorCode.VALIDATION_ERROR), e.getCode());
        assertTrue(e.getMessage().contains("bogus"), "offending input named: " + e.getMessage());
        assertTrue(e.getMessage().contains("not-in-ledger"), "allowed set shown: " + e.getMessage());
        assertTrue(e.getMessage().contains(RoamAnomalyRefusals.DETAIL_ENTRY),
                "repair entry quoted: " + e.getMessage());
        assertNotNull(e.getParams());
        assertEquals(1, e.getParams().length);
        assertEquals("bogus", e.getParams()[0]);
    }

    @Test
    void pageUrlRequiredQuotesEntryAndExample() {
        ServiceException e = RoamAnomalyRefusals.pageUrlRequired();
        assertEquals("explore.roamAnomaly.page_url_required", e.getMessageKey());
        assertEquals(Integer.valueOf(BizErrorCode.VALIDATION_ERROR), e.getCode());
        assertTrue(e.getMessage().contains(RoamAnomalyRefusals.DETAIL_ENTRY),
                "repair entry quoted: " + e.getMessage());
        assertTrue(e.getMessage().contains("https://example.com/orders"),
                "example shown: " + e.getMessage());
    }

    @Test
    void anomalyNotInRunCarriesBothIdentifiers() {
        ServiceException e = RoamAnomalyRefusals.anomalyNotInRun(42L, 7L);
        assertEquals("explore.roamAnomaly.not_in_run", e.getMessageKey());
        assertEquals(Integer.valueOf(BizErrorCode.NOT_FOUND), e.getCode());
        assertTrue(e.getMessage().contains("#42") && e.getMessage().contains("#7"),
                "offending inputs named: " + e.getMessage());
        assertTrue(e.getMessage().contains(RoamAnomalyRefusals.EXPLORATION_ENTRY),
                "repair entry quoted: " + e.getMessage());
        assertNotNull(e.getParams());
        assertEquals(2, e.getParams().length);
        assertEquals(42L, e.getParams()[0]);
        assertEquals(7L, e.getParams()[1]);
    }

    @Test
    void targetStatusNotAllowedCarriesStatusAndAllowedSet() {
        ServiceException e = RoamAnomalyRefusals.targetStatusNotAllowed("closed");
        assertEquals("explore.roamAnomaly.target_status_not_allowed", e.getMessageKey());
        assertEquals(Integer.valueOf(BizErrorCode.VALIDATION_ERROR), e.getCode());
        assertTrue(e.getMessage().contains("closed"), "offending input named: " + e.getMessage());
        assertTrue(e.getMessage().contains("drafted") && e.getMessage().contains("dismissed"),
                "allowed set shown: " + e.getMessage());
        assertNotNull(e.getParams());
        assertEquals(1, e.getParams().length);
        assertEquals("closed", e.getParams()[0]);
    }

    @Test
    void digestUnavailableNamesCauseAndSupportedRuntime() {
        ServiceException e = RoamAnomalyRefusals.digestUnavailable();
        assertEquals("explore.roamAnomaly.digest_unavailable", e.getMessageKey());
        assertEquals(Integer.valueOf(BizErrorCode.INTERNAL_ERROR), e.getCode());
        assertTrue(e.getMessage().contains("SHA-256"), "cause named: " + e.getMessage());
        assertTrue(e.getMessage().contains("21"), "example shown: " + e.getMessage());
    }
}
