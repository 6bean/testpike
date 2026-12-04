package com.sixbean.testpike.aiservice.wxmock.domain.service.impl;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.sixbean.testpike.aiservice.gen.infrastructure.remote.CoreGateway;
import com.sixbean.testpike.aiservice.llm.domain.component.AiCallLogWriter;
import com.sixbean.testpike.aiservice.llm.domain.component.LlmFallbackChain;
import com.sixbean.testpike.aiservice.llm.domain.component.ProjectLlmRouter;
import com.sixbean.testpike.aiservice.wxmock.domain.component.WxMockPromptTemplate;
import com.sixbean.testpike.common.config.LocaleThreadScope;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Output-language clause seam for the mini-program mock-generation head
 * : the leg answers through core over a
 * synchronous internal HTTP call, so the UI locale of the originating
 * request is already bound to this thread by the shared X-Locale resolver —
 * the assembled head must therefore carry the shared directive clause
 * exactly once per assembly, on the track that locale normalises to,
 * whether the head bytes came from a published template row or from the
 * built-in contract. Head bytes stay untouched; the clause rides at the
 * tail through the locale-carrying assembly door (same shape as the
 * neighbouring repay rows).
 */
class WxMockLocaleClauseTest {

    private final CoreGateway coreGateway = mock(CoreGateway.class);
    private final WxMockServiceImpl service = new WxMockServiceImpl(
            coreGateway, mock(LlmFallbackChain.class), mock(ProjectLlmRouter.class),
            mock(AiCallLogWriter.class), new ObjectMapper(), mock(WxMockPromptTemplate.class));

    private String headBoundTo(String localeTag) {
        // Governance key closed = built-in contract head, so this suite pins
        // only the clause behaviour without template rows.
        when(coreGateway.getSysConfig(anyString())).thenReturn("0");
        try (LocaleThreadScope ignored = LocaleThreadScope.bind(localeTag)) {
            return service.behaviorDirectivesHead();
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
        assertTrue(head.contains(WxMockPromptTemplate.SYSTEM.strip()),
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

    @Test
    void publishedTemplateHeadAlsoCarriesExactlyOneClause() {
        when(coreGateway.getSysConfig(anyString())).thenReturn("1");
        when(coreGateway.promptTemplateLatestByStatus(anyString(), anyString(), anyInt()))
                .thenReturn(new CoreGateway.PromptTemplateBrief(1L,
                        WxMockServiceImpl.TEMPLATE_NAME, WxMockServiceImpl.TEMPLATE_DOMAIN,
                        3, "PUBLISHED_WXMOCK_BYTES", 2));
        try (LocaleThreadScope ignored = LocaleThreadScope.bind("en-US")) {
            String head = service.behaviorDirectivesHead();
            // The shared assembly always leads with the kernel invariant and
            // the locale clause rides last; the published bytes keep their
            // own shape in between (clause-count and tail position together
            // prove no head-byte rewrite happened).
            assertTrue(head.contains("PUBLISHED_WXMOCK_BYTES"),
                    "published template bytes carried verbatim: " + head);
            assertEquals(1, clauseCount(head), "clause exactly once: " + head);
            assertTrue(head.indexOf("Output language:") > head.indexOf("PUBLISHED_WXMOCK_BYTES"),
                    "clause rides at the tail after the published bytes: " + head);
            assertTrue(head.contains("in English (en-US)"), "English track: " + head);
        }
    }
}
