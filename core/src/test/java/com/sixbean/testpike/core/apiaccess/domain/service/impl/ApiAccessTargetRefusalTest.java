package com.sixbean.testpike.core.apiaccess.domain.service.impl;

import com.sixbean.testpike.core.apiaccess.api.dto.ApiAccessGovernanceView;
import com.sixbean.testpike.core.apiaccess.api.dto.ApiAccessReadRequest;
import com.sixbean.testpike.core.apiaccess.api.dto.ApiAccessReadResult;
import com.sixbean.testpike.core.apiaccess.api.dto.ApiEndpointSpec;
import com.sixbean.testpike.core.apiaccess.domain.component.ApiAccessPermissionGate;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * A target endpoint's own refusal must reach the caller, not be folded into a blank payload.
 *
 * <p>Why this file exists: after the report-center list row flipped to the page's three
 * tiers, a scope-less member read dialed the endpoint, and the endpoint answered with its
 * business refusal envelope (code not 0 plus the shared visibility sentence). The delivery
 * shaping still returned served=true with the unusable "null" payload, so the external face
 * rendered a blank result and the refusal text — the one thing the caller needed to recover —
 * was dropped. These cases run the real chain against a loopback server that answers with the
 * refusal envelope and a success envelope, pinning that a business refusal
 * leaves the door as a refusal naming the target's own message.
 */
class ApiAccessTargetRefusalTest {

    private static final long OPERATOR = 66950L;
    /** Sentinel the fixture answers with; the door must surface it inside the refusal reason. */
    private static final String REFUSAL_SENTINEL = "REFUSED-ADMIN-ONLY-TIER";

    private static LoopbackJsonTarget target;

    private final ApiAccessCatalogTestHarness harness = new ApiAccessCatalogTestHarness();
    private final com.sixbean.testpike.core.rbac.domain.service.RoleService roleService =
            mock(com.sixbean.testpike.core.rbac.domain.service.RoleService.class);

    @BeforeAll
    static void startTarget() throws Exception {
        target = LoopbackJsonTarget.start();
    }

    @AfterAll
    static void stopTarget() {
        target.stop();
    }

    @BeforeEach
    void wireDoor() {
        target.resetCaptured();
        harness.wireDoor("http://127.0.0.1:" + target.port(), false,
                new ApiAccessPermissionGate(roleService));
        ApiEndpointSpec spec = new ApiEndpointSpec("GET /internal/refusal", "GET",
                "/internal/refusal", java.util.List.of(), false, null, null, java.util.List.of());
        when(harness.catalog.find(spec.key())).thenReturn(spec);
        when(harness.governance.loadAll()).thenReturn(Map.of(spec.key(),
                new ApiAccessGovernanceView(spec.key(), true, true, null, null)));
        when(harness.quota.tryClaim(anyString())).thenReturn(null);
        when(harness.rowOwnership.problem(any(), anyLong(), any())).thenReturn(null);
        when(harness.rowOwnership.membershipProblem(any(), anyLong())).thenReturn(null);
        when(harness.admins.adminUserIds()).thenReturn(java.util.List.of(OPERATOR));
    }

    private ApiAccessReadResult read() {
        return harness.door.read(OPERATOR, null,
                new ApiAccessReadRequest("GET /internal/refusal", Map.of()));
    }

    @Test
    void businessRefusalEnvelopeComesBackAsARefusalNamingTheTargetMessage() {
        target.answerWith("{\"code\":\"1\",\"msg\":\"" + REFUSAL_SENTINEL + "\",\"data\":null}");
        ApiAccessReadResult result = read();
        assertFalse(result.served(),
                "a target that refused must not be delivered as a served read");
        assertNotNull(result.reason());
        assertTrue(result.reason().contains(REFUSAL_SENTINEL),
                "the target's own refusal text must ride back to the caller: " + result.reason());
        assertNull(result.dataJson(), "no blank payload may survive a refused read");
    }

    @Test
    void nonJsonAnswerComesBackAsAKeyedRefusalCarryingThePreview() {
        target.answerWith("<html><body>502 Bad Gateway</body></html>");
        ApiAccessReadResult result = read();
        assertFalse(result.served(),
                "a target that did not answer JSON must not be delivered as a served read");
        assertNull(result.dataJson(), "no blank raw payload may survive an unparseable answer");
        assertNotNull(result.refusal(), "the refusal must travel as a stable key, not a literal");
        assertEquals("apiAccess.read.non_json", result.refusal().key());
        assertNotNull(result.refusal().params());
        String joined = java.util.Arrays.stream(result.refusal().params())
                .map(String::valueOf).collect(java.util.stream.Collectors.joining(" "));
        assertTrue(joined.contains("502 Bad Gateway"),
                "the target's own leading text must ride back inside the params: " + joined);
        assertTrue(joined.contains("502"),
                "the HTTP status of the unusable answer must be named: " + joined);
    }

    @Test
    void successEnvelopeIsStillDelivered() {
        target.answerWith("{\"code\":0,\"msg\":\"ok\",\"data\":{\"list\":[{\"id\":7}]}}");
        ApiAccessReadResult result = read();
        assertTrue(result.served(), result.reason());
        assertNull(result.reason());
        assertNotNull(result.dataJson());
        assertTrue(result.dataJson().contains("\"id\":7"), result.dataJson());
    }

}
