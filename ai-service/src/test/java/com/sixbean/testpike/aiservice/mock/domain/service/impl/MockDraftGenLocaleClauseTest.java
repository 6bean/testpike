package com.sixbean.testpike.aiservice.mock.domain.service.impl;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.sixbean.testpike.aiservice.gen.infrastructure.remote.CoreGateway;
import com.sixbean.testpike.aiservice.llm.domain.component.LlmFallbackChain;
import com.sixbean.testpike.aiservice.llm.domain.component.ProjectLlmRouter;
import com.sixbean.testpike.aiservice.mock.infrastructure.remote.MockDraftArtifactGateway;
import com.sixbean.testpike.aiservice.taskstream.domain.component.TaskProcessEventStore;
import com.sixbean.testpike.common.config.LocaleThreadScope;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Output-language clause seam for the mock-drafting head
 * The drafting system prompt must carry the shared directive clause
 * exactly once per assembly, following the thread locale the MQ consumer
 * bound from the message. The job-type clause and the recall block keep their
 * own bytes — the locale track only decides the answer language.
 */
class MockDraftGenLocaleClauseTest {

    private final CoreGateway coreGateway = mock(CoreGateway.class);
    private final MockDraftGenServiceImpl service = new MockDraftGenServiceImpl(
            coreGateway, mock(LlmFallbackChain.class), mock(ProjectLlmRouter.class),
            mock(MockDraftArtifactGateway.class), new ObjectMapper(),
            mock(TaskProcessEventStore.class));

    private String promptBoundTo(String localeTag) {
        // Governance key closed = built-in contract head, so this suite pins
        // only the clause behaviour without template rows.
        when(coreGateway.getSysConfig(anyString())).thenReturn("0");
        try (LocaleThreadScope ignored = LocaleThreadScope.bind(localeTag)) {
            return service.buildSystemPrompt("nl-stub");
        }
    }

    private static int clauseCount(String prompt) {
        int count = 0;
        for (int i = prompt.indexOf("Output language:"); i >= 0;
                i = prompt.indexOf("Output language:", i + 1)) {
            count++;
        }
        return count;
    }

    @Test
    void englishThreadAppendsExactlyOneEnglishClause() {
        String prompt = promptBoundTo("en-US");
        assertEquals(1, clauseCount(prompt), "clause exactly once: " + prompt);
        assertTrue(prompt.contains("in English (en-US)"), "English track: " + prompt);
        assertTrue(prompt.contains("应用点：nl-stub"), "job-type clause untouched: " + prompt); // no-cjk-keep: pins the pre-existing zh job-type segment bytes
    }

    @Test
    void chineseThreadAppendsExactlyOneChineseClause() {
        String prompt = promptBoundTo("zh-CN");
        assertEquals(1, clauseCount(prompt), "clause exactly once: " + prompt);
        assertTrue(prompt.contains("in Chinese (zh-CN)"), "Chinese track: " + prompt);
    }

    @Test
    void unboundThreadFallsBackToTheChineseDefaultTrack() {
        String prompt = promptBoundTo(null);
        assertEquals(1, clauseCount(prompt), "clause exactly once even without a tag: " + prompt);
        assertTrue(prompt.contains("in Chinese (zh-CN)"), "default track: " + prompt);
    }
}
