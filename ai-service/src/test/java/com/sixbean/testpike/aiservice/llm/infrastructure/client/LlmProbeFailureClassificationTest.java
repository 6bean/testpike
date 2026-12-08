package com.sixbean.testpike.aiservice.llm.infrastructure.client;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Probe failure classification contract. The production signature that
 * motivated the body-first rule (sh186ta01 vision row, 2026-12-08): an
 * account-posture refusal arrives wrapped in HTTP 400 with text
 * "Access denied, please make sure your account is in good standing ...
 * overdue-payment". Status-only classification mapped it to the generic
 * provider class and the UI pointed the operator at the Base URL field -
 * a dead path for this class. The classifier must name it account_blocked.
 */
class LlmProbeFailureClassificationTest {

    @Test
    void dashscopeOverdueInsideHttp400IsAccountBlocked() {
        String detail = "provider refused the probe call (HTTP 400): litellm.BadRequestError: "
                + "DashscopeException - Access denied, please make sure your account is in good "
                + "standing. For details, see: https://help.aliyun.com/zh/model-studio/error-code"
                + "#overdue-payment. Received Model Group=dashscope/qwen3-vl-plus";
        assertEquals(LlmProbeFailureException.ACCOUNT_BLOCKED,
                LlmProbeFailureException.forStatus(400, detail).errorType());
    }

    @Test
    void litellmAuthErrorBodyIsCredentialClass() {
        assertEquals(LlmProbeFailureException.AUTH_FAILED,
                LlmProbeFailureException.forStatus(400,
                        "{\"error\":{\"message\":\"Authentication Error, No api key passed in.\","
                        + "\"type\":\"auth_error\"}}").errorType());
    }

    @Test
    void plainStatusTaxonomyStillHoldsWhenBodyNamesNothing() {
        assertEquals(LlmProbeFailureException.AUTH_FAILED,
                LlmProbeFailureException.forStatus(401, "gateway said no").errorType());
        assertEquals(LlmProbeFailureException.MODEL_NOT_FOUND,
                LlmProbeFailureException.forStatus(404, "deployment missing").errorType());
        assertEquals(LlmProbeFailureException.RATE_LIMITED,
                LlmProbeFailureException.forStatus(429, "slow down").errorType());
        assertEquals(LlmProbeFailureException.PROVIDER_ERROR,
                LlmProbeFailureException.forStatus(500, "internal boom").errorType());
    }

    @Test
    void suspendedAccountVariantsAreAccountBlocked() {
        assertEquals(LlmProbeFailureException.ACCOUNT_BLOCKED,
                LlmProbeFailureException.forStatus(403, "your account is suspended").errorType());
        assertEquals(LlmProbeFailureException.ACCOUNT_BLOCKED,
                LlmProbeFailureException.forStatus(400, "insufficient balance").errorType());
    }
}
