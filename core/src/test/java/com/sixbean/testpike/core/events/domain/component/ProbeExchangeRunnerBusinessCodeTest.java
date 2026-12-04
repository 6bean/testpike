package com.sixbean.testpike.core.events.domain.component;

import com.sixbean.testpike.core.session.domain.service.LoginStateProbeService.Verdict;
import org.junit.jupiter.api.Test;

import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * A platform can answer HTTP 200 while the JSON envelope carries the real auth
 * result ({"code":401}), so a status-only verdict would call a protected resource
 * "public" and refuse a valid keep-alive target. These lock the envelope-aware read.
 */
class ProbeExchangeRunnerBusinessCodeTest {

    private static final Set<String> CODES = Set.of("401", "403");

    @Test
    void http200WithBusiness401CountsAsExpired() {
        assertEquals(Verdict.EXPIRED, ProbeExchangeRunner.verdictOf(
                200, null, "{\"code\":401,\"msg\":\"未授权\"}", CODES));
        assertEquals(Verdict.EXPIRED, ProbeExchangeRunner.verdictOf(
                200, null, "{\"success\":false,\"data\":{\"code\":\"403\"}}", CODES));
    }

    @Test
    void http200WithNormalBusinessCodeStaysValid() {
        assertEquals(Verdict.VALID, ProbeExchangeRunner.verdictOf(
                200, null, "{\"code\":0,\"data\":{\"fieldList\":[]}}", CODES));
        assertEquals(Verdict.VALID, ProbeExchangeRunner.verdictOf(
                200, null, "{\"code\":200,\"data\":{\"pageInfo\":{}}}", CODES));
    }

    @Test
    void httpLevelRulesStillWin() {
        assertEquals(Verdict.EXPIRED, ProbeExchangeRunner.verdictOf(401, null, "{}", CODES));
        assertEquals(Verdict.UNKNOWN, ProbeExchangeRunner.verdictOf(500, null, "{\"code\":401}", CODES));
    }

    @Test
    void detectorIgnoresNonJsonAndBlankCodeSets() {
        assertFalse(ProbeExchangeRunner.isBusinessAuthRejection("<html>login</html>", CODES));
        assertFalse(ProbeExchangeRunner.isBusinessAuthRejection("{\"code\":401}", Set.of()));
        assertFalse(ProbeExchangeRunner.isBusinessAuthRejection(null, CODES));
    }

    @Test
    void detectorToleratesHugeAndTruncatedBodies() {
        StringBuilder big = new StringBuilder("{\"code\":401,\"pad\":\"");
        big.append("x".repeat(9000)).append("\"}");
        assertTrue(ProbeExchangeRunner.isBusinessAuthRejection(big.toString(), CODES));
        assertFalse(ProbeExchangeRunner.isBusinessAuthRejection("{\"code\":", CODES));
    }
}
