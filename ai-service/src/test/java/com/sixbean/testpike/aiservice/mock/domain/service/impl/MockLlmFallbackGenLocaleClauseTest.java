package com.sixbean.testpike.aiservice.mock.domain.service.impl;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.sixbean.testpike.aiservice.gen.infrastructure.remote.CoreGateway;
import com.sixbean.testpike.aiservice.llm.domain.component.LlmFallbackChain;
import com.sixbean.testpike.aiservice.llm.domain.component.ProjectLlmRouter;
import com.sixbean.testpike.aiservice.support.LocaleClauseProbe;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Output-language clause seam for the miss-time fallback answering head:
 * the sync HTTP leg resolves the UI locale from the X-Locale header (the
 * shared resolver bound by the web module), so the
 * assembled system head must carry the shared directive clause exactly once
 * per assembly, on the track that locale normalises to. Governance key
 * closed = built-in contract head, pinning only the clause behaviour without
 * template rows; the contract bytes themselves stay untouched.
 */
class MockLlmFallbackGenLocaleClauseTest {

    private final CoreGateway coreGateway = mock(CoreGateway.class);
    private final MockLlmFallbackGenServiceImpl service = new MockLlmFallbackGenServiceImpl(
            coreGateway, mock(LlmFallbackChain.class), mock(ProjectLlmRouter.class),
            new ObjectMapper());

    private String fallbackHeadBoundTo(String localeTag) {
        when(coreGateway.getSysConfig(anyString())).thenReturn("0");
        return LocaleClauseProbe.headBoundTo(localeTag, service::behaviorDirectivesHead);
    }

    @Test
    void englishThreadAppendsExactlyOneEnglishClause() {
        String head = fallbackHeadBoundTo("en-US");
        LocaleClauseProbe.assertExactlyOneClause(head, LocaleClauseProbe.ENGLISH_TRACK);
        assertTrue(head.contains("你是 API Mock 兜底应答器"), "built-in contract bytes untouched: " + head); // no-cjk-keep: pins the pre-existing zh contract marker
    }

    @Test
    void chineseThreadAppendsExactlyOneChineseClause() {
        LocaleClauseProbe.assertExactlyOneClause(fallbackHeadBoundTo("zh-CN"), LocaleClauseProbe.CHINESE_TRACK);
    }

    @Test
    void unboundThreadFallsBackToTheChineseDefaultTrack() {
        LocaleClauseProbe.assertExactlyOneClause(fallbackHeadBoundTo(null), LocaleClauseProbe.CHINESE_TRACK);
    }
}
