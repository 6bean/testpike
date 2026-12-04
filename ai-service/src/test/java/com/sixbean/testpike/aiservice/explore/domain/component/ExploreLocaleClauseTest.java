package com.sixbean.testpike.aiservice.explore.domain.component;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.sixbean.testpike.aiservice.aichat.domain.component.ChatBehaviorDirectives;
import com.sixbean.testpike.aiservice.explore.infrastructure.remote.ExploreEvidenceGateway;
import com.sixbean.testpike.aiservice.gen.infrastructure.remote.CoreGateway;
import com.sixbean.testpike.aiservice.llm.domain.component.AiCallLogWriter;
import com.sixbean.testpike.aiservice.llm.domain.component.LlmFallbackChain;
import com.sixbean.testpike.aiservice.llm.domain.component.LoopContextFitting;
import com.sixbean.testpike.aiservice.llm.domain.component.ProjectLlmRouter;
import com.sixbean.testpike.aiservice.tool.domain.component.LlmFunctionCalling;
import com.sixbean.testpike.aiservice.tool.domain.component.ToolDispatcher;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.context.i18n.LocaleContextHolder;

import java.util.Locale;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;

/**
 * Output-language clause wiring proof for the exploration legs (
 * micro-4b): survey narration and exploration prose reach the approval/
 * tail screens, so the assembled head — published row, built-in contract
 * or degraded shape — carries exactly one clause from the single source
 * {@link ChatBehaviorDirectives#outputLanguageClause}, following the UI
 * locale bound by the consumer thread instead of the language baked into
 * the contract. The zh track keeps the built-in contract bytes untouched
 * (zero drift).
 */
class ExploreLocaleClauseTest {

    private final CoreGateway coreGateway = mock(CoreGateway.class);
    private final ExploreLoopKernel kernel = new ExploreLoopKernel(
            mock(LlmFallbackChain.class), mock(ProjectLlmRouter.class),
            mock(ExploreBuiltinToolCatalog.class), mock(LlmFunctionCalling.class),
            mock(ToolDispatcher.class), mock(ExploreEvidenceGateway.class),
            coreGateway, mock(AiCallLogWriter.class), new ObjectMapper(),
            LoopContextFitting.NONE, null);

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
    void englishTrackWebHeadCarriesOneClauseNamingEnUs() {
        LocaleContextHolder.setLocale(Locale.US);
        String head = kernel.behaviorDirectivesHead(false);
        assertEquals(1, countClause(head),
                "the language clause must appear exactly once per assembly");
        assertTrue(head.contains("(en-US)"), "english track must name en-US: " + head);
    }

    @Test
    void englishTrackMobileHeadCarriesOneClauseNamingEnUs() {
        LocaleContextHolder.setLocale(Locale.US);
        String head = kernel.behaviorDirectivesHead(true);
        assertEquals(1, countClause(head),
                "the language clause must appear exactly once per assembly");
        assertTrue(head.contains("(en-US)"), "english track must name en-US: " + head);
    }

    @Test
    void chineseTrackHeadKeepsBuiltinContractBytesAndNamesZhCn() {
        LocaleContextHolder.setLocale(Locale.SIMPLIFIED_CHINESE);
        String head = kernel.behaviorDirectivesHead(false);
        assertEquals(1, countClause(head),
                "the language clause must appear exactly once per assembly");
        assertTrue(head.contains("(zh-CN)"), "default track must name zh-CN: " + head);
        assertTrue(head.contains(ExploreLoopKernel.BUILTIN_WEB_CONTRACT.strip()),
                "the zh contract bytes must survive inside the assembled head");
    }
}
