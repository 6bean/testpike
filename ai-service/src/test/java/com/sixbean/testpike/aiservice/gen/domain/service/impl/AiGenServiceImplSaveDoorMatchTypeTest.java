package com.sixbean.testpike.aiservice.gen.domain.service.impl;

import com.sixbean.testpike.aiservice.gen.api.dto.GeneratedCase;
import com.sixbean.testpike.aiservice.gen.infrastructure.remote.CoreGateway;
import com.sixbean.testpike.aiservice.llm.domain.component.LlmFallbackChain;
import com.sixbean.testpike.aiservice.llm.domain.component.ProjectLlmRouter;
import com.sixbean.testpike.aiservice.support.GenTestFixtures;
import com.sixbean.testpike.aiservice.taskstream.domain.component.TaskProcessEventStore;
import com.sixbean.testpike.common.exception.ServiceException;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Save-door match-type canonicalization: a contract-legal synonym (equals) is
 * folded onto the canonical value BEFORE the core write gate sees the draft,
 * so it neither burns a repair round nor lands as an unfixable SERVICE_ERROR;
 * a value with no equivalent is submitted unchanged so the validator keeps its
 * original verdict and wording (the enum judgement itself is never relaxed).
 */
class AiGenServiceImplSaveDoorMatchTypeTest {

    private static final long TASK_ID = 690003L;
    private static final long PROJECT_ID = 201054L;
    private static final long OPERATOR_ID = 7L;
    private static final long CASE_ID = 99001L;

    private final CoreGateway coreGateway = mock(CoreGateway.class);
    private final TaskProcessEventStore store = mock(TaskProcessEventStore.class);
    private final AiGenServiceImpl service = GenWiringHarness.assembleWithLedger(
            coreGateway, mock(LlmFallbackChain.class), mock(ProjectLlmRouter.class), store);

    private static Stage2Scope scope() {
        return new Stage2Scope(GenTestFixtures.message(TASK_ID, PROJECT_ID, OPERATOR_ID,
                        2, null, CASE_ID, "夹具需求"), // no-cjk-keep: zh business-content fixture
                null, null, null, null, "", "", null, null, "", "", "", "", "", "",
                List.of(), new boolean[1], "", "");
    }

    private static GeneratedCase view() {
        return new GeneratedCase("标题", "前置条件", "预期结果", List.of(), 1, 3, "web"); // no-cjk-keep: zh business-content fixture
    }

    @Test
    void synonymDraft_reachesWriteGateCanonicalized() {
        when(coreGateway.getSysConfig("ai.repair.rounds")).thenReturn("3");
        String draft = "{\"version\":\"v2\",\"setup\":[],\"steps\":[{\"action\":\"expect\","
                + "\"target\":{\"text\":\"登录成功\"},\"matchType\":\"equals\"," // no-cjk-keep: zh business-content fixture
                + "\"description\":\"断言登录成功\"}]}"; // no-cjk-keep: zh business-content fixture

        String saved = service.saveWithValidationRepairRounds(scope(), view(), CASE_ID, draft);

        ArgumentCaptor<String> payload = ArgumentCaptor.forClass(String.class);
        verify(coreGateway).saveScript(eq(CASE_ID), eq("v2"), payload.capture(), eq(1),
                eq(OPERATOR_ID));
        assertTrue(payload.getValue().contains("\"matchType\":\"exact\""), payload.getValue());
        assertTrue(saved.contains("\"matchType\":\"exact\""), saved);
        ArgumentCaptor<String> note = ArgumentCaptor.forClass(String.class);
        verify(store, atLeastOnce()).record(anyString(), anyString(), anyString(), eq("step"),
                note.capture(), any());
        assertTrue(note.getAllValues().stream().anyMatch(s -> s.contains("同义归一")), // no-cjk-keep: product ledger anchor literal
                String.valueOf(note.getAllValues()));
    }

    @Test
    void unknownMatchType_submittedUnchanged_andOriginalVerdictRethrown() {
        when(coreGateway.getSysConfig("ai.repair.rounds")).thenReturn("0");
        doThrow(new ServiceException(
                "matchType 仅支持 contains / exact / range / regex，当前值「fuzzy」", 40001)) // no-cjk-keep: rejection copy mirrored from ExpectMatchValidator
                .when(coreGateway).saveScript(anyLong(), anyString(), anyString(), anyInt(),
                        anyLong());
        String draft = "{\"version\":\"v2\",\"setup\":[],\"steps\":[{\"action\":\"expect\","
                + "\"target\":{\"text\":\"结果\"},\"matchType\":\"fuzzy\"," // no-cjk-keep: zh business-content fixture
                + "\"description\":\"断言结果\"}]}"; // no-cjk-keep: zh business-content fixture

        ServiceException rejected = assertThrows(ServiceException.class,
                () -> service.saveWithValidationRepairRounds(scope(), view(), CASE_ID, draft));

        assertTrue(rejected.getMessage().contains("fuzzy"), rejected.getMessage());
        ArgumentCaptor<String> payload = ArgumentCaptor.forClass(String.class);
        verify(coreGateway).saveScript(eq(CASE_ID), eq("v2"), payload.capture(), eq(1),
                eq(OPERATOR_ID));
        assertTrue(payload.getValue().contains("\"matchType\":\"fuzzy\""),
                "no equivalent: the draft reaches the gate byte-kept for the validator verdict");
    }
}
