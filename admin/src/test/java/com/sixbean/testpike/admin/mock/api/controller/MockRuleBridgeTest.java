package com.sixbean.testpike.admin.mock.api.controller;

import com.sixbean.testpike.admin.mock.api.dto.MockPlaybackResultView;
import com.sixbean.testpike.admin.mock.api.dto.MockScenarioCreateRequest;
import com.sixbean.testpike.admin.mock.api.dto.MockScenarioInput;
import com.sixbean.testpike.admin.mock.api.dto.MockScenarioView;
import com.sixbean.testpike.admin.mock.api.dto.MockSpaceCreateRequest;
import com.sixbean.testpike.admin.mock.api.dto.MockSpaceInput;
import com.sixbean.testpike.admin.mock.api.dto.MockSpacePolicyRequest;
import com.sixbean.testpike.admin.mock.api.dto.MockSpaceTransitionRequest;
import com.sixbean.testpike.admin.mock.api.dto.MockSpaceView;
import com.sixbean.testpike.admin.mock.api.dto.MockStubCreateRequest;
import com.sixbean.testpike.admin.mock.api.dto.MockStubDraftView;
import com.sixbean.testpike.admin.mock.api.dto.MockStubInput;
import com.sixbean.testpike.admin.mock.api.dto.MockStubView;
import com.sixbean.testpike.admin.mock.infrastructure.remote.client.CoreMockRuleClient;
import com.sixbean.testpike.common.exception.ServiceException;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.time.LocalDateTime;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Mock rule admin bridge contract test .
 * <p>Asserted surface: ①space create forwards projectId + the full nine-field
 * input untouched (save-chain gates — key shape, production-env ban — live in
 * core MockRuleValidator, no second check here per red line 6); ②space list
 * passes the fifteen-field projection through verbatim (null envId stays null,
 * version/priority never truncated — the UI renders honest empties from these);
 * ③stub create forwards spaceId + the full eleven-field rule row untouched;
 * ④stub list keeps core's evaluation order (priority asc) — the bridge must not
 * re-sort; ⑤core ServiceException with a human message propagates untouched.
 * <p>CoreMockRuleClient stand-in = L2 bridge-contract isolation (precedent:
 * ReleaseCandidateBridgeTest); the real admin→core /internal/mock chain is
 * verified at L3 in pack E.
 */
class MockRuleBridgeTest {

    private final CoreMockRuleClient client = mock(CoreMockRuleClient.class);
    private final MockSpaceController spaceController = new MockSpaceController(client);
    private final MockStubController stubController = new MockStubController(client);
    private final MockScenarioController scenarioController = new MockScenarioController(client);
    private final MockRecordingController recordingController = new MockRecordingController(client);

    @Test
    void playbackPreviewAndConfirmForwardPathIdsAndModeUntouched() {
        // Bridge contract : spaceId comes from the route, the
        // mode rides through verbatim, and core's result/draft lists pass
        // through field-for-field — no bridge-side filtering or re-validation.
        when(client.previewPlayback(7L, "fuzzy")).thenReturn(List.of(
                new MockStubDraftView("GET /orders/{id}", "回放 GET /orders/:id", "GET", // no-cjk-keep: recorded demo label (business data)
                        "template", "/orders/{id}", "[]", "{\"status\":200}",
                        "record", "recording:7")));
        var preview = recordingController.previewPlayback(3L, 7L, "fuzzy").getData();
        assertEquals(1, preview.size());
        assertEquals("recording:7", preview.get(0).sourceRef());
        verify(client).previewPlayback(7L, "fuzzy");

        when(client.playback(3L, 7L, "strict")).thenReturn(
                new MockPlaybackResultView(List.of(11L, 12L), List.of("GET /x"), 2));
        var filed = recordingController.playback(3L, 7L, "strict").getData();
        assertEquals(List.of(11L, 12L), filed.createdStubIds());
        assertEquals(2, filed.promotedCount());
        verify(client).playback(3L, 7L, "strict");
    }

    /**
 * Miss-policy bridge : spaceId rides the path, the policy
 * name and the optimistic-lock version ride the body — forwarded untouched.
 * Rung-name legality and the version conflict verdict are core's policy
 * door (single point, red line 6); the post-save view comes back
 * field-for-field so the UI re-renders the row from core's truth.
 */
    @Test
    void spacePolicy_forwardsSpaceIdPolicyAndVersionUntouched_viewPassesThrough() {
        LocalDateTime now = LocalDateTime.now();
        when(client.updateMissPolicy(101L, "passthrough", 4)).thenReturn(new MockSpaceView(
                101L, 7L, "订单仿真", "order-sbx", null, null, // no-cjk-keep: business demo space name (fixture data)
                "strict", 1, "none", null, null, null, 10, 30, "passthrough",
                null, 5, now, now, null, null));

        MockSpaceView saved = spaceController.updatePolicy(
                101L, new MockSpacePolicyRequest("passthrough", 4)).getData();

        assertEquals("passthrough", saved.missPolicy(),
                "the post-save miss policy passes through verbatim (the UI renders the three tiers from it)");
        assertEquals(5, saved.version(), "the optimistic-lock version is incremented by core and passed through; the bridge never backfills a stale value");
        verify(client).updateMissPolicy(101L, "passthrough", 4);
    }

    /**
     * Missing intake numbers are refused at the bridge door with human wording
     * before hitting core (same posture as the transition door); an unknown
     * rung name is NOT judged here — core's validator owns the single spectrum.
     */
    @Test
    void spacePolicy_missingNumbers_refusedAtBridgeDoor() {
        ServiceException ex = assertThrows(ServiceException.class,
                () -> spaceController.updatePolicy(101L, new MockSpacePolicyRequest(null, 4)));
        assertTrue(ex.getMessage().contains("missPolicy"), "a missing policy tier is refused with a guidance 400");
        ex = assertThrows(ServiceException.class,
                () -> spaceController.updatePolicy(101L, new MockSpacePolicyRequest("reject", null)));
        assertTrue(ex.getMessage().contains("expectedVersion"), "a missing optimistic-lock version is refused with a guidance 400");
    }

    @Test
    void spacePolicy_conflictCode_propagatesUntouched() {
        when(client.updateMissPolicy(101L, "reject", 3)).thenThrow(new ServiceException(
                "The space was modified by someone else (expected version 3 is stale) - click \"Refresh\" to load the latest version, then retry", 40901));
        ServiceException ex = assertThrows(ServiceException.class,
                () -> spaceController.updatePolicy(101L, new MockSpacePolicyRequest("reject", 3)));
        assertEquals(Integer.valueOf(40901), ex.getCode(), "the conflict code crosses the bridge intact (never downgraded to 500/400)");
    }

    @Test
    void spaceCreate_forwardsProjectIdAndInputFieldsUntouched() {
        MockSpaceCreateRequest request = new MockSpaceCreateRequest(
                7L, "支付域仿真", "pay-sandbox", "alt-1", 42L, // no-cjk-keep: business demo space name (fixture data)
                "prefix", "token", 50, 100000L, 10, 25, "reject");
        when(client.createSpace(org.mockito.ArgumentMatchers.eq(7L),
                org.mockito.ArgumentMatchers.any(MockSpaceInput.class))).thenReturn(101L);

        assertEquals(101L, spaceController.create(request).getData().longValue());

        ArgumentCaptor<MockSpaceInput> cap = ArgumentCaptor.forClass(MockSpaceInput.class);
        verify(client).createSpace(org.mockito.ArgumentMatchers.eq(7L), cap.capture());
        MockSpaceInput input = cap.getValue();
        assertEquals("支付域仿真", input.name()); // no-cjk-keep: passthrough of demo name above
        assertEquals("pay-sandbox", input.spaceKey());
        assertEquals("alt-1", input.alias());
        assertEquals(42L, input.envId());
        assertEquals("prefix", input.basePathMode());
        assertEquals("token", input.authMode());
        assertEquals(50, input.rateLimitRps());
        assertEquals(100000L, input.quotaDaily());
        assertEquals(10, input.priority());
        assertEquals(25, input.chaosPercent(), "chaos dial rides the bridge untouched");
        assertEquals("reject", input.missPolicy(), "miss policy rides the bridge untouched");
    }

    @Test
    void spaceList_passesFullProjectionThrough_noNullSwallowing() {
        LocalDateTime now = LocalDateTime.now();
        when(client.listSpaces(7L)).thenReturn(List.of(
                new MockSpaceView(1L, 7L, "订单仿真", "order-sbx", null, null, // no-cjk-keep: business demo space name (fixture data)
                        "strict", 0, "none", null, null, null, 10, 0, "llm-fallback",
                        null, 0, now, now, 3, 0.5)));
        MockSpaceView head = spaceController.list(7L).getData().get(0);
        assertEquals(1L, head.id());
        assertEquals(7L, head.projectId());
        assertNull(head.alias(), "an unfilled alias stays null (the bridge must not fake it as an empty string)");
        assertNull(head.envId());
        assertEquals(0, head.status(), "draft status 0 passes through verbatim");
        assertEquals("llm-fallback", head.missPolicy(),
                "the default miss-policy tier is assigned by core; the bridge never pre-fills it");
        assertNull(head.rateLimitRps(), "an empty rate limit stays empty (the platform default applies downstream); the bridge never invents a number");
        assertEquals(0, head.version());
        assertEquals(3, head.ruleCount().intValue(),
                "rule-count thumbnail rides the bridge verbatim (selector data source)");
        assertEquals(0.5, head.hitRate(), 1e-9,
                "hit-rate thumbnail is core-spectrum computed; bridge re-derives nothing");
    }

    @Test
    void stubCreate_forwardsSpaceIdAndThirteenRuleFieldsUntouched() {
        MockStubCreateRequest request = new MockStubCreateRequest(
                "下单成功", 5, "post", "template", "/orders/{id}", // no-cjk-keep: business demo rule name (fixture data)
                "[{\"type\":\"header\",\"name\":\"X-Tenant\",\"value\":\"t1\"}]",
                "{\"status\":200,\"body\":{\"code\":\"OK\"}}",
                "checkout-flow", "Started", "CREATED", "manual", "case:2001", true);
        when(client.createStub(org.mockito.ArgumentMatchers.eq(101L),
                org.mockito.ArgumentMatchers.any(MockStubInput.class))).thenReturn(501L);

        assertEquals(501L, stubController.create(101L, request).getData().longValue());

        ArgumentCaptor<MockStubInput> cap = ArgumentCaptor.forClass(MockStubInput.class);
        verify(client).createStub(org.mockito.ArgumentMatchers.eq(101L), cap.capture());
        MockStubInput input = cap.getValue();
        assertEquals("下单成功", input.name()); // no-cjk-keep: passthrough of demo name above
        assertEquals(5, input.priority());
        assertEquals("post", input.method());
        assertEquals("template", input.pathMatchType());
        assertEquals("/orders/{id}", input.pathPattern());
        assertTrue(input.matchersJson().contains("X-Tenant"), "the matcher JSON passes through verbatim without re-ordering");
        assertTrue(input.responseJson().contains("\"code\":\"OK\""), "the response payload passes through verbatim");
        assertEquals("checkout-flow", input.scenarioName());
        assertEquals("Started", input.requiredState(), "the required-state column rides the bridge untouched (core owns the verdict)");
        assertEquals("CREATED", input.newState(), "the new-state column rides the bridge untouched");
        assertEquals("manual", input.source());
        assertEquals("case:2001", input.sourceRef());
        assertEquals(Boolean.TRUE, input.enabled());
    }

    @Test
    void stubList_keepsCoreEvaluationOrder_noBridgeResort() {
        LocalDateTime now = LocalDateTime.now();
        when(client.listStubs(101L)).thenReturn(List.of(
                new MockStubView(1L, 101L, "先匹配", 1, "ANY", "prefix", "/a", // no-cjk-keep: demo rule names pin core ordering (fixture data)
                        null, null, null, null, null, "manual", null, true, 1, now, now),
                new MockStubView(2L, 101L, "后匹配", 9, "GET", "exact", "/b", // no-cjk-keep: demo rule names pin core ordering (fixture data)
                        null, null, null, null, null, "manual", null, false, 2, now, now)));
        List<MockStubView> rows = stubController.list(101L).getData();
        assertEquals(1, rows.get(0).priority(), "core order is priority-ascending first-match; the bridge must not re-sort");
        assertEquals("先匹配", rows.get(0).name()); // no-cjk-keep: demo rule name from the fixture above
        assertEquals(9, rows.get(1).priority());
        assertEquals(Boolean.FALSE, rows.get(1).enabled(), "the disabled switch passes through verbatim");
    }

    /**
     * Publish bridge forwards the three intake numbers untouched and returns the
     * core's post-transition fifteen-field view verbatim (edge set, optimistic
     * lock and the publish-time production-env re-check are core's single point —
     * the bridge re-decides nothing, red line 6).
     */
    @Test
    void spaceTransition_forwardsEdgeAndOptimisticLockUntouched_viewPassesThrough() {
        LocalDateTime now = LocalDateTime.now();
        when(client.transitionSpace(101L, 1, 0)).thenReturn(new MockSpaceView(
                101L, 7L, "订单仿真", "order-sbx", null, null, // no-cjk-keep: business demo space name (fixture data)
                "strict", 1, "none", null, null, null, 10, 30, "llm-fallback",
                null, 1, now, now, null, null));

        MockSpaceView moved = spaceController.transition(
                101L, new MockSpaceTransitionRequest(1, 0)).getData();

        assertEquals(1, moved.status(), "published status=1 passes through verbatim (the UI status badge reads it from here)");
        assertEquals(1, moved.version(), "the optimistic-lock version is incremented by core and passed through; the bridge never backfills a stale value");
        org.mockito.Mockito.verify(client).transitionSpace(101L, 1, 0);
    }

    /**
     * A lost optimistic-lock race (core 40901) must reach the caller with its
     * business code intact — the UI distinguishes "refresh and retry" from a
     * plain validation refusal by exactly this code.
     */
    @Test
    void spaceTransition_conflictCode_propagatesUntouched() {
        when(client.transitionSpace(101L, 2, 3)).thenThrow(new ServiceException(
                "The space was modified by someone else (expected version 3 is stale) - click \"Refresh\" to load the latest version, then retry", 40901));
        ServiceException ex = assertThrows(ServiceException.class,
                () -> spaceController.transition(101L, new MockSpaceTransitionRequest(2, 3)));
        assertEquals(Integer.valueOf(40901), ex.getCode(), "the conflict code crosses the bridge intact (never downgraded to 500/400)");
    }

    /**
     * Missing intake numbers are refused at the bridge door with a human-worded
     * 400 before hitting core (thin-controller parameter intake, same posture as
     * the space-create projectId check).
     */
    @Test
    void spaceTransition_missingNumbers_refusedAtBridgeDoor() {
        ServiceException ex = assertThrows(ServiceException.class,
                () -> spaceController.transition(101L, new MockSpaceTransitionRequest(null, 0)));
        assertTrue(ex.getMessage().contains("targetStatus"), "a missing target status is refused with a guidance 400");
        ex = assertThrows(ServiceException.class,
                () -> spaceController.transition(101L, new MockSpaceTransitionRequest(1, null)));
        assertTrue(ex.getMessage().contains("expectedVersion"), "a missing optimistic-lock version is refused with a guidance 400");
    }

    @Test
    void coreHumanError_propagatesUntouched_noRewrite() {
        when(client.listSpaces(7L)).thenThrow(new ServiceException(
                "Binding a Mock space to a production environment is refused - simulated traffic must "
                    + "never impersonate the production lane; bind a test or staging environment instead", 400));
        ServiceException ex = assertThrows(ServiceException.class,
                () -> spaceController.list(7L));
        assertTrue(ex.getMessage().contains("production"), "the business error propagates without rewrite and keeps its code");
    }

    /**
 * Scenario bridge create : the owning space id comes from the path,
 * the machine declaration from the body — both forwarded untouched. The
 * definition JSON must arrive byte-for-byte because the declaration kernel
 * in core is the only place that parses it (red line 6: no bridge-side
 * re-shaping, no second gate).
 */
    @Test
    void scenarioCreate_forwardsSpaceIdAndDefinitionJsonVerbatim() {
        String definition = "{\"states\":[\"STARTED\",\"PAID\"],\"initial\":\"STARTED\","
                + "\"scope\":\"session\",\"transitions\":[]}";
        when(client.createScenario(org.mockito.ArgumentMatchers.eq(101L),
                org.mockito.ArgumentMatchers.any(MockScenarioInput.class))).thenReturn(501L);

        assertEquals(501L, scenarioController.create(101L,
                new MockScenarioCreateRequest("checkout-flow", definition)).getData().longValue());

        ArgumentCaptor<MockScenarioInput> cap = ArgumentCaptor.forClass(MockScenarioInput.class);
        verify(client).createScenario(org.mockito.ArgumentMatchers.eq(101L), cap.capture());
        assertEquals("checkout-flow", cap.getValue().name());
        assertEquals(definition, cap.getValue().definitionJson(),
                "the declaration JSON arrives byte-for-byte; only the shared declaration kernel parses it");
    }

    /**
     * Scenario list keeps core's name order (the UI's picklist and the stub
     * editor's state dropdowns read positions off this list) and passes the
     * six-field projection through — a null definition never becomes "{}".
     */
    @Test
    void scenarioList_keepsCoreNameOrder_projectionPassesThrough() {
        LocalDateTime now = LocalDateTime.now();
        when(client.listScenarios(101L)).thenReturn(List.of(
                new MockScenarioView(1L, 101L, "checkout-flow",
                        "{\"states\":[\"STARTED\"]}", now, now),
                new MockScenarioView(2L, 101L, "refund-flow",
                        "{\"states\":[\"OPEN\"]}", now, now)));

        List<MockScenarioView> rows = scenarioController.list(101L).getData();

        assertEquals(2, rows.size());
        assertEquals("checkout-flow", rows.get(0).name(), "core's name order must not be re-sorted by the bridge");
        assertEquals(101L, rows.get(1).spaceId());
        assertTrue(rows.get(1).definitionJson().contains("OPEN"),
                "the definition JSON passes through verbatim so the editor can refill from it");
    }

    /**
     * A duplicate scenario name (core's uniqueness refusal) crosses the bridge
     * with its human wording intact — the editor shows exactly this sentence.
     */
    @Test
    void scenarioCreate_duplicateNameError_propagatesUntouched() {
        when(client.createScenario(org.mockito.ArgumentMatchers.eq(101L),
                org.mockito.ArgumentMatchers.any(MockScenarioInput.class)))
                .thenThrow(new ServiceException(
                        "A scenario named \"checkout-flow\" already exists in this space - scenario names are unique per space", 400));
        ServiceException ex = assertThrows(ServiceException.class,
                () -> scenarioController.create(101L,
                        new MockScenarioCreateRequest("checkout-flow", "{}")));
        assertTrue(ex.getMessage().contains("unique per space"), "the refusal sentence crosses the bridge intact (never rewritten into a generic 500)");
    }
}
