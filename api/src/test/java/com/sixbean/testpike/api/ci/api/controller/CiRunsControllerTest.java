package com.sixbean.testpike.api.ci.api.controller;

import com.sixbean.testpike.api.ci.api.dto.CiBadgeView;
import com.sixbean.testpike.api.ci.api.dto.CiChangeRef;
import com.sixbean.testpike.api.ci.api.dto.CiCreateFromTemplateInput;
import com.sixbean.testpike.api.ci.api.dto.CiEnvOverrideInput;
import com.sixbean.testpike.api.ci.api.dto.CiRunInput;
import com.sixbean.testpike.api.ci.domain.component.CiBearerGate;
import com.sixbean.testpike.api.ci.domain.component.CiRunValidator;
import com.sixbean.testpike.api.ci.infrastructure.remote.client.CoreCiBatchClient;
import com.sixbean.testpike.api.mcp.domain.component.McpBearerAuthenticator;
import com.sixbean.testpike.api.mcp.infrastructure.remote.ApiTokenVerifyClient;
import com.sixbean.testpike.api.mcp.infrastructure.remote.McpVerifyOutcome;
import com.sixbean.testpike.common.clientobject.Response;
import com.sixbean.testpike.common.exception.BizErrorCode;
import com.sixbean.testpike.common.exception.ServiceException;
import com.sixbean.testpike.common.idempotent.IdempotentGuard;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.connection.lettuce.LettuceConnectionFactory;
import org.springframework.data.redis.core.StringRedisTemplate;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;


class CiRunsControllerTest {

    
    private static final class StubVerifyClient implements ApiTokenVerifyClient {
        @Override
        public McpVerifyOutcome verify(String plaintext) {
            return McpVerifyOutcome.ok(4242L, List.of("ci"));
        }
    }

    
    private static final class StubBatchClient implements CoreCiBatchClient {
        final List<String> calls = new ArrayList<>();
        long lastStartBatchId;
        CiEnvOverrideInput lastOverrides;
        List<CiChangeRef> lastChangedRefs;
        long lastOperator;
        CiCreateFromTemplateInput lastTemplateInput;
        List<Map<String, Object>> templates = List.of();
        long createdBatchId = 91L;

        @Override
        public CiBadgeView badge(String badgeToken) {
            throw new UnsupportedOperationException();
        }

        @Override
        public CiBadgeView badgeByBatchId(long batchId) {
            calls.add("badgeByBatchId:" + batchId);
            return new CiBadgeView(batchId, 6, "COMPLETED", new BigDecimal("0.7500"));
        }

        @Override
        public Map<String, Object> get(long batchId) {
            calls.add("get:" + batchId);
            return Map.of("id", batchId, "status", 6, "statusLabel", "COMPLETED");
        }

        @Override
        public List<Map<String, Object>> listCases(long batchId) {
            calls.add("listCases:" + batchId);
            return List.of(Map.of("caseNo", "TC-1", "resultLabel", "PASSED"));
        }

        @Override
        public List<Map<String, Object>> listTemplates(long projectId) {
            calls.add("listTemplates:" + projectId);
            return templates;
        }

        @Override
        public Map<String, Object> createFromTemplate(CiCreateFromTemplateInput input, long operatorId) {
            calls.add("createFromTemplate:" + input.templateId());
            this.lastTemplateInput = input;
            this.lastOperator = operatorId;
            return Map.of("id", createdBatchId);
        }

        @Override
        public Map<String, Object> start(long batchId, CiEnvOverrideInput envOverrides,
                List<CiChangeRef> changedRefs, long operatorId) {
            calls.add("start:" + batchId);
            this.lastStartBatchId = batchId;
            this.lastOverrides = envOverrides;
            this.lastChangedRefs = changedRefs;
            this.lastOperator = operatorId;
            return Map.of("batchId", batchId, "status", 3, "statusLabel", "RUNNING");
        }

        @Override
        public Map<String, Object> verdict(long batchId) {
            calls.add("verdict:" + batchId);
            return Map.of("verdict", "fail", "unmetItems", List.of("p0-failure-detail-1"));
        }
    }

    private static StringRedisTemplate redis() {
        LettuceConnectionFactory factory = new LettuceConnectionFactory("localhost", 6379);
        factory.afterPropertiesSet();
        StringRedisTemplate template = new StringRedisTemplate(factory);
        template.afterPropertiesSet();
        return template;
    }

    private final StubBatchClient batchClient = new StubBatchClient();
    private final CiRunsController controller = new CiRunsController(
            new CiBearerGate(new McpBearerAuthenticator(new StubVerifyClient())),
            new CiRunValidator(), batchClient, new IdempotentGuard(redis()));

    private static String freshKey() {
        return "it-i8b-" + UUID.randomUUID();
    }

    @Test
    void batchPathStartsDirectlyMappingOverridesAndForwardingOperator() {
        Response<Map<String, Object>> resp = controller.run("Bearer tp_pat_x", freshKey(),
                new CiRunInput(7L, null, null, null, Map.of("url", "http://staging.test")));
        assertEquals(7L, batchClient.lastStartBatchId);
        assertEquals("http://staging.test", batchClient.lastOverrides.url(),
                "envOverrides map must convert into CiEnvOverrideInput");
        assertEquals(null, batchClient.lastOverrides.accountRef());
        assertEquals(4242L, batchClient.lastOperator, "operator = principal.userId() forwarded to the 3-arg start");
        assertEquals(7L, ((Number) resp.getData().get("batchId")).longValue());
        assertEquals(List.of("start:7"), batchClient.calls);
    }

    @Test
    void sameIdempotencyKeyReplaysFirstResultWithoutReExecution() {
        String key = freshKey();
        controller.run("Bearer tp_pat_x", key, new CiRunInput(8L, null, null, null, null));
        Response<Map<String, Object>> replay = controller.run("Bearer tp_pat_x", key,
                new CiRunInput(8L, null, null, null, null));
        assertEquals(List.of("start:8"), batchClient.calls, "second call replays the first result, zero re-execution");
        assertEquals(8L, ((Number) replay.getData().get("batchId")).longValue(), "replayed body matches the original");
    }

    @Test
    void batchPathForwardsChangedRefsToCoreClient() {
        List<CiChangeRef> refs = List.of(new CiChangeRef("api_spec", 12L),
                new CiChangeRef("requirement", 3L));
        controller.run("Bearer tp_pat_x", freshKey(),
                new CiRunInput(7L, null, null, null, null, refs));
        assertEquals(refs, batchClient.lastChangedRefs,
                "change set must reach the core batch start client unchanged (direct-forward contract)");
    }

    @Test
    void profilePathForwardsChangedRefsAfterCreatingBatch() {
        batchClient.templates = List.of(Map.of("id", 3L, "name", "nightly-regression"));
        List<CiChangeRef> refs = List.of(new CiChangeRef("case", 88L));
        controller.run("Bearer tp_pat_x", freshKey(),
                new CiRunInput(null, "nightly-regression", 1L, 5L, null, refs));
        assertEquals(List.of("listTemplates:1", "createFromTemplate:3", "start:91"), batchClient.calls);
        assertEquals(refs, batchClient.lastChangedRefs, "created-batch path shares the direct-batch semantics");
    }

    @Test
    void absentChangeSetForwardsNullKeepingFullRunSemantics() {
        controller.run("Bearer tp_pat_x", freshKey(),
                new CiRunInput(7L, null, null, null, null));
        assertEquals(null, batchClient.lastChangedRefs,
                "default request carries no change context: the batch runs every member (zero-drift assertion)");
    }

    @Test
    void missingIdempotencyKeyRejected400WithZeroExecution() {
        ServiceException ex = assertThrows(ServiceException.class, () -> controller.run(
                "Bearer tp_pat_x", null, new CiRunInput(9L, null, null, null, null)));
        assertEquals(BizErrorCode.VALIDATION_ERROR, ex.getCode());
        assertTrue(ex.getMessage().contains("Idempotency-Key"), "message names the missing key: " + ex.getMessage());
        assertTrue(batchClient.calls.isEmpty(), "a missing key must not touch any batch endpoint");
    }

    @Test
    void profilePathMatchesTemplateNameExactlyThenStartsCreatedBatch() {
        batchClient.templates = List.of(
                Map.of("id", 3L, "name", "nightly-regression"),
                Map.of("id", 4L, "name", "smoke"));
        controller.run("Bearer tp_pat_x", freshKey(),
                new CiRunInput(null, "nightly-regression", 1L, 5L, null));
        assertEquals(3L, batchClient.lastTemplateInput.templateId(), "name matching is exact, not prefix-based");
        assertEquals(5L, batchClient.lastTemplateInput.envId());
        assertEquals(List.of("listTemplates:1", "createFromTemplate:3", "start:91"), batchClient.calls,
                "create then start chain, start uses the new batch id");
        assertEquals(4242L, batchClient.lastOperator);
    }

    @Test
    void profilePathWithoutMatchingTemplateRejected404() {
        batchClient.templates = List.of(Map.of("id", 4L, "name", "smoke"));
        ServiceException ex = assertThrows(ServiceException.class, () -> controller.run(
                "Bearer tp_pat_x", freshKey(), new CiRunInput(null, "nope", 1L, 5L, null)));
        assertEquals(BizErrorCode.NOT_FOUND, ex.getCode());
        assertTrue(ex.getMessage().contains("nope"), "message names the template: " + ex.getMessage());
        assertTrue(batchClient.calls.stream().noneMatch(c -> c.startsWith("start")), "no start call allowed");
    }

    @Test
    void profilePathWithAmbiguousTemplateNamesRejectedGuidingToBatchId() {
        batchClient.templates = List.of(
                Map.of("id", 4L, "name", "dupe"),
                Map.of("id", 5L, "name", "dupe"));
        ServiceException ex = assertThrows(ServiceException.class, () -> controller.run(
                "Bearer tp_pat_x", freshKey(), new CiRunInput(null, "dupe", 1L, 5L, null)));
        assertEquals(BizErrorCode.VALIDATION_ERROR, ex.getCode());
        assertTrue(ex.getMessage().contains("batch"), "message guides to disambiguate via batch: " + ex.getMessage());
    }

    @Test
    void statusPollPassesThroughToCoreGet() {
        Response<Map<String, Object>> resp = controller.status("Bearer tp_pat_x", 66L);
        assertEquals(List.of("get:66"), batchClient.calls);
        assertEquals(66L, ((Number) resp.getData().get("id")).longValue());
    }

    @Test
    void reportPassesBadgeValuesThroughWithoutRecomputation() {
        Response<Map<String, Object>> resp = controller.report("Bearer tp_pat_x", 77L);
        Map<String, Object> data = resp.getData();
        assertEquals(0, new BigDecimal("0.7500").compareTo((BigDecimal) data.get("passRate")),
                "pass rate has a single definition point: the core badge source");
        assertEquals("COMPLETED", data.get("statusLabel"));
        assertEquals(1, ((List<?>) data.get("cases")).size(), "case details come from core listCases");
        assertEquals(List.of("badgeByBatchId:77", "listCases:77"), batchClient.calls);
    }

    
    @Test
    void verdictEndpointPassesCoreDecisionThroughUnchanged() {
        Response<Map<String, Object>> resp = controller.verdict("Bearer tp_pat_x", 88L);
        assertEquals(List.of("verdict:88"), batchClient.calls);
        Map<String, Object> data = resp.getData();
        assertEquals("fail", data.get("verdict"), "core verdict goes out untouched (stub value)");
        assertEquals(List.of("p0-failure-detail-1"), data.get("unmetItems"));
    }

    
    @Test
    void verdictEndpointWithoutCiScopeRejectedForbidden() {
        CiBearerGate noScope = new CiBearerGate(
                new McpBearerAuthenticator(new StubScopeClient()));
        CiRunsController gated = new CiRunsController(noScope, new CiRunValidator(),
                batchClient, new IdempotentGuard(redis()));
        ServiceException ex = assertThrows(ServiceException.class, () -> gated.verdict("Bearer x", 1L));
        assertEquals(BizErrorCode.FORBIDDEN, ex.getCode());
        assertTrue(ex.getMessage().contains("ci"), ex.getMessage());
        assertTrue(batchClient.calls.isEmpty(), "insufficient authentication means zero core calls");
    }

    
    private static final class StubScopeClient implements ApiTokenVerifyClient {
        @Override
        public McpVerifyOutcome verify(String plaintext) {
            return McpVerifyOutcome.ok(4242L, List.of("mcp.tools"));
        }
    }
}
