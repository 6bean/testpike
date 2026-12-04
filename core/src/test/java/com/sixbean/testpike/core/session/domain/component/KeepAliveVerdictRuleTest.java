package com.sixbean.testpike.core.session.domain.component;

import com.sixbean.testpike.common.exception.ServiceException;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The keep-alive verdict is a user-owned rule, not a hardcoded branch: these lock the
 * document grammar, the row semantics and the shipped preset behaviour.
 */
class KeepAliveVerdictRuleTest {

    @Test
    void shippedPresetJudgesOnWireAndExplicitExpiryWording() {
        // Two unambiguous evidence families are preset: a 401/403 on the wire, and the
        // target's own sentence saying the token/session expired. A bare business code
        // inside a 200 envelope stays operator-owned (permission-controlled endpoints use
        // the same code for "no grant", which says nothing about the session).
        KeepAliveVerdictRule.Rule rule = KeepAliveVerdictRule.parse(KeepAliveVerdictRule.PRESET_EXPIRED);
        assertTrue(KeepAliveVerdictRule.expired(rule, 401, null, ""));
        assertTrue(KeepAliveVerdictRule.expired(rule, 403, null, ""));
        assertTrue(KeepAliveVerdictRule.expired(rule, 200, null,
                "{\"code\":\"401\",\"message\":\"令牌已过期或验证不正确\",\"msg\":\"令牌已过期或验证不正确\"}")); // no-cjk-keep: fixture mirrors the target's real expiry envelope
        assertTrue(KeepAliveVerdictRule.expired(rule, 200, null,
                "{\"error\":\"session expired, please sign in again\"}"));
        assertFalse(KeepAliveVerdictRule.expired(rule, 200, null, "{\"code\":401,\"msg\":\"未授权\"}")); // no-cjk-keep: fixture mirrors a permission denial envelope
        assertFalse(KeepAliveVerdictRule.expired(rule, 200, null, "{\"data\":{\"code\":403}}"));
        assertFalse(KeepAliveVerdictRule.expired(rule, 200, null, "{\"code\":0,\"data\":[]}"));
        assertFalse(KeepAliveVerdictRule.expired(rule, 200, null, ""));
    }

    @Test
    void oneSharedJudgementServesEveryDoor() {
        // Round, enable pre-check and manual trial all call this, so an envelope that
        // says the token expired can never be read as VALID by one door and EXPIRED by
        // another (the defect this locks).
        KeepAliveVerdictRule.Rule rule = KeepAliveVerdictRule.parse(KeepAliveVerdictRule.PRESET_EXPIRED);
        assertEquals(com.sixbean.testpike.core.session.domain.service.LoginStateProbeService.Verdict.EXPIRED,
                KeepAliveVerdictRule.verdict(rule, 200, null,
                        "{\"code\":\"401\",\"message\":\"令牌已过期\"}")); // no-cjk-keep: fixture mirrors the target's real expiry envelope
        assertEquals(com.sixbean.testpike.core.session.domain.service.LoginStateProbeService.Verdict.EXPIRED,
                KeepAliveVerdictRule.verdict(rule, 401, null, ""));
        assertEquals(com.sixbean.testpike.core.session.domain.service.LoginStateProbeService.Verdict.UNKNOWN,
                KeepAliveVerdictRule.verdict(rule, 500, null, ""));
        assertEquals(com.sixbean.testpike.core.session.domain.service.LoginStateProbeService.Verdict.VALID,
                KeepAliveVerdictRule.verdict(rule, 200, null, "{\"ok\":true}"));
    }

    @Test
    void shippedPresetShapesAreRecognisedSoAPresetUpgradeReachesOldRows() {
        // The wire-only preset was stamped onto rows by the enable door; such a row never
        // carried an operator decision and must follow the current preset.
        assertTrue(KeepAliveVerdictRule.looksLikeShippedPreset(KeepAliveVerdictRule.parse(
                "{\"onMatch\":\"expired\",\"rows\":[{\"type\":\"status\",\"op\":\"in\",\"expect\":[\"401\",\"403\"]}]}")));
        assertTrue(KeepAliveVerdictRule.looksLikeShippedPreset(
                KeepAliveVerdictRule.parse(KeepAliveVerdictRule.PRESET_EXPIRED)));
        // A hand-authored deviation is the operator's and is never replaced.
        assertFalse(KeepAliveVerdictRule.looksLikeShippedPreset(KeepAliveVerdictRule.parse(
                "{\"onMatch\":\"expired\",\"rows\":[{\"type\":\"status\",\"op\":\"in\",\"expect\":[401]}]}")));
        assertFalse(KeepAliveVerdictRule.looksLikeShippedPreset(KeepAliveVerdictRule.parse(
                "{\"onMatch\":\"alive\",\"rows\":[{\"type\":\"status\",\"op\":\"in\",\"expect\":[401,403]}]}")));
    }

    @Test
    void envelopeAuthCodeStillWorksWhenTheOperatorAsksForIt() {
        // The capability is not removed, only un-defaulted: a row whose target really
        // reports a dead session through the envelope keeps that judgement.
        KeepAliveVerdictRule.Rule rule = KeepAliveVerdictRule.parse(
                "{\"onMatch\":\"expired\",\"rows\":[{\"type\":\"bodyCode\",\"op\":\"in\","
                        + "\"path\":\"code\",\"expect\":[401,403]}]}");
        assertTrue(KeepAliveVerdictRule.expired(rule, 200, null, "{\"code\":401}"));
        assertFalse(KeepAliveVerdictRule.expired(rule, 200, null, "{\"code\":0}"));
    }

    @Test
    void operatorRuleWinsOverThePreset_whitelistStyle() {
        // The operator's own wording: only a non-zero code with a 200 is a login loss,
        // and 404 must never be read as "expired" (it is a routing problem).
        String custom = "{\"onMatch\":\"expired\",\"rows\":["
                + "{\"type\":\"status\",\"op\":\"in\",\"expect\":[401]},"
                + "{\"type\":\"bodyCode\",\"op\":\"notIn\",\"path\":\"data.code\",\"expect\":[0]}"
                + "]}";
        KeepAliveVerdictRule.Rule rule = KeepAliveVerdictRule.parse(custom);
        assertTrue(KeepAliveVerdictRule.expired(rule, 200, null, "{\"data\":{\"code\":401}}"));
        assertTrue(KeepAliveVerdictRule.expired(rule, 200, null, "{\"data\":{\"code\":500}}"));
        assertFalse(KeepAliveVerdictRule.expired(rule, 200, null, "{\"data\":{\"code\":0}}"));
        assertFalse(KeepAliveVerdictRule.expired(rule, 404, null, "{\"data\":{\"code\":0}}"));
    }

    @Test
    void aliveWhenMatchedInvertsTheMeaning() {
        String aliveOnly = "{\"onMatch\":\"alive\",\"rows\":["
                + "{\"type\":\"bodyText\",\"op\":\"contains\",\"expect\":\"fieldList\"}]}";
        KeepAliveVerdictRule.Rule rule = KeepAliveVerdictRule.parse(aliveOnly);
        assertFalse(KeepAliveVerdictRule.expired(rule, 200, null, "{\"fieldList\":[]}"));
        assertTrue(KeepAliveVerdictRule.expired(rule, 200, null, "{\"msg\":\"请先登录\"}"));
    }

    @Test
    void redirectAndTextRulesWork() {
        String rule = "{\"onMatch\":\"expired\",\"rows\":["
                + "{\"type\":\"location\",\"op\":\"contains\",\"expect\":\"/login\"},"
                + "{\"type\":\"bodyText\",\"op\":\"regex\",\"expect\":\"请.{0,4}登录\"}]}";
        KeepAliveVerdictRule.Rule parsed = KeepAliveVerdictRule.parse(rule);
        assertTrue(KeepAliveVerdictRule.expired(parsed, 302, "/sso/login?x=1", ""));
        assertTrue(KeepAliveVerdictRule.expired(parsed, 200, null, "请先登录系统"));
        assertFalse(KeepAliveVerdictRule.expired(parsed, 200, null, "{\"ok\":true}"));
    }

    @Test
    void brokenDocumentsAreRefusedWithAStableKeyAndTheOffendingRowNamed() {
        // The screen renders the key in the reader's language; the English sentence
        // stays for clients that cannot resolve keys (legacy fallback contract).
        ServiceException emptyRows = assertThrows(ServiceException.class,
                () -> KeepAliveVerdictRule.parse("{\"rows\":[]}"));
        assertEquals("sessionState.keepaliveRuleRowsEmpty", emptyRows.getMessageKey());

        ServiceException badOnMatch = assertThrows(ServiceException.class,
                () -> KeepAliveVerdictRule.parse("{\"onMatch\":\"maybe\",\"rows\":[{\"type\":\"status\"}]}"));
        assertEquals("sessionState.keepaliveRuleOnMatchInvalid", badOnMatch.getMessageKey());
        assertArrayEquals(new Object[]{"maybe"}, badOnMatch.getParams());

        ServiceException unknownType = assertThrows(ServiceException.class,
                () -> KeepAliveVerdictRule.parse("{\"rows\":[{\"type\":\"magic\",\"op\":\"eq\",\"expect\":1}]}"));
        assertEquals("sessionState.keepaliveRuleTypeUnsupported", unknownType.getMessageKey());
        assertArrayEquals(new Object[]{1, "magic"}, unknownType.getParams());
        assertTrue(unknownType.getMessage().contains("Row 1"));

        ServiceException unknownOp = assertThrows(ServiceException.class,
                () -> KeepAliveVerdictRule.parse("{\"rows\":[{\"type\":\"status\",\"op\":\"magic\",\"expect\":200}]}"));
        assertEquals("sessionState.keepaliveRuleOpUnsupported", unknownOp.getMessageKey());
        assertArrayEquals(new Object[]{1, "magic"}, unknownOp.getParams());

        ServiceException missingExpect = assertThrows(ServiceException.class,
                () -> KeepAliveVerdictRule.parse("{\"rows\":[{\"type\":\"status\",\"op\":\"eq\"}]}"));
        assertEquals("sessionState.keepaliveRuleExpectMissing", missingExpect.getMessageKey());
        assertArrayEquals(new Object[]{1}, missingExpect.getParams());

        ServiceException badRegex = assertThrows(ServiceException.class,
                () -> KeepAliveVerdictRule.parse("{\"rows\":[{\"type\":\"bodyText\",\"op\":\"regex\",\"expect\":\"(\"}]}"));
        assertEquals("sessionState.keepaliveRuleRegexInvalid", badRegex.getMessageKey());
        assertEquals(2, badRegex.getParams().length);
        assertEquals(1, badRegex.getParams()[0]);
        assertTrue(String.valueOf(badRegex.getParams()[1]).length() > 0);

        ServiceException notJson = assertThrows(ServiceException.class,
                () -> KeepAliveVerdictRule.parse("{not json"));
        assertEquals("sessionState.keepaliveRuleNotJson", notJson.getMessageKey());
    }

    @Test
    void humanLabelsExplainEachRow() {
        KeepAliveVerdictRule.Rule rule = KeepAliveVerdictRule.parse("{\"rows\":["
                + "{\"type\":\"bodyCode\",\"op\":\"in\",\"path\":\"data.code\",\"expect\":[401,403]}]}");
        assertEquals("响应体 data.code 属于 401、403",
                KeepAliveVerdictRule.matchedRowLabel(rule, 200, null, "{\"data\":{\"code\":403}}"));
    }

    @Test
    void blankRuleFallsBackToThePreset() {
        assertTrue(KeepAliveVerdictRule.expired(null, 401, null, ""));
        assertFalse(KeepAliveVerdictRule.expired(null, 200, null, "{\"code\":0}"));
        assertTrue(KeepAliveVerdictRule.expired(null, 200, null, "{\"msg\":\"token expired\"}"));
    }
}
