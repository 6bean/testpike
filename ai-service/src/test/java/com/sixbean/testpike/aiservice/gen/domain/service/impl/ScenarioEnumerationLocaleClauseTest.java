package com.sixbean.testpike.aiservice.gen.domain.service.impl;

import com.sixbean.testpike.aiservice.aichat.domain.component.ChatBehaviorDirectives;
import com.sixbean.testpike.aiservice.gen.domain.component.ScenarioListParser;
import com.sixbean.testpike.aiservice.gen.infrastructure.remote.CoreGateway;
import com.sixbean.testpike.aiservice.llm.domain.component.LlmFallbackChain;
import com.sixbean.testpike.aiservice.llm.domain.component.ProjectLlmRouter;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.context.i18n.LocaleContextHolder;

import java.util.Locale;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Output-language clause wiring proof for the stage-0 scenario enumeration
 * leg : the enumerated scenario titles
 * render on the preview selection face, so the assembled system message must
 * carry exactly one clause from the single source
 * {@link ChatBehaviorDirectives#outputLanguageClause} instead of pinning the
 * titles to whichever language the contract header was authored in. The zh
 * track keeps the contract header bytes untouched (zero drift), and the
 * verbatim-anchor rule stays enforced mechanically — a translated anchor
 * fails the source-text check, so content fidelity never rides on the
 * model's goodwill.
 */
class ScenarioEnumerationLocaleClauseTest {

    private final CoreGateway coreGateway = mock(CoreGateway.class);
    private final ScenarioEnumerationServiceImpl service = new ScenarioEnumerationServiceImpl(
            mock(LlmFallbackChain.class), mock(ProjectLlmRouter.class),
            coreGateway, mock(ScenarioListParser.class),
            mock(com.sixbean.testpike.aiservice.llm.domain.component.AiCallLogWriter.class));

    private Locale previousLocale;

    @BeforeEach
    void rememberThreadLocale() {
        previousLocale = LocaleContextHolder.getLocale();
    }

    @AfterEach
    void restoreThreadLocale() {
        LocaleContextHolder.setLocale(previousLocale);
    }

    private static int countClause(String prompt) {
        return prompt.split(java.util.regex.Pattern.quote(
                ChatBehaviorDirectives.OUTPUT_LANGUAGE_LINE), -1).length - 1;
    }

    @Test
    void englishTrackPromptCarriesOneClauseAndNamesEnUs() {
        LocaleContextHolder.setLocale(Locale.US);
        String prompt = service.enumerationSystemPrompt();
        assertEquals(1, countClause(prompt),
                "the language clause must appear exactly once per assembly");
        assertTrue(prompt.contains("(en-US)"), "english track must name en-US: " + prompt);
    }

    @Test
    void chineseTrackPromptKeepsContractBytesAndNamesZhCn() {
        LocaleContextHolder.setLocale(Locale.SIMPLIFIED_CHINESE);
        String prompt = service.enumerationSystemPrompt();
        assertEquals(1, countClause(prompt),
                "the language clause must appear exactly once per assembly");
        assertTrue(prompt.contains("(zh-CN)"), "default track must name zh-CN: " + prompt);
        assertTrue(prompt.startsWith(ScenarioEnumerationServiceImpl.ENUMERATION_SYSTEM),
                "the zh contract header bytes must survive untouched ahead of the clause");
    }

    @Test
    void recallGateOffPromptStillCarriesExactlyOneClause() {
        when(coreGateway.getSysConfig(
                eq(ScenarioEnumerationServiceImpl.KEY_RECALL_DIRECTIVE_ENABLED)))
                .thenReturn("0");
        LocaleContextHolder.setLocale(Locale.US);
        String prompt = service.enumerationSystemPrompt();
        assertEquals(1, countClause(prompt),
                "switching the recall block off must not drop or duplicate the clause");
    }
}
