package com.sixbean.testpike.aiservice.webelement.domain.service.impl;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.sixbean.testpike.aiservice.gen.infrastructure.remote.CoreGateway;
import com.sixbean.testpike.aiservice.llm.domain.component.AiCallLogWriter;
import com.sixbean.testpike.aiservice.llm.domain.component.LlmFallbackChain;
import com.sixbean.testpike.aiservice.llm.pipeline.BehaviorKernelAssembly;
import com.sixbean.testpike.aiservice.taskstream.domain.component.TaskProcessEventStore;
import com.sixbean.testpike.common.config.LocaleThreadScope;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Output-language clause seam for the survey candidate-naming system head:
 * the leg is a synchronous internal HTTP call, so the UI locale of the
 * originating request is already bound to the thread by the shared X-Locale
 * resolver (same mechanism the neighbouring repay rows pinned) — the
 * assembled head must therefore carry the shared directive clause exactly
 * once per assembly, on the track that locale normalises to, whether the
 * head bytes came from a published template row or from the built-in
 * fallback. Template bytes stay untouched; the clause rides at the tail.
 */
class WebElementNamingLocaleClauseTest {

    private final CoreGateway coreGateway = mock(CoreGateway.class);
    private final WebElementNamingServiceImpl service = new WebElementNamingServiceImpl(
            coreGateway, mock(LlmFallbackChain.class),
            mock(com.sixbean.testpike.aiservice.llm.domain.component.ProjectLlmRouter.class),
            mock(AiCallLogWriter.class),
            mock(TaskProcessEventStore.class), new ObjectMapper());

    private String headBoundTo(String localeTag) {
        when(coreGateway.promptTemplateLatestByStatus(anyString(), anyString(), anyInt()))
                .thenReturn(null);
        try (LocaleThreadScope ignored = LocaleThreadScope.bind(localeTag)) {
            return service.templateHead();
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
        assertTrue(head.startsWith(BehaviorKernelAssembly.KERNEL_CLAUSE),
                "kernel clause leads as the stable cached prefix: " + head);
        assertTrue(head.contains(WebElementNamingServiceImpl.BUILT_IN_HEAD),
                "built-in contract bytes untouched: " + head);
        assertEquals(1, BehaviorKernelAssembly.kernelClauseCount(head),
                "kernel invariant exactly once: " + head);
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
        when(coreGateway.promptTemplateLatestByStatus(anyString(), anyString(), anyInt()))
                .thenReturn(new CoreGateway.PromptTemplateBrief(1L, "web-element-survey-naming",
                        "web-element", 3, "PUBLISHED_TEMPLATE_BYTES", 2));
        try (LocaleThreadScope ignored = LocaleThreadScope.bind("en-US")) {
            String head = service.templateHead();
            assertTrue(head.contains("PUBLISHED_TEMPLATE_BYTES"),
                    "published template bytes ride as the domain content: " + head);
            assertTrue(head.startsWith(BehaviorKernelAssembly.KERNEL_CLAUSE),
                    "kernel clause leads the published row too: " + head);
            assertEquals(1, BehaviorKernelAssembly.kernelClauseCount(head),
                    "kernel invariant exactly once: " + head);
            assertEquals(1, clauseCount(head), "clause exactly once: " + head);
            assertTrue(head.contains("in English (en-US)"), "English track: " + head);
        }
    }
}
