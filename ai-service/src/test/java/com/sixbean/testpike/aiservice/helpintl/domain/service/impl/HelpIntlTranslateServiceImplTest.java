package com.sixbean.testpike.aiservice.helpintl.domain.service.impl;

import com.sixbean.testpike.aiservice.gen.infrastructure.remote.CoreGateway;
import com.sixbean.testpike.aiservice.helpintl.api.dto.HelpIntlChapter;
import com.sixbean.testpike.aiservice.helpintl.api.dto.HelpIntlTranslateRequest;
import com.sixbean.testpike.aiservice.helpintl.api.dto.HelpIntlTranslateResponse;
import com.sixbean.testpike.aiservice.helpintl.domain.service.HelpIntlTranslateService;
import com.sixbean.testpike.aiservice.llm.api.dto.ChatCompletionRequest;
import com.sixbean.testpike.aiservice.llm.domain.LlmChatResult;
import com.sixbean.testpike.aiservice.llm.domain.component.AiCallLogWriter;
import com.sixbean.testpike.aiservice.llm.domain.component.LlmChatHandle;
import com.sixbean.testpike.aiservice.llm.domain.component.LlmEndpointConfig;
import com.sixbean.testpike.aiservice.llm.domain.component.LlmFallbackChain;
import com.sixbean.testpike.aiservice.llm.domain.component.ProjectLlmRouter;
import com.sixbean.testpike.common.exception.BizErrorCode;
import com.sixbean.testpike.common.exception.ServiceException;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * L2 face of the help language completion endpoint: switch posture, request
 * validation, the strict JSON answer contract and the cost ledger write. The
 * provider hop stays behind the mocked fallback chain (L2 isolation scope);
 * the real request chain is verified by the L3 probe round.
 */
@SpringBootTest
class HelpIntlTranslateServiceImplTest {

    @Autowired
    private HelpIntlTranslateService helpIntlTranslateService;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @MockitoBean
    private CoreGateway coreGateway;

    @MockitoBean
    private LlmFallbackChain llmFallbackChain;

    @MockitoBean
    private ProjectLlmRouter projectLlmRouter;

    @MockitoBean
    private AiCallLogWriter aiCallLogWriter;

    private void switchOn() {
        when(coreGateway.getSysConfig(HelpIntlTranslateServiceImpl.KEY_SWITCH)).thenReturn("1");
        when(projectLlmRouter.route(anyLong())).thenReturn(new LlmEndpointConfig(
                "test-provider", "helptest", "k", "http://x", "config"));
    }

    private void stubAnswer(String content) {
        when(llmFallbackChain.chatHandle(any(ChatCompletionRequest.class), anyLong(), any()))
                .thenReturn(new LlmChatHandle(new LlmChatResult(content, "test-provider",
                        "helptest", 900, 500, 1200L),
                        new LlmEndpointConfig("test-provider", "helptest", "k", "http://x", "config")));
    }

    private HelpIntlTranslateRequest request(String targetLang, List<HelpIntlChapter> chapters) {
        return new HelpIntlTranslateRequest("docs-sets", targetLang, chapters, false, null);
    }

    private HelpIntlTranslateRequest authoringRequest(String targetLang, String material) {
        return new HelpIntlTranslateRequest("docs-sets", targetLang, List.of(), true, material);
    }

    private List<HelpIntlChapter> sourceChapters() {
        return List.of(
                new HelpIntlChapter(1, "What this domain does", "Create and organize document sets."),
                new HelpIntlChapter(2, "Overall workflow", "Upload, extract, review, confirm."));
    }

    @Test
    void factorySeedSwitchRowIsOnInSlotDatabase() {
        List<String> values = jdbcTemplate.query(
                "SELECT config_value FROM tp_sys_config WHERE config_key = ?",
                (rs, n) -> rs.getString(1), HelpIntlTranslateServiceImpl.KEY_SWITCH);
        assertFalse(values.isEmpty(),
                "migration V740 seed row missing: the AI switch must ship on from first install");
        assertEquals("1", values.get(0));
    }

    @Test
    void switchClosedRefusesWithKeyGuidanceAndZeroModelCalls() {
        when(coreGateway.getSysConfig(HelpIntlTranslateServiceImpl.KEY_SWITCH)).thenReturn("0");

        ServiceException ex = assertThrows(ServiceException.class,
                () -> helpIntlTranslateService.translate(request("en", sourceChapters())));
        assertTrue(ex.getMessage().contains(HelpIntlTranslateServiceImpl.KEY_SWITCH),
                "the refusal must name the key literal: " + ex.getMessage());
        verify(llmFallbackChain, never()).chatHandle(any(), anyLong(), any());
    }

    @Test
    void happyPathTranslatesEveryChapterAndWritesCostLedger() {
        switchOn();
        stubAnswer("""
                {"chapters":[
                  {"sortNo":1,"title":"What this domain does","bodyMd":"Create and organize document sets."},
                  {"sortNo":2,"title":"Overall workflow","bodyMd":"Upload, extract, review, confirm."}
                ]}""");

        HelpIntlTranslateResponse response =
                helpIntlTranslateService.translate(request("EN", sourceChapters()));

        assertEquals("en", response.targetLang());
        assertEquals("docs-sets", response.domainCode());
        assertEquals(2, response.chapters().size());
        assertEquals(List.of(1, 2), response.chapters().stream().map(HelpIntlChapter::sortNo).toList());
        assertNotNull(response.model());
        verify(aiCallLogWriter).insert(eq(HelpIntlTranslateServiceImpl.SYSTEM_PROJECT_ID),
                eq("test-provider"), eq("helptest"),
                eq(HelpIntlTranslateServiceImpl.FUNCTION_NAME), anyInt(), anyInt(), anyLong());
    }

    @Test
    void unparseableAnswerIsRefusedAsFormatError() {
        switchOn();
        stubAnswer("sorry, I cannot answer in JSON today");

        ServiceException ex = assertThrows(ServiceException.class,
                () -> helpIntlTranslateService.translate(request("en", sourceChapters())));
        assertEquals(BizErrorCode.AI_FORMAT_ERROR, ex.getCode().intValue());
    }

    @Test
    void droppedChapterCoverageIsRefusedAsFormatError() {
        switchOn();
        stubAnswer("""
                {"chapters":[{"sortNo":1,"title":"Only one","bodyMd":"The second chapter vanished."}]}""");

        ServiceException ex = assertThrows(ServiceException.class,
                () -> helpIntlTranslateService.translate(request("en", sourceChapters())));
        assertEquals(BizErrorCode.AI_FORMAT_ERROR, ex.getCode().intValue());
        assertTrue(ex.getMessage().contains("chapter set"), ex.getMessage());
    }

    @Test
    void sourceLanguageTargetIsRefusedBeforeAnyModelCall() {
        switchOn();

        ServiceException ex = assertThrows(ServiceException.class,
                () -> helpIntlTranslateService.translate(request("zh", sourceChapters())));
        assertEquals(BizErrorCode.VALIDATION_ERROR, ex.getCode().intValue());
        verify(llmFallbackChain, never()).chatHandle(any(), anyLong(), any());
    }

    @Test
    void emptyChapterBatchIsRefusedBeforeAnyModelCall() {
        switchOn();

        ServiceException ex = assertThrows(ServiceException.class,
                () -> helpIntlTranslateService.translate(request("en", List.of())));
        assertEquals(BizErrorCode.VALIDATION_ERROR, ex.getCode().intValue());
        assertTrue(ex.getMessage().contains("chapters"), ex.getMessage());
    }

    // ---- authoring mode (whole-chapter generation for a domain missing every language) ----

    private static final String AUTHORED_ANSWER =
            "{\"chapters\":[{\"sortNo\":1,\"title\":\"文档集能做什么\",\"bodyMd\":\"把需求文档归集成集，统一提取与生成。\"},{\"sortNo\":2,\"title\":\"总体流程\",\"bodyMd\":\"上传、提取、评审、确认。\"}]}"; // no-cjk-keep: authored chinese chapters are the business-content fixture subject

    @Test
    void authoringModeWritesWholeChaptersWithoutSourceChapters() {
        switchOn();
        stubAnswer(AUTHORED_ANSWER);

        HelpIntlTranslateResponse response =
                helpIntlTranslateService.translate(authoringRequest("zh", "on-screen label digest"));

        assertEquals("zh", response.targetLang());
        assertEquals(2, response.chapters().size());
        assertEquals(List.of(1, 2), response.chapters().stream().map(HelpIntlChapter::sortNo).toList());
        verify(aiCallLogWriter).insert(eq(HelpIntlTranslateServiceImpl.SYSTEM_PROJECT_ID),
                eq("test-provider"), eq("helptest"),
                eq(HelpIntlTranslateServiceImpl.FUNCTION_NAME), anyInt(), anyInt(), anyLong());
    }

    @Test
    void authoringModeWithSourceChaptersIsRefusedBeforeAnyModelCall() {
        switchOn();

        ServiceException ex = assertThrows(ServiceException.class,
                () -> helpIntlTranslateService.translate(new HelpIntlTranslateRequest(
                        "docs-sets", "zh", sourceChapters(), true, null)));
        assertEquals(BizErrorCode.VALIDATION_ERROR, ex.getCode().intValue());
        verify(llmFallbackChain, never()).chatHandle(any(), anyLong(), any());
    }

    @Test
    void authoringModeEmptyModelAnswerIsFormatError() {
        switchOn();
        stubAnswer("{\"chapters\":[]}");

        ServiceException ex = assertThrows(ServiceException.class,
                () -> helpIntlTranslateService.translate(authoringRequest("zh", null)));
        assertEquals(BizErrorCode.AI_FORMAT_ERROR, ex.getCode().intValue());
    }
}
