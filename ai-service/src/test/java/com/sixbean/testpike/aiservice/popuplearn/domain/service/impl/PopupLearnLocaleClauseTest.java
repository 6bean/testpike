package com.sixbean.testpike.aiservice.popuplearn.domain.service.impl;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.sixbean.testpike.aiservice.aichat.domain.component.ChatBehaviorDirectives;
import com.sixbean.testpike.aiservice.gen.infrastructure.remote.CoreGateway;
import com.sixbean.testpike.aiservice.llm.domain.component.AiCallLogWriter;
import com.sixbean.testpike.aiservice.llm.domain.component.LlmFallbackChain;
import com.sixbean.testpike.aiservice.llm.domain.component.ProjectLlmRouter;
import com.sixbean.testpike.aiservice.popuplearn.domain.component.PopupLearnPromptTemplate;
import com.sixbean.testpike.aiservice.vision.domain.component.VisionRunRecorder;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.context.i18n.LocaleContextHolder;

import java.util.Locale;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;

/**
 * Output-language clause wiring proof for the popup-learning leg (
 * C-batch): the learned rule title renders on the approval view
 * (PopupRuleApprovalView row.title), and the built-in contract used to pin
 * that title to a Chinese word regardless of the UI locale. After the
 * wiring the assembled head carries exactly one clause from the single
 * source {@link ChatBehaviorDirectives#outputLanguageClause}, and on the
 * English track the title instruction itself is the English wording — the
 * Chinese-pinned sentence must not reach an en-US model call. The zh track
 * keeps the original contract bytes untouched (zero drift).
 */
class PopupLearnLocaleClauseTest {

    private final CoreGateway coreGateway = mock(CoreGateway.class);
    private final PopupLearnServiceImpl service = new PopupLearnServiceImpl(
            coreGateway, mock(LlmFallbackChain.class), mock(AiCallLogWriter.class),
            new ObjectMapper(), new PopupLearnPromptTemplate(), mock(VisionRunRecorder.class),
            mock(ProjectLlmRouter.class));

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
    void englishTrackHeadCarriesOneClauseAndNoChinesePinnedTitle() {
        LocaleContextHolder.setLocale(Locale.US);
        String head = service.behaviorDirectivesHead();
        assertEquals(1, countClause(head),
                "the language clause must appear exactly once per assembly");
        assertTrue(head.contains("(en-US)"), "english track must name en-US: " + head);
        assertFalse(head.contains("中文名"),
                "the Chinese-pinned title instruction must not ride an en-US call");
    }

    @Test
    void chineseTrackHeadKeepsOriginalContractBytes() {
        LocaleContextHolder.setLocale(Locale.SIMPLIFIED_CHINESE);
        String head = service.behaviorDirectivesHead();
        assertEquals(1, countClause(head),
                "the language clause must appear exactly once per assembly");
        assertTrue(head.contains("(zh-CN)"), "default track must name zh-CN: " + head);
        assertTrue(head.contains(PopupLearnPromptTemplate.SYSTEM.strip()),
                "the zh contract bytes must survive inside the assembled head "
                        + "(kernel invariant may sit ahead)");
    }
}
