package com.sixbean.testpike.aiservice.matricesample.domain.service.impl;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.sixbean.testpike.aiservice.aichat.domain.component.ChatBehaviorDirectives;
import com.sixbean.testpike.aiservice.gen.infrastructure.remote.CoreGateway;
import com.sixbean.testpike.aiservice.llm.domain.component.AiCallLogWriter;
import com.sixbean.testpike.aiservice.llm.domain.component.LlmFallbackChain;
import com.sixbean.testpike.aiservice.llm.domain.component.ProjectLlmRouter;
import com.sixbean.testpike.aiservice.matricesample.domain.component.MatrixSamplePromptTemplate;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.context.i18n.LocaleContextHolder;

import java.util.Locale;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;

/**
 * Output-language clause wiring proof for the matrix-sampling leg (
 * C-batch): the sampled advice/summary renders on the fan-out dialog
 * (AppautoMatrixFanoutDialog sampleView.summary), so the assembled system
 * head must carry exactly one clause from the single source
 * {@link ChatBehaviorDirectives#outputLanguageClause} following the UI
 * locale of the request thread (XLocaleResolver binds it per HTTP turn).
 * Assertion stays at the leg entry so a per-file copy of the clause text
 * would fail it (R40 single source).
 */
class MatrixSampleLocaleClauseTest {

    private final CoreGateway coreGateway = mock(CoreGateway.class);
    private final MatrixSampleServiceImpl service = new MatrixSampleServiceImpl(
            coreGateway, mock(LlmFallbackChain.class), mock(ProjectLlmRouter.class),
            mock(AiCallLogWriter.class), new ObjectMapper(),
            new MatrixSamplePromptTemplate(new ObjectMapper()));

    private Locale previousLocale;

    @BeforeEach
    void rememberThreadLocale() {
        previousLocale = LocaleContextHolder.getLocale();
    }

    @AfterEach
    void restoreThreadLocale() {
        LocaleContextHolder.setLocale(previousLocale);
    }

    private static int countClause(String head) {
        return head.split(java.util.regex.Pattern.quote(
                ChatBehaviorDirectives.OUTPUT_LANGUAGE_LINE), -1).length - 1;
    }

    @Test
    void englishTrackHeadCarriesExactlyOneClause() {
        LocaleContextHolder.setLocale(Locale.US);
        String head = service.behaviorDirectivesHead();
        assertEquals(1, countClause(head),
                "the language clause must appear exactly once per assembly");
        assertTrue(head.contains("(en-US)"),
                "english track must name the en-US tag: " + head);
    }

    @Test
    void chineseTrackHeadCarriesExactlyOneClause() {
        LocaleContextHolder.setLocale(Locale.SIMPLIFIED_CHINESE);
        String head = service.behaviorDirectivesHead();
        assertEquals(1, countClause(head),
                "the language clause must appear exactly once per assembly");
        assertTrue(head.contains("(zh-CN)"),
                "default track must name the zh-CN tag: " + head);
    }

    @Test
    void zhConservativeContractBodySurvivesUntouched() {
        LocaleContextHolder.setLocale(Locale.SIMPLIFIED_CHINESE);
        String head = service.behaviorDirectivesHead();
        assertTrue(head.contains(MatrixSamplePromptTemplate.SYSTEM.strip()),
                "the zh conservative contract bytes must survive inside the "
                        + "assembled head (kernel invariant may sit ahead)");
    }
}
