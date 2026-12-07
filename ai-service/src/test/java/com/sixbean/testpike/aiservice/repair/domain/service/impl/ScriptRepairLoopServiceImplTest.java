package com.sixbean.testpike.aiservice.repair.domain.service.impl;

import com.sixbean.testpike.aiservice.gen.infrastructure.remote.CoreGateway;
import com.sixbean.testpike.aiservice.llm.api.dto.LlmAuditRequest;
import com.sixbean.testpike.aiservice.llm.domain.LlmChatResult;
import com.sixbean.testpike.aiservice.llm.domain.component.LlmChatHandle;
import com.sixbean.testpike.aiservice.llm.domain.component.LlmEndpointConfig;
import com.sixbean.testpike.aiservice.llm.domain.component.LlmFallbackChain;
import com.sixbean.testpike.aiservice.repair.domain.service.ScriptRepairLoopService;
import com.sixbean.testpike.aiservice.repair.infrastructure.remote.RepairTaskView;
import com.sixbean.testpike.common.mq.ExecFailedEventMessage;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;


@SpringBootTest
class ScriptRepairLoopServiceImplTest {

    
    private static final long PROJECT_BASE = 990_000_000L;

    private static final String VALID_ACTION_JSON = """
            {"version":"v2","caseId":"TC-RPR-001","endType":"web",
             "setup":[{"action":"goto","target":{"url":"http://localhost:8899/login"}}],
             "steps":[{"action":"click","target":{"css":"#login-btn","chain":["css"]}},
                      {"action":"expect","target":{"text":"登录成功"}}],
             "env":{"ENV":"rtl-test"}}
            """;

    @Autowired
    private ScriptRepairLoopService repairLoopService;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @MockitoBean
    private CoreGateway coreGateway;

    @MockitoBean
    private LlmFallbackChain llmFallbackChain;

    @MockitoBean
    private com.sixbean.testpike.aiservice.llm.domain.component.ProjectLlmRouter projectLlmRouter;

    @BeforeEach
    void zeroWaitSeams() {
        // Pin the zh track so the ledger wording does not drift with the host
        // locale (same shape as the prompt-contract suites).
        org.springframework.context.i18n.LocaleContextHolder.setLocale(java.util.Locale.SIMPLIFIED_CHINESE);
        ((ScriptRepairLoopServiceImpl) repairLoopService).configureWaitsForTest(1, 0L, 1, 0L);
    }

    @AfterEach
    void cleanup() {
        org.springframework.context.i18n.LocaleContextHolder.resetLocaleContext();
        jdbcTemplate.update("DELETE FROM tp_ai_call_log WHERE project_id >= ? AND project_id < ?",
                PROJECT_BASE, PROJECT_BASE + 1000L);
        jdbcTemplate.update("DELETE FROM tp_ai_task_event WHERE job_kind = 'steps-repair'"
                        + " AND job_ref IN (?, ?, ?, ?, ?)",
                String.valueOf(950_011L * 10), String.valueOf(950_012L * 10),
                String.valueOf(950_013L * 10), String.valueOf(950_014L * 10),
                String.valueOf(950_015L * 10));
    }

    private ExecFailedEventMessage message(long projectId, long taskId) {
        return new ExecFailedEventMessage("EXEC_TASK_FAILED", taskId * 10, projectId, null,
                null, null, null, null, null, 1_700_000_000_000L, null,
                taskId, 2, "元素未找到：#submit-btn", null);
    }

    private ExecFailedEventMessage resumeMessage(long projectId, long taskId, long round) {
        return new ExecFailedEventMessage("EXEC_TASK_FAILED", taskId * 10, projectId, null,
                "repair-answer:" + round, null, null, null, null, 1_700_000_000_000L, null,
                taskId, 2, "element not found: #submit-btn", null);
    }

    private void seedFrame(long caseId, String runToken, String level, String summary, String detail) {
        jdbcTemplate.update("INSERT INTO tp_ai_task_event"
                        + " (job_kind, job_ref, run_token, level, summary, detail)"
                        + " VALUES ('steps-repair', ?, ?, ?, ?, ?)",
                String.valueOf(caseId), runToken, level, summary, detail);
    }

    @Test
    void answeredResume_runsOneAuthorizedRoundWithTheAnswerDirective() {
        long projectId = PROJECT_BASE + 14;
        long taskId = 950_014L;
        long caseId = taskId * 10;
        long trialTaskId = 960_014L;
        enableGate(projectId);
        seedFrame(caseId, "repair:" + taskId + ":1", "ask", "fix again?",
                "{\"kind\":\"clarify-ask\",\"question\":\"fix again?\",\"options\":[\"A\",\"B\"],\"stepSeq\":3}");
        seedFrame(caseId, "repair:" + taskId + ":2", "step", "Repair one more round",
                "{\"kind\":\"clarify-answer\",\"answer\":\"Repair one more round\"}");
        when(coreGateway.getRepairTaskView(taskId))
                .thenReturn(taskView(projectId, caseId, 4, 2, "element not found: #submit-btn"));
        when(coreGateway.repairRounds(caseId)).thenReturn(3L);
        when(llmFallbackChain.chatHandle(any(), eq(projectId), eq(null)))
                .thenReturn(handle(VALID_ACTION_JSON));
        when(coreGateway.createRepairTrialTask(eq(taskId), eq("v2"), anyString()))
                .thenReturn(trialTaskId);
        when(coreGateway.getRepairTaskView(trialTaskId))
                .thenReturn(taskView(projectId, caseId, 3, null, null));

        repairLoopService.repair(resumeMessage(projectId, taskId, 2));

        ArgumentCaptor<com.sixbean.testpike.aiservice.llm.api.dto.ChatCompletionRequest> captor =
                ArgumentCaptor.forClass(
                        com.sixbean.testpike.aiservice.llm.api.dto.ChatCompletionRequest.class);
        verify(llmFallbackChain).chatHandle(captor.capture(), eq(projectId), eq(null));
        assertTrue(captor.getValue().messages().toString().contains("Repair one more round"),
                "resumed proposal prompt carries the operator's answer");
        verify(coreGateway).saveRepairedScript(eq(caseId), eq("v2"), anyString());
        verify(coreGateway).recordScriptRepair(eq(projectId), eq(caseId), eq(taskId), eq(trialTaskId),
                anyString(), eq(1), eq(null));
    }

    @Test
    void resumeWithoutAReadableAnswer_exitsInPlace() {
        long projectId = PROJECT_BASE + 15;
        long taskId = 950_015L;
        long caseId = taskId * 10;
        enableGate(projectId);
        when(coreGateway.getRepairTaskView(taskId))
                .thenReturn(taskView(projectId, caseId, 4, 2, "element not found: #submit-btn"));
        when(coreGateway.repairRounds(caseId)).thenReturn(3L);

        repairLoopService.repair(resumeMessage(projectId, taskId, 2));

        verify(llmFallbackChain, never()).chatHandle(any(), anyLong(), any());
        verify(coreGateway, never()).recordScriptRepair(anyLong(), anyLong(), any(), any(),
                any(), anyInt(), any());
    }

    private RepairTaskView taskView(long projectId, long caseId, int status, Integer aiClass,
                                    String errorDetail) {
        return new RepairTaskView(projectId, caseId, status, "v2", VALID_ACTION_JSON,
                aiClass, errorDetail);
    }

    private void enableGate(long projectId) {
        when(coreGateway.getSysConfig("ai.repair.enabled")).thenReturn("1");
        when(coreGateway.getSysConfig("ai.repair.rounds")).thenReturn("3");
        when(projectLlmRouter.route(anyLong())).thenReturn(new com.sixbean.testpike.aiservice.llm
                .domain.component.LlmEndpointConfig("test-provider", "glm-repair-test", "k",
                "http://x", com.sixbean.testpike.aiservice.llm.domain.component
                        .LlmEndpointConfig.SOURCE_DEFAULT));
    }

    private LlmChatHandle handle(String content) {
        return new LlmChatHandle(new LlmChatResult(content, "test-provider", "glm-repair-test",
                200, 60, 900L),
                new LlmEndpointConfig("test-provider", "glm-repair-test", "k", "http://x", "config"));
    }

    
    @Test
    void 开关关_零落行零外呼且关态留痕() {
        long projectId = PROJECT_BASE + 1;
        when(coreGateway.getSysConfig("ai.repair.enabled")).thenReturn("0");

        repairLoopService.repair(message(projectId, 950_001L));

        verifyNoInteractions(llmFallbackChain);
        verify(coreGateway, never()).recordScriptRepair(anyLong(), anyLong(), any(), any(),
                any(), anyInt(), any());
        ArgumentCaptor<LlmAuditRequest> captor = ArgumentCaptor.forClass(LlmAuditRequest.class);
        verify(coreGateway).writeAudit(captor.capture());
        assertEquals("REPAIR_GATE_SKIP", captor.getValue().action(),
                "关态留痕动作名（CLASSIFY_GATE_SKIP 同基径）");
        assertEquals(projectId, captor.getValue().projectId());
    }

    
    @Test
    void 归因未完成_落行3不进环() {
        long projectId = PROJECT_BASE + 2;
        long taskId = 950_002L;
        enableGate(projectId);
        when(coreGateway.getRepairTaskView(taskId))
                .thenReturn(taskView(projectId, taskId * 10, 4, null, "元素未找到：#submit-btn"));

        repairLoopService.repair(message(projectId, taskId));

        verify(coreGateway).recordScriptRepair(eq(projectId), eq(taskId * 10), eq(taskId), eq(null),
                eq(null), eq(3), contains("归因未完成"));
        verifyNoInteractions(llmFallbackChain);
    }

    
    @Test
    void 产品缺陷类_落行3不进环() {
        long projectId = PROJECT_BASE + 3;
        long taskId = 950_003L;
        enableGate(projectId);
        when(coreGateway.getRepairTaskView(taskId))
                .thenReturn(taskView(projectId, taskId * 10, 4, 1, "接口 500"));

        repairLoopService.repair(message(projectId, taskId));

        verify(coreGateway).recordScriptRepair(eq(projectId), eq(taskId * 10), eq(taskId), eq(null),
                eq(null), eq(3), contains("产品缺陷"));
        verifyNoInteractions(llmFallbackChain);
    }

    
    @Test
    void 轮次达上限_落行3转人工() {
        long projectId = PROJECT_BASE + 4;
        long taskId = 950_004L;
        long caseId = taskId * 10;
        enableGate(projectId);
        when(coreGateway.getRepairTaskView(taskId))
                .thenReturn(taskView(projectId, caseId, 4, 2, "元素未找到：#submit-btn"));
        when(coreGateway.repairRounds(caseId)).thenReturn(3L);

        repairLoopService.repair(message(projectId, taskId));

        verify(coreGateway).recordScriptRepair(eq(projectId), eq(caseId), eq(taskId), eq(null),
                eq(null), eq(3), contains("轮次达上限"));
        verifyNoInteractions(llmFallbackChain);
    }

    
    @Test
    void 提案非法_落行3零试运行() {
        long projectId = PROJECT_BASE + 5;
        long taskId = 950_005L;
        long caseId = taskId * 10;
        enableGate(projectId);
        when(coreGateway.getRepairTaskView(taskId))
                .thenReturn(taskView(projectId, caseId, 4, 2, "元素未找到：#submit-btn"));
        when(coreGateway.repairRounds(caseId)).thenReturn(0L);
        when(llmFallbackChain.chatHandle(any(), eq(projectId), eq(null)))
                .thenReturn(handle("这显然不是一段动作 JSON"));

        repairLoopService.repair(message(projectId, taskId));

        verify(coreGateway).recordScriptRepair(eq(projectId), eq(caseId), eq(taskId), eq(null),
                eq(null), eq(3), contains("提案非法"));
        verify(coreGateway, never()).createRepairTrialTask(anyLong(), any(), any());
        assertEquals(1, callLogCount(projectId), "LLM 已调用=留痕必须落一行");
    }

    
    @Test
    void 修复通过_落版行1且通知测试负责人() {
        long projectId = PROJECT_BASE + 6;
        long taskId = 950_006L;
        long caseId = taskId * 10;
        long trialTaskId = 960_006L;
        enableGate(projectId);
        when(coreGateway.getRepairTaskView(taskId))
                .thenReturn(taskView(projectId, caseId, 4, 2, "元素未找到：#submit-btn"));
        when(coreGateway.repairRounds(caseId)).thenReturn(1L);
        when(llmFallbackChain.chatHandle(any(), eq(projectId), eq(null)))
                .thenReturn(handle(VALID_ACTION_JSON));
        when(coreGateway.createRepairTrialTask(eq(taskId), eq("v2"), anyString()))
                .thenReturn(trialTaskId);
        when(coreGateway.getRepairTaskView(trialTaskId))
                .thenReturn(taskView(projectId, caseId, 3, null, null));
        when(coreGateway.getProject(projectId))
                .thenReturn(new CoreGateway.ProjectBrief(projectId, "rpr", "zh-CN", 0, 0, 777L));

        repairLoopService.repair(message(projectId, taskId));

        verify(coreGateway).saveRepairedScript(eq(caseId), eq("v2"), anyString());
        verify(coreGateway).recordScriptRepair(eq(projectId), eq(caseId), eq(taskId), eq(trialTaskId),
                anyString(), eq(1), eq(null));
        verify(coreGateway).createNotification(eq(777L), eq(projectId), eq("AI_REPAIRED"),
                anyString(), anyString(), eq("ai-repaired:" + trialTaskId));
        assertEquals(1, callLogCount(projectId), "提案 LLM 调用留痕真库对账");
    }

    
    @Test
    void 试运行未过_落行2原脚本零触碰() {
        long projectId = PROJECT_BASE + 7;
        long taskId = 950_007L;
        long caseId = taskId * 10;
        long trialTaskId = 960_007L;
        enableGate(projectId);
        when(coreGateway.getRepairTaskView(taskId))
                .thenReturn(taskView(projectId, caseId, 4, 2, "元素未找到：#submit-btn"));
        when(coreGateway.repairRounds(caseId)).thenReturn(0L);
        when(llmFallbackChain.chatHandle(any(), eq(projectId), eq(null)))
                .thenReturn(handle(VALID_ACTION_JSON));
        when(coreGateway.createRepairTrialTask(eq(taskId), eq("v2"), anyString()))
                .thenReturn(trialTaskId);
        when(coreGateway.getRepairTaskView(trialTaskId))
                .thenReturn(taskView(projectId, caseId, 4, null, "试运行仍失败"));

        repairLoopService.repair(message(projectId, taskId));

        verify(coreGateway, never()).saveRepairedScript(anyLong(), any(), any());
        verify(coreGateway).recordScriptRepair(eq(projectId), eq(caseId), eq(taskId), eq(trialTaskId),
                anyString(), eq(2), contains("未过"));
    }

    @Test
    void roundsLimitAsksOperatorAndKeepsSkipOutcome() {
        long projectId = PROJECT_BASE + 11;
        long taskId = 950_011L;
        long caseId = taskId * 10;
        enableGate(projectId);
        when(coreGateway.getRepairTaskView(taskId))
                .thenReturn(taskView(projectId, caseId, 4, 2, "element not found: #submit-btn"));
        when(coreGateway.repairRounds(caseId)).thenReturn(3L);

        repairLoopService.repair(message(projectId, taskId));

        verify(coreGateway).recordScriptRepair(eq(projectId), eq(caseId), eq(taskId), eq(null),
                eq(null), eq(3), any());
        assertAskFrame(caseId, "rounds limit exit");
        verifyNoInteractions(llmFallbackChain);
    }

    @Test
    void trialTimeoutAsksOperatorAndKeepsNotPassedOutcome() {
        long projectId = PROJECT_BASE + 12;
        long taskId = 950_012L;
        long caseId = taskId * 10;
        long trialTaskId = 960_012L;
        enableGate(projectId);
        when(coreGateway.getRepairTaskView(taskId))
                .thenReturn(taskView(projectId, caseId, 4, 2, "element not found: #submit-btn"));
        when(coreGateway.repairRounds(caseId)).thenReturn(0L);
        when(llmFallbackChain.chatHandle(any(), eq(projectId), eq(null)))
                .thenReturn(handle(VALID_ACTION_JSON));
        when(coreGateway.createRepairTrialTask(eq(taskId), eq("v2"), anyString()))
                .thenReturn(trialTaskId);
        when(coreGateway.getRepairTaskView(trialTaskId)).thenReturn(null);

        repairLoopService.repair(message(projectId, taskId));

        verify(coreGateway).recordScriptRepair(eq(projectId), eq(caseId), eq(taskId), eq(trialTaskId),
                anyString(), eq(2), any());
        assertAskFrame(caseId, "trial timeout exit");
    }

    @Test
    void saveRejectionAsksOperatorAndKeepsOriginalScript() {
        long projectId = PROJECT_BASE + 13;
        long taskId = 950_013L;
        long caseId = taskId * 10;
        long trialTaskId = 960_013L;
        enableGate(projectId);
        when(coreGateway.getRepairTaskView(taskId))
                .thenReturn(taskView(projectId, caseId, 4, 2, "element not found: #submit-btn"));
        when(coreGateway.repairRounds(caseId)).thenReturn(0L);
        when(llmFallbackChain.chatHandle(any(), eq(projectId), eq(null)))
                .thenReturn(handle(VALID_ACTION_JSON));
        when(coreGateway.createRepairTrialTask(eq(taskId), eq("v2"), anyString()))
                .thenReturn(trialTaskId);
        when(coreGateway.getRepairTaskView(trialTaskId))
                .thenReturn(taskView(projectId, caseId, 3, null, null));
        doThrow(new IllegalStateException("action schema rejected"))
                .when(coreGateway).saveRepairedScript(eq(caseId), eq("v2"), anyString());

        repairLoopService.repair(message(projectId, taskId));

        verify(coreGateway).recordScriptRepair(eq(projectId), eq(caseId), eq(taskId), eq(trialTaskId),
                anyString(), eq(2), any());
        assertAskFrame(caseId, "save rejection exit");
    }

    /** The three former dead ends must land exactly one shared ask frame each. */
    private void assertAskFrame(long caseId, String exit) {
        List<Map<String, Object>> rows = jdbcTemplate.queryForList(
                "SELECT detail FROM tp_ai_task_event WHERE job_kind = 'steps-repair'"
                        + " AND job_ref = ? AND level = 'ask'", String.valueOf(caseId));
        assertEquals(1, rows.size(), exit + ": exactly one ask frame lands");
        String detail = String.valueOf(rows.get(0).get("detail"));
        assertTrue(detail.contains("\"kind\":\"clarify-ask\""),
                exit + ": frame carries the shared ask kind");
        assertTrue(detail.contains("\"question\":\""), exit + ": question present");
        assertTrue(detail.contains("\"options\":[\""), exit + ": options present");
    }

    private String contains(String fragment) {
        return org.mockito.ArgumentMatchers.argThat(value ->
                value != null && value.contains(fragment));
    }

    private int callLogCount(long projectId) {
        Integer count = jdbcTemplate.queryForObject(
                "SELECT count(*) FROM tp_ai_call_log WHERE project_id = ? AND function = '脚本修复'",
                Integer.class, projectId);
        return count == null ? 0 : count;
    }
}
