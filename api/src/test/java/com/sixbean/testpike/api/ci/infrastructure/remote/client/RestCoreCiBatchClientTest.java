package com.sixbean.testpike.api.ci.infrastructure.remote.client;

import com.sixbean.testpike.api.ci.api.dto.CiBadgeView;
import com.sixbean.testpike.api.ci.api.dto.CiChangeRef;
import com.sixbean.testpike.api.ci.api.dto.CiCreateFromTemplateInput;
import com.sixbean.testpike.api.ci.api.dto.CiEnvOverrideInput;
import com.sixbean.testpike.api.mcp.infrastructure.remote.StubCoreHttpServer;
import com.sixbean.testpike.common.exception.ServiceException;
import com.sixbean.testpike.common.report.BadgeRatePhrase;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;


class RestCoreCiBatchClientTest {

    private StubCoreHttpServer core;
    private RestCoreCiBatchClient client;

    @BeforeEach
    void startCore() throws IOException {
        core = StubCoreHttpServer.start();
        client = new RestCoreCiBatchClient(core.baseUrl());
    }

    @AfterEach
    void stopCore() {
        core.close();
    }
    
    private static String operatorOf(StubCoreHttpServer.RecordedCall call) {
        List<String> headers = call.operatorHeaders();
        return headers.isEmpty() ? null : headers.get(headers.size() - 1);
    }

    @Test
    void badgePathLooksUpByTokenWithNoOperatorHeader() {
        core.enqueue(StubCoreHttpServer.ok(
                "{\"batchId\":7,\"status\":6,\"statusLabel\":\"COMPLETED\",\"passRate\":0.5000}"));
        CiBadgeView view = client.badge("2f7a0d5c-1c1c-4b0e-9a10-24f1e4f9c3d1");
        assertEquals(7L, view.batchId());
        assertEquals("COMPLETED", view.statusLabel());
        assertEquals(BadgeRatePhrase.of(new BigDecimal("0.5000")), view.passRatePhrase(),
                "phrase is rendered from the core number, api never recomputes");
        var call = core.call(0);
        assertEquals("GET", call.method());
        assertEquals("/internal/batches/badge/2f7a0d5c-1c1c-4b0e-9a10-24f1e4f9c3d1", call.path());
        assertEquals(List.of(), call.operatorHeaders(), "badge read path carries no operator semantics");
    }

    @Test
    void badgeByBatchIdSharesTheSameSourceLookupsById() {
        core.enqueue(StubCoreHttpServer.ok(
                "{\"batchId\":9,\"status\":4,\"statusLabel\":\"RUNNING\",\"passRate\":null}"));
        CiBadgeView view = client.badgeByBatchId(9L);
        assertEquals("/internal/batches/9/badge", core.call(0).path());
        assertEquals(BadgeRatePhrase.NO_TERMINAL, view.passRatePhrase(),
                "null rate keeps the core-side semantics of the shared phrase constant");
    }

    @Test
    void startPathForwardsEnvOverrideBodyAndOperatorHeader() {
        core.enqueue(StubCoreHttpServer.ok("{\"batchId\":7,\"status\":2}"));
        Map<String, Object> result = client.start(7L,
                new CiEnvOverrideInput("https://ci-target.example.com", null), null, 4242L);
        assertEquals(2, ((Number) result.get("status")).intValue());
        var call = core.call(0);
        assertEquals("POST", call.method());
        assertEquals("/internal/batches/7/start", call.path());
        assertEquals("4242", operatorOf(call), "X-Operator-Id = token owner (audit attribution origin)");
        assertTrue(call.body().contains("envOverrides"), "overrides must ride inside the BatchStartInput body: " + call.body());
        assertTrue(call.body().contains("ci-target.example.com"));
    }

    @Test
    void startPathPutsChangeSetInBodyWithCoreContractKeyNames() {
        core.enqueue(StubCoreHttpServer.ok("{\"batchId\":7,\"status\":2}"));
        client.start(7L, null,
                List.of(new CiChangeRef("api_spec", 12L), new CiChangeRef("requirement", 3L)), 4242L);
        var call = core.call(0);
        assertEquals("/internal/batches/7/start", call.path());
        assertTrue(call.body().contains("\"changedRefs\""),
                "key name matches the batch-domain contract BatchStartInput.changedRefs: " + call.body());
        assertTrue(call.body().contains("api_spec"), call.body());
        assertTrue(call.body().contains("\"objectId\":12"), call.body());
    }

    @Test
    void startPathWithEmptyChangeSetOmitsChangedRefsKey() {
        core.enqueue(StubCoreHttpServer.ok("{\"batchId\":7,\"status\":2}"));
        client.start(7L, null, List.of(), 4242L);
        assertEquals("", core.call(0).body(),
                "empty/null refs must not send the changedRefs key: core keeps the old full-run byte semantics");
    }

    @Test
    void startPathWithoutOverridesSendsNoBodyKeepingTwoArgSemantics() {
        core.enqueue(StubCoreHttpServer.ok("{\"batchId\":7,\"status\":2}"));
        client.start(7L, null, null, 4242L);
        assertEquals("", core.call(0).body(), "no overrides must not send an empty envOverrides body (zero web impact)");
    }

    @Test
    void coreBusinessFailureEnvelopeRaisesServiceExceptionWithOriginalText() {
        core.enqueue(StubCoreHttpServer.fail("40401", "Badge not found (the batch may have been deleted)"));
        ServiceException ex = assertThrows(ServiceException.class,
                () -> client.badge("00000000-0000-0000-0000-000000000000"));
        assertEquals("Badge not found (the batch may have been deleted)", ex.getMessage());
        assertEquals(40401, ex.getCode());
    }

    @Test
    void createFromTemplatePathForwardsOperatorHeader() {
        core.enqueue(StubCoreHttpServer.ok("{\"id\":77,\"status\":1}"));
        client.createFromTemplate(new CiCreateFromTemplateInput(5L, "CI-smoke", 3L), 4242L);
        var call = core.call(0);
        assertEquals("POST", call.method());
        assertEquals("/internal/batches/from-template", call.path());
        assertEquals("4242", operatorOf(call));
        assertTrue(call.body().contains("\"templateId\":5"), call.body());
    }

    @Test
    void listTemplatesPathQueriesByProject() {
        core.enqueue(StubCoreHttpServer.ok("[{\"id\":5,\"projectId\":3,\"name\":\"smoke-template\"}]"));
        List<Map<String, Object>> templates = client.listTemplates(3L);
        assertEquals("/internal/batches/templates", core.call(0).path());
        assertEquals("projectId=3", core.call(0).query());
        assertEquals("smoke-template", templates.get(0).get("name"));
    }
}
