package com.sixbean.testpike.aiservice.perfinsight.domain.service.impl;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.sixbean.testpike.aiservice.gen.infrastructure.remote.CoreGateway;
import com.sixbean.testpike.aiservice.llm.domain.component.AiCallLogWriter;
import com.sixbean.testpike.aiservice.llm.domain.component.LlmFallbackChain;
import com.sixbean.testpike.aiservice.llm.domain.component.ProjectLlmRouter;
import com.sixbean.testpike.aiservice.perfinsight.domain.component.PerfInsightPromptTemplate;
import com.sixbean.testpike.common.config.LocaleThreadScope;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Output-language clause seam for the load-test read-out system head: the leg
 * is a synchronous internal HTTP call,
 * so the UI locale of the originating request is already bound to the thread
 * by the shared X-Locale resolver (same mechanism the neighbouring rows
 * pinned) —
 * the assembled head must therefore carry the shared directive clause exactly
 * once per assembly, on the track that locale normalises to. Governance key
 * closed = built-in contract head, pinning only the clause behaviour without
 * template rows; the contract bytes stay untouched.
 */
class PerfInsightLocaleClauseTest {

    private final CoreGateway coreGateway = mock(CoreGateway.class);
    private final PerfInsightServiceImpl service = new PerfInsightServiceImpl(
            coreGateway, mock(LlmFallbackChain.class), mock(ProjectLlmRouter.class),
            mock(AiCallLogWriter.class), new ObjectMapper(),
            mock(PerfInsightPromptTemplate.class));

    private String headBoundTo(String localeTag) {
        when(coreGateway.getSysConfig(anyString())).thenReturn("0");
        try (LocaleThreadScope ignored = LocaleThreadScope.bind(localeTag)) {
            return service.directivesHead();
        }
    }

    private static int clauseCount(String head) {
        int count = 0;
        for (int i = head.indexOf("Output language:"); i >= 0;
                i = head.indexOf("Output language:", i + 1)) {
            count++;
        }
        return count;
    }

    @Test
    void englishThreadAppendsExactlyOneEnglishClause() {
        String head = headBoundTo("en-US");
        assertEquals(1, clauseCount(head), "clause exactly once: " + head);
        assertTrue(head.contains("in English (en-US)"), "English track: " + head);
        assertTrue(head.contains(PerfInsightPromptTemplate.SYSTEM),
                "built-in contract bytes untouched: " + head);
    }

    @Test
    void chineseThreadAppendsExactlyOneChineseClause() {
        String head = headBoundTo("zh-CN");
        assertEquals(1, clauseCount(head), "clause exactly once: " + head);
        assertTrue(head.contains("in Chinese (zh-CN)"), "Chinese track: " + head);
    }

    @Test
    void unboundThreadFallsBackToTheChineseDefaultTrack() {
        String head = headBoundTo(null);
        assertEquals(1, clauseCount(head), "clause exactly once even without a tag: " + head);
        assertTrue(head.contains("in Chinese (zh-CN)"), "default track: " + head);
    }
}
