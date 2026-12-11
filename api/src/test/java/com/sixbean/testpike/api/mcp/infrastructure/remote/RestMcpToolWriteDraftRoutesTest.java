package com.sixbean.testpike.api.mcp.infrastructure.remote;

import com.sixbean.testpike.common.exception.ServiceException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.util.List;
import java.util.Map;

import static com.sixbean.testpike.api.mcp.infrastructure.remote.McpGatewayStubHarness.OPERATOR;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Gateway wiring for the catalogued tool-write capabilities (twelve channels): each
 * entry resolves ownership first (batch row project / scope project / anchor row
 * project through the shared member gate),
 * then issues exactly one draft through the single generic core door
 * /internal/mcp-confirm/drafts/tool-write and renders the confirmation receipt.
 * Stub discipline same as RestMcpConfirmToolTest — the object under test is
 * URL/method/body/operator-header assembly; settle semantics are pinned by core tests.
 */
class RestMcpToolWriteDraftRoutesTest {

    private static final String DRAFT_PATH = "/internal/mcp-confirm/drafts/tool-write";

    private McpGatewayStubHarness harness;

    @BeforeEach
    void startStub() throws IOException {
        harness = McpGatewayStubHarness.open();
    }

    @AfterEach
    void stopStub() {
        harness.close();
    }

    private void enqueueBatch(long batchId, long projectId) {
        harness.core().enqueue(StubCoreHttpServer.ok(
                "{\"id\":" + batchId + ",\"projectId\":" + projectId + ",\"status\":0}"));
    }

    private void enqueueTicket(String ref) {
        harness.core().enqueue(StubCoreHttpServer.ok(
                "{\"confirmRef\":\"" + ref + "\",\"summary\":\"draft digest\",\"expiresInSeconds\":1800}"));
    }

    @Test
    void execStartResolvesBatchProjectThenIssuesDraftWithCamelFields() {
        enqueueBatch(412, 11);
        harness.core().enqueue(StubCoreHttpServer.ok("null")); // member gate passes
        enqueueTicket("cf-ex-1");

        String result = harness.gateway().invoke("exec.start", Map.of(
                "id", 412L,
                "env_overrides", Map.of("url", "http://demo", "account_ref", "acct-7"),
                "changed_refs", List.of(Map.of("object_type", "case", "object_id", 9L))),
                McpCaller.unrestricted(OPERATOR));

        assertEquals(3, harness.core().callCount(), "batch read + member gate + exactly one draft hop");
        StubCoreHttpServer.RecordedCall batch = harness.core().call(0);
        assertEquals("GET", batch.method());
        assertEquals("/internal/batches/412", batch.path());
        assertEquals("/internal/projects/access-check", harness.core().call(1).path());
        assertTrue(harness.core().call(1).body().contains("\"projectId\":11"),
                "gate runs against the project the batch row declares: " + harness.core().call(1).body());
        StubCoreHttpServer.RecordedCall draft = harness.core().call(2);
        assertEquals("POST", draft.method());
        assertEquals(DRAFT_PATH, draft.path());
        assertEquals(String.valueOf(OPERATOR), draft.lastOperatorHeader());
        assertTrue(draft.body().contains("\"domain\":\"exec.start\""), draft.body());
        assertTrue(draft.body().contains("\"projectId\":11"), draft.body());
        assertTrue(draft.body().contains("\"batchId\":412"), draft.body());
        assertTrue(draft.body().contains("\"url\":\"http://demo\""), draft.body());
        assertTrue(draft.body().contains("\"accountRef\":\"acct-7\""),
                "snake override keys land camel: " + draft.body());
        assertTrue(draft.body().contains("\"objectType\":\"case\""),
                "snake change-ref keys land camel: " + draft.body());
        assertTrue(result.contains("\"confirm_ref\":\"cf-ex-1\""), result);
        assertTrue(result.contains("mcp.review.confirm"), "receipt names the follow-up tool: " + result);
    }

    @Test
    void execStartRefusesForeignBatchProjectWithoutAnyDraftHop() {
        enqueueBatch(412, 11);
        harness.core().enqueue(StubCoreHttpServer.fail("40301", "not a project member"));
        assertThrows(ServiceException.class, () -> harness.gateway().invoke("exec.start",
                Map.of("id", 412L), McpCaller.unrestricted(OPERATOR)));
        assertEquals(2, harness.core().callCount(), "refusal costs batch read + gate, zero draft issued");
    }

    @Test
    void execPauseCarriesOptionalVersionPin() {
        enqueueBatch(413, 11);
        harness.core().enqueue(StubCoreHttpServer.ok("null"));
        enqueueTicket("cf-ex-2");

        harness.gateway().invoke("exec.pause", Map.of("id", 413L, "version", 5),
                McpCaller.unrestricted(OPERATOR));

        StubCoreHttpServer.RecordedCall draft = harness.core().call(2);
        assertEquals(DRAFT_PATH, draft.path());
        assertTrue(draft.body().contains("\"domain\":\"exec.pause\""), draft.body());
        assertTrue(draft.body().contains("\"batchId\":413"), draft.body());
        assertTrue(draft.body().contains("\"expectedVersion\":5"), draft.body());
    }

    @Test
    void execRerunFailedIssuesDraftWithBatchAnchorOnly() {
        enqueueBatch(414, 11);
        harness.core().enqueue(StubCoreHttpServer.ok("null"));
        enqueueTicket("cf-ex-3");

        String result = harness.gateway().invoke("exec.rerun_failed", Map.of("id", 414L),
                McpCaller.unrestricted(OPERATOR));

        StubCoreHttpServer.RecordedCall draft = harness.core().call(2);
        assertTrue(draft.body().contains("\"domain\":\"exec.rerun_failed\""), draft.body());
        assertTrue(draft.body().contains("\"batchId\":414"), draft.body());
        assertTrue(result.contains("\"confirm_ref\":\"cf-ex-3\""), result);
    }

    @Test
    void reportCenterGenerateProjectScopeGatesOnScopeProject() {
        harness.core().enqueue(StubCoreHttpServer.ok("null")); // member gate passes
        enqueueTicket("cf-rc-1");

        harness.gateway().invoke("report.center_generate", Map.of(
                "report_type", 1, "scope_type", 1, "scope_id", 12L,
                "period_start", "2026-12-01T00:00:00", "period_end", "2026-12-07T00:00:00"),
                McpCaller.unrestricted(OPERATOR));

        assertEquals(2, harness.core().callCount(), "member gate + exactly one draft hop");
        assertTrue(harness.core().call(0).body().contains("\"projectId\":12"),
                "project-scope draft gates against scope_id: " + harness.core().call(0).body());
        StubCoreHttpServer.RecordedCall draft = harness.core().call(1);
        assertEquals(DRAFT_PATH, draft.path());
        assertTrue(draft.body().contains("\"domain\":\"report.center_generate\""), draft.body());
        assertTrue(draft.body().contains("\"projectId\":12"), draft.body());
        assertTrue(draft.body().contains("\"reportType\":1"), draft.body());
        assertTrue(draft.body().contains("\"scopeType\":1"), draft.body());
        assertTrue(draft.body().contains("\"periodStart\":\"2026-12-01T00:00:00\""), draft.body());
    }

    @Test
    void reportCenterGenerateGlobalScopeIssuesDraftDirectlyWithoutMemberHop() {
        enqueueTicket("cf-rc-2");

        harness.gateway().invoke("report.center_generate",
                Map.of("report_type", 2, "scope_type", 2), McpCaller.unrestricted(OPERATOR));

        assertEquals(1, harness.core().callCount(),
                "global rows carry no project gate here - the administrator tier is decided"
                        + " by the single core ownership source");
        StubCoreHttpServer.RecordedCall draft = harness.core().call(0);
        assertEquals(DRAFT_PATH, draft.path());
        assertTrue(draft.body().contains("\"scopeType\":2"), draft.body());
        assertTrue(draft.body().contains("\"projectId\":0"), draft.body());
    }

    @Test
    void reportCenterGenerateWithoutPeriodFreezesCurrentNaturalWeek() {
        harness.core().enqueue(StubCoreHttpServer.ok("null")); // member gate passes
        enqueueTicket("cf-rc-3");
        java.time.LocalDate weekStart = java.time.LocalDate.now().with(java.time.DayOfWeek.MONDAY);

        harness.gateway().invoke("report.center_generate",
                Map.of("report_type", 1, "scope_type", 1, "scope_id", 12L),
                McpCaller.unrestricted(OPERATOR));

        StubCoreHttpServer.RecordedCall draft = harness.core().call(1);
        assertTrue(draft.body().contains("\"periodStart\":\"" + weekStart.atStartOfDay() + "\""),
                "omitted weekly period freezes the current Monday-anchored window: " + draft.body());
        assertTrue(draft.body().contains("\"periodEnd\":\"" + weekStart.plusDays(7).atStartOfDay() + "\""),
                "the frozen upper bound is next Monday: " + draft.body());
    }

    @Test
    void reportCenterGenerateMonthlyWithoutPeriodFreezesNaturalMonth() {
        enqueueTicket("cf-rc-4");
        java.time.YearMonth month = java.time.YearMonth.now();

        harness.gateway().invoke("report.center_generate",
                Map.of("report_type", 2, "scope_type", 2),
                McpCaller.unrestricted(OPERATOR));

        StubCoreHttpServer.RecordedCall draft = harness.core().call(0);
        assertTrue(draft.body().contains("\"periodStart\":\"" + month.atDay(1).atStartOfDay() + "\""),
                "omitted monthly period freezes the first day of the current month: " + draft.body());
        assertTrue(draft.body().contains("\"periodEnd\":\"" + month.plusMonths(1).atDay(1).atStartOfDay() + "\""),
                "the frozen upper bound is the first day of next month: " + draft.body());
    }

    @Test
    void reportCenterGenerateExplicitPeriodPassesThroughUnchanged() {
        harness.core().enqueue(StubCoreHttpServer.ok("null")); // member gate passes
        enqueueTicket("cf-rc-5");

        harness.gateway().invoke("report.center_generate", Map.of(
                "report_type", 1, "scope_type", 1, "scope_id", 12L,
                "period_start", "2025-01-06T00:00", "period_end", "2025-01-13T00:00"),
                McpCaller.unrestricted(OPERATOR));

        StubCoreHttpServer.RecordedCall draft = harness.core().call(1);
        assertTrue(draft.body().contains("\"periodStart\":\"2025-01-06T00:00\""), draft.body());
        assertTrue(draft.body().contains("\"periodEnd\":\"2025-01-13T00:00\""), draft.body());
        String currentWeek = java.time.LocalDate.now().with(java.time.DayOfWeek.MONDAY).toString();
        assertTrue(!draft.body().contains(currentWeek),
                "an explicit period must never be overridden by the derived window: " + draft.body());
    }

    @Test
    void reportCenterGeneratePartialPeriodRefusesWithoutDraftHop() {
        // One-sided period would freeze a draft the landing can only reject: the door
        // refuses at issuance instead of issuing a grant that is doomed to burn.
        ServiceException refusal = assertThrows(ServiceException.class,
                () -> harness.gateway().invoke("report.center_generate", Map.of(
                        "report_type", 1, "scope_type", 2, "period_start", "2025-01-06T00:00"),
                        McpCaller.unrestricted(OPERATOR)));
        assertEquals("mcp.gateway.arg.required", refusal.getMessageKey());
        assertEquals(0, harness.core().callCount(), "one-sided period never issues a draft");
    }

    @Test
    void reportExportCarriesProjectAnchorAndMaskFlag() {
        harness.core().enqueue(StubCoreHttpServer.ok("null")); // member gate passes
        enqueueTicket("cf-rx-1");

        harness.gateway().invoke("report.export",
                Map.of("project_id", 13L, "report_type", "weekly", "masked", true),
                McpCaller.unrestricted(OPERATOR));

        assertEquals(2, harness.core().callCount());
        StubCoreHttpServer.RecordedCall draft = harness.core().call(1);
        assertEquals(DRAFT_PATH, draft.path());
        assertTrue(draft.body().contains("\"domain\":\"report.export\""), draft.body());
        assertTrue(draft.body().contains("\"projectId\":13"), draft.body());
        assertTrue(draft.body().contains("\"exportReportType\":\"weekly\""), draft.body());
        assertTrue(draft.body().contains("\"masked\":true"), draft.body());
    }

    // ===== V878 family: api-testing / performance write drafts =====

    private void enqueueCollection(long collectionId, long projectId) {
        harness.core().enqueue(StubCoreHttpServer.ok(
                "{\"id\":" + collectionId + ",\"projectId\":" + projectId + "}"));
    }

    @Test
    void apiRequestSaveResolvesCollectionProjectThenIssuesDraft() {
        enqueueCollection(500, 11);
        harness.core().enqueue(StubCoreHttpServer.ok("null")); // member gate passes
        enqueueTicket("cf-api-1");

        String result = harness.gateway().invoke("api.request_save", Map.of(
                "collectionId", 500L, "name", "Login", "method", "POST",
                "urlPath", "/login", "bodyText", "{}"), McpCaller.unrestricted(OPERATOR));

        assertEquals(3, harness.core().callCount(), "collection read + gate + one draft hop");
        assertEquals("GET", harness.core().call(0).method());
        assertEquals("/internal/apitest/collections/500", harness.core().call(0).path());
        StubCoreHttpServer.RecordedCall draft = harness.core().call(2);
        assertEquals(DRAFT_PATH, draft.path());
        assertTrue(draft.body().contains("\"domain\":\"api.request_save\""), draft.body());
        assertTrue(draft.body().contains("\"projectId\":11"), draft.body());
        assertTrue(draft.body().contains("\"subjectName\":\"Login\""), draft.body());
        assertTrue(draft.body().contains("\"urlPath\":\"/login\""), draft.body());
        assertTrue(result.contains("\"confirm_ref\":\"cf-api-1\""), result);
    }

    @Test
    void apiFamilyForeignCollectionAnchorRefusesBeforeAnyDraftHop() {
        enqueueCollection(500, 11);
        harness.core().enqueue(StubCoreHttpServer.fail("40301", "not a project member"));
        assertThrows(ServiceException.class, () -> harness.gateway().invoke(
                "api.runset_closure_run", Map.of("collectionId", 500L),
                McpCaller.unrestricted(OPERATOR)));
        assertEquals(2, harness.core().callCount(),
                "refusal costs collection read + gate, zero draft issued");
    }

    @Test
    void apiRunNowWalksRequestToCollectionProject() {
        harness.core().enqueue(StubCoreHttpServer.ok("{\"id\":700,\"collectionId\":500}"));
        enqueueCollection(500, 11);
        harness.core().enqueue(StubCoreHttpServer.ok("null"));
        enqueueTicket("cf-api-2");

        harness.gateway().invoke("api.run_now", Map.of("requestId", 700L, "envId", 9L),
                McpCaller.unrestricted(OPERATOR));

        assertEquals("/internal/apitest/requests/700", harness.core().call(0).path());
        assertEquals("/internal/apitest/collections/500", harness.core().call(1).path());
        StubCoreHttpServer.RecordedCall draft = harness.core().call(3);
        assertTrue(draft.body().contains("\"domain\":\"api.run_now\""), draft.body());
        assertTrue(draft.body().contains("\"requestId\":700"), draft.body());
        assertTrue(draft.body().contains("\"envId\":9"), draft.body());
    }

    @Test
    void apiRunRejudgeWalksRunThroughRequestToProject() {
        harness.core().enqueue(StubCoreHttpServer.ok("{\"id\":800,\"requestId\":700}"));
        harness.core().enqueue(StubCoreHttpServer.ok("{\"id\":700,\"collectionId\":500}"));
        enqueueCollection(500, 11);
        harness.core().enqueue(StubCoreHttpServer.ok("null"));
        enqueueTicket("cf-api-3");

        harness.gateway().invoke("api.run_rejudge", Map.of("id", 800L,
                "assertionsJson", "[]"), McpCaller.unrestricted(OPERATOR));

        assertEquals(5, harness.core().callCount(),
                "run + request + collection reads, gate, then one draft hop");
        StubCoreHttpServer.RecordedCall draft = harness.core().call(4);
        assertTrue(draft.body().contains("\"domain\":\"api.run_rejudge\""), draft.body());
        assertTrue(draft.body().contains("\"runId\":800"), draft.body());
        assertTrue(draft.body().contains("\"assertionsJson\":\"[]\""), draft.body());
    }

    @Test
    void apiRunsetClosureRunCarriesOptionalKnobsAsSubjectFields() {
        enqueueCollection(500, 11);
        harness.core().enqueue(StubCoreHttpServer.ok("null"));
        enqueueTicket("cf-api-4");

        harness.gateway().invoke("api.runset_closure_run", Map.of(
                "collectionId", 500L, "name", "closure-run", "envId", 9L,
                "interruptionMode", "CONTINUE_AND_SUMMARY", "requestId", 700L),
                McpCaller.unrestricted(OPERATOR));

        StubCoreHttpServer.RecordedCall draft = harness.core().call(2);
        assertTrue(draft.body().contains("\"domain\":\"api.runset_closure_run\""), draft.body());
        assertTrue(draft.body().contains("\"subjectName\":\"closure-run\""), draft.body());
        assertTrue(draft.body().contains("\"interruptionMode\":\"CONTINUE_AND_SUMMARY\""),
                draft.body());
    }

    @Test
    void perfScenarioSaveIssuesDraftWithProjectFromArgs() {
        harness.core().enqueue(StubCoreHttpServer.ok("null"));
        enqueueTicket("cf-pf-1");

        harness.gateway().invoke("perf.scenario_save", Map.of(
                "projectId", 12L, "name", "peak", "pressureModel", "CONSTANT_RPS",
                "pressureConfig", Map.of("rps", 50),
                "steps", List.of(Map.of("method", "GET", "urlPath", "/health"))),
                McpCaller.unrestricted(OPERATOR));

        assertEquals("/internal/projects/access-check", harness.core().call(0).path());
        StubCoreHttpServer.RecordedCall draft = harness.core().call(1);
        assertTrue(draft.body().contains("\"domain\":\"perf.scenario_save\""), draft.body());
        assertTrue(draft.body().contains("\"projectId\":12"), draft.body());
        assertTrue(draft.body().contains("\"subjectName\":\"peak\""), draft.body());
        assertTrue(draft.body().contains("\"pressureConfig\""), draft.body());
    }

    @Test
    void perfRunStartIssuesDraftWithScenarioAnchorAndEnvOverride() {
        harness.core().enqueue(StubCoreHttpServer.ok("null"));
        enqueueTicket("cf-pf-2");

        harness.gateway().invoke("perf.run_start",
                Map.of("id", 900L, "projectId", 12L, "envId", 7L),
                McpCaller.unrestricted(OPERATOR));

        StubCoreHttpServer.RecordedCall draft = harness.core().call(1);
        assertTrue(draft.body().contains("\"domain\":\"perf.run_start\""), draft.body());
        assertTrue(draft.body().contains("\"scenarioId\":900"), draft.body());
        assertTrue(draft.body().contains("\"envId\":7"), draft.body());
    }
}
